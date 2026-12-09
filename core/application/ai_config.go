package application

import (
	"context"
	"errors"
	"net/url"
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/internal/aihttp"
	"github.com/VeinsureLee/BYR-Client/core/local"
)

func (a *App) loadAISecrets(ctx context.Context) (AISecrets, error) {
	if a.aiSecrets == nil {
		return AISecrets{}, nil
	}
	secrets, err := a.aiSecrets.Load(ctx)
	if err != nil {
		return AISecrets{}, err
	}
	if secrets.ProviderKeys == nil {
		secrets.ProviderKeys = map[string]string{}
	}
	if secrets.SearchKeys == nil {
		secrets.SearchKeys = map[string]string{}
	}
	return secrets, nil
}

func webSearchEnabled(cfg local.AIConfig) bool {
	if cfg.WebSearch == nil {
		return true
	}
	return *cfg.WebSearch
}

// AISettings returns a UI-safe configuration snapshot with masked key state.
func (a *App) AISettings(ctx context.Context) (AISettingsView, error) {
	if err := ctx.Err(); err != nil {
		return AISettingsView{}, err
	}
	prefs := a.local.Preferences().AI
	secrets, err := a.loadAISecrets(ctx)
	if err != nil {
		return AISettingsView{}, err
	}
	specs := aihttp.Providers()
	providers := make([]AIProviderStatus, 0, len(specs))
	active := aihttp.NormalizeProvider(prefs.ActiveProvider)
	firstConfigured := ""
	activeHasKey := false
	for _, spec := range specs {
		pc := prefs.Providers[spec.ID]
		model := strings.TrimSpace(pc.Model)
		if model == "" {
			model = spec.DefaultModel
		}
		baseURL := strings.TrimSpace(pc.BaseURL)
		if baseURL == "" {
			baseURL = spec.DefaultBaseURL
		}
		key := strings.TrimSpace(secrets.ProviderKeys[spec.ID])
		hasKey := key != ""
		if hasKey && firstConfigured == "" {
			firstConfigured = spec.ID
		}
		if hasKey && spec.ID == active {
			activeHasKey = true
		}
		providers = append(providers, AIProviderStatus{
			ID:              spec.ID,
			Name:            spec.Name,
			DefaultBaseURL:  spec.DefaultBaseURL,
			DefaultModel:    spec.DefaultModel,
			PresetModels:    spec.PresetModels,
			NativeWebSearch: spec.NativeWebSearch,
			Model:           model,
			BaseURL:         baseURL,
			HasKey:          hasKey,
			MaskedKey:       aihttp.MaskAPIKey(key),
		})
	}
	if active == "" || (!activeHasKey && firstConfigured != "") {
		if firstConfigured != "" {
			active = firstConfigured
		} else if active == "" {
			active = aihttp.ProviderKimi
		}
	}
	bochaKey := strings.TrimSpace(secrets.SearchKeys[aihttp.SearchEngineBocha])
	tavilyKey := strings.TrimSpace(secrets.SearchKeys[aihttp.SearchEngineTavily])
	return AISettingsView{
		ActiveProvider: active,
		Configured:     firstConfigured != "",
		Providers:      providers,
		Search: AISearchStatus{
			Enabled:         webSearchEnabled(prefs),
			Engine:          aihttp.NormalizeSearchEngine(prefs.SearchEngine),
			HasBochaKey:     bochaKey != "",
			MaskedBochaKey:  aihttp.MaskAPIKey(bochaKey),
			HasTavilyKey:    tavilyKey != "",
			MaskedTavilyKey: aihttp.MaskAPIKey(tavilyKey),
		},
	}, nil
}

