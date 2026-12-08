package aihttp

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"html"
	"io"
	"net"
	"net/http"
	"net/url"
	"regexp"
	"strings"
)

const (
	maxWebBodyBytes = 1 << 20
	browserUA       = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
)

// SearchWeb performs an external (non-forum) web search using either a
// configured search API (Bocha / Tavily) or a lightweight HTTP fallback.
func (c *Client) SearchWeb(
	ctx context.Context,
	engine string,
	bochaKey string,
	tavilyKey string,
	query string,
	maxResults int,
) (SearchResponse, error) {
	query = strings.TrimSpace(query)
	if query == "" {
		return SearchResponse{}, errors.New("搜索关键词不能为空")
	}
	if maxResults <= 0 || maxResults > 10 {
		maxResults = 6
	}
	browserURL := "https://www.bing.com/search?q=" + url.QueryEscape(query)
	engine = NormalizeSearchEngine(engine)

	switch engine {
	case SearchEngineBocha:
		if strings.TrimSpace(bochaKey) != "" {
			hits, err := c.searchBocha(ctx, bochaKey, query, maxResults)
			if err != nil {
				return SearchResponse{
					Engine:           SearchEngineBocha,
					Query:            query,
					BrowserSearchURL: browserURL,
					Warning:          err.Error(),
				}, err
			}
			return SearchResponse{Engine: SearchEngineBocha, Query: query, Hits: hits, BrowserSearchURL: browserURL}, nil
		}
	case SearchEngineTavily:
		if strings.TrimSpace(tavilyKey) != "" {
			hits, err := c.searchTavily(ctx, tavilyKey, query, maxResults)
			if err != nil {
				return SearchResponse{
					Engine:           SearchEngineTavily,
					Query:            query,
					BrowserSearchURL: browserURL,
					Warning:          err.Error(),
				}, err
			}
			return SearchResponse{Engine: SearchEngineTavily, Query: query, Hits: hits, BrowserSearchURL: browserURL}, nil
		}
	default:
		if strings.TrimSpace(bochaKey) != "" {
			if hits, err := c.searchBocha(ctx, bochaKey, query, maxResults); err == nil && len(hits) > 0 {
				return SearchResponse{Engine: SearchEngineBocha, Query: query, Hits: hits, BrowserSearchURL: browserURL}, nil
			}
		}
		if strings.TrimSpace(tavilyKey) != "" {
			if hits, err := c.searchTavily(ctx, tavilyKey, query, maxResults); err == nil && len(hits) > 0 {
				return SearchResponse{Engine: SearchEngineTavily, Query: query, Hits: hits, BrowserSearchURL: browserURL}, nil
			}
		}
	}

	// Free HTTP fallback: try Bing CN first (reachable in mainland China), then DuckDuckGo HTML.
	if hits, err := c.searchBingHTML(ctx, query, maxResults); err == nil && len(hits) > 0 {
		return SearchResponse{Engine: "bing-http", Query: query, Hits: hits, BrowserSearchURL: browserURL}, nil
	}
	if hits, err := c.searchDuckDuckGoHTML(ctx, query, maxResults); err == nil && len(hits) > 0 {
		return SearchResponse{Engine: "ddg-http", Query: query, Hits: hits, BrowserSearchURL: browserURL}, nil
	}
	return SearchResponse{
		Engine:           "fallback",
		Query:            query,
		Hits:             nil,
		BrowserSearchURL: browserURL,
		Warning:          "轻量网页搜索未返回结果（可能受搜索引擎限流或网络环境限制）；可在设置中配置博查/Tavily 搜索 Key，或点击链接用手机浏览器打开查看。",
	}, nil
}

func (c *Client) searchBocha(ctx context.Context, apiKey, query string, count int) ([]SearchHit, error) {
	body, err := json.Marshal(map[string]any{
		"query":   query,
		"summary": true,
		"count":   count,
	})
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, c.bochaURL, bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("Authorization", "Bearer "+strings.TrimSpace(apiKey))

	resp, err := c.http.Do(req)
	if err != nil {
		return nil, errors.New(sanitizeError("博查搜索请求失败："+err.Error(), apiKey))
	}
	defer resp.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(resp.Body, maxWebBodyBytes))
	if err != nil {
		return nil, err
	}
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return nil, fmt.Errorf("博查搜索失败（%d）：%s", resp.StatusCode, sanitizeError(decodeAPIErrorMessage(raw), apiKey))
	}
	var parsed struct {
		Data struct {
			WebPages struct {
				Value []struct {
					Name    string `json:"name"`
					URL     string `json:"url"`
					Snippet string `json:"snippet"`
					Summary string `json:"summary"`
				} `json:"value"`
			} `json:"webPages"`
		} `json:"data"`
	}
	if err := json.Unmarshal(raw, &parsed); err != nil {
		return nil, errors.New("无法解析博查搜索响应")
	}
	hits := make([]SearchHit, 0, len(parsed.Data.WebPages.Value))
	for _, item := range parsed.Data.WebPages.Value {
		if strings.TrimSpace(item.URL) == "" {
			continue
		}
		snippet := strings.TrimSpace(item.Summary)
		if snippet == "" {
			snippet = strings.TrimSpace(item.Snippet)
		}
		hits = append(hits, SearchHit{
			Title:   strings.TrimSpace(item.Name),
			URL:     strings.TrimSpace(item.URL),
			Snippet: truncateRunes(snippet, 300),
		})
		if len(hits) >= count {
			break
		}
	}
	return hits, nil
}

