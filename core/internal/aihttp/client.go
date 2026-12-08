package aihttp

import (
	"bufio"
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"sort"
	"strings"
	"time"
)

const (
	maxJSONResponseBytes = 4 << 20
	maxModelsCount       = 200
)

// Client performs HTTP requests to configured LLM endpoints and external web
// search services. It owns no credentials or persistent state.
type Client struct {
	http       *http.Client
	allowLocal bool
	bochaURL   string
	tavilyURL  string
	ddgURL     string
	bingURL    string
}

// ClientOptions allows injecting test HTTP clients and loopback search URLs.
type ClientOptions struct {
	HTTPClient *http.Client
	AllowLocal bool
	BochaURL   string
	TavilyURL  string
	DDGURL     string
	BingURL    string
}

// NewClient constructs a streaming-friendly HTTP client.
func NewClient(opts ClientOptions) *Client {
	hc := opts.HTTPClient
	if hc == nil {
		transport := &http.Transport{
			Proxy: http.ProxyFromEnvironment,
			DialContext: (&net.Dialer{
				Timeout:   15 * time.Second,
				KeepAlive: 30 * time.Second,
			}).DialContext,
			TLSHandshakeTimeout:   15 * time.Second,
			ResponseHeaderTimeout: 60 * time.Second,
			IdleConnTimeout:       60 * time.Second,
		}
		hc = &http.Client{Transport: transport}
	}
	bocha := strings.TrimSpace(opts.BochaURL)
	if bocha == "" {
		bocha = "https://api.bochaai.com/v1/web-search"
	}
	tavily := strings.TrimSpace(opts.TavilyURL)
	if tavily == "" {
		tavily = "https://api.tavily.com/search"
	}
	ddg := strings.TrimSpace(opts.DDGURL)
	if ddg == "" {
		ddg = "https://html.duckduckgo.com/html/"
	}
	bing := strings.TrimSpace(opts.BingURL)
	if bing == "" {
		bing = "https://cn.bing.com/search"
	}
	return &Client{
		http:       hc,
		allowLocal: opts.AllowLocal,
		bochaURL:   bocha,
		tavilyURL:  tavily,
		ddgURL:     ddg,
		bingURL:    bing,
	}
}

func resolveBaseURL(cfg EndpointConfig) (string, ProviderSpec, error) {
	spec, ok := LookupProvider(cfg.Provider)
	if !ok {
		return "", ProviderSpec{}, errors.New("不支持的 AI 厂商")
	}
	base := strings.TrimSpace(cfg.BaseURL)
	if base == "" {
		base = spec.DefaultBaseURL
	}
	parsed, err := url.Parse(base)
	if err != nil || (parsed.Scheme != "https" && parsed.Scheme != "http") || parsed.Host == "" {
		return "", ProviderSpec{}, errors.New("API Base URL 格式无效")
	}
	return strings.TrimRight(base, "/"), spec, nil
}

