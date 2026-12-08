package aihttp

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

type handlerTransport struct{ handler http.Handler }

func (t handlerTransport) RoundTrip(req *http.Request) (*http.Response, error) {
	rec := httptest.NewRecorder()
	t.handler.ServeHTTP(rec, req)
	return rec.Result(), nil
}

func testHTTPClient(fn http.HandlerFunc) *http.Client {
	return &http.Client{Transport: handlerTransport{handler: fn}}
}

func TestChatStreamAssemblesContentAndToolCalls(t *testing.T) {
	var capturedBody map[string]any
	hc := testHTTPClient(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/v1/chat/completions" {
			http.NotFound(w, r)
			return
		}
		if r.Header.Get("Authorization") != "Bearer sk-secret-kimi-9999" {
			http.Error(w, "unauthorized", http.StatusUnauthorized)
			return
		}
		if err := json.NewDecoder(r.Body).Decode(&capturedBody); err != nil {
			t.Errorf("decode body: %v", err)
		}
		w.Header().Set("Content-Type", "text/event-stream")
		fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"content\":\"你好\"}}]}\n\n")
		fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"content\":\"，北邮！\"}}]}\n\n")
		fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_1\",\"type\":\"function\",\"function\":{\"name\":\"forum_get_\",\"arguments\":\"{\\\"tar\"}}]}}]}\n\n")
		fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"name\":\"traffic\",\"arguments\":\"get\\\":\\\"all\\\"}\"}}]},\"finish_reason\":\"tool_calls\"}]}\n\n")
		fmt.Fprint(w, "data: [DONE]\n\n")
	})

	client := NewClient(ClientOptions{HTTPClient: hc, AllowLocal: true})
	var chunks []string
	res, err := client.ChatStream(context.Background(), EndpointConfig{
		Provider: ProviderKimi,
		BaseURL:  "https://mock.moonshot.test/v1",
		Model:    "kimi-k3.1-pro",
		APIKey:   "sk-secret-kimi-9999",
	}, ChatRequest{
		Messages:        []Message{{Role: "user", Content: "查流量"}},
		Tools:           []ToolDef{{Name: "forum_get_traffic", Description: "traffic"}},
		NativeWebSearch: true,
	}, func(d StreamDelta) {
		chunks = append(chunks, d.Content)
	})
	if err != nil {
		t.Fatal(err)
	}
	if res.Content != "你好，北邮！" || strings.Join(chunks, "") != "你好，北邮！" {
		t.Fatalf("unexpected content: %q chunks=%v", res.Content, chunks)
	}
	if res.FinishReason != "tool_calls" || len(res.ToolCalls) != 1 {
		t.Fatalf("unexpected tool calls: %+v", res)
	}
	if res.ToolCalls[0].ID != "call_1" || res.ToolCalls[0].Function.Name != "forum_get_traffic" || res.ToolCalls[0].Function.Arguments != `{"target":"all"}` {
		t.Fatalf("assembled tool call mismatch: %+v", res.ToolCalls[0])
	}
	rawTools, _ := json.Marshal(capturedBody["tools"])
	if strings.Contains(string(rawTools), `"builtin_function"`) || strings.Contains(string(rawTools), `"$web_search"`) {
		t.Fatalf("kimi /v1/chat/completions must not send retired builtin_function $web_search: %s", rawTools)
	}
	if !strings.Contains(string(rawTools), `"forum_get_traffic"`) {
		t.Fatalf("missing standard function tool: %s", rawTools)
	}
}

func TestGLMNativeWebSearchPayloadAndRedactedErrors(t *testing.T) {
	secret := "glm-super-secret-key-123456"
	var sawGLMWebSearch bool
	hc := testHTTPClient(func(w http.ResponseWriter, r *http.Request) {
		var body map[string]any
		_ = json.NewDecoder(r.Body).Decode(&body)
		raw, _ := json.Marshal(body["tools"])
		sawGLMWebSearch = strings.Contains(string(raw), `"type":"web_search"`)
		w.WriteHeader(http.StatusUnauthorized)
		fmt.Fprintf(w, `{"error":{"message":"invalid api key %s"}}`, secret)
	})

	client := NewClient(ClientOptions{HTTPClient: hc, AllowLocal: true})
	_, err := client.ChatStream(context.Background(), EndpointConfig{
		Provider: ProviderGLM,
		BaseURL:  "https://mock.bigmodel.test/api/paas/v4",
		APIKey:   secret,
	}, ChatRequest{
		Messages:        []Message{{Role: "user", Content: "hi"}},
		NativeWebSearch: true,
	}, nil)
	if err == nil {
		t.Fatal("expected auth error")
	}
	if !sawGLMWebSearch {
		t.Fatal("GLM web_search tool was not included")
	}
	if strings.Contains(err.Error(), secret) {
		t.Fatalf("error leaked api key: %s", err)
	}
}

