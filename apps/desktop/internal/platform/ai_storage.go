package platform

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
	"time"

	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/egoist/mygo"
)

const (
	desktopAISecretsKey         = "ai-secrets"
	desktopAISecretsVersion     = 1
	desktopMaxStoredAIChats     = 100
	desktopAIMemoryDocVersion   = 1
	desktopAIHistoryDocVersion  = 1
)

type aiSecretDocument struct {
	Version      int               `json:"version"`
	ProviderKeys map[string]string `json:"providerKeys,omitempty"`
	SearchKeys   map[string]string `json:"searchKeys,omitempty"`
}

// AISecrets stores device-global AI provider and external search API keys
// in the OS credential vault via MyGo Secrets (never in state.json or logs).
type AISecrets struct {
	store credentialSecretStore
}

var desktopAISecretsMu sync.Mutex

func (s AISecrets) secretStore() credentialSecretStore {
	if s.store != nil {
		return s.store
	}
	return mygo.Secrets
}

func (s AISecrets) Load(ctx context.Context) (application.AISecrets, error) {
	if err := ctx.Err(); err != nil {
		return application.AISecrets{}, err
	}
	desktopAISecretsMu.Lock()
	defer desktopAISecretsMu.Unlock()
	raw, err := s.secretStore().Get(desktopAISecretsKey)
	if errors.Is(err, mygo.ErrSecretNotFound) || len(raw) == 0 {
		return application.AISecrets{}, nil
	}
	if err != nil {
		return application.AISecrets{}, errors.New("无法读取已保存的 AI API Key")
	}
	var doc aiSecretDocument
	if err := json.Unmarshal(raw, &doc); err != nil {
		return application.AISecrets{}, errors.New("已保存的 AI 密钥格式无效")
	}
	if doc.Version != desktopAISecretsVersion {
		return application.AISecrets{}, errors.New("不支持的 AI 密钥存储版本")
	}
	return application.AISecrets{
		ProviderKeys: doc.ProviderKeys,
		SearchKeys:   doc.SearchKeys,
	}, nil
}

func (s AISecrets) Save(ctx context.Context, secrets application.AISecrets) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	desktopAISecretsMu.Lock()
	defer desktopAISecretsMu.Unlock()
	doc := aiSecretDocument{
		Version:      desktopAISecretsVersion,
		ProviderKeys: secrets.ProviderKeys,
		SearchKeys:   secrets.SearchKeys,
	}
	raw, err := json.Marshal(doc)
	if err != nil {
		return err
	}
	if err := s.secretStore().Set(desktopAISecretsKey, raw); err != nil {
		return errors.New("无法保存 AI API Key")
	}
	return nil
}

// AIHistoryStore persists account-isolated AI conversations under
// <dataDir>/ai-history/<accountHash>/.
type AIHistoryStore struct {
	root string
	mu   sync.Mutex
}

func NewAIHistoryStore(root string) *AIHistoryStore {
	return &AIHistoryStore{root: root}
}

type desktopAIHistoryIndex struct {
	Version int                                 `json:"version"`
	Items   []application.AIConversationSummary `json:"items"`
}

func (s *AIHistoryStore) accountDir(account string) (string, error) {
	key := strings.ToLower(strings.TrimSpace(account))
	if key == "" {
		return "", errors.New("对话历史需要登录账号")
	}
	sum := sha256.Sum256([]byte(key))
	return filepath.Join(s.root, hex.EncodeToString(sum[:16])), nil
}

func validDesktopConversationID(id string) bool {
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

func (s *AIHistoryStore) loadIndexLocked(dir string) (desktopAIHistoryIndex, error) {
	idx := desktopAIHistoryIndex{Version: desktopAIHistoryDocVersion}
	data, err := os.ReadFile(filepath.Join(dir, "index.json"))
	if errors.Is(err, fs.ErrNotExist) || len(data) == 0 {
		return idx, nil
	}
	if err != nil {
		return idx, err
	}
	if err := json.Unmarshal(data, &idx); err != nil {
		return desktopAIHistoryIndex{Version: desktopAIHistoryDocVersion}, nil
	}
	return idx, nil
}

func writeDesktopJSON(ctx context.Context, path string, v any) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	dir := filepath.Dir(path)
	if err := os.MkdirAll(dir, 0700); err != nil {
		return err
	}
	raw, err := json.MarshalIndent(v, "", "  ")
	if err != nil {
		return err
	}
	if preferDirectStateWrite() {
		return writeDirect(path, raw)
	}
	var last error
	for attempt := 0; attempt < 5; attempt++ {
		if err := ctx.Err(); err != nil {
			return err
		}
		last = writeAtomicFile(path, raw)
		if last == nil {
			return nil
		}
		if !retryableFileError(last) {
			return last
		}
		time.Sleep(time.Duration(20*(attempt+1)) * time.Millisecond)
	}
	if retryableFileError(last) {
		return writeDirect(path, raw)
	}
	return last
}

