package desktop

import (
	"bytes"
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/VeinsureLee/BYR-Client/apps/desktop/internal/bootstrap"
	"github.com/VeinsureLee/BYR-Client/apps/desktop/internal/platform"
	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/egoist/mygo/ui"
)

type testAISecrets struct {
	mu      sync.Mutex
	secrets application.AISecrets
}

func (s *testAISecrets) Load(context.Context) (application.AISecrets, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	out := application.AISecrets{
		ProviderKeys: make(map[string]string, len(s.secrets.ProviderKeys)),
		SearchKeys:   make(map[string]string, len(s.secrets.SearchKeys)),
	}
	for k, v := range s.secrets.ProviderKeys {
		out.ProviderKeys[k] = v
	}
	for k, v := range s.secrets.SearchKeys {
		out.SearchKeys[k] = v
	}
	return out, nil
}

func (s *testAISecrets) Save(_ context.Context, secrets application.AISecrets) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.secrets = secrets
	return nil
}

type roundTripFunc func(*http.Request) (*http.Response, error)

func (f roundTripFunc) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }

func newAIHarness(t *testing.T, aiRT http.RoundTripper) *harness {
	t.Helper()
	h := &harness{updates: make(chan func(), 512), t: t, device: &testDevice{}}
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		h.mu.Lock()
		h.requests = append(h.requests, r.Method+" "+r.URL.Path)
		h.queries = append(h.queries, r.URL.RawQuery)
		h.mu.Unlock()
		w.Header().Set("Content-Type", "application/json")
		body := `{"code":"0000"}`
		switch r.URL.Path {
		case "/oauth2/official":
			body = `{"access_token":"fixture-token","expires_in":3600}`
		case "/open/section.json":
			body = `{"section":[{"name":0,"description":"校园"}]}`
		case "/open/section/0.json":
			body = `{"name":"0","description":"校园","board":[{"name":"Go","description":"Go 讨论"},{"name":"CS","description":"计算机学院"}]}`
		case "/open/board/Go.json":
			body = `{"name":"Go","description":"Go 讨论","allow_post":1,"article":[{"id":42,"title":"测试主题","user":{"id":"alice"}}],"pagination":{"page_all_count":1,"page_current_count":1}}`
		case "/open/threads/Go/42.json":
			body = `{"id":42,"group_id":42,"title":"测试主题","board_name":"Go","board_description":"Go 讨论","user":{"id":"alice","level":"用户"},"reply_count":1,"like_sum":2,"collect":0,"article":[{"id":42,"position":1,"title":"测试主题","content":"这是主楼测试内容","user":{"id":"alice","level":"用户"},"like_sum":2},{"id":44,"position":2,"reply_id":42,"content":"这是二楼回复","user":{"id":"bob","level":"用户"}}],"pagination":{"page_all_count":1,"page_current_count":1}}`
		case "/open/article/Go/post.json":
			body = `{"id":45,"group_id":42,"board_name":"Go"}`
		case "/open/widget/topten.json":
			body = `{"article":[{"id":42,"group_id":42,"board_name":"Go","title":"十大测试热帖","user":{"id":"alice"},"reply_count":20}]}`
		case "/open/search/article.json":
			board := r.URL.Query().Get("board")
			if board == "Go" {
				body = `{"article":[{"id":42,"group_id":42,"board_name":"Go","title":"Bob 在 Go 版的帖子","user":{"id":"bob"},"reply_count":5}],"pagination":{"page_all_count":1,"page_current_count":1}}`
			} else if board == "CS" {
				body = `{"article":[{"id":55,"group_id":55,"board_name":"CS","title":"Bob 在 CS 版的帖子","user":{"id":"bob"},"reply_count":3}],"pagination":{"page_all_count":1,"page_current_count":1}}`
			} else {
				body = `{"article":[],"pagination":{"page_all_count":1,"page_current_count":1}}`
			}
		case "/open/user/getinfo.json", "/open/user/query/bob.json":
			body = `{"id":"bob","user_name":"Bob","level":"用户","post_count":"12","score":100}`
		case "/open/mail/inbox.json":
			body = `{"mail":[{"index":1,"title":"来信","user":{"id":"bob"},"post_time":2}]}`
		case "/open/mail/outbox.json":
			body = `{"mail":[]}`
		case "/open/mail/inbox/1.json":
			body = `{"index":1,"title":"来信","content":"私信正文","user":{"id":"bob"},"post_time":2}`
		}
		io.WriteString(w, body)
	}))
	t.Cleanup(server.Close)

	dir := t.TempDir()
	var aiClient *http.Client
	if aiRT != nil {
		aiClient = &http.Client{Transport: aiRT}
	}
	services, err := bootstrap.New(bootstrap.Config{
		BaseURL:      server.URL,
		Credentials:  &testCredentials{},
		AISecrets:    &testAISecrets{},
		AIHistory:    platform.NewAIHistoryStore(filepath.Join(dir, "ai-history")),
		AIMemory:     platform.NewAIMemoryStore(filepath.Join(dir, "ai-memory")),
		AIHTTPClient: aiClient,
		AIAllowLocal: true,
	})
	if err != nil {
		t.Fatal(err)
	}
	h.app = New(services.App, h.device, func(fn func()) { h.updates <- fn })
	h.view = ui.NewTester(h.app.View, 1200, 860)
	t.Cleanup(h.app.Close)
	return h
}