// SaveAIProvider updates one LLM provider's settings and optional API key.
func (a *App) SaveAIProvider(ctx context.Context, req SaveAIProviderRequest) (AISettingsView, error) {
	if err := ctx.Err(); err != nil {
		return AISettingsView{}, err
	}
	provider := aihttp.NormalizeProvider(req.Provider)
	spec, ok := aihttp.LookupProvider(provider)
	if !ok {
		return AISettingsView{}, errors.New("仅支持 Kimi、GLM、DeepSeek 厂商")
	}
	baseURL := strings.TrimRight(strings.TrimSpace(req.BaseURL), "/")
	if baseURL != "" {
		parsed, err := url.Parse(baseURL)
		if err != nil || (parsed.Scheme != "https" && parsed.Scheme != "http") || parsed.Host == "" {
			return AISettingsView{}, errors.New("自定义 Base URL 格式无效，请以 https:// 开头")
		}
		if baseURL == spec.DefaultBaseURL {
			baseURL = ""
		}
	}
	model := strings.TrimSpace(req.Model)
	if model == spec.DefaultModel {
		model = ""
	}

	newKey := strings.TrimSpace(req.APIKey)
	if req.ClearKey || newKey != "" {
		if a.aiSecrets == nil {
			return AISettingsView{}, errors.New("当前环境未配置加密密钥存储")
		}
		secrets, err := a.loadAISecrets(ctx)
		if err != nil {
			return AISettingsView{}, err
		}
		if req.ClearKey {
			delete(secrets.ProviderKeys, provider)
		} else {
			secrets.ProviderKeys[provider] = newKey
		}
		if err := a.aiSecrets.Save(ctx, secrets); err != nil {
			return AISettingsView{}, err
		}
	}

	aiCfg := a.local.Preferences().AI
	if aiCfg.Providers == nil {
		aiCfg.Providers = map[string]local.AIProviderConfig{}
	}
	if model == "" && baseURL == "" {
		delete(aiCfg.Providers, provider)
	} else {
		aiCfg.Providers[provider] = local.AIProviderConfig{Model: model, BaseURL: baseURL}
	}
	if req.SetActive {
		aiCfg.ActiveProvider = provider
	}
	if err := a.local.UpdatePreferences(ctx, local.PreferencePatch{AI: &aiCfg}); err != nil {
		return AISettingsView{}, err
	}
	return a.AISettings(ctx)
}

// SelectAIProvider remembers the user's most recently chosen AI provider so
// subsequent chats default to the last used model without maintaining a
// separate manual "default" setting.
func (a *App) SelectAIProvider(ctx context.Context, provider string) (AISettingsView, error) {
	if err := ctx.Err(); err != nil {
		return AISettingsView{}, err
	}
	id := aihttp.NormalizeProvider(provider)
	spec, ok := aihttp.LookupProvider(id)
	if !ok {
		return AISettingsView{}, errors.New("仅支持 Kimi、GLM、DeepSeek 厂商")
	}
	secrets, err := a.loadAISecrets(ctx)
	if err != nil {
		return AISettingsView{}, err
	}
	if strings.TrimSpace(secrets.ProviderKeys[spec.ID]) == "" {
		return AISettingsView{}, errors.New("未配置 " + spec.Name + " 的 API Key，请前往设置配置")
	}
	aiCfg := a.local.Preferences().AI
	if aiCfg.ActiveProvider != spec.ID {
		aiCfg.ActiveProvider = spec.ID
		if err := a.local.UpdatePreferences(ctx, local.PreferencePatch{AI: &aiCfg}); err != nil {
			return AISettingsView{}, err
		}
	}
	return a.AISettings(ctx)
}

func (a *App) rememberLastAIProvider(ctx context.Context, provider string) {
	id := aihttp.NormalizeProvider(provider)
	if id == "" {
		return
	}
	aiCfg := a.local.Preferences().AI
	if aiCfg.ActiveProvider == id {
		return
	}
	aiCfg.ActiveProvider = id
	saveCtx := ctx
	if saveCtx == nil || saveCtx.Err() != nil {
		saveCtx = context.Background()
	}
	_ = a.local.UpdatePreferences(saveCtx, local.PreferencePatch{AI: &aiCfg})
}

