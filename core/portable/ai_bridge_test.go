package portable

import (
	"context"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/VeinsureLee/BYR-Client/core/application"
)

func TestAISecretStoreAndAccountIsolatedHistoryFiles(t *testing.T) {
	ctx := context.Background()
	mem := &memoryCredentials{}
	secretStore := &aiSecretStore{storage: mem}

	if err := secretStore.Save(ctx, application.AISecrets{
		ProviderKeys: map[string]string{"kimi": "sk-kimi-123456", "deepseek": "sk-ds-654321"},
		SearchKeys:   map[string]string{"bocha": "sk-bocha-999"},
	}); err != nil {
		t.Fatal(err)
	}
	loaded, err := secretStore.Load(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if loaded.ProviderKeys["kimi"] != "sk-kimi-123456" || loaded.SearchKeys["bocha"] != "sk-bocha-999" {
		t.Fatalf("unexpected loaded secrets: %+v", loaded)
	}

	dir := t.TempDir()
	hist := &fileAIHistoryStore{root: filepath.Join(dir, "ai-history")}
	convA := application.AIConversation{
		ID:        "conv_1001_ab",
		Title:     "北邮实习",
		Provider:  "kimi",
		Model:     "kimi-k3.1-pro",
		CreatedAt: 1000,
		UpdatedAt: 2000,
		Messages: []application.AIMessage{
			{ID: "m1", Role: "user", Content: "查实习", CreatedAt: 1000},
			{ID: "m2", Role: "assistant", Content: "找到 3 条实习帖子", CreatedAt: 2000},
		},
	}
	if err := hist.Save(ctx, "Alice", convA); err != nil {
		t.Fatal(err)
	}
	// Case-insensitive account key lookup works for same user
	listA, err := hist.List(ctx, "alice")
	if err != nil || len(listA) != 1 || listA[0].Title != "北邮实习" || listA[0].MessageCount != 2 {
		t.Fatalf("unexpected alice list: %+v err=%v", listA, err)
	}
	gotA, err := hist.Load(ctx, "alice", convA.ID)
	if err != nil || len(gotA.Messages) != 2 {
		t.Fatalf("unexpected alice load: %+v err=%v", gotA, err)
	}
	// Another account sees empty list
	listB, err := hist.List(ctx, "bob")
	if err != nil || len(listB) != 0 {
		t.Fatalf("expected isolated empty history for bob, got %+v err=%v", listB, err)
	}
	// Reject path traversal IDs
	if _, err := hist.Load(ctx, "alice", "../index"); err == nil {
		t.Fatal("expected traversal ID to be rejected")
	}
	// Delete and verify gone
	if err := hist.Delete(ctx, "alice", convA.ID); err != nil {
		t.Fatal(err)
	}
	listA, err = hist.List(ctx, "alice")
	if err != nil || len(listA) != 0 {
		t.Fatalf("expected empty list after delete: %+v err=%v", listA, err)
	}
}

func TestOpenWithAIKeepsAPIKeysOutOfStateJSON(t *testing.T) {
	dir := t.TempDir()
	sessionStore := &memoryCredentials{data: []byte(`{"Username":"fixture","Token":"fixture-token"}`)}
	aiStore := &memoryCredentials{}

	bridge, err := OpenWithAI("", dir, sessionStore, aiStore)
	if err != nil {
		t.Fatal(err)
	}
	defer bridge.Close()

	if res := bridge.Call("r1", "Restore", "{}"); strings.Contains(res, `"error"`) {
		t.Fatalf("restore failed: %s", res)
	}
	saveResp := bridge.Call("s1", "SaveAIProvider", `{"provider":"glm","apiKey":"sk-glm-secret-abcd1234","model":"glm-5.3-Flash","setActive":true}`)
	if strings.Contains(saveResp, `"error"`) {
		t.Fatalf("SaveAIProvider failed: %s", saveResp)
	}
	if strings.Contains(saveResp, "sk-glm-secret-abcd1234") {
		t.Fatalf("SaveAIProvider response leaked raw API key: %s", saveResp)
	}
	if !strings.Contains(saveResp, `"configured":true`) || !strings.Contains(saveResp, `"activeProvider":"glm"`) {
		t.Fatalf("unexpected SaveAIProvider payload: %s", saveResp)
	}
	if stateBytes, err := os.ReadFile(filepath.Join(dir, "state.json")); err != nil {
		t.Fatalf("read state.json: %v", err)
	} else if strings.Contains(string(stateBytes), "sk-glm-secret-abcd1234") {
		t.Fatalf("API key written into plaintext state.json: %s", string(stateBytes))
	}
	if !strings.Contains(string(aiStore.data), "sk-glm-secret-abcd1234") {
		t.Fatalf("API key was not persisted into dedicated aiStorage")
	}
}
