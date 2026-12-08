package portable

import (
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

type memoryCredentials struct{ data []byte }

func (m *memoryCredentials) Load() ([]byte, error) { return m.data, nil }
func (m *memoryCredentials) Save(data []byte) error {
	m.data = data
	return nil
}

func TestBridgeReadsWithoutExposingCredential(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Query().Get("oauth_token") != "fixture-token" {
			t.Error("fixture request has no expected credential")
			http.Error(w, "missing token", http.StatusUnauthorized)
			return
		}
		switch r.URL.Path {
		case "/open/section.json":
			fmt.Fprint(w, `{"section":[{"name":"0"}]}`)
		case "/open/section/0.json":
			fmt.Fprint(w, `{"name":"0","board":[{"name":"Test"},{"name":"Another"}]}`)
		case "/open/search/article.json":
			if r.URL.Query().Get("title1") != "论坛" {
				t.Error("search title was not passed to the shared use case")
			}
			switch r.URL.Query().Get("board") {
			case "Test":
				fmt.Fprint(w, `{"article":[{"id":"1","title":"论坛主题","post_time":"2"}]}`)
			case "Another":
				fmt.Fprint(w, `{"article":[{"id":"2","title":"论坛测试","post_time":"1"}]}`)
			default:
				t.Error("all-site search was not scoped to a fixture board")
			}
		case "/open/threads/Test/1.json":
			fmt.Fprint(w, `{"id":"1","board_name":"Test","title":"论坛主题","article":[]}`)
		case "/asset.png":
			fmt.Fprint(w, "original image bytes")
		default:
			http.NotFound(w, r)
		}
	}))
	defer server.Close()
	storage := &memoryCredentials{data: []byte(`{"Username":"fixture","Token":"fixture-token"}`)}
	dir := t.TempDir()
	bridge, err := Open(server.URL, dir, storage)
	if err != nil {
		t.Fatal(err)
	}
	defer bridge.Close()
	check := func(id, operation, args string) string {
		t.Helper()
		result := bridge.Call(id, operation, args)
		if strings.Contains(result, `"error"`) || strings.Contains(result, "fixture-token") {
			t.Fatalf("%s: %s", operation, result)
		}
		return result
	}
	if data := check("1", "Restore", "{}"); !strings.Contains(data, `"Authenticated":true`) {
		t.Fatal(data)
	}
	if !json.Valid(storage.data) || !strings.Contains(string(storage.data), `"version":1`) {
		t.Fatal("legacy credential was not converted to the protected document format")
	}
	if data := check("2", "ReadThread", `{"board":"Test","id":"1","page":1}`); !strings.Contains(data, `"CanonicalBoard":"Test"`) {
		t.Fatal(data)
	}
	if data := check("3", "RecentHistory", "{}"); !strings.Contains(data, "论坛主题") {
		t.Fatal(data)
	}
	destination := filepath.Join(dir, "media", "original.png")
	if result := bridge.Asset("4", "/asset.png", destination); strings.Contains(result, `"error"`) {
		t.Fatal(result)
	}
	if file, err := os.ReadFile(destination); err != nil || string(file) != "original image bytes" {
		t.Fatalf("asset bytes were not saved unchanged: %v", err)
	}
	if result := bridge.Asset("5", "https://bbs.byr.cn/image.png", destination); !strings.Contains(result, `"error"`) {
		t.Fatal("fixture mode allowed a production asset")
	}
	if result := bridge.Asset("6", "/asset.png", filepath.Join(dir, "outside.png")); !strings.Contains(result, `"error"`) {
		t.Fatal("asset wrote outside private staging")
	}
	if !bridge.Reserve("7") {
		t.Fatal("reserve failed")
	}
	bridge.Cancel("7")
	if result := bridge.Call("7", "ReadThread", `{"board":"Test","id":"1"}`); !strings.Contains(result, `"code":"canceled"`) {
		t.Fatal(result)
	}
	if data := check("search", "Search", `{"keyword":"论坛"}`); !strings.Contains(data, "论坛主题") || !strings.Contains(data, "论坛测试") {
		t.Fatal(data)
	}
	check("8", "Logout", "{}")
	if result := bridge.Call("9", "SaveDraft", `{"generation":1,"draft":{"Title":"old session"}}`); !strings.Contains(result, `"code":"stale_session"`) {
		t.Fatal(result)
	}
}
