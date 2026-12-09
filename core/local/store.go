// Package local owns serialization and account-scoped local business state.
// Platforms adapt Backend to their private application directory.
package local

import (
	"context"
	"encoding/json"
	"errors"
	"strings"
	"sync"
	"time"

	"github.com/VeinsureLee/BYR-Client/core/appearance"
	"github.com/VeinsureLee/BYR-Client/core/forum"
)

type Backend interface {
	Load(context.Context) ([]byte, error)
	Save(context.Context, []byte) error
}
type AIProviderConfig struct {
	Model   string `json:"model,omitempty"`
	BaseURL string `json:"baseUrl,omitempty"`
}

// AIConfig stores non-secret AI preferences. API keys never belong here and
// are persisted exclusively through platform credential storage.
type AIConfig struct {
	ActiveProvider string                      `json:"activeProvider,omitempty"`
	WebSearch      *bool                       `json:"webSearch,omitempty"`
	SearchEngine   string                      `json:"searchEngine,omitempty"`
	Providers      map[string]AIProviderConfig `json:"providers,omitempty"`
}

func (c AIConfig) Normalized() AIConfig {
	switch strings.ToLower(strings.TrimSpace(c.ActiveProvider)) {
	case "kimi", "glm", "deepseek":
		c.ActiveProvider = strings.ToLower(strings.TrimSpace(c.ActiveProvider))
	default:
		c.ActiveProvider = ""
	}
	switch strings.ToLower(strings.TrimSpace(c.SearchEngine)) {
	case "bocha", "tavily":
		c.SearchEngine = strings.ToLower(strings.TrimSpace(c.SearchEngine))
	default:
		c.SearchEngine = "auto"
	}
	if len(c.Providers) > 0 {
		clean := make(map[string]AIProviderConfig, len(c.Providers))
		for k, v := range c.Providers {
			id := strings.ToLower(strings.TrimSpace(k))
			if id != "kimi" && id != "glm" && id != "deepseek" {
				continue
			}
			v.Model = strings.TrimSpace(v.Model)
			v.BaseURL = strings.TrimRight(strings.TrimSpace(v.BaseURL), "/")
			if v.Model != "" || v.BaseURL != "" {
				clean[id] = v
			}
		}
		if len(clean) > 0 {
			c.Providers = clean
		} else {
			c.Providers = nil
		}
	}
	if c.WebSearch != nil {
		v := *c.WebSearch
		c.WebSearch = &v
	}
	return c
}

type Preferences struct {
	Theme       int      `json:"theme"`
	ColorScheme string   `json:"colorScheme,omitempty"`
	FontScale   float32  `json:"fontScale"`
	IPv6        bool     `json:"ipv6"`
	NavOrder    []string `json:"navOrder,omitempty"`
	AI          AIConfig `json:"ai,omitempty"`
}

var defaultNavOrder = []string{"search", "sections", "messages", "profile"}

func normalizeNavOrder(order []string) []string {
	if len(order) == 0 {
		return nil
	}
	allowed := map[string]bool{
		"search":   true,
		"sections": true,
		"messages": true,
		"profile":  true,
	}
	seen := make(map[string]bool, len(defaultNavOrder))
	clean := make([]string, 0, len(defaultNavOrder))
	for _, raw := range order {
		id := strings.ToLower(strings.TrimSpace(raw))
		if allowed[id] && !seen[id] {
			seen[id] = true
			clean = append(clean, id)
		}
	}
	for _, id := range defaultNavOrder {
		if !seen[id] {
			clean = append(clean, id)
		}
	}
	isDefault := len(clean) == len(defaultNavOrder)
	for i := range defaultNavOrder {
		if clean[i] != defaultNavOrder[i] {
			isDefault = false
			break
		}
	}
	if isDefault {
		return nil
	}
	return clean
}

func (p Preferences) Normalized() Preferences {
	if p.Theme < 0 || p.Theme > 2 {
		p.Theme = 0
	}
	p.ColorScheme = string(appearance.Normalize(appearance.Scheme(p.ColorScheme)))
	if p.FontScale == 0 {
		p.FontScale = 1
	}
	if p.FontScale < .8 {
		p.FontScale = .8
	}
	if p.FontScale > 1.4 {
		p.FontScale = 1.4
	}
	p.NavOrder = normalizeNavOrder(p.NavOrder)
	p.AI = p.AI.Normalized()
	return p
}

// PreferencePatch changes only the settings named by non-nil fields. This
// prevents a stale settings-page snapshot from overwriting an unrelated choice.
type PreferencePatch struct {
	Theme       *int      `json:"theme,omitempty"`
	ColorScheme *string   `json:"colorScheme,omitempty"`
	FontScale   *float32  `json:"fontScale,omitempty"`
	IPv6        *bool     `json:"ipv6,omitempty"`
	NavOrder    *[]string `json:"navOrder,omitempty"`
	AI          *AIConfig `json:"ai,omitempty"`
}

type Draft struct {
	Title, Content string
	Attachments    []forum.Attachment `json:"attachments,omitempty"`
}

func (d Draft) Empty() bool { return d.Title == "" && d.Content == "" && len(d.Attachments) == 0 }

// DraftKey returns the stable account-local key for a composer. Reply keys
// retain the historical shape for existing users; edit keys include their
// operation so editing article 42 cannot overwrite a reply to article 42.
func DraftKey(board, replyID, editID string) string {
	if editID != "" {
		return "composeDraft." + board + ".edit." + editID
	}
	if replyID != "" {
		return "composeDraft." + board + "." + replyID
	}
	return "composeDraft." + board + ".new"
}

