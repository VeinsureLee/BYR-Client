package platform

import (
	"context"
	"path/filepath"
	"testing"

	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/egoist/mygo"
)

type memSecretVault struct {
	data map[string][]byte
}

func (m *memSecretVault) Get(key string) ([]byte, error) {
	if m.data == nil {
		return nil, mygo.ErrSecretNotFound
	}
	v, ok := m.data[key]
	if !ok {
		return nil, mygo.ErrSecretNotFound
	}
	return append([]byte(nil), v...), nil
}

func (m *memSecretVault) Set(key string, value []byte) error {
	if m.data == nil {
		m.data = make(map[string][]byte)
	}
	m.data[key] = append([]byte(nil), value...)
	return nil
}

func (m *memSecretVault) Delete(key string) error {
	delete(m.data, key)
	return nil
}

func TestDesktopAISecretsRoundTrip(t *testing.T) {
	ctx := context.Background()
	vault := &memSecretVault{}
	store := AISecrets{store: vault}

	empty, err := store.Load(ctx)
	if err != nil {
		t.Fatalf("load empty secrets: %v", err)
	}
	if len(empty.ProviderKeys) != 0 || len(empty.SearchKeys) != 0 {
		t.Fatalf("expected empty secrets, got %+v", empty)
	}

	want := application.AISecrets{
		ProviderKeys: map[string]string{"kimi": "sk-kimi-1234", "deepseek": "sk-ds-5678"},
		SearchKeys:   map[string]string{"tavily": "tvly-9999"},
	}
	if err := store.Save(ctx, want); err != nil {
		t.Fatalf("save secrets: %v", err)
	}
	got, err := store.Load(ctx)
	if err != nil {
		t.Fatalf("reload secrets: %v", err)
	}
	if got.ProviderKeys["kimi"] != "sk-kimi-1234" || got.ProviderKeys["deepseek"] != "sk-ds-5678" || got.SearchKeys["tavily"] != "tvly-9999" {
		t.Fatalf("reloaded secrets mismatch: %+v", got)
	}
}

func TestDesktopAIHistoryAndMemoryAreAccountIsolated(t *testing.T) {
	ctx := context.Background()
	dir := t.TempDir()
	hist := NewAIHistoryStore(filepath.Join(dir, "ai-history"))
	mem := NewAIMemoryStore(filepath.Join(dir, "ai-memory"))

	// History isolation
	if err := hist.Save(ctx, "Alice", application.AIConversation{
		ID: "c1", Title: "Alice 对话", UpdatedAt: 100,
		Messages: []application.AIMessage{{ID: "m1", Role: "user", Content: "你好"}},
	}); err != nil {
		t.Fatalf("save alice conv: %v", err)
	}
	if err := hist.Save(ctx, "Bob", application.AIConversation{
		ID: "c2", Title: "Bob 对话", UpdatedAt: 200,
		Messages: []application.AIMessage{{ID: "m2", Role: "user", Content: "测试"}},
	}); err != nil {
		t.Fatalf("save bob conv: %v", err)
	}

	aliceList, err := hist.List(ctx, "alice")
	if err != nil || len(aliceList) != 1 || aliceList[0].ID != "c1" {
		t.Fatalf("alice history = %+v, err=%v", aliceList, err)
	}
	bobList, err := hist.List(ctx, "bob")
	if err != nil || len(bobList) != 1 || bobList[0].ID != "c2" {
		t.Fatalf("bob history = %+v, err=%v", bobList, err)
	}
	if err := hist.Delete(ctx, "alice", "c1"); err != nil {
		t.Fatalf("delete alice conv: %v", err)
	}
	if list, _ := hist.List(ctx, "alice"); len(list) != 0 {
		t.Fatalf("alice history not deleted: %+v", list)
	}
	if list, _ := hist.List(ctx, "bob"); len(list) != 1 {
		t.Fatalf("deleting alice history affected bob: %+v", list)
	}

	// Memory isolation
	auto := true
	if err := mem.Save(ctx, "alice", application.AIMemoryState{
		Preferences: application.AIUserPreferences{ReplyStyle: "concise", AutoMemory: &auto},
		Entries:     []application.AIMemoryEntry{{ID: "mem1", Category: "preference", Content: "喜欢简洁结论"}},
	}); err != nil {
		t.Fatalf("save alice memory: %v", err)
	}
	gotAlice, err := mem.Load(ctx, "alice")
	if err != nil || gotAlice.Preferences.ReplyStyle != "concise" || len(gotAlice.Entries) != 1 {
		t.Fatalf("alice memory = %+v, err=%v", gotAlice, err)
	}
	gotBob, err := mem.Load(ctx, "bob")
	if err != nil || len(gotBob.Entries) != 0 {
		t.Fatalf("bob leaked alice memory: %+v, err=%v", gotBob, err)
	}
}