// ChatStream sends an OpenAI-compatible chat completion request with SSE
// streaming and tool-call accumulation.
func (c *Client) ChatStream(
	ctx context.Context,
	cfg EndpointConfig,
	req ChatRequest,
	onDelta func(StreamDelta),
) (ChatResult, error) {
	base, spec, err := resolveBaseURL(cfg)
	if err != nil {
		return ChatResult{}, err
	}
	apiKey := strings.TrimSpace(cfg.APIKey)
	if apiKey == "" {
		return ChatResult{}, fmt.Errorf("未配置 %s 的 API Key", spec.Name)
	}
	model := strings.TrimSpace(cfg.Model)
	if model == "" {
		model = spec.DefaultModel
	}

	payload := map[string]any{
		"model":    model,
		"messages": req.Messages,
		"stream":   true,
	}
	if req.MaxTokens > 0 {
		payload["max_tokens"] = req.MaxTokens
	}
	if req.Temperature > 0 {
		payload["temperature"] = req.Temperature
	}

	tools := make([]rawToolEntry, 0, len(req.Tools)+1)
	for _, tool := range req.Tools {
		tools = append(tools, marshalFunctionTool(tool))
	}
	if req.NativeWebSearch {
		switch spec.ID {
		case ProviderKimi:
			tools = append(tools, rawToolEntry{
				"type":     "builtin_function",
				"function": map[string]any{"name": "$web_search"},
			})
		case ProviderGLM:
			tools = append(tools, rawToolEntry{
				"type": "web_search",
				"web_search": map[string]any{
					"enable":        true,
					"search_result": true,
				},
			})
		}
	}
	if len(tools) > 0 {
		payload["tools"] = tools
	}

	body, err := json.Marshal(payload)
	if err != nil {
		return ChatResult{}, err
	}
	endpoint := base + "/chat/completions"
	httpReq, err := http.NewRequestWithContext(ctx, http.MethodPost, endpoint, bytes.NewReader(body))
	if err != nil {
		return ChatResult{}, err
	}
	httpReq.Header.Set("Content-Type", "application/json")
	httpReq.Header.Set("Accept", "text/event-stream, application/json")
	httpReq.Header.Set("Authorization", "Bearer "+apiKey)

	resp, err := c.http.Do(httpReq)
	if err != nil {
		if ctx.Err() != nil {
			return ChatResult{}, ctx.Err()
		}
		return ChatResult{}, errors.New(sanitizeError("无法连接 AI 服务："+err.Error(), apiKey))
	}
	defer resp.Body.Close()

	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		errBody, _ := io.ReadAll(io.LimitReader(resp.Body, 64<<10))
		detail := sanitizeError(decodeAPIErrorMessage(errBody), apiKey)
		switch resp.StatusCode {
		case http.StatusUnauthorized, http.StatusForbidden:
			if detail != "" {
				return ChatResult{}, fmt.Errorf("API Key 鉴权失败（%d）：%s", resp.StatusCode, detail)
			}
			return ChatResult{}, fmt.Errorf("API Key 鉴权失败（%d），请检查密钥是否有效", resp.StatusCode)
		case http.StatusTooManyRequests:
			if detail != "" {
				return ChatResult{}, fmt.Errorf("请求频率或额度受限（429）：%s", detail)
			}
			return ChatResult{}, errors.New("请求频率或额度受限（429），请稍后重试")
		default:
			if detail != "" {
				return ChatResult{}, fmt.Errorf("AI 服务返回错误（%d）：%s", resp.StatusCode, detail)
			}
			return ChatResult{}, fmt.Errorf("AI 服务返回错误（%d）", resp.StatusCode)
		}
	}

	contentType := strings.ToLower(resp.Header.Get("Content-Type"))
	if strings.Contains(contentType, "application/json") && !strings.Contains(contentType, "text/event-stream") {
		raw, readErr := io.ReadAll(io.LimitReader(resp.Body, maxJSONResponseBytes))
		if readErr != nil {
			return ChatResult{}, readErr
		}
		return parseNonStreamCompletion(raw, onDelta)
	}
	return parseSSECompletion(ctx, resp.Body, onDelta)
}

type sseChunk struct {
	Choices []struct {
		Index        int    `json:"index"`
		FinishReason string `json:"finish_reason"`
		Delta        struct {
			Role             string `json:"role"`
			Content          string `json:"content"`
			ReasoningContent string `json:"reasoning_content"`
			ToolCalls        []struct {
				Index    int    `json:"index"`
				ID       string `json:"id"`
				Type     string `json:"type"`
				Function struct {
					Name      string `json:"name"`
					Arguments string `json:"arguments"`
				} `json:"function"`
			} `json:"tool_calls"`
		} `json:"delta"`
		Message *struct {
			Content          string     `json:"content"`
			ReasoningContent string     `json:"reasoning_content"`
			ToolCalls        []ToolCall `json:"tool_calls"`
		} `json:"message"`
	} `json:"choices"`
	WebSearch []struct {
		Title   string `json:"title"`
		Link    string `json:"link"`
		Content string `json:"content"`
	} `json:"web_search"`
	Error any `json:"error"`
}

