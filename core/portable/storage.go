package portable

import (
	"context"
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

type fileState struct{ path string }

func (f fileState) Load(ctx context.Context) ([]byte, error) {
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	data, err := os.ReadFile(f.path)
	if errors.Is(err, fs.ErrNotExist) {
		return nil, nil
	}
	return data, err
}

func (f fileState) Save(ctx context.Context, data []byte) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	dir := filepath.Dir(f.path)
	if err := os.MkdirAll(dir, 0700); err != nil {
		return err
	}
	tmp, err := os.CreateTemp(dir, ".state-*")
	if err != nil {
		return err
	}
	defer os.Remove(tmp.Name())
	_, writeErr := tmp.Write(data)
	if writeErr == nil {
		writeErr = tmp.Sync()
	}
	closeErr := tmp.Close()
	if err := errors.Join(writeErr, closeErr); err != nil {
		return err
	}
	if err := ctx.Err(); err != nil {
		return err
	}
	return os.Rename(tmp.Name(), f.path)
}

type credentialStore struct {
	storage CredentialStorage
	mu      sync.Mutex
}

type credentialDocument struct {
	Version  int                               `json:"version"`
	Active   string                            `json:"active,omitempty"`
	Accounts map[string]application.Credential `json:"accounts"`
}

func credentialKey(username string) string {
	return strings.ToLower(strings.TrimSpace(username))
}

func (s *credentialStore) load(ctx context.Context) (credentialDocument, error) {
	doc := credentialDocument{Version: 1, Accounts: make(map[string]application.Credential)}
	if err := ctx.Err(); err != nil {
		return doc, err
	}
	data, err := s.storage.Load()
	if err != nil {
		return doc, errors.New("无法读取已保存的账号")
	}
	if len(data) == 0 {
		return doc, nil
	}
	var saved credentialDocument
	if err := json.Unmarshal(data, &saved); err != nil {
		return doc, errors.New("已保存的账号格式无效")
	}
	switch saved.Version {
	case 1:
		if saved.Accounts != nil {
			doc.Accounts = saved.Accounts
		}
		doc.Active = credentialKey(saved.Active)
	case 0:
		var legacy application.Credential
		if err := json.Unmarshal(data, &legacy); err != nil || credentialKey(legacy.Username) == "" || legacy.Token == "" {
			return doc, errors.New("旧版账号凭据无效")
		}
		doc.Active = credentialKey(legacy.Username)
		doc.Accounts[doc.Active] = legacy
		if err := s.save(ctx, doc); err != nil {
			return doc, err
		}
	default:
		return doc, errors.New("不支持的账号凭据版本")
	}
	return doc, nil
}

func (s *credentialStore) save(ctx context.Context, doc credentialDocument) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	data, err := json.Marshal(doc)
	if err != nil {
		return err
	}
	if err := s.storage.Save(data); err != nil {
		return errors.New("无法保存账号")
	}
	return nil
}

func (s *credentialStore) Load(ctx context.Context) (application.Credential, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	doc, err := s.load(ctx)
	return doc.Accounts[doc.Active], err
}

func (s *credentialStore) Save(ctx context.Context, credential application.Credential) error {
	return s.modify(ctx, func(doc *credentialDocument) error {
		key := credentialKey(credential.Username)
		if key == "" || credential.Token == "" {
			return errors.New("账号凭据无效")
		}
		doc.Accounts[key] = credential
		doc.Active = key
		return nil
	})
}

func (s *credentialStore) Clear(ctx context.Context) error {
	return s.SetActive(ctx, "")
}

func (s *credentialStore) Accounts(ctx context.Context) ([]application.Credential, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	doc, err := s.load(ctx)
	if err != nil {
		return nil, err
	}
	keys := make([]string, 0, len(doc.Accounts))
	for key := range doc.Accounts {
		keys = append(keys, key)
	}
	sort.Strings(keys)
	accounts := make([]application.Credential, 0, len(keys))
	for _, key := range keys {
		accounts = append(accounts, doc.Accounts[key])
	}
	return accounts, nil
}

func (s *credentialStore) LoadAccount(ctx context.Context, username string) (application.Credential, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	doc, err := s.load(ctx)
	if err != nil {
		return application.Credential{}, err
	}
	account, ok := doc.Accounts[credentialKey(username)]
	if !ok {
		return application.Credential{}, application.ErrSavedAccountNotFound
	}
	return account, nil
}

func (s *credentialStore) SetActive(ctx context.Context, username string) error {
	return s.modify(ctx, func(doc *credentialDocument) error {
		key := credentialKey(username)
		if _, ok := doc.Accounts[key]; key != "" && !ok {
			return application.ErrSavedAccountNotFound
		}
		doc.Active = key
		return nil
	})
}

func (s *credentialStore) DeleteAccount(ctx context.Context, username string) error {
	return s.modify(ctx, func(doc *credentialDocument) error {
		key := credentialKey(username)
		if _, ok := doc.Accounts[key]; !ok {
			return application.ErrSavedAccountNotFound
		}
		delete(doc.Accounts, key)
		if doc.Active == key {
			doc.Active = ""
		}
		return nil
	})
}

func (s *credentialStore) modify(ctx context.Context, update func(*credentialDocument) error) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	doc, err := s.load(ctx)
	if err != nil {
		return err
	}
	if err := update(&doc); err != nil {
		return err
	}
	return s.save(ctx, doc)
}