func (c *Client) searchTavily(ctx context.Context, apiKey, query string, count int) ([]SearchHit, error) {
	body, err := json.Marshal(map[string]any{
		"api_key":        strings.TrimSpace(apiKey),
		"query":          query,
		"max_results":    count,
		"include_answer": false,
	})
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, c.tavilyURL, bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/json")

	resp, err := c.http.Do(req)
	if err != nil {
		return nil, errors.New(sanitizeError("Tavily 搜索请求失败："+err.Error(), apiKey))
	}
	defer resp.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(resp.Body, maxWebBodyBytes))
	if err != nil {
		return nil, err
	}
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return nil, fmt.Errorf("Tavily 搜索失败（%d）：%s", resp.StatusCode, sanitizeError(decodeAPIErrorMessage(raw), apiKey))
	}
	var parsed struct {
		Results []struct {
			Title   string `json:"title"`
			URL     string `json:"url"`
			Content string `json:"content"`
		} `json:"results"`
	}
	if err := json.Unmarshal(raw, &parsed); err != nil {
		return nil, errors.New("无法解析 Tavily 搜索响应")
	}
	hits := make([]SearchHit, 0, len(parsed.Results))
	for _, item := range parsed.Results {
		if strings.TrimSpace(item.URL) == "" {
			continue
		}
		hits = append(hits, SearchHit{
			Title:   strings.TrimSpace(item.Title),
			URL:     strings.TrimSpace(item.URL),
			Snippet: truncateRunes(strings.TrimSpace(item.Content), 300),
		})
		if len(hits) >= count {
			break
		}
	}
	return hits, nil
}

var (
	reBingItem    = regexp.MustCompile(`(?is)<li[^>]*class="[^"]*\bb_algo\b[^"]*"[^>]*>(.*?)</li>`)
	reAnchor      = regexp.MustCompile(`(?is)<a[^>]*href="([^"]+)"[^>]*>(.*?)</a>`)
	reBingSnippet = regexp.MustCompile(`(?is)<p[^>]*>(.*?)</p>`)
	reDDGLink     = regexp.MustCompile(`(?is)<a[^>]*class="[^"]*result__a[^"]*"[^>]*href="([^"]+)"[^>]*>(.*?)</a>`)
	reDDGSnippet  = regexp.MustCompile(`(?is)<a[^>]*class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</a>|<div[^>]*class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</div>`)
	reStripBlock  = regexp.MustCompile(`(?is)<(script|style|noscript|svg|head)[^>]*>.*?</(script|style|noscript|svg|head)>`)
	reTitleTag    = regexp.MustCompile(`(?is)<title[^>]*>(.*?)</title>`)
	reHTMLTag     = regexp.MustCompile(`(?s)<[^>]+>`)
	reWhitespace  = regexp.MustCompile(`\s+`)
)

func (c *Client) searchBingHTML(ctx context.Context, query string, maxResults int) ([]SearchHit, error) {
	sep := "?"
	if strings.Contains(c.bingURL, "?") {
		sep = "&"
	}
	target := c.bingURL + sep + "q=" + url.QueryEscape(query)
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, target, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", browserUA)
	req.Header.Set("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
	resp, err := c.http.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("bing status %d", resp.StatusCode)
	}
	raw, err := io.ReadAll(io.LimitReader(resp.Body, maxWebBodyBytes))
	if err != nil {
		return nil, err
	}
	return parseBingHTML(string(raw), maxResults), nil
}

func parseBingHTML(doc string, maxResults int) []SearchHit {
	matches := reBingItem.FindAllStringSubmatch(doc, maxResults*2)
	hits := make([]SearchHit, 0, maxResults)
	seen := make(map[string]bool)
	for _, m := range matches {
		block := m[1]
		linkMatch := reAnchor.FindStringSubmatch(block)
		if len(linkMatch) < 3 {
			continue
		}
		href := cleanSearchURL(html.UnescapeString(strings.TrimSpace(linkMatch[1])))
		if href == "" || seen[href] {
			continue
		}
		title := stripHTML(linkMatch[2])
		if title == "" {
			continue
		}
		snippet := ""
		if sm := reBingSnippet.FindStringSubmatch(block); len(sm) >= 2 {
			snippet = stripHTML(sm[1])
		}
		seen[href] = true
		hits = append(hits, SearchHit{
			Title:   truncateRunes(title, 120),
			URL:     href,
			Snippet: truncateRunes(snippet, 260),
		})
		if len(hits) >= maxResults {
			break
		}
	}
	return hits
}