func parseNonStreamCompletion(raw []byte, onDelta func(StreamDelta)) (ChatResult, error) {
	var chunk sseChunk
	if err := json.Unmarshal(raw, &chunk); err != nil {
		return ChatResult{}, errors.New("无法解析 AI 服务响应")
	}
	if chunk.Error != nil {
		return ChatResult{}, errors.New(decodeAPIErrorMessage(raw))
	}
	var out ChatResult
	for _, ws := range chunk.WebSearch {
		if strings.TrimSpace(ws.Link) != "" {
			out.WebCitations = append(out.WebCitations, WebCitation{
				Title:   strings.TrimSpace(ws.Title),
				URL:     strings.TrimSpace(ws.Link),
				Snippet: strings.TrimSpace(ws.Content),
			})
		}
	}
	if len(chunk.Choices) > 0 {
		ch := chunk.Choices[0]
		out.FinishReason = ch.FinishReason
		if ch.Message != nil {
			out.Content = ch.Message.Content
			out.ReasoningContent = ch.Message.ReasoningContent
			out.ToolCalls = ch.Message.ToolCalls
			if onDelta != nil && (out.Content != "" || out.ReasoningContent != "") {
				onDelta(StreamDelta{Content: out.Content, Reasoning: out.ReasoningContent})
			}
		}
	}
	return out, nil
}

func parseSSECompletion(ctx context.Context, body io.Reader, onDelta func(StreamDelta)) (ChatResult, error) {
	reader := bufio.NewReaderSize(body, 32<<10)
	var contentBuf strings.Builder
	var reasoningBuf strings.Builder
	var finishReason string
	var citations []WebCitation
	seenCite := make(map[string]bool)
	toolMap := make(map[int]*ToolCall)
	var rawFallback bytes.Buffer
	sawSSE := false

	for {
		if err := ctx.Err(); err != nil {
			return ChatResult{
				Content:          contentBuf.String(),
				ReasoningContent: reasoningBuf.String(),
			}, err
		}
		line, readErr := reader.ReadString('\n')
		if len(line) > 0 {
			trimmed := strings.TrimSpace(line)
			if !sawSSE && rawFallback.Len() < maxJSONResponseBytes {
				rawFallback.WriteString(line)
			}
			if strings.HasPrefix(trimmed, "data:") {
				sawSSE = true
				data := strings.TrimSpace(strings.TrimPrefix(trimmed, "data:"))
				if data == "" || data == "[DONE]" {
					if data == "[DONE]" {
						break
					}
					continue
				}
				var chunk sseChunk
				if err := json.Unmarshal([]byte(data), &chunk); err != nil {
					continue
				}
				if chunk.Error != nil {
					return ChatResult{}, errors.New(decodeAPIErrorMessage([]byte(data)))
				}
				for _, ws := range chunk.WebSearch {
					link := strings.TrimSpace(ws.Link)
					if link != "" && !seenCite[link] {
						seenCite[link] = true
						citations = append(citations, WebCitation{
							Title:   strings.TrimSpace(ws.Title),
							URL:     link,
							Snippet: strings.TrimSpace(ws.Content),
						})
					}
				}
				if len(chunk.Choices) > 0 {
					ch := chunk.Choices[0]
					if ch.FinishReason != "" {
						finishReason = ch.FinishReason
					}
					if ch.Delta.Content != "" || ch.Delta.ReasoningContent != "" {
						contentBuf.WriteString(ch.Delta.Content)
						reasoningBuf.WriteString(ch.Delta.ReasoningContent)
						if onDelta != nil {
							onDelta(StreamDelta{
								Content:   ch.Delta.Content,
								Reasoning: ch.Delta.ReasoningContent,
							})
						}
					}
					for _, tc := range ch.Delta.ToolCalls {
						entry := toolMap[tc.Index]
						if entry == nil {
							entry = &ToolCall{Type: "function"}
							toolMap[tc.Index] = entry
						}
						if tc.ID != "" {
							entry.ID = tc.ID
						}
						if tc.Type != "" {
							entry.Type = tc.Type
						}
						if tc.Function.Name != "" {
							entry.Function.Name += tc.Function.Name
						}
						if tc.Function.Arguments != "" {
							entry.Function.Arguments += tc.Function.Arguments
						}
					}
				}
			}
		}
		if readErr != nil {
			if errors.Is(readErr, io.EOF) {
				break
			}
			if ctx.Err() != nil {
				return ChatResult{
					Content:          contentBuf.String(),
					ReasoningContent: reasoningBuf.String(),
				}, ctx.Err()
			}
			return ChatResult{}, fmt.Errorf("读取 AI 响应中断：%v", readErr)
		}
	}

	// If the server returned a plain JSON completion without SSE framing.
	if !sawSSE && rawFallback.Len() > 0 && json.Valid(rawFallback.Bytes()) {
		return parseNonStreamCompletion(rawFallback.Bytes(), onDelta)
	}

	indices := make([]int, 0, len(toolMap))
	for idx := range toolMap {
		indices = append(indices, idx)
	}
	sort.Ints(indices)
	toolCalls := make([]ToolCall, 0, len(indices))
	for _, idx := range indices {
		tc := *toolMap[idx]
		if tc.ID == "" {
			tc.ID = fmt.Sprintf("call_%d", idx)
		}
		if tc.Type == "" {
			tc.Type = "function"
		}
		toolCalls = append(toolCalls, tc)
	}
	return ChatResult{
		Content:          contentBuf.String(),
		ReasoningContent: reasoningBuf.String(),
		FinishReason:     finishReason,
		ToolCalls:        toolCalls,
		WebCitations:     citations,
	}, nil
}

