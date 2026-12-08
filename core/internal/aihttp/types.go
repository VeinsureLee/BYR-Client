// Package aihttp implements pure-Go standard-library HTTP clients for
// OpenAI-compatible LLM providers (Kimi, GLM, DeepSeek) and external web search.
package aihttp

import (
	"encoding/json"
	"strings"
)

const (
	ProviderKimi     = "kimi"
	ProviderGLM      = "glm"
	ProviderDeepSeek = "deepseek"

	SearchEngineAuto   = "auto"
	SearchEngineBocha  = "bocha"
	SearchEngineTavily = "tavily"
)

// ProviderSpec describes static defaults for a supported LLM vendor.
type ProviderSpec struct {
	ID              string   `json:"id"`
	Name            string   `json:"name"`
	DefaultBaseURL  string   `json:"defaultBaseUrl"`
	DefaultModel    string   `json:"defaultModel"`
	PresetModels    []string `json:"presetModels"`
	NativeWebSearch bool     `json:"nativeWebSearch"`
}

var providerSpecs = []ProviderSpec{
	{
		ID:              ProviderKimi,
		Name:            "Kimi (Moonshot)",
		DefaultBaseURL:  "https://api.moonshot.cn/v1",
		DefaultModel:    "kimi-k3.1-pro",
		PresetModels:    []string{"kimi-k3.1-pro", "kimi-k3.1-pro-highspeed", "kimi-k3"},
		NativeWebSearch: false,
	},
	{
		ID:              ProviderGLM,
		Name:            "GLM (智谱 BigModel)",
		DefaultBaseURL:  "https://open.bigmodel.cn/api/paas/v4",
		DefaultModel:    "glm-5.3-Flash",
		PresetModels:    []string{"glm-5.4", "glm-5.3", "glm-5.3-Flash", "glm-4.7", "glm-4.7-Flash"},
		NativeWebSearch: true,
	},
	{
		ID:              ProviderDeepSeek,
		Name:            "DeepSeek",
		DefaultBaseURL:  "https://api.deepseek.com",
		DefaultModel:    "deepseek-chat",
		PresetModels:    []string{"deepseek-chat", "deepseek-reasoner"},
		NativeWebSearch: false,
	},
}

// Providers returns a copy of all supported LLM provider specifications in display order.
func Providers() []ProviderSpec {
	out := make([]ProviderSpec, len(providerSpecs))
	for i, spec := range providerSpecs {
		spec.PresetModels = append([]string(nil), spec.PresetModels...)
		out[i] = spec
	}
	return out
}

// NormalizeProvider canonicalizes a provider identifier. Empty or unknown values return "".
func NormalizeProvider(id string) string {
	switch strings.ToLower(strings.TrimSpace(id)) {
	case ProviderKimi:
		return ProviderKimi
	case ProviderGLM:
		return ProviderGLM
	case ProviderDeepSeek:
		return ProviderDeepSeek
	default:
		return ""
	}
}

// LookupProvider returns the specification for a supported provider ID.
func LookupProvider(id string) (ProviderSpec, bool) {
	norm := NormalizeProvider(id)
	for _, spec := range providerSpecs {
		if spec.ID == norm {
			spec.PresetModels = append([]string(nil), spec.PresetModels...)
			return spec, true
		}
	}
	return ProviderSpec{}, false
}

// NormalizeSearchEngine canonicalizes the external search engine setting.
func NormalizeSearchEngine(id string) string {
	switch strings.ToLower(strings.TrimSpace(id)) {
	case SearchEngineBocha:
		return SearchEngineBocha
	case SearchEngineTavily:
		return SearchEngineTavily
	default:
		return SearchEngineAuto
	}
}

// EndpointConfig binds one call to a provider's URL, model, and API key.
type EndpointConfig struct {
	Provider string
	BaseURL  string
	Model    string
	APIKey   string
}

// Message is one OpenAI-compatible chat message.
type Message struct {
	Role             string     `json:"role"`
	Content          string     `json:"content,omitempty"`
	ReasoningContent string     `json:"reasoning_content,omitempty"`
	Name             string     `json:"name,omitempty"`
	ToolCallID       string     `json:"tool_call_id,omitempty"`
	ToolCalls        []ToolCall `json:"tool_calls,omitempty"`
}