type History struct {
	Board, ID, Title string
	VisitedAt        int64
}
type Account struct {
	Drafts  map[string]Draft `json:"drafts"`
	History []History        `json:"history"`
}
type document struct {
	Version     int                `json:"version"`
	Preferences Preferences        `json:"preferences"`
	Accounts    map[string]Account `json:"accounts"`
}
type Store struct {
	mu      sync.RWMutex
	backend Backend
	data    document
}

func Open(ctx context.Context, backend Backend) (*Store, error) {
	s := &Store{backend: backend, data: document{Version: 1, Preferences: Preferences{FontScale: 1}, Accounts: map[string]Account{}}}
	if backend != nil {
		b, err := backend.Load(ctx)
		if err != nil {
			return nil, err
		}
		if len(b) > 0 {
			if err = json.Unmarshal(b, &s.data); err != nil {
				return nil, errors.New("本地状态文件损坏，请备份后重试")
			}
			if s.data.Version != 1 {
				return nil, errors.New("不支持的本地数据版本")
			}
		}
	}
	s.data.Preferences = s.data.Preferences.Normalized()
	if s.data.Accounts == nil {
		s.data.Accounts = map[string]Account{}
	}
	return s, nil
}
func (s *Store) Preferences() Preferences {
	s.mu.RLock()
	defer s.mu.RUnlock()
	p := s.data.Preferences
	if len(p.NavOrder) > 0 {
		p.NavOrder = append([]string(nil), p.NavOrder...)
	}
	return p
}
func (s *Store) SetPreferences(ctx context.Context, p Preferences) error {
	return s.change(ctx, func(d *document) { d.Preferences = p.Normalized() })
}
func (s *Store) UpdatePreferences(ctx context.Context, patch PreferencePatch) error {
	return s.change(ctx, func(d *document) {
		p := d.Preferences
		if patch.Theme != nil {
			p.Theme = *patch.Theme
		}
		if patch.ColorScheme != nil {
			p.ColorScheme = *patch.ColorScheme
		}
		if patch.FontScale != nil {
			p.FontScale = *patch.FontScale
		}
		if patch.IPv6 != nil {
			p.IPv6 = *patch.IPv6
		}
		if patch.NavOrder != nil {
			p.NavOrder = append([]string(nil), (*patch.NavOrder)...)
		}
		if patch.AI != nil {
			p.AI = patch.AI.Normalized()
		}
		d.Preferences = p.Normalized()
	})
}
func accountKey(name string) string { return strings.ToLower(strings.TrimSpace(name)) }
func (s *Store) Draft(account, key string) (Draft, bool) {
	s.mu.RLock()
	defer s.mu.RUnlock()
	v, ok := s.data.Accounts[accountKey(account)].Drafts[key]
	return cloneDraft(v), ok
}
func cloneDraft(d Draft) Draft {
	out := d
	if d.Attachments == nil {
		return out
	}
	out.Attachments = make(forum.List[forum.Attachment], len(d.Attachments))
	for i, attachment := range d.Attachments {
		out.Attachments[i] = attachment
		out.Attachments[i].Files = append(forum.List[forum.File](nil), attachment.Files...)
	}
	return out
}
func (s *Store) SaveDraft(ctx context.Context, account, key string, draft Draft) error {
	if accountKey(account) == "" {
		return errors.New("草稿需要登录账号")
	}
	return s.change(ctx, func(d *document) {
		k := accountKey(account)
		a := d.Accounts[k]
		if a.Drafts == nil {
			a.Drafts = map[string]Draft{}
		}
		if draft.Empty() {
			delete(a.Drafts, key)
		} else {
			a.Drafts[key] = cloneDraft(draft)
		}
		d.Accounts[k] = a
	})
}
func (s *Store) History(account string) []History {
	s.mu.RLock()
	defer s.mu.RUnlock()
	return append([]History(nil), s.data.Accounts[accountKey(account)].History...)
}
func (s *Store) Visit(ctx context.Context, account string, entry History) error {
	if accountKey(account) == "" || entry.Board == "" || entry.ID == "" {
		return errors.New("历史记录缺少账号、版面或主题")
	}
	if entry.VisitedAt == 0 {
		entry.VisitedAt = time.Now().UnixMilli()
	}
	return s.change(ctx, func(d *document) {
		k := accountKey(account)
		a := d.Accounts[k]
		next := []History{entry}
		for _, e := range a.History {
			if e.Board != entry.Board || e.ID != entry.ID {
				next = append(next, e)
			}
			if len(next) >= 100 {
				break
			}
		}
		a.History = next
		d.Accounts[k] = a
	})
}
func (s *Store) ClearHistory(ctx context.Context, account string) error {
	return s.change(ctx, func(d *document) { k := accountKey(account); a := d.Accounts[k]; a.History = nil; d.Accounts[k] = a })
}

// Persist a copy before publishing it: a failed disk write cannot make memory
// pretend the change was saved. The mutex serializes concurrent draft/history writes.
func (s *Store) change(ctx context.Context, fn func(*document)) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	s.mu.Lock()
	defer s.mu.Unlock()
	b, err := json.Marshal(s.data)
	if err != nil {
		return err
	}
	var next document
	if err = json.Unmarshal(b, &next); err != nil {
		return err
	}
	fn(&next)
	b, err = json.MarshalIndent(next, "", "  ")
	if err != nil {
		return err
	}
	if s.backend != nil {
		if err = s.backend.Save(ctx, b); err != nil {
			return err
		}
	}
	s.data = next
	return nil
}
