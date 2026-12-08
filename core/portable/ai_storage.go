package portable

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"io/fs"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"

	"github.com/VeinsureLee/BYR-Client/core/application"
)

const maxStoredAIConversations = 100

type aiSecretDocument struct {
	Version      int               `json:"version"`
	ProviderKeys map[string]string `json:"providerKeys,omitempty"`
	SearchKeys   map[string]string `json:"searchKeys,omitempty"`
}

type aiSecretStore struct {
	storage CredentialStorage
	mu      sync.Mutex
}

func (s *aiSecretStore) Load(ctx context.Context) (application.AISecrets, error) {
	if err := ctx.Err(); err != nil {
		return application.AISecrets{}, err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.storage == nil {
		return application.AISecrets{}, nil
	}
	data, err := s.storage.Load()
	if err != nil {
		return application.AISecrets{}, errors.New("无法读取已保存的 AI API Key")
	}
	if len(data) == 0 {
		return application.AISecrets{}, nil
	}
	var doc aiSecretDocument
	if err := json.Unmarshal(data, &doc); err != nil {
		return application.AISecrets{}, errors.New("已保存的 AI 密钥格式无效")
	}
	if doc.Version != 1 {
		return application.AISecrets{}, errors.New("不支持的 AI 密钥存储版本")
	}
	return application.AISecrets{
		ProviderKeys: doc.ProviderKeys,
		SearchKeys:   doc.SearchKeys,
	}, nil
}

func (s *aiSecretStore) Save(ctx context.Context, secrets application.AISecrets) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.storage == nil {
		return errors.New("未配置加密密钥存储")
	}
	doc := aiSecretDocument{
		Version:      1,
		ProviderKeys: secrets.ProviderKeys,
		SearchKeys:   secrets.SearchKeys,
	}
	raw, err := json.Marshal(doc)
	if err != nil {
		return err
	}
	if err := s.storage.Save(raw); err != nil {
		return errors.New("无法保存 AI API Key")
	}
	return nil
}

// fileAIHistoryStore persists account-isolated AI conversations in separate
// per-account directories under <stateDir>/ai-history/.
type fileAIHistoryStore struct {
	root string
	mu   sync.Mutex
}

type aiHistoryIndex struct {
	Version int                                 `json:"version"`
	Items   []application.AIConversationSummary `json:"items"`
}

func (s *fileAIHistoryStore) accountDir(account string) (string, error) {
	key := strings.ToLower(strings.TrimSpace(account))
	if key == "" {
		return "", errors.New("对话历史需要登录账号")
	}
	sum := sha256.Sum256([]byte(key))
	return filepath.Join(s.root, hex.EncodeToString(sum[:16])), nil
}

func validConversationID(id string) bool {
	if id == "" || len(id) > 80 {
		return false
	}
	for _, r := range id {
		if (r >= 'a' && r <= 'z') || (r >= 'A' && r <= 'Z') || (r >= '0' && r <= '9') || r == '_' || r == '-' {
			continue
		}
		return false
	}
	return true
}

func (s *fileAIHistoryStore) loadIndexLocked(dir string) (aiHistoryIndex, error) {
	idx := aiHistoryIndex{Version: 1}
	data, err := os.ReadFile(filepath.Join(dir, "index.json"))
	if errors.Is(err, fs.ErrNotExist) {
		return idx, nil
	}
	if err != nil {
		return idx, err
	}
	if len(data) == 0 {
		return idx, nil
	}
	if err := json.Unmarshal(data, &idx); err != nil {
		return aiHistoryIndex{Version: 1}, nil
	}
	return idx, nil
}

func writeAtomicJSON(path string, v any) error {
	dir := filepath.Dir(path)
	if err := os.MkdirAll(dir, 0700); err != nil {
		return err
	}
	raw, err := json.MarshalIndent(v, "", "  ")
	if err != nil {
		return err
	}
	tmp, err := os.CreateTemp(dir, ".ai-*")
	if err != nil {
		return err
	}
	name := tmp.Name()
	defer os.Remove(name)
	_, writeErr := tmp.Write(raw)
	if writeErr == nil {
		writeErr = tmp.Sync()
	}
	closeErr := tmp.Close()
	if err := errors.Join(writeErr, closeErr); err != nil {
		return err
	}
	return os.Rename(name, path)
}

func summarizeConversation(conv application.AIConversation) application.AIConversationSummary {
	preview := ""
	for i := len(conv.Messages) - 1; i >= 0; i-- {
		if t := strings.TrimSpace(conv.Messages[i].Content); t != "" {
			r := []rune(strings.ReplaceAll(t, "\n", " "))
			if len(r) > 90 {
				preview = string(r[:90]) + "…"
			} else {
				preview = string(r)
			}
			break
		}
	}
	return application.AIConversationSummary{
		ID:           conv.ID,
		Title:        conv.Title,
		Preview:      preview,
		Provider:     conv.Provider,
		Model:        conv.Model,
		MessageCount: len(conv.Messages),
		CreatedAt:    conv.CreatedAt,
		UpdatedAt:    conv.UpdatedAt,
	}
}