// SaveAISearchConfig updates external web search settings and optional search API key.
func (a *App) SaveAISearchConfig(ctx context.Context, req SaveAISearchConfigRequest) (AISettingsView, error) {
	if err := ctx.Err(); err != nil {
		return AISettingsView{}, err
	}
	engine := aihttp.NormalizeSearchEngine(req.Engine)
	newKey := strings.TrimSpace(req.APIKey)
	if (req.ClearKey || newKey != "") && (engine == aihttp.SearchEngineBocha || engine == aihttp.SearchEngineTavily) {
		if a.aiSecrets == nil {
			return AISettingsView{}, errors.New("当前环境未配置加密密钥存储")
		}
		secrets, err := a.loadAISecrets(ctx)
		if err != nil {
			return AISettingsView{}, err
		}
		if req.ClearKey {
			delete(secrets.SearchKeys, engine)
		} else {
			secrets.SearchKeys[engine] = newKey
		}
		if err := a.aiSecrets.Save(ctx, secrets); err != nil {
			return AISettingsView{}, err
		}
	}

	aiCfg := a.local.Preferences().AI
	if req.Enabled != nil {
		v := *req.Enabled
		aiCfg.WebSearch = &v
	}
	if strings.TrimSpace(req.Engine) != "" {
		aiCfg.SearchEngine = engine
	}
	if err := a.local.UpdatePreferences(ctx, local.PreferencePatch{AI: &aiCfg}); err != nil {
		return AISettingsView{}, err
	}
	return a.AISettings(ctx)
}

func (a *App) resolveEndpoint(ctx context.Context, provider, overrideKey, overrideBaseURL, overrideModel string) (aihttp.EndpointConfig, aihttp.ProviderSpec, error) {
	prefs := a.local.Preferences().AI
	secrets, err := a.loadAISecrets(ctx)
	if err != nil {
		return aihttp.EndpointConfig{}, aihttp.ProviderSpec{}, err
	}
	id := aihttp.NormalizeProvider(provider)
	if id == "" {
		id = aihttp.NormalizeProvider(prefs.ActiveProvider)
	}
	if id == "" || (strings.TrimSpace(overrideKey) == "" && strings.TrimSpace(secrets.ProviderKeys[id]) == "") {
		// If caller didn't explicitly pick a provider, fall back to the first configured one.
		if aihttp.NormalizeProvider(provider) == "" {
			for _, spec := range aihttp.Providers() {
				if strings.TrimSpace(secrets.ProviderKeys[spec.ID]) != "" {
					id = spec.ID
					break
				}
			}
		}
	}
	spec, ok := aihttp.LookupProvider(id)
	if !ok {
		return aihttp.EndpointConfig{}, aihttp.ProviderSpec{}, errors.New("请先在设置中配置 Kimi、GLM 或 DeepSeek 的 API Key")
	}
	pc := prefs.Providers[spec.ID]
	apiKey := strings.TrimSpace(overrideKey)
	if apiKey == "" {
		apiKey = strings.TrimSpace(secrets.ProviderKeys[spec.ID])
	}
	if apiKey == "" {
		return aihttp.EndpointConfig{}, spec, errors.New("未配置 " + spec.Name + " 的 API Key，请前往设置配置")
	}
	baseURL := strings.TrimSpace(overrideBaseURL)
	if baseURL == "" {
		baseURL = strings.TrimSpace(pc.BaseURL)
	}
	if baseURL == "" {
		baseURL = spec.DefaultBaseURL
	}
	model := strings.TrimSpace(overrideModel)
	if model == "" {
		model = strings.TrimSpace(pc.Model)
	}
	if model == "" {
		model = spec.DefaultModel
	}
	return aihttp.EndpointConfig{
		Provider: spec.ID,
		BaseURL:  baseURL,
		Model:    model,
		APIKey:   apiKey,
	}, spec, nil
}

// ListAIModels fetches available model IDs for a provider using either an unsaved
// input key or the stored key.
func (a *App) ListAIModels(ctx context.Context, provider, overrideKey, overrideBaseURL string) ([]string, error) {
	cfg, _, err := a.resolveEndpoint(ctx, provider, overrideKey, overrideBaseURL, "")
	if err != nil {
		return nil, err
	}
	return a.aiHTTP().ListModels(ctx, cfg)
}

// TestAIConnection validates connectivity and API key authentication for one provider.
func (a *App) TestAIConnection(ctx context.Context, provider, overrideKey, overrideBaseURL, overrideModel string) ([]string, error) {
	cfg, _, err := a.resolveEndpoint(ctx, provider, overrideKey, overrideBaseURL, overrideModel)
	if err != nil {
		return nil, err
	}
	return a.aiHTTP().TestConnection(ctx, cfg)
}