// ToolDef defines one function tool offered to the model.
type ToolDef struct {
	Name        string         `json:"name"`
	Description string         `json:"description"`
	Parameters  map[string]any `json:"parameters"`
}

// ToolCall represents a model-requested tool invocation.
type ToolCall struct {
	ID       string           `json:"id"`
	Type     string           `json:"type"`
	Function ToolCallFunction `json:"function"`
}

// ToolCallFunction carries the tool name and JSON arguments string.
type ToolCallFunction struct {
	Name      string `json:"name"`
	Arguments string `json:"arguments"`
}

// ChatRequest configures a single chat completion round.
type ChatRequest struct {
	Messages        []Message
	Tools           []ToolDef
	NativeWebSearch bool
	MaxTokens       int
	Temperature     float64
}

// WebCitation captures a URL source returned natively by a provider (e.g. GLM web_search).
type WebCitation struct {
	Title   string `json:"title"`
	URL     string `json:"url"`
	Snippet string `json:"snippet,omitempty"`
}

// ChatResult is the accumulated outcome of one completion round.
type ChatResult struct {
	Content          string
	ReasoningContent string
	FinishReason     string
	ToolCalls        []ToolCall
	WebCitations     []WebCitation
}

// StreamDelta represents one incremental chunk during SSE streaming.
type StreamDelta struct {
	Content   string
	Reasoning string
}

// SearchHit represents one external web search result.
type SearchHit struct {
	Title   string `json:"title"`
	URL     string `json:"url"`
	Snippet string `json:"snippet"`
}

// SearchResponse summarizes an external web search invocation.
type SearchResponse struct {
	Engine           string      `json:"engine"`
	Query            string      `json:"query"`
	Hits             []SearchHit `json:"hits"`
	BrowserSearchURL string      `json:"browserSearchUrl"`
	Warning          string      `json:"warning,omitempty"`
}

// PageExcerpt holds cleaned plain text extracted from an external web page.
type PageExcerpt struct {
	URL       string `json:"url"`
	Title     string `json:"title"`
	Content   string `json:"content"`
	Truncated bool   `json:"truncated,omitempty"`
}

type rawToolEntry map[string]any

func marshalFunctionTool(t ToolDef) rawToolEntry {
	params := t.Parameters
	if params == nil {
		params = map[string]any{"type": "object", "properties": map[string]any{}}
	}
	return rawToolEntry{
		"type": "function",
		"function": map[string]any{
			"name":        t.Name,
			"description": t.Description,
			"parameters":  params,
		},
	}
}

// MaskAPIKey produces a non-reversible display mask for settings UI.
func MaskAPIKey(key string) string {
	key = strings.TrimSpace(key)
	if key == "" {
		return ""
	}
	r := []rune(key)
	if len(r) <= 8 {
		return "••••" + string(r[max(0, len(r)-2):])
	}
	return string(r[:4]) + "••••" + string(r[len(r)-4:])
}

// sanitizeError strips any occurrence of a secret token from error text.
func sanitizeError(message string, secrets ...string) string {
	cleaned := strings.TrimSpace(message)
	for _, secret := range secrets {
		secret = strings.TrimSpace(secret)
		if secret != "" {
			cleaned = strings.ReplaceAll(cleaned, secret, "[REDACTED]")
		}
	}
	return cleaned
}

func decodeAPIErrorMessage(body []byte) string {
	var envelope struct {
		Error any    `json:"error"`
		Msg   string `json:"msg"`
		Desc  string `json:"message"`
	}
	if err := json.Unmarshal(body, &envelope); err == nil {
		switch v := envelope.Error.(type) {
		case map[string]any:
			if msg, ok := v["message"].(string); ok && strings.TrimSpace(msg) != "" {
				return strings.TrimSpace(msg)
			}
		case string:
			if strings.TrimSpace(v) != "" {
				return strings.TrimSpace(v)
			}
		}
		if strings.TrimSpace(envelope.Desc) != "" {
			return strings.TrimSpace(envelope.Desc)
		}
		if strings.TrimSpace(envelope.Msg) != "" {
			return strings.TrimSpace(envelope.Msg)
		}
	}
	trimmed := strings.TrimSpace(string(body))
	if len(trimmed) > 240 {
		trimmed = trimmed[:240] + "…"
	}
	return trimmed
}