func TestDesktopAISettingsAndMemoryFlow(t *testing.T) {
	h := newAIHarness(t, nil)
	h.login()

	h.goTo(Route{Page: "settings"})
	h.waitFor(func() bool { return h.app.ai.settingsLoaded })
	h.click("配置 API Key")
	if h.app.route.Page != "ai-settings" {
		t.Fatalf("route = %+v, want ai-settings", h.app.route)
	}
	h.typeIn("输入 API Key", "sk-desktop-kimi-9999")
	h.click("保存并启用")
	h.has("sk-d••••9999")

	// Navigate to AI Memory & Preferences from AI Settings
	h.click("前往管理")
	if h.app.route.Page != "ai-memory" {
		t.Fatalf("route = %+v, want ai-memory", h.app.route)
	}
	h.waitFor(func() bool { return h.app.ai.memoryDraft.hydrated })
	h.click("简明扼要")
	h.typeIn("常关注版面（逗号或空格分隔）", "Go, CS")
	h.click("保存偏好设置")
	h.has("已保存 AI 偏好设置")
	h.click("关闭提示")

	h.view.SetSize(1200, 1020)
	h.view.Frame()
	h.typeIn("添加一条长期记忆", "关注分布式系统与校招")
	h.click("添加记忆")
	h.has("关注分布式系统与校招")
}

func TestDesktopAIChatStreamingToolsMarkdownAndHistory(t *testing.T) {
	callCount := 0
	var mu sync.Mutex
	fakeLLM := roundTripFunc(func(req *http.Request) (*http.Response, error) {
		mu.Lock()
		callCount++
		turn := callCount
		mu.Unlock()
		var sse string
		if turn == 1 {
			sse = strings.Join([]string{
				`data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"forum_get_hot","arguments":"{\"kind\":\"topten\"}"}}]}}]}`,
				`data: {"choices":[{"delta":{},"finish_reason":"tool_calls"}]}`,
				`data: [DONE]`,
			}, "\n\n") + "\n\n"
		} else {
			sse = strings.Join([]string{
				`data: {"choices":[{"delta":{"content":"## 今日热点\n\n推荐查看 [十大测试热帖](byr://thread/Go/42) 与用户 @bob 。"}}]}`,
				`data: {"choices":[{"delta":{},"finish_reason":"stop"}]}`,
				`data: [DONE]`,
			}, "\n\n") + "\n\n"
		}
		return &http.Response{
			StatusCode: 200,
			Header:     http.Header{"Content-Type": []string{"text/event-stream"}},
			Body:       io.NopCloser(bytes.NewBufferString(sse)),
		}, nil
	})

	h := newAIHarness(t, fakeLLM)
	h.login()
	if _, err := h.app.Core.SaveAIProvider(context.Background(), application.SaveAIProviderRequest{
		Provider:  "kimi",
		APIKey:    "sk-test-kimi-1111",
		SetActive: true,
	}); err != nil {
		t.Fatal(err)
	}

	h.goTo(Route{Page: "search"})
	h.click("AI 搜索")
	h.waitFor(func() bool { return h.app.ai.settingsLoaded && h.app.ai.settings.Configured })

	h.typeIn("AI 提问输入框", "今天十大有什么热帖？")
	h.click("发送提问")
	h.waitFor(func() bool { return !h.app.ai.streaming && len(h.app.ai.messages) == 2 && h.app.ai.messages[1].Content != "" })
	h.view.Frame()

	h.has("今日热点")
	h.has("已完成 1 步工具检索")
	h.waitFor(func() bool { return len(h.app.ai.historyItems) == 1 })

	// Expand tool details
	h.click("展开工具检索详情")
	h.has("收起")

	// Click cited thread link -> navigates straight to Go/42
	h.click("打开 十大测试热帖")
	if h.app.route.Page != "thread" || h.app.route.Name != "Go" || h.app.route.ID != "42" {
		t.Fatalf("citation click route = %+v, want thread Go/42", h.app.route)
	}
}