func (c *Client) searchDuckDuckGoHTML(ctx context.Context, query string, maxResults int) ([]SearchHit, error) {
	form := url.Values{"q": {query}}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, c.ddgURL, strings.NewReader(form.Encode()))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	req.Header.Set("User-Agent", browserUA)
	resp, err := c.http.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("ddg status %d", resp.StatusCode)
	}
	raw, err := io.ReadAll(io.LimitReader(resp.Body, maxWebBodyBytes))
	if err != nil {
		return nil, err
	}
	return parseDDGHTML(string(raw), maxResults), nil
}

func parseDDGHTML(doc string, maxResults int) []SearchHit {
	links := reDDGLink.FindAllStringSubmatch(doc, maxResults*2)
	snippets := reDDGSnippet.FindAllStringSubmatch(doc, maxResults*2)
	hits := make([]SearchHit, 0, maxResults)
	seen := make(map[string]bool)
	for i, m := range links {
		if len(m) < 3 {
			continue
		}
		href := cleanSearchURL(html.UnescapeString(strings.TrimSpace(m[1])))
		if href == "" || seen[href] {
			continue
		}
		title := stripHTML(m[2])
		if title == "" {
			continue
		}
		snippet := ""
		if i < len(snippets) {
			if snippets[i][1] != "" {
				snippet = stripHTML(snippets[i][1])
			} else if len(snippets[i]) > 2 {
				snippet = stripHTML(snippets[i][2])
			}
		}
		seen[href] = true
		hits = append(hits, SearchHit{
			Title:   truncateRunes(title, 120),
			URL:     href,
			Snippet: truncateRunes(snippet, 260),
		})
		if len(hits) >= maxResults {
			break
		}
	}
	return hits
}

func cleanSearchURL(raw string) string {
	raw = strings.TrimSpace(raw)
	if strings.HasPrefix(raw, "//") {
		raw = "https:" + raw
	}
	u, err := url.Parse(raw)
	if err != nil {
		return ""
	}
	// Unwrap DuckDuckGo uddg redirect links when present.
	if strings.Contains(strings.ToLower(u.Host), "duckduckgo.com") {
		if target := u.Query().Get("uddg"); target != "" {
			if decoded, err := url.Parse(target); err == nil && (decoded.Scheme == "http" || decoded.Scheme == "https") {
				return decoded.String()
			}
		}
	}
	if u.Scheme != "http" && u.Scheme != "https" || u.Host == "" {
		return ""
	}
	return u.String()
}

// FetchURL retrieves an external public web page and returns cleaned plain text.
func (c *Client) FetchURL(ctx context.Context, rawURL string, maxChars int) (PageExcerpt, error) {
	parsed, err := url.Parse(strings.TrimSpace(rawURL))
	if err != nil || (parsed.Scheme != "http" && parsed.Scheme != "https") || parsed.Host == "" {
		return PageExcerpt{}, errors.New("仅支持有效的 http/https 网页链接")
	}
	if !c.allowLocal && isPrivateHost(parsed.Hostname()) {
		return PageExcerpt{}, errors.New("拒绝访问内网或本机地址")
	}
	if maxChars <= 0 || maxChars > 8000 {
		maxChars = 4000
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, parsed.String(), nil)
	if err != nil {
		return PageExcerpt{}, err
	}
	req.Header.Set("User-Agent", browserUA)
	req.Header.Set("Accept", "text/html, text/plain, application/xhtml+xml;q=0.9")

	resp, err := c.http.Do(req)
	if err != nil {
		return PageExcerpt{}, fmt.Errorf("无法读取网页：%v", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return PageExcerpt{}, fmt.Errorf("网页返回状态码 %d", resp.StatusCode)
	}
	raw, err := io.ReadAll(io.LimitReader(resp.Body, maxWebBodyBytes))
	if err != nil {
		return PageExcerpt{}, err
	}
	text := string(raw)
	title := ""
	if m := reTitleTag.FindStringSubmatch(text); len(m) >= 2 {
		title = stripHTML(m[1])
	}
	plain := stripHTML(text)
	runes := []rune(plain)
	truncated := false
	if len(runes) > maxChars {
		plain = string(runes[:maxChars]) + "…"
		truncated = true
	}
	return PageExcerpt{
		URL:       parsed.String(),
		Title:     truncateRunes(title, 120),
		Content:   plain,
		Truncated: truncated,
	}, nil
}

func isPrivateHost(host string) bool {
	h := strings.ToLower(strings.TrimSpace(host))
	if h == "" || h == "localhost" || strings.HasSuffix(h, ".local") {
		return true
	}
	ip := net.ParseIP(h)
	if ip == nil {
		return false
	}
	return ip.IsLoopback() || ip.IsPrivate() || ip.IsLinkLocalUnicast() || ip.IsLinkLocalMulticast() || ip.IsUnspecified()
}

func stripHTML(input string) string {
	cleaned := reStripBlock.ReplaceAllString(input, " ")
	cleaned = reHTMLTag.ReplaceAllString(cleaned, " ")
	cleaned = html.UnescapeString(cleaned)
	cleaned = reWhitespace.ReplaceAllString(cleaned, " ")
	return strings.TrimSpace(cleaned)
}

func truncateRunes(s string, limit int) string {
	r := []rune(s)
	if len(r) <= limit {
		return s
	}
	return string(r[:limit]) + "…"
}
