package application

import "context"

// AISecrets holds device-global encrypted API keys for LLM providers and
// optional external web-search engines. Never stored in state.json or logs.
type AISecrets struct {
	ProviderKeys map[string]string `json:"providerKeys,omitempty"`
	SearchKeys   map[string]string `json:"searchKeys,omitempty"`
}

// AISecretStore persists device-global AI API keys through platform secure storage.
type AISecretStore interface {
	Load(context.Context) (AISecrets, error)
	Save(context.Context, AISecrets) error
}

// AIHistoryStore persists account-isolated AI conversations.
type AIHistoryStore interface {
	List(ctx context.Context, account string) ([]AIConversationSummary, error)
	Load(ctx context.Context, account, id string) (AIConversation, error)
	Save(ctx context.Context, account string, conversation AIConversation) error
	Delete(ctx context.Context, account, id string) error
	Clear(ctx context.Context, account string) error
}

// AIMemoryStore persists account-isolated long-term AI memories and user preferences.
type AIMemoryStore interface {
	Load(ctx context.Context, account string) (AIMemoryState, error)
	Save(ctx context.Context, account string, state AIMemoryState) error
}

// AIUserPreferences stores user-configured AI assistant habits and style.
type AIUserPreferences struct {
	ReplyStyle         string   `json:"replyStyle"`                   // "concise" | "balanced" | "detailed"
	Tone               string   `json:"tone"`                         // "neutral" | "friendly" | "academic"
	PreferredBoards    []string `json:"preferredBoards,omitempty"`    // e.g. ["JobInfo", "Talking"]
	CustomInstructions string   `json:"customInstructions,omitempty"` // freeform persistent guidance
	AutoMemory         *bool    `json:"autoMemory,omitempty"`         // allow AI to save/recall long-term memories
	UseHistoryMemory   *bool    `json:"useHistoryMemory,omitempty"`   // inject recent cross-chat summaries
}

// AIMemoryEntry is one account-scoped long-term memory fact or preference.
type AIMemoryEntry struct {
	ID        string `json:"id"`
	Category  string `json:"category"` // "preference" | "fact" | "interest" | "context"
	Content   string `json:"content"`
	Source    string `json:"source"` // "manual" | "ai"
	CreatedAt int64  `json:"createdAt"`
	UpdatedAt int64  `json:"updatedAt"`
}

// AIMemoryState is the complete account-scoped memory and preference profile.
type AIMemoryState struct {
	Preferences        AIUserPreferences `json:"preferences"`
	Entries            []AIMemoryEntry   `json:"entries"`
	UpdatedAt          int64             `json:"updatedAt"`
	HistoryMemoryCount int               `json:"historyMemoryCount,omitempty"`
}

// AIProviderStatus exposes non-secret provider metadata and masked key state to UIs.
type AIProviderStatus struct {
	ID              string   `json:"id"`
	Name            string   `json:"name"`
	DefaultBaseURL  string   `json:"defaultBaseUrl"`
	DefaultModel    string   `json:"defaultModel"`
	PresetModels    []string `json:"presetModels"`
	NativeWebSearch bool     `json:"nativeWebSearch"`
	Model           string   `json:"model"`
	BaseURL         string   `json:"baseUrl"`
	HasKey          bool     `json:"hasKey"`
	MaskedKey       string   `json:"maskedKey"`
}

// AISearchStatus exposes non-secret external web search configuration.
type AISearchStatus struct {
	Enabled         bool   `json:"enabled"`
	Engine          string `json:"engine"`
	HasBochaKey     bool   `json:"hasBochaKey"`
	MaskedBochaKey  string `json:"maskedBochaKey"`
	HasTavilyKey    bool   `json:"hasTavilyKey"`
	MaskedTavilyKey string `json:"maskedTavilyKey"`
}

// AISettingsView is the complete UI-safe snapshot of AI configuration.
type AISettingsView struct {
	ActiveProvider string             `json:"activeProvider"`
	Configured     bool               `json:"configured"`
	Providers      []AIProviderStatus `json:"providers"`
	Search         AISearchStatus     `json:"search"`
}

// SaveAIProviderRequest updates one provider's model/baseURL/key and active selection.
type SaveAIProviderRequest struct {
	Provider  string `json:"provider"`
	APIKey    string `json:"apiKey,omitempty"`
	ClearKey  bool   `json:"clearKey,omitempty"`
	Model     string `json:"model,omitempty"`
	BaseURL   string `json:"baseUrl,omitempty"`
	SetActive bool   `json:"setActive,omitempty"`
}