func TestDesktopFloorProfileAskAIQuickReplyAndSequentialUserPosts(t *testing.T) {
	h := newAIHarness(t, nil)
	h.login()
	if _, err := h.app.Core.SaveAIProvider(context.Background(), application.SaveAIProviderRequest{
		Provider: "kimi", APIKey: "sk-quote-test-1111", SetActive: true,
	}); err != nil {
		t.Fatal(err)
	}

	// Seed an existing AI conversation so Ask AI must start a fresh conversation rather than reusing it.
	h.app.ai.conversationID = "conv_old_existing"
	h.app.ai.messages = []aiUIMessage{
		{ID: "old-u", Role: "user", Content: "旧对话提问"},
		{ID: "old-a", Role: "assistant", Content: "旧对话回答"},
	}
	h.app.ai.input = "旧草稿"

	// 1. Thread floor Ask AI starts a fresh conversation with the quoted floor
	h.goTo(Route{Page: "thread", Name: "Go", ID: "42", Number: 1})
	h.click("问 AI")
	h.waitFor(func() bool { return h.app.ai.settingsLoaded && h.app.ai.settings.Configured })
	h.view.Frame()
	if h.app.route.Page != "search" || h.app.searchMode != "ai" || h.app.ai.pendingQuote == nil {
		t.Fatalf("floor Ask AI state = route:%+v mode:%q quote:%+v", h.app.route, h.app.searchMode, h.app.ai.pendingQuote)
	}
	if h.app.ai.conversationID != "" || len(h.app.ai.messages) != 0 || h.app.ai.input != "" {
		t.Fatalf("floor Ask AI did not open a fresh conversation: convID=%q msgs=%d input=%q", h.app.ai.conversationID, len(h.app.ai.messages), h.app.ai.input)
	}
	if h.app.ai.pendingQuote.Kind != "floor" || h.app.ai.pendingQuote.ThreadID != "42" {
		t.Fatalf("unexpected floor quote: %+v", h.app.ai.pendingQuote)
	}
	h.has("引用 #1")
	h.has("已引用帖子楼层")

	// 2. Thread inline quick reply submits POST /open/article/Go/post.json
	h.goTo(Route{Page: "thread", Name: "Go", ID: "42", Number: 1})
	beforePost := h.count("POST /open/article/Go/post.json")
	h.typeIn("快捷回复输入框", "桌面端快捷回复正文")
	h.click("发送回复")
	if h.count("POST /open/article/Go/post.json") != beforePost+1 {
		t.Fatalf("quick reply did not publish article")
	}

	// 3. Profile Ask AI + PM chat + lazy sequential historical posts
	h.goTo(Route{Page: "user", Name: "bob"})
	beforeSearch := h.count("GET /open/search/article.json")
	h.view.Frame()
	if h.count("GET /open/search/article.json") != beforeSearch {
		t.Fatalf("historical posts fetched eagerly before user clicked")
	}
	h.click("查看历史发帖")
	h.waitFor(func() bool {
		st := h.app.userPostsStateFor("bob")
		return st.started && !st.loading && len(st.batches) == 2
	})
	h.view.Frame()
	h.has("Bob 在 Go 版的帖子")
	h.has("Bob 在 CS 版的帖子")
	h.has("更新历史发帖")

	// Seed another existing conversation before profile Ask AI
	h.app.ai.conversationID = "conv_old_profile"
	h.app.ai.messages = []aiUIMessage{{ID: "old-u2", Role: "user", Content: "另一条旧对话"}}
	h.click("问 AI")
	if h.app.route.Page != "search" || h.app.searchMode != "ai" || h.app.ai.pendingQuote == nil || h.app.ai.pendingQuote.Kind != "user" {
		t.Fatalf("profile Ask AI state = route:%+v mode:%q quote:%+v", h.app.route, h.app.searchMode, h.app.ai.pendingQuote)
	}
	if h.app.ai.conversationID != "" || len(h.app.ai.messages) != 0 {
		t.Fatalf("profile Ask AI did not open a fresh conversation: convID=%q msgs=%d", h.app.ai.conversationID, len(h.app.ai.messages))
	}
	h.has("引用用户：Bob")
	h.has("已引用该用户资料")

	// 4. Profile "发私信" opens chat view directly with clickable avatar
	h.goTo(Route{Page: "user", Name: "bob"})
	scrollBefore := h.app.profileScrollState("bob")
	h.click("发私信")
	if h.app.route.Page != "chat" || h.app.route.Name != "bob" {
		t.Fatalf("profile PM opened %+v, want chat with bob", h.app.route)
	}
	h.goTo(Route{Page: "user", Name: "bob"})
	if h.app.profileScrollState("bob") != scrollBefore {
		t.Fatalf("expected profile scroll state to persist across returning from detail page")
	}
	_ = time.Now()
}