func TestListModelsAndMaskAPIKey(t *testing.T) {
	hc := testHTTPClient(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/models" {
			http.NotFound(w, r)
			return
		}
		fmt.Fprint(w, `{"data":[{"id":"deepseek-reasoner"},{"id":"deepseek-chat"},{"id":"deepseek-chat"}]}`)
	})

	client := NewClient(ClientOptions{HTTPClient: hc, AllowLocal: true})
	models, err := client.ListModels(context.Background(), EndpointConfig{
		Provider: ProviderDeepSeek,
		BaseURL:  "https://mock.deepseek.test",
		APIKey:   "sk-deepseek-test",
	})
	if err != nil {
		t.Fatal(err)
	}
	if len(models) != 2 || models[0] != "deepseek-chat" || models[1] != "deepseek-reasoner" {
		t.Fatalf("unexpected models: %v", models)
	}
	if got := MaskAPIKey("sk-1234567890abcd"); got != "sk-1••••abcd" {
		t.Fatalf("unexpected mask: %q", got)
	}
}

func TestSearchWebBochaTavilyAndHTMLFallback(t *testing.T) {
	hc := testHTTPClient(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/bocha":
			fmt.Fprint(w, `{"data":{"webPages":{"value":[{"name":"博查结果","url":"https://example.com/a","summary":"摘要内容"}]}}}`)
		case "/tavily":
			fmt.Fprint(w, `{"results":[{"title":"Tavily结果","url":"https://example.com/b","content":"说明"}]}`)
		case "/bing":
			fmt.Fprint(w, `<html><body><li class="b_algo"><h2><a href="https://example.com/c">必应标题</a></h2><p>必应摘要</p></li></body></html>`)
		case "/page":
			fmt.Fprint(w, `<html><head><title>测试网页</title><script>var x=1;</script></head><body><h1>正文内容</h1></body></html>`)
		default:
			http.NotFound(w, r)
		}
	})

	client := NewClient(ClientOptions{
		HTTPClient: hc,
		AllowLocal: true,
		BochaURL:   "https://mock.search.test/bocha",
		TavilyURL:  "https://mock.search.test/tavily",
		BingURL:    "https://mock.search.test/bing",
		DDGURL:     "https://mock.search.test/ddg",
	})

	bocha, err := client.SearchWeb(context.Background(), SearchEngineBocha, "bocha-key", "", "北京天气", 5)
	if err != nil || bocha.Engine != SearchEngineBocha || len(bocha.Hits) != 1 || bocha.Hits[0].Title != "博查结果" {
		t.Fatalf("bocha failed: %+v err=%v", bocha, err)
	}
	tavily, err := client.SearchWeb(context.Background(), SearchEngineTavily, "", "tavily-key", "北京天气", 5)
	if err != nil || tavily.Engine != SearchEngineTavily || len(tavily.Hits) != 1 || tavily.Hits[0].Title != "Tavily结果" {
		t.Fatalf("tavily failed: %+v err=%v", tavily, err)
	}
	fallback, err := client.SearchWeb(context.Background(), SearchEngineAuto, "", "", "北京天气", 5)
	if err != nil || fallback.Engine != "bing-http" || len(fallback.Hits) != 1 || fallback.Hits[0].Title != "必应标题" {
		t.Fatalf("fallback failed: %+v err=%v", fallback, err)
	}
	page, err := client.FetchURL(context.Background(), "https://mock.search.test/page", 500)
	if err != nil || page.Title != "测试网页" || !strings.Contains(page.Content, "正文内容") || strings.Contains(page.Content, "var x=1") {
		t.Fatalf("fetch url failed: %+v err=%v", page, err)
	}

	strict := NewClient(ClientOptions{HTTPClient: hc, AllowLocal: false})
	if _, err := strict.FetchURL(context.Background(), "http://127.0.0.1/secret", 200); err == nil {
		t.Fatal("expected private host to be rejected")
	}
}
