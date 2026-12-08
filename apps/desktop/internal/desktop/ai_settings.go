package desktop

import (
	"context"
	"fmt"
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/egoist/mygo/ui"
)

func (a *App) aiSettingsView(c *ui.Context) {
	if !a.ai.settingsLoaded {
		a.refreshAISettingsAsync()
	}
	a.syncAISettingsDraft(false)
	d := &a.ai.settingsDraft

	ui.Scroll(c.Key("ai-settings-scroll")).FillWidth().Grow(1).Children(func() {
		ui.Column(c).FillWidth().Gap(12).Padding(0, 0, 72, 0).Children(func() {
			// Direct shortcut to AI Memory & Preferences
			ui.Row(c).FillWidth().Padding(14, 16).Gap(10).AlignItems(ui.Center).
				Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
				ui.Icon(c, icons["star"]).Size(20, 20).TextColor(c.Theme().Accent).Shrink(0)
				ui.Column(c).Grow(1).Gap(2).Children(func() {
					ui.Text(c, "AI 记忆与偏好设置").FontSize(15).Bold()
					ui.Text(c, "管理长期记忆、跨对话历史记忆、回答风格、常看版面与自定义提示词").
						FontSize(12).TextColor(c.Theme().TextMuted)
				})
				if a.control(c.Key("ai-open-memory"), "前往管理", "next", tonal).Clicked() {
					a.navigate(Route{Page: "ai-memory"}, true)
				}
			})

			// LLM Provider & API Key card
			ui.Column(c).FillWidth().Padding(16).Gap(12).
				Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
				ui.Text(c, "大模型 API Key 配置").FontSize(16).Bold()
				ui.Text(c, "支持同时保存 Kimi、GLM、DeepSeek 密钥；密钥由系统凭据库加密保存于本机，切换论坛账号后仍保留。").
					FontSize(12).TextColor(c.Theme().TextMuted)

				ui.Row(c).FillWidth().Wrap().Gap(8).Children(func() {
					for _, p := range a.ai.settings.Providers {
						p := p
						short := shortAIProviderName(p.ID, p.Name)
						label := short
						if p.ID == a.ai.settings.ActiveProvider && p.HasKey {
							label = short + " · 默认"
						}
						tone := quiet
						if p.ID == d.selectedProvider {
							tone = selected
						}
						icon := ""
						if p.HasKey {
							icon = "check"
						}
						if a.control(c.Key("ai-provider-"+p.ID), label, icon, tone).
							Border(1, c.Theme().Border).Clicked() {
							d.selectedProvider = p.ID
							a.syncAISettingsDraft(true)
						}
					}
				})

				if current, ok := a.findAIProvider(d.selectedProvider); ok {
					ui.Row(c).FillWidth().Wrap().Gap(8).AlignItems(ui.Center).Children(func() {
						ui.Column(c).Grow(1).Gap(2).Children(func() {
							ui.Text(c, current.Name).FontSize(14).Bold()
							statusText := "尚未配置 API Key"
							statusColor := c.Theme().TextMuted
							if current.HasKey {
								statusText = "已保存密钥：" + current.MaskedKey
								statusColor = c.Theme().Success
							}
							ui.Text(c, statusText).FontSize(12).TextColor(statusColor)
							searchHint := "站外搜索使用下方外部搜索引擎配置"
							if current.NativeWebSearch {
								searchHint = "支持厂商原生联网搜索（无需额外搜索 Key）"
							}
							ui.Text(c, searchHint).FontSize(11).TextColor(c.Theme().TextMuted)
						})
						if current.HasKey && a.ai.settings.ActiveProvider != current.ID {
							a.action(c, "设为默认", "check", tonal, func() {
								req := application.SaveAIProviderRequest{
									Provider:  current.ID,
									Model:     strings.TrimSpace(d.model),
									BaseURL:   strings.TrimSpace(d.baseURL),
									SetActive: true,
								}
								a.run("切换默认厂商", func(ctx context.Context) (func(), error) {
									view, err := a.Core.SaveAIProvider(ctx, req)
									return func() {
										a.ai.settings = view
										a.ai.settingsLoaded = true
										a.syncAISettingsDraft(true)
										a.notice("已切换默认厂商")
									}, err
								})
							})
						}
					})

					keyLabel := "输入 API Key"
					keyPlaceholder := "sk-..."
					if current.HasKey {
						keyLabel = "更新 API Key（留空保持不变）"
						keyPlaceholder = current.MaskedKey
					}
					ui.Row(c).FillWidth().Gap(8).AlignItems(ui.End).Children(func() {
						in := a.themedTextInput(c, &d.apiKey).Label(keyLabel).Placeholder(keyPlaceholder).Grow(1).Disabled(a.busy)
						if !d.showKey {
							in.Password()
						}
						toggleText := "显示"
						if d.showKey {
							toggleText = "隐藏"
						}
						if a.control(c.Key("ai-key-vis"), toggleText, "", quiet).Clicked() {
							d.showKey = !d.showKey
						}
					})

					a.themedTextInput(c, &d.model).Label("模型 ID").Placeholder(current.DefaultModel).FillWidth().Disabled(a.busy)

					candidates := mergeUniqueStrings(d.fetchedModels[current.ID], current.PresetModels)
					if len(candidates) > 0 {
						ui.Row(c).FillWidth().Wrap().Gap(6).Children(func() {
							limit := min(len(candidates), 12)
							for _, m := range candidates[:limit] {
								m := m
								tone := quiet
								if strings.TrimSpace(d.model) == m {
									tone = selected
								}
								if a.control(c.Key("ai-model-chip-"+m), m, "", tone).
									Border(1, c.Theme().Border).Padding(4, 10).MinHeight(30).Clicked() {
									d.model = m
								}
							}
						})
					}

					urlToggle := "高级：自定义 Base URL（如 Coding Plan）"
					if d.showBaseURL {
						urlToggle = "收起自定义 Base URL"
					}
					if a.control(c.Key("ai-toggle-url"), urlToggle, "", quiet).Clicked() {
						d.showBaseURL = !d.showBaseURL
					}
					if d.showBaseURL {
						a.themedTextInput(c, &d.baseURL).Label("自定义 Base URL（留空使用官方默认）").
							Placeholder(current.DefaultBaseURL).FillWidth().Disabled(a.busy)
					}

					ui.Row(c).FillWidth().Wrap().Gap(8).Children(func() {
						canSave := !a.busy && (strings.TrimSpace(d.apiKey) != "" || current.HasKey)
						if a.control(c.Key("ai-save-provider"), "保存并启用", "check", filled).Disabled(!canSave).Clicked() {
							req := application.SaveAIProviderRequest{
								Provider:  current.ID,
								APIKey:    strings.TrimSpace(d.apiKey),
								Model:     strings.TrimSpace(d.model),
								BaseURL:   strings.TrimSpace(d.baseURL),
								SetActive: true,
							}
							name := current.Name
							a.run("保存 AI 配置", func(ctx context.Context) (func(), error) {
								view, err := a.Core.SaveAIProvider(ctx, req)
								return func() {
									a.ai.settings = view
									a.ai.settingsLoaded = true
									d.apiKey = ""
									a.syncAISettingsDraft(true)
									a.notice("已保存 " + name + " 配置")
								}, err
							})
						}
						if a.control(c.Key("ai-test-conn"), "测试连接 / 拉取模型", "refresh", tonal).Disabled(!canSave).Clicked() {
							providerID := current.ID
							apiKey := strings.TrimSpace(d.apiKey)
							baseURL := strings.TrimSpace(d.baseURL)
							modelName := strings.TrimSpace(d.model)
							a.run("测试 AI 连接", func(ctx context.Context) (func(), error) {
								models, err := a.Core.TestAIConnection(ctx, providerID, apiKey, baseURL, modelName)
								return func() {
									if len(models) > 0 {
										d.fetchedModels[providerID] = models
										a.notice(fmt.Sprintf("连接成功，拉取到 %d 个模型", len(models)))
									} else {
										a.notice("连接校验成功")
									}
								}, err
							})
						}
						if current.HasKey {
							if a.control(c.Key("ai-clear-key"), "清除 Key", "trash", destructive).Disabled(a.busy).Clicked() {
								pid, pname := current.ID, current.Name
								a.confirm = &confirmation{
									text: "移除 " + pname + " 的已保存 API Key？",
									run: func() {
										a.run("清除 API Key", func(ctx context.Context) (func(), error) {
											view, err := a.Core.SaveAIProvider(ctx, application.SaveAIProviderRequest{
												Provider: pid,
												ClearKey: true,
											})
											return func() {
												a.ai.settings = view
												a.ai.settingsLoaded = true
												a.syncAISettingsDraft(true)
												a.notice("已清除 API Key")
											}, err
										})
									},
								}
							}
						}
					})
				}
			})

			// External Web Search config card
			ui.Column(c).FillWidth().Padding(16).Gap(10).
				Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
				ui.Text(c, "站外联网搜索").FontSize(16).Bold()
				ui.Text(c, "用于回答与北邮人论坛无关的问题；GLM 优先走厂商内置联网，Kimi / DeepSeek 使用下方搜索引擎并附系统浏览器打开入口。").
					FontSize(12).TextColor(c.Theme().TextMuted)
				if ui.Checkbox(c, &d.searchEnabled, "启用站外联网搜索").Disabled(a.busy).Changed() {
					enabled := d.searchEnabled
					a.run("保存联网开关", func(ctx context.Context) (func(), error) {
						view, err := a.Core.SaveAISearchConfig(ctx, application.SaveAISearchConfigRequest{Enabled: &enabled})
						return func() {
							a.ai.settings = view
							a.ai.settingsLoaded = true
							if enabled {
								a.notice("已开启站外联网搜索")
							} else {
								a.notice("已关闭站外联网搜索")
							}
						}, err
					})
				}

				ui.Divider(c)
				ui.Text(c, "DeepSeek / 备用搜索引擎").FontSize(13).Bold()
				ui.Row(c).FillWidth().Wrap().Gap(8).Children(func() {
					for _, item := range []struct{ id, label string }{
						{"auto", "自动兜底（免 Key）"},
						{"bocha", "博查 Bocha"},
						{"tavily", "Tavily"},
					} {
						item := item
						tone := quiet
						if d.searchEngine == item.id {
							tone = selected
						}
						if a.control(c.Key("ai-engine-"+item.id), item.label, "", tone).
							Border(1, c.Theme().Border).Clicked() {
							d.searchEngine = item.id
							d.searchKey = ""
						}
					}
				})

				if d.searchEngine == "bocha" || d.searchEngine == "tavily" {
					hasKey := a.ai.settings.Search.HasTavilyKey
					masked := a.ai.settings.Search.MaskedTavilyKey
					keyLabel := "Tavily API Key"
					if d.searchEngine == "bocha" {
						hasKey = a.ai.settings.Search.HasBochaKey
						masked = a.ai.settings.Search.MaskedBochaKey
						keyLabel = "博查 Bocha API Key"
					}
					if hasKey {
						ui.Text(c, "已保存搜索密钥："+masked).FontSize(12).TextColor(c.Theme().Success)
					} else {
						ui.Text(c, "可选：填入对应搜索 API Key 以获得更稳定结果").FontSize(12).TextColor(c.Theme().TextMuted)
					}
					ui.Row(c).FillWidth().Gap(8).AlignItems(ui.End).Children(func() {
						in := a.themedTextInput(c, &d.searchKey).Label(keyLabel).Placeholder("sk-...").Grow(1).Disabled(a.busy)
						if !d.showSearchKey {
							in.Password()
						}
						lbl := "显示"
						if d.showSearchKey {
							lbl = "隐藏"
						}
						if a.control(c.Key("ai-skey-vis"), lbl, "", quiet).Clicked() {
							d.showSearchKey = !d.showSearchKey
						}
					})
					ui.Row(c).Gap(8).Children(func() {
						if a.control(c.Key("ai-save-search"), "保存搜索配置", "check", filled).Disabled(a.busy).Clicked() {
							req := application.SaveAISearchConfigRequest{
								Engine: d.searchEngine,
								APIKey: strings.TrimSpace(d.searchKey),
							}
							a.run("保存搜索配置", func(ctx context.Context) (func(), error) {
								view, err := a.Core.SaveAISearchConfig(ctx, req)
								return func() {
									a.ai.settings = view
									a.ai.settingsLoaded = true
									d.searchKey = ""
									a.notice("已保存搜索配置")
								}, err
							})
						}
						if hasKey {
							if a.control(c.Key("ai-clear-skey"), "清除搜索 Key", "trash", destructive).Disabled(a.busy).Clicked() {
								eng := d.searchEngine
								a.run("清除搜索 Key", func(ctx context.Context) (func(), error) {
									view, err := a.Core.SaveAISearchConfig(ctx, application.SaveAISearchConfigRequest{
										Engine:   eng,
										ClearKey: true,
									})
									return func() {
										a.ai.settings = view
										a.ai.settingsLoaded = true
										a.notice("已清除搜索 API Key")
									}, err
								})
							}
						}
					})
				} else {
					savedEngine := a.ai.settings.Search.Engine
					if savedEngine == "" {
						savedEngine = "auto"
					}
					if a.control(c.Key("ai-apply-auto-search"), "应用自动兜底模式", "check", filled).
						Disabled(a.busy || savedEngine == "auto").Clicked() {
						a.run("切换自动搜索", func(ctx context.Context) (func(), error) {
							view, err := a.Core.SaveAISearchConfig(ctx, application.SaveAISearchConfigRequest{Engine: "auto"})
							return func() {
								a.ai.settings = view
								a.ai.settingsLoaded = true
								a.notice("已切换为自动兜底搜索")
							}, err
						})
					}
				}
			})
		})
	})
}

func mergeUniqueStrings(primary, secondary []string) []string {
	seen := make(map[string]bool, len(primary)+len(secondary))
	out := make([]string, 0, len(primary)+len(secondary))
	for _, list := range [][]string{primary, secondary} {
		for _, item := range list {
			item = strings.TrimSpace(item)
			if item == "" || seen[item] {
				continue
			}
			seen[item] = true
			out = append(out, item)
		}
	}
	return out
}