func TestDesktopAIRemembersLastProviderAndKeepsDetachedStreamAlive(t *testing.T) {
	release := make(chan struct{})
	fakeLLM := roundTripFunc(func(req *http.Request) (*http.Response, error) {
		<-release
		sse := strings.Join([]string{
			`data: {"choices":[{"delta":{"content":"后台会话正常完成并保存。"}}]}`,
			`data: {"choices":[{"delta":{},"finish_reason":"stop"}]}`,
			`data: [DONE]`,
		}, "\n\n") + "\n\n"
		return &http.Response{
			StatusCode: 200,
			Header:     http.Header{"Content-Type": []string{"text/event-stream"}},
			Body:       io.NopCloser(bytes.NewBufferString(sse)),
		}, nil
	})
	h := newAIHarness(t, fakeLLM)
	h.login()
	if _, err := h.app.Core.SaveAIProvider(context.Background(), application.SaveAIProviderRequest{
		Provider: "kimi", APIKey: "sk-kimi-1111", SetActive: true,
	}); err != nil {
		t.Fatal(err)
	}
	if _, err := h.app.Core.SaveAIProvider(context.Background(), application.SaveAIProviderRequest{
		Provider: "deepseek", APIKey: "sk-ds-2222",
	}); err != nil {
		t.Fatal(err)
	}

	h.goTo(Route{Page: "search"})
	h.click("AI 搜索")
	h.waitFor(func() bool { return h.app.ai.settingsLoaded && h.app.ai.settings.Configured })

	// Picking DeepSeek in composer persists it as the last-used provider.
	h.click("DeepSeek")
	h.waitFor(func() bool {
		view, err := h.app.Core.AISettings(context.Background())
		return err == nil && view.ActiveProvider == "deepseek"
	})

	// Start a streaming answer, then switch to a new chat while it is in flight.
	h.typeIn("AI 提问输入框", "后台输出测试")
	h.click("发送提问")
	h.waitFor(func() bool { return h.app.ai.streaming })
	h.app.startNewAIChat()
	if h.app.ai.streaming {
		t.Fatalf("new chat should not stay blocked by detached stream")
	}

	close(release)
	h.waitFor(func() bool {
		items, err := h.app.Core.ListAIConversations(context.Background(), "后台输出测试")
		if err != nil || len(items) == 0 {
			return false
		}
		conv, err := h.app.Core.LoadAIConversation(context.Background(), items[0].ID)
		return err == nil && len(conv.Messages) == 2 && strings.Contains(conv.Messages[1].Content, "后台会话正常完成并保存")
	})
}