// ListModels fetches available model IDs from GET {baseURL}/models.
func (c *Client) ListModels(ctx context.Context, cfg EndpointConfig) ([]string, error) {
	base, spec, err := resolveBaseURL(cfg)
	if err != nil {
		return nil, err
	}
	apiKey := strings.TrimSpace(cfg.APIKey)
	if apiKey == "" {
		return nil, fmt.Errorf("未配置 %s 的 API Key", spec.Name)
	}
	endpoint := base + "/models"
	httpReq, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return nil, err
	}
	httpReq.Header.Set("Authorization", "Bearer "+apiKey)
	httpReq.Header.Set("Accept", "application/json")

	resp, err := c.http.Do(httpReq)
	if err != nil {
		if ctx.Err() != nil {
			return nil, ctx.Err()
		}
		return nil, errors.New(sanitizeError("无法连接 AI 服务："+err.Error(), apiKey))
	}
	defer resp.Body.Close()

	body, err := io.ReadAll(io.LimitReader(resp.Body, maxJSONResponseBytes))
	if err != nil {
		return nil, err
	}
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		detail := sanitizeError(decodeAPIErrorMessage(body), apiKey)
		if resp.StatusCode == http.StatusUnauthorized || resp.StatusCode == http.StatusForbidden {
			if detail != "" {
				return nil, fmt.Errorf("API Key 鉴权失败（%d）：%s", resp.StatusCode, detail)
			}
			return nil, fmt.Errorf("API Key 鉴权失败（%d）", resp.StatusCode)
		}
		if detail != "" {
			return nil, fmt.Errorf("拉取模型列表失败（%d）：%s", resp.StatusCode, detail)
		}
		return nil, fmt.Errorf("拉取模型列表失败（%d）", resp.StatusCode)
	}

	var parsed struct {
		Data []struct {
			ID string `json:"id"`
		} `json:"data"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return nil, errors.New("无法解析模型列表响应")
	}
	seen := make(map[string]bool, len(parsed.Data))
	models := make([]string, 0, len(parsed.Data))
	for _, item := range parsed.Data {
		id := strings.TrimSpace(item.ID)
		if id == "" || seen[id] {
			continue
		}
		seen[id] = true
		models = append(models, id)
		if len(models) >= maxModelsCount {
			break
		}
	}
	sort.Strings(models)
	return models, nil
}

// TestConnection verifies an endpoint's API key and reachability.
func (c *Client) TestConnection(ctx context.Context, cfg EndpointConfig) ([]string, error) {
	models, err := c.ListModels(ctx, cfg)
	if err == nil {
		return models, nil
	}
	// Auth failure is definitive; do not retry via completions.
	if strings.Contains(err.Error(), "鉴权失败") || ctx.Err() != nil {
		return nil, err
	}
	// Some gateways disable /models; verify via a minimal completion ping.
	_, pingErr := c.ChatStream(ctx, cfg, ChatRequest{
		Messages:  []Message{{Role: "user", Content: "hi"}},
		MaxTokens: 4,
	}, nil)
	if pingErr != nil {
		return nil, pingErr
	}
	if spec, ok := LookupProvider(cfg.Provider); ok {
		return spec.PresetModels, nil
	}
	return nil, nil
}