// SaveAISearchConfigRequest updates web search settings and optional search engine API key.
type SaveAISearchConfigRequest struct {
	Enabled  *bool  `json:"enabled,omitempty"`
	Engine   string `json:"engine,omitempty"`
	APIKey   string `json:"apiKey,omitempty"`
	ClearKey bool   `json:"clearKey,omitempty"`
}

// AIQuote represents a quoted thread floor or user profile attached to a user question.
type AIQuote struct {
	Kind        string `json:"kind,omitempty"` // "" or "floor" | "user"
	UserID      string `json:"userId,omitempty"`
	Board       string `json:"board,omitempty"`
	BoardTitle  string `json:"boardTitle,omitempty"`
	ThreadID    string `json:"threadId,omitempty"`
	ThreadTitle string `json:"threadTitle,omitempty"`
	FloorID     string `json:"floorId,omitempty"`
	Position    int    `json:"position,omitempty"`
	Author      string `json:"author,omitempty"`
	PostTime    string `json:"postTime,omitempty"`
	Content     string `json:"content"`
	ThreadURL   string `json:"threadUrl,omitempty"`
}

// AICitation links an AI response to a forum thread, floor, user, board, or external web page.
type AICitation struct {
	Kind     string `json:"kind"` // "thread" | "floor" | "user" | "board" | "web"
	Title    string `json:"title"`
	URL      string `json:"url"`
	Board    string `json:"board,omitempty"`
	ThreadID string `json:"threadId,omitempty"`
	FloorID  string `json:"floorId,omitempty"`
	Position int    `json:"position,omitempty"`
	UserID   string `json:"userId,omitempty"`
	Subtitle string `json:"subtitle,omitempty"`
}

// AIToolTrace records one read-only tool invocation performed during an AI answer.
type AIToolTrace struct {
	Name    string `json:"name"`
	Label   string `json:"label"`
	Summary string `json:"summary,omitempty"`
	Failed  bool   `json:"failed,omitempty"`
}

// AIMessage is one persisted user or assistant turn in an AI conversation.
type AIMessage struct {
	ID         string        `json:"id"`
	Role       string        `json:"role"` // "user" | "assistant"
	Content    string        `json:"content"`
	Quote      *AIQuote      `json:"quote,omitempty"`
	Citations  []AICitation  `json:"citations,omitempty"`
	Tools      []AIToolTrace `json:"tools,omitempty"`
	CreatedAt  int64         `json:"createdAt"`
	Error      string        `json:"error,omitempty"`
	InProgress bool          `json:"inProgress,omitempty"`
	Truncated  bool          `json:"truncated,omitempty"`
}

// AIConversation is one account-scoped multi-turn AI conversation.
type AIConversation struct {
	ID        string      `json:"id"`
	Title     string      `json:"title"`
	Provider  string      `json:"provider"`
	Model     string      `json:"model"`
	CreatedAt int64       `json:"createdAt"`
	UpdatedAt int64       `json:"updatedAt"`
	Messages  []AIMessage `json:"messages"`
}

// AIConversationSummary describes a conversation entry in the history list.
type AIConversationSummary struct {
	ID           string `json:"id"`
	Title        string `json:"title"`
	Preview      string `json:"preview"`
	Provider     string `json:"provider"`
	Model        string `json:"model"`
	MessageCount int    `json:"messageCount"`
	CreatedAt    int64  `json:"createdAt"`
	UpdatedAt    int64  `json:"updatedAt"`
}

// AIAskRequest initiates one streaming Q&A turn.
type AIAskRequest struct {
	ConversationID string   `json:"conversationId,omitempty"`
	Question       string   `json:"question"`
	Provider       string   `json:"provider,omitempty"`
	WebSearch      *bool    `json:"webSearch,omitempty"`
	Quote          *AIQuote `json:"quote,omitempty"`
	Generation     uint64   `json:"generation,omitempty"`
}

// AIEvent is emitted during a streaming AI turn.
type AIEvent struct {
	Type           string        `json:"type"` // "start" | "tool_start" | "tool_done" | "delta" | "citations" | "done" | "error"
	ConversationID string        `json:"conversationId,omitempty"`
	Title          string        `json:"title,omitempty"`
	Delta          string        `json:"delta,omitempty"`
	Tool           *AIToolTrace  `json:"tool,omitempty"`
	Citations      []AICitation  `json:"citations,omitempty"`
	Message        *AIMessage    `json:"message,omitempty"`
	Error          string        `json:"error,omitempty"`
	Provider       string        `json:"provider,omitempty"`
	Model          string        `json:"model,omitempty"`
}