func TestDesktopAIIncrementalStreamingAndLiveSessionReattach(t *testing.T) {
	pr, pw := io.Pipe()
	var gotAcceptEncoding, gotCacheControl string
	fakeLLM := roundTripFunc(func(req *http.Request) (*http.Response, error) {
		gotAcceptEncoding = req.Header.Get("Accept-Encoding")
		gotCacheControl = req.Header.Get("Cache-Control")
		return &http.Response{
			StatusCode: 200,
			Header:     http.Header{"Content-Type": []string{"text/event-stream"}},
			Body:       pr,
		}, nil
	})
	h := newAIHarness(t, fakeLLM)
	h.login()
	if _, err := h.app.Core.SaveAIProvider(context.Background(), application.SaveAIProviderRequest{
		Provider: "kimi", APIKey: "sk-kimi-stream-1111", SetActive: true,
	}); err != nil {
		t.Fatal(err)
	}

	h.goTo(Route{Page: "search"})
	h.click("AI 搜索")
	h.waitFor(func() bool { return h.app.ai.settingsLoaded && h.app.ai.settings.Configured })

	h.typeIn("AI 提问输入框", "流式重连测试")
	h.click("发送提问")
	h.waitFor(func() bool { return h.app.ai.streaming && h.app.ai.conversationID != "" })
	convID := h.app.ai.conversationID

	// Chunk 1 arrives: must render immediately while still streaming, without clicks.
	go func() {
		_, _ = io.WriteString(pw, "data: {\"choices\":[{\"delta\":{\"content\":\"第一段流式内容\"}}]}\n\n")
	}()
	h.waitFor(func() bool {
		return len(h.app.ai.messages) == 2 && strings.Contains(h.app.ai.messages[1].Content, "第一段流式内容") && h.app.ai.streaming
	})
	h.view.Frame()
	h.has("第一段流式内容")
	h.has("正在流式输出…")

	// Detach by switching to a new chat while chunk 2 arrives in the background.
	h.app.startNewAIChat()
	if h.app.ai.streaming {
		t.Fatalf("detached new chat should not be streaming")
	}
	go func() {
		_, _ = io.WriteString(pw, "data: {\"choices\":[{\"delta\":{\"content\":\"，第二段后台内容\"}}]}\n\n")
	}()
	h.waitFor(func() bool {
		sess := h.app.ai.liveSessions[convID]
		return sess != nil && len(sess.messages) == 2 && strings.Contains(sess.messages[1].Content, "第二段后台内容")
	})

	// Reattach by selecting the streaming conversation in the sidebar.
	h.app.loadAIConversationByID(convID)
	if !h.app.ai.streaming || h.app.ai.conversationID != convID {
		t.Fatalf("reattached session state = streaming:%v convID:%q, want streaming:true convID:%q", h.app.ai.streaming, h.app.ai.conversationID, convID)
	}
	h.view.Frame()
	h.has("第一段流式内容，第二段后台内容")

	// Chunk 3 arrives after reattach: must stream live into the UI without another click.
	go func() {
		_, _ = io.WriteString(pw, "data: {\"choices\":[{\"delta\":{\"content\":\"，第三段实时续传\"}}]}\n\n")
		time.Sleep(45 * time.Millisecond)
		_, _ = io.WriteString(pw, "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"stop\"}]}\n\n")
		_, _ = io.WriteString(pw, "data: [DONE]\n\n")
		_ = pw.Close()
	}()
	h.waitFor(func() bool {
		return len(h.app.ai.messages) == 2 && strings.Contains(h.app.ai.messages[1].Content, "第三段实时续传")
	})
	h.waitFor(func() bool { return !h.app.ai.streaming })
	h.view.Frame()
	h.has("第一段流式内容，第二段后台内容，第三段实时续传")

	if gotAcceptEncoding != "identity" || gotCacheControl != "no-cache" {
		t.Fatalf("SSE headers = Accept-Encoding:%q Cache-Control:%q, want identity / no-cache", gotAcceptEncoding, gotCacheControl)
	}
}