func writeAtomicFile(path string, raw []byte) error {
	tmp, err := os.CreateTemp(filepath.Dir(path), ".ai-*")
	if err != nil {
		return err
	}
	name := tmp.Name()
	defer os.Remove(name)
	if err = tmp.Chmod(0600); err == nil {
		_, err = tmp.Write(raw)
	}
	if err == nil {
		err = tmp.Sync()
	}
	closeErr := tmp.Close()
	if err := errors.Join(err, closeErr); err != nil {
		return err
	}
	return os.Rename(name, path)
}

func summarizeDesktopConversation(conv application.AIConversation) application.AIConversationSummary {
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

func (s *AIHistoryStore) List(ctx context.Context, account string) ([]application.AIConversationSummary, error) {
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

func (s *AIHistoryStore) Load(ctx context.Context, account, id string) (application.AIConversation, error) {
	if err := ctx.Err(); err != nil {
		return application.AIConversation{}, err
	}
	if !validDesktopConversationID(id) {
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

func (s *AIHistoryStore) Save(ctx context.Context, account string, conv application.AIConversation) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	if !validDesktopConversationID(conv.ID) {
		return errors.New("无效的对话标识")
	}
	dir, err := s.accountDir(account)
	if err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	if err := writeDesktopJSON(ctx, filepath.Join(dir, conv.ID+".json"), conv); err != nil {
		return err
	}
	idx, err := s.loadIndexLocked(dir)
	if err != nil {
		return err
	}
	summary := summarizeDesktopConversation(conv)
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
	if len(next) > desktopMaxStoredAIChats {
		for _, dropped := range next[desktopMaxStoredAIChats:] {
			if validDesktopConversationID(dropped.ID) {
				_ = os.Remove(filepath.Join(dir, dropped.ID+".json"))
			}
		}
		next = next[:desktopMaxStoredAIChats]
	}
	idx.Version = desktopAIHistoryDocVersion
	idx.Items = next
	return writeDesktopJSON(ctx, filepath.Join(dir, "index.json"), idx)
}

func (s *AIHistoryStore) Delete(ctx context.Context, account, id string) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	if !validDesktopConversationID(id) {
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
	return writeDesktopJSON(ctx, filepath.Join(dir, "index.json"), idx)
}

func (s *AIHistoryStore) Clear(ctx context.Context, account string) error {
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

// AIMemoryStore persists account-isolated AI user preferences and long-term
// memory entries under <dataDir>/ai-memory/<accountHash>.json.
type AIMemoryStore struct {
	root string
	mu   sync.Mutex
}

func NewAIMemoryStore(root string) *AIMemoryStore {
	return &AIMemoryStore{root: root}
}

type desktopAIMemoryDocument struct {
	Version int                       `json:"version"`
	State   application.AIMemoryState `json:"state"`
}

func (s *AIMemoryStore) accountFile(account string) (string, error) {
	key := strings.ToLower(strings.TrimSpace(account))
	if key == "" {
		return "", errors.New("AI 记忆需要登录账号")
	}
	sum := sha256.Sum256([]byte(key))
	return filepath.Join(s.root, hex.EncodeToString(sum[:16])+".json"), nil
}

func (s *AIMemoryStore) Load(ctx context.Context, account string) (application.AIMemoryState, error) {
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
	var doc desktopAIMemoryDocument
	if err := json.Unmarshal(raw, &doc); err != nil {
		return application.AIMemoryState{}, nil
	}
	return doc.State, nil
}

func (s *AIMemoryStore) Save(ctx context.Context, account string, state application.AIMemoryState) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	path, err := s.accountFile(account)
	if err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	doc := desktopAIMemoryDocument{Version: desktopAIMemoryDocVersion, State: state}
	return writeDesktopJSON(ctx, path, doc)
}