func (s *fileAIHistoryStore) List(ctx context.Context, account string) ([]application.AIConversationSummary, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	dir, err := s.accountDir(account)
	if err != nil {
		return nil, err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	idx, err := s.loadIndexLocked(dir)
	if err != nil {
		return nil, err
	}
	out := append([]application.AIConversationSummary(nil), idx.Items...)
	sort.SliceStable(out, func(i, j int) bool {
		if out[i].UpdatedAt != out[j].UpdatedAt {
			return out[i].UpdatedAt > out[j].UpdatedAt
		}
		return out[i].ID > out[j].ID
	})
	return out, nil
}

func (s *fileAIHistoryStore) Load(ctx context.Context, account, id string) (application.AIConversation, error) {
	if err := ctx.Err(); err != nil {
		return application.AIConversation{}, err
	}
	if !validConversationID(id) {
		return application.AIConversation{}, errors.New("无效的对话标识")
	}
	dir, err := s.accountDir(account)
	if err != nil {
		return application.AIConversation{}, err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	raw, err := os.ReadFile(filepath.Join(dir, id+".json"))
	if errors.Is(err, fs.ErrNotExist) {
		return application.AIConversation{}, errors.New("未找到该历史对话")
	}
	if err != nil {
		return application.AIConversation{}, err
	}
	var conv application.AIConversation
	if err := json.Unmarshal(raw, &conv); err != nil {
		return application.AIConversation{}, errors.New("历史对话文件已损坏")
	}
	return conv, nil
}

func (s *fileAIHistoryStore) Save(ctx context.Context, account string, conv application.AIConversation) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	if !validConversationID(conv.ID) {
		return errors.New("无效的对话标识")
	}
	dir, err := s.accountDir(account)
	if err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if err := writeAtomicJSON(filepath.Join(dir, conv.ID+".json"), conv); err != nil {
		return err
	}
	idx, err := s.loadIndexLocked(dir)
	if err != nil {
		return err
	}
	summary := summarizeConversation(conv)
	next := make([]application.AIConversationSummary, 0, len(idx.Items)+1)
	next = append(next, summary)
	for _, item := range idx.Items {
		if item.ID != conv.ID {
			next = append(next, item)
		}
	}
	sort.SliceStable(next, func(i, j int) bool {
		if next[i].UpdatedAt != next[j].UpdatedAt {
			return next[i].UpdatedAt > next[j].UpdatedAt
		}
		return next[i].ID > next[j].ID
	})
	if len(next) > maxStoredAIConversations {
		for _, dropped := range next[maxStoredAIConversations:] {
			if validConversationID(dropped.ID) {
				_ = os.Remove(filepath.Join(dir, dropped.ID+".json"))
			}
		}
		next = next[:maxStoredAIConversations]
	}
	idx.Version = 1
	idx.Items = next
	return writeAtomicJSON(filepath.Join(dir, "index.json"), idx)
}

func (s *fileAIHistoryStore) Delete(ctx context.Context, account, id string) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	if !validConversationID(id) {
		return errors.New("无效的对话标识")
	}
	dir, err := s.accountDir(account)
	if err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if err := os.Remove(filepath.Join(dir, id+".json")); err != nil && !errors.Is(err, fs.ErrNotExist) {
		return err
	}
	idx, err := s.loadIndexLocked(dir)
	if err != nil {
		return err
	}
	next := make([]application.AIConversationSummary, 0, len(idx.Items))
	for _, item := range idx.Items {
		if item.ID != id {
			next = append(next, item)
		}
	}
	idx.Items = next
	return writeAtomicJSON(filepath.Join(dir, "index.json"), idx)
}

func (s *fileAIHistoryStore) Clear(ctx context.Context, account string) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	dir, err := s.accountDir(account)
	if err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if err := os.RemoveAll(dir); err != nil && !errors.Is(err, fs.ErrNotExist) {
		return err
	}
	return nil
}

// fileAIMemoryStore persists account-isolated AI user preferences and long-term
// memory entries under <stateDir>/ai-memory/<account_hash>.json.
type fileAIMemoryStore struct {
	root string
	mu   sync.Mutex
}

type aiMemoryDocument struct {
	Version int                       `json:"version"`
	State   application.AIMemoryState `json:"state"`
}

func (s *fileAIMemoryStore) accountFile(account string) (string, error) {
	key := strings.ToLower(strings.TrimSpace(account))
	if key == "" {
		return "", errors.New("AI 记忆需要登录账号")
	}
	sum := sha256.Sum256([]byte(key))
	return filepath.Join(s.root, hex.EncodeToString(sum[:16])+".json"), nil
}

func (s *fileAIMemoryStore) Load(ctx context.Context, account string) (application.AIMemoryState, error) {
	if err := ctx.Err(); err != nil {
		return application.AIMemoryState{}, err
	}
	path, err := s.accountFile(account)
	if err != nil {
		return application.AIMemoryState{}, err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	raw, err := os.ReadFile(path)
	if errors.Is(err, fs.ErrNotExist) || len(raw) == 0 {
		return application.AIMemoryState{}, nil
	}
	if err != nil {
		return application.AIMemoryState{}, err
	}
	var doc aiMemoryDocument
	if err := json.Unmarshal(raw, &doc); err != nil {
		return application.AIMemoryState{}, nil
	}
	return doc.State, nil
}

func (s *fileAIMemoryStore) Save(ctx context.Context, account string, state application.AIMemoryState) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	path, err := s.accountFile(account)
	if err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	doc := aiMemoryDocument{Version: 1, State: state}
	return writeAtomicJSON(path, doc)
}
