package application

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"sync"
	"testing"

	"github.com/VeinsureLee/BYR-Client/core/local"
)

type memoryAIMemoryStore struct {
	mu   sync.Mutex
	data map[string]AIMemoryState
}

func newMemoryAIMemoryStore() *memoryAIMemoryStore {
	return &memoryAIMemoryStore{data: map[string]AIMemoryState{}}
}

func (s *memoryAIMemoryStore) Load(_ context.Context, account string) (AIMemoryState, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.data[accountKey(account)], nil
}

func (s *memoryAIMemoryStore) Save(_ context.Context, account string, state AIMemoryState) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.data[accountKey(account)] = state
	return nil
}

func TestAIMemoryPreferencesIsolationAndTools(t *testing.T) {
	store, err := local.Open(context.Background(), nil)
	if err != nil {
		t.Fatal(err)
	}
	memStore := newMemoryAIMemoryStore()
	histStore := newMemoryAIHistory()
	_ = histStore.Save(context.Background(), "alice", AIConversation{
		ID:    "conv_old",
		Title: "上周聊过的秋招投递策略",
		Messages: []AIMessage{
			{Role: "user", Content: "帮我看秋招"},
			{Role: "assistant", Content: "优先关注 JobInfo 技术岗"},
		},
	})

	var capturedSystem string
	var rounds int
	hc := &http.Client{Transport: aiTestTransport{handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var body struct {
			Messages []struct {
				Role    string `json:"role"`
				Content string `json:"content"`
			} `json:"messages"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		rounds++
		w.Header().Set("Content-Type", "text/event-stream")
		if rounds == 1 {
			capturedSystem = body.Messages[0].Content
			fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"m1\",\"type\":\"function\",\"function\":{\"name\":\"memory_save\",\"arguments\":\"{\\\"category\\\":\\\"interest\\\",\\\"content\\\":\\\"正在准备后端暑期实习\\\"}\"}}]},\"finish_reason\":\"tool_calls\"}]}\n\n")
			fmt.Fprint(w, "data: [DONE]\n\n")
			return
		}
		fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"content\":\"好的，已经记住你的实习方向！\"},\"finish_reason\":\"stop\"}]}\n\n")
		fmt.Fprint(w, "data: [DONE]\n\n")
	})}}

	app, err := New(Options{
		Local:        store,
		AISecrets:    &memoryAISecrets{},
		AIHistory:    histStore,
		AIMemory:     memStore,
		AIHTTPClient: hc,
		AIAllowLocal: true,
		ForumFactory: func(TokenSource, func() bool) (ForumClient, error) { return &fakeAIForum{}, nil },
	})
	if err != nil {
		t.Fatal(err)
	}
	app.mu.Lock()
	app.session = Credential{Username: "alice", Token: "tokA"}
	app.generation = 1
	app.mu.Unlock()

	if _, err := app.SaveAIProvider(context.Background(), SaveAIProviderRequest{
		Provider: "deepseek", APIKey: "sk-ds-mem-1234", BaseURL: "https://mock.ds.test", SetActive: true,
	}); err != nil {
		t.Fatal(err)
	}

	// Save preferences and a manual memory for alice.
	saved, err := app.SaveAIPreferences(context.Background(), AIUserPreferences{
		ReplyStyle:         "concise",
		Tone:               "neutral",
		PreferredBoards:    []string{"JobInfo", "Talking"},
		CustomInstructions: "优先给出要点列表",
		AutoMemory:         boolPtr(true),
		UseHistoryMemory:   boolPtr(true),
	})
	if err != nil {
		t.Fatal(err)
	}
	if saved.Preferences.ReplyStyle != "concise" || len(saved.Preferences.PreferredBoards) != 2 {
		t.Fatalf("unexpected saved preferences: %+v", saved.Preferences)
	}
	if _, err := app.AddAIMemory(context.Background(), "fact", "我是北邮计算机研二学生", "manual"); err != nil {
		t.Fatal(err)
	}

	// AskAI injects preferences + manual memory + history memory, and executes memory_save tool.
	if _, err := app.AskAI(context.Background(), AIAskRequest{
		Question: "记住我最近在准备后端暑期实习",
	}, nil); err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(capturedSystem, "简洁直接") ||
		!strings.Contains(capturedSystem, "优先给出要点列表") ||
		!strings.Contains(capturedSystem, "北邮计算机研二学生") ||
		!strings.Contains(capturedSystem, "上周聊过的秋招投递策略") {
		t.Fatalf("system prompt missing preferences/memory/history:\n%s", capturedSystem)
	}
	memAfter, err := app.AIMemory(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	if len(memAfter.Entries) != 2 {
		t.Fatalf("expected 2 memory entries after memory_save tool, got %+v", memAfter.Entries)
	}

	// Switching to bob isolates memory completely!
	app.mu.Lock()
	app.session = Credential{Username: "bob", Token: "tokB"}
	app.generation = 2
	app.mu.Unlock()
	bobMem, err := app.AIMemory(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	if len(bobMem.Entries) != 0 || bobMem.Preferences.CustomInstructions != "" {
		t.Fatalf("bob saw alice's memory: %+v", bobMem)
	}
}
