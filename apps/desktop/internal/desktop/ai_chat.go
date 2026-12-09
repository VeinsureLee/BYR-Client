package desktop

import (
	"context"
	"fmt"
	"math"
	"strings"
	"time"

	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/egoist/mygo/ui"
)

func (a *App) aiSearchWorkspace(c *ui.Context) {
	if !a.ai.settingsLoaded {
		a.refreshAISettingsAsync()
	}
	if !a.ai.historyLoaded && !a.ai.historyLoading {
		a.refreshAIHistoryAsync()
	}
	showSidebar := a.ai.sidebarOpen
	if !a.ai.sidebarUserToggled && a.windowWidth < 860 {
		showSidebar = false
	}

	ui.Row(c.Key("ai-workspace")).FillWidth().Grow(1).MinHeight(0).Gap(12).Children(func() {
		if showSidebar {
			sidebarWidth := float32(260)
			if a.windowWidth < 960 {
				sidebarWidth = 220
			}
			a.aiHistorySidebar(c, sidebarWidth)
		}
		a.aiChatStage(c, showSidebar)
	})
}

func (a *App) aiHistorySidebar(c *ui.Context, width float32) {
	ui.Column(c.Key("ai-history-sidebar")).Width(width).Shrink(0).FillHeight().Padding(12).Gap(10).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
		ui.Row(c).FillWidth().Gap(6).AlignItems(ui.Center).Children(func() {
			if a.control(c.Key("ai-new-chat"), "新对话", "plus", filled).Grow(1).Clicked() {
				a.startNewAIChat()
			}
			if a.control(c.Key("ai-hide-sidebar"), "收起", "sidebar", quiet).Padding(8, 8).Clicked() {
				a.ai.sidebarOpen = false
				a.ai.sidebarUserToggled = true
			}
		})

		ui.Row(c).FillWidth().Gap(6).AlignItems(ui.Center).Children(func() {
			in := a.themedTextInput(c, &a.ai.historySearch).Label("搜索历史对话").Placeholder("搜索历史对话…").Grow(1)
			if in.Submitted() {
				a.refreshAIHistoryAsync()
			}
			if a.control(c.Key("ai-history-search-btn"), "查", "search", quiet).Padding(6, 8).MinHeight(34).Clicked() {
				a.refreshAIHistoryAsync()
			}
		})

		if a.ai.historyLoading {
			ui.Row(c).Gap(6).AlignItems(ui.Center).Children(func() {
				ui.Spinner(c).Size(14, 14)
				ui.Text(c, "加载历史对话…").FontSize(12).TextColor(c.Theme().TextMuted)
			})
		}
		if a.ai.historyError != "" {
			ui.Text(c, a.ai.historyError).FontSize(12).TextColor(c.Theme().Danger)
		}

		ui.Scroll(c.Key("ai-history-list")).FillWidth().Grow(1).Children(func() {
			ui.Column(c).FillWidth().Gap(4).Children(func() {
				if !a.ai.historyLoading && len(a.ai.historyItems) == 0 {
					msg := "暂无历史对话"
					if strings.TrimSpace(a.ai.historySearch) != "" {
						msg = "没有匹配的对话"
					}
					ui.Text(c, msg).FontSize(12).TextColor(c.Theme().TextMuted).Padding(10, 6)
				}
				for _, entry := range a.ai.historyItems {
					entry := entry
					active := entry.ID != "" && entry.ID == a.ai.conversationID
					title := strings.TrimSpace(entry.Title)
					if title == "" {
						title = "未命名对话"
					}
					bg := ui.Transparent
					fg := c.Theme().Text
					if active {
						bg = accentSurface(c)
						fg = c.Theme().Accent
					}
					ui.Row(c.Key("ai-hist-"+entry.ID)).FillWidth().Padding(6, 8).Gap(4).
						Background(bg).Radius(8).AlignItems(ui.Center).Children(func() {
						btn := ui.ButtonBase(c.Key("ai-hist-open-"+entry.ID)).Label("打开对话 "+title).
							Column().Grow(1).MinWidth(0).Gap(2).Padding(2, 4).Radius(6).TextColor(fg)
						if !active && btn.Hovered() {
							btn.Background(c.Theme().SurfaceHover)
						}
						btn.Children(func() {
							streaming := a.isAIConversationStreaming(entry.ID)
							ui.Row(c).FillWidth().Gap(6).AlignItems(ui.Center).Children(func() {
								if streaming {
									ui.Spinner(c).Size(12, 12)
								}
								t := ui.Text(c, title).FontSize(a.textSize(c, 13)).Grow(1).MinWidth(0).MaxLines(1).Ellipsis("…")
								if active {
									t.Bold()
								}
							})
							if streaming {
								ui.Text(c, "生成中…").FontSize(11).TextColor(c.Theme().Accent).SingleLine()
							} else if entry.UpdatedAt > 0 {
								ts := time.UnixMilli(entry.UpdatedAt).Format("01-02 15:04")
								ui.Text(c, ts).FontSize(11).TextColor(c.Theme().TextMuted).SingleLine()
							}
						})
						if btn.Clicked() {
							a.loadAIConversationByID(entry.ID)
						}
						del := ui.ButtonBase(c.Key("ai-hist-del-"+entry.ID)).Label("删除对话 "+title).
							Row().Center().Size(28, 28).Radius(6).TextColor(c.Theme().TextMuted)
						if del.Hovered() {
							del.Background(c.Theme().SurfaceHover).TextColor(c.Theme().Danger)
						}
						del.Children(func() { ui.Icon(c, icons["trash"]).Size(14, 14) })
						if del.Clicked() {
							id := entry.ID
							a.confirm = &confirmation{
								text: "删除历史对话「" + title + "」？",
								run: func() {
									a.cancelAIStreamByID(id)
									a.run("删除历史对话", func(ctx context.Context) (func(), error) {
										err := a.Core.DeleteAIConversation(ctx, id)
										return func() {
											if a.ai.conversationID == id {
												a.startNewAIChat()
											}
											a.refreshAIHistoryAsync()
										}, err
									})
								},
							}
						}
					})
				}
			})
		})

		ui.Divider(c)
		ui.Row(c).FillWidth().Wrap().Gap(4).AlignItems(ui.Center).Children(func() {
			if a.control(c.Key("ai-side-memory"), "记忆偏好", "star", quiet).Padding(6, 8).MinHeight(32).Clicked() {
				a.navigate(Route{Page: "ai-memory"}, true)
			}
			if a.control(c.Key("ai-side-settings"), "模型设置", "settings", quiet).Padding(6, 8).MinHeight(32).Clicked() {
				a.navigate(Route{Page: "ai-settings"}, true)
			}
			if len(a.ai.historyItems) > 0 {
				if a.control(c.Key("ai-side-clear"), "清空", "trash", destructive).Padding(6, 8).MinHeight(32).Clicked() {
					gen := a.Core.SessionInfo().Generation
					a.confirm = &confirmation{
						text: "清空当前账号的所有 AI 历史对话？已保存的 API Key 不受影响。",
						run: func() {
							a.run("清空历史对话", func(ctx context.Context) (func(), error) {
								err := a.Core.ClearAIConversations(ctx, gen)
								return func() {
									a.startNewAIChat()
									a.refreshAIHistoryAsync()
									a.notice("已清空 AI 历史对话")
								}, err
							})
						},
					}
				}
			}
		})
	})
}

func (a *App) aiChatStage(c *ui.Context, sidebarVisible bool) {
	ui.Column(c.Key("ai-chat-stage")).Grow(1).MinWidth(0).FillHeight().Gap(10).Children(func() {
		// Compact top utility strip inside AI stage
		ui.Row(c).FillWidth().Wrap().Gap(8).AlignItems(ui.Center).Children(func() {
			if !sidebarVisible {
				if a.control(c.Key("ai-open-sidebar"), "历史对话", "sidebar", quiet).Clicked() {
					a.ai.sidebarOpen = true
					a.ai.sidebarUserToggled = true
					a.refreshAIHistoryAsync()
				}
				if a.control(c.Key("ai-top-new"), "新对话", "plus", quiet).Clicked() {
					a.startNewAIChat()
				}
			}
			heading := "北邮人 AI 助手"
			if a.ai.conversationID != "" {
				for _, item := range a.ai.historyItems {
					if item.ID == a.ai.conversationID && strings.TrimSpace(item.Title) != "" {
						heading = item.Title
						break
					}
				}
			}
			ui.Text(c, heading).FontSize(a.textSize(c, 15)).Bold().Grow(1).MinWidth(0).MaxLines(1).Ellipsis("…")
			if a.control(c.Key("ai-top-memory"), "记忆与偏好", "star", quiet).Clicked() {
				a.navigate(Route{Page: "ai-memory"}, true)
			}
			if a.control(c.Key("ai-top-settings"), "模型与 API Key", "settings", quiet).Clicked() {
				a.navigate(Route{Page: "ai-settings"}, true)
			}
		})

		if a.ai.chatError != "" {
			ui.Row(c).FillWidth().Padding(8, 12).Gap(8).AlignItems(ui.Center).
				Background(c.Theme().Surface.Mix(c.Theme().Danger, .12)).Radius(10).Children(func() {
				ui.Icon(c, icons["alert"]).Size(16, 16).TextColor(c.Theme().Danger).Shrink(0)
				ui.Text(c, a.ai.chatError).FontSize(12).TextColor(c.Theme().Danger).Grow(1)
			})
		}

		// Scrollable messages list (follows bottom while streaming unless user scrolled up)
		if a.ai.chatScrollPending {
			a.ai.chatScroll.Y = math.MaxFloat32
			a.ai.chatScrollPending = false
			a.ai.chatStickBottom = true
		} else {
			if a.ai.chatScroll.MaxY > 0 {
				if a.ai.chatScroll.Y < a.ai.chatScroll.MaxY-48 {
					a.ai.chatStickBottom = false
				} else if a.ai.chatScroll.Y >= a.ai.chatScroll.MaxY-24 {
					a.ai.chatStickBottom = true
				}
			}
			if a.ai.streaming && a.ai.chatStickBottom {
				a.ai.chatScroll.Y = math.MaxFloat32
			}
		}
		if a.ai.streaming {
			c.After(120 * time.Millisecond)
		}
		ui.Scroll(c.Key("ai-chat-messages")).FillWidth().Grow(1).TrackScroll(&a.ai.chatScroll).Children(func() {
			ui.Column(c).FillWidth().Gap(12).Padding(2, 4).Children(func() {
				if !a.ai.settings.Configured && len(a.ai.messages) == 0 {
					a.aiUnconfiguredCard(c)
				} else if len(a.ai.messages) == 0 {
					a.aiWelcomeCard(c)
				}
				for idx, msg := range a.ai.messages {
					msg := msg
					if msg.Role == "user" {
						a.aiUserBubble(c, msg)
					} else {
						var prevQuote *application.AIQuote
						if idx > 0 && a.ai.messages[idx-1].Role == "user" {
							prevQuote = a.ai.messages[idx-1].Quote
						}
						linkCtx := buildAILinkContext(prevQuote, msg.Citations)
						a.aiAssistantBubble(c, msg, linkCtx)
					}
				}
			})
		})

		// DeepSeek-style bottom composer
		a.aiComposerCard(c)
	})
}

func (a *App) aiUnconfiguredCard(c *ui.Context) {
	ui.Column(c.Key("ai-unconfigured")).FillWidth().Padding(24).Gap(10).AlignItems(ui.Center).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
		ui.Column(c).Size(48, 48).Center().Background(accentSurface(c)).Radius(24).Children(func() {
			ui.Icon(c, icons["robot"]).Size(24, 24).TextColor(c.Theme().Accent)
		})
		ui.Text(c, "AI 问答尚未配置").FontSize(a.textSize(c, 17)).Bold()
		ui.Text(c, "在设置中填写 Kimi、GLM 或 DeepSeek 的 API Key 后，即可查询论坛实时流量、检索帖子/收藏/阅读历史、引用楼层或用户提问及站外联网搜索。").
			FontSize(a.textSize(c, 13)).TextColor(c.Theme().TextMuted).MaxWidth(520)
		if a.control(c.Key("ai-go-settings"), "前往配置 API Key", "settings", filled).Clicked() {
			a.navigate(Route{Page: "ai-settings"}, true)
		}
	})
}

func (a *App) aiWelcomeCard(c *ui.Context) {
	ui.Column(c.Key("ai-welcome")).FillWidth().Padding(18).Gap(12).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
		ui.Row(c).Gap(10).AlignItems(ui.Center).Children(func() {
			ui.Column(c).Size(36, 36).Center().Background(accentSurface(c)).Radius(18).Children(func() {
				ui.Icon(c, icons["robot"]).Size(18, 18).TextColor(c.Theme().Accent)
			})
			ui.Column(c).Grow(1).Gap(2).Children(func() {
				ui.Text(c, "北邮人 AI 助手").FontSize(a.textSize(c, 15)).Bold()
				sub := "可查论坛实时版面流量、十大热帖、收藏与阅读历史，也支持站外联网搜索"
				if a.ai.pendingQuote != nil {
					if a.ai.pendingQuote.Kind == "user" {
						sub = "已引用该用户资料，可直接提问或查询其历史发帖"
					} else {
						sub = "已引用帖子楼层内容，可直接追问、总结或核实背景"
					}
				}
				ui.Text(c, sub).FontSize(a.textSize(c, 12)).TextColor(c.Theme().TextMuted)
			})
		})
		var suggestions []string
		if a.ai.pendingQuote != nil && a.ai.pendingQuote.Kind == "user" {
			suggestions = []string{
				"总结这位用户最近在论坛关注哪些话题？",
				"帮我查一下这位用户的历史发帖记录",
			}
		} else if a.ai.pendingQuote != nil {
			suggestions = []string{
				"总结这个楼层的核心观点并结合上下文分析",
				"这层楼提到的内容有哪些值得注意的细节？",
			}
		} else {
			suggestions = []string{
				"今天北邮人十大都在讨论什么？",
				"现在哪些版面最活跃、流量最高？",
				"帮我查一下最近收藏和看过的帖子",
			}
		}
		ui.Row(c).FillWidth().Wrap().Gap(8).Children(func() {
			for i, prompt := range suggestions {
				prompt := prompt
				if a.control(c.Key(fmt.Sprintf("ai-suggest-%d", i)), prompt, "search", quiet).
					Border(1, c.Theme().Border).Clicked() {
					a.sendAIQuestion(prompt)
				}
			}
		})
	})
}

func (a *App) aiUserBubble(c *ui.Context, msg aiUIMessage) {
	ui.Row(c.Key("ai-msg-"+msg.ID)).FillWidth().Children(func() {
		ui.Spacer(c)
		ui.Column(c).MaxWidth(680).Padding(12, 14).Gap(6).
			Background(accentSurface(c)).Border(1, c.Theme().Border).Radius(14).Children(func() {
			if msg.Quote != nil {
				a.aiQuoteBox(c, "msg-quote-"+msg.ID, msg.Quote, nil)
			}
			ui.Text(c, msg.Content).FontSize(a.textSize(c, 14)).Selectable()
		})
	})
}

func (a *App) aiQuoteBox(c *ui.Context, key string, q *application.AIQuote, onClear func()) {
	header := fmt.Sprintf("引用 #%d %s · %s", q.Position, fallbackText(q.Author, "匿名"), q.ThreadTitle)
	if q.Kind == "user" {
		uid := ""
		if q.UserID != "" && q.UserID != q.Author {
			uid = " (" + q.UserID + ")"
		}
		header = "引用用户：" + fallbackText(q.Author, q.UserID) + uid
	}
	snippet := strings.ReplaceAll(strings.TrimSpace(q.Content), "\n", " ")
	ui.Row(c.Key(key)).FillWidth().Padding(8, 10).Gap(8).AlignItems(ui.Center).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(10).Children(func() {
		btn := ui.ButtonBase(c.Key(key+"-open")).Label(header).Column().Grow(1).MinWidth(0).Gap(2).Padding(0).Radius(6)
		btn.Children(func() {
			ui.Text(c, header).FontSize(12).Bold().TextColor(c.Theme().Accent).MaxLines(1).Ellipsis("…")
			if snippet != "" {
				ui.Text(c, snippet).FontSize(12).TextColor(c.Theme().TextMuted).MaxLines(2).Ellipsis("…")
			}
		})
		if btn.Clicked() {
			if q.Kind == "user" && q.UserID != "" {
				a.navigate(Route{Page: "user", Name: q.UserID}, true)
			} else if q.Board != "" && q.ThreadID != "" {
				page := 1
				if q.Position > 0 {
					page = (q.Position-1)/30 + 1
				}
				a.navigate(Route{Page: "thread", Name: q.Board, ID: q.ThreadID, Sub: q.FloorID, Number: page}, true)
			}
		}
		if onClear != nil {
			if a.control(c.Key(key+"-clear"), "取消引用", "close", quiet).Padding(4, 8).MinHeight(28).Clicked() {
				onClear()
			}
		}
	})
}

func (a *App) aiAssistantBubble(c *ui.Context, msg aiUIMessage, linkCtx aiLinkContext) {
	ui.Column(c.Key("ai-msg-"+msg.ID)).FillWidth().Padding(14, 16).Gap(10).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
		// Non-flickering collapsed tools progress bar
		if len(msg.Tools) > 0 {
			expanded := a.ai.expandedTools[msg.ID]
			doneCount := 0
			var runningTool *aiUITool
			for i := range msg.Tools {
				if msg.Tools[i].Running {
					runningTool = &msg.Tools[i]
				} else {
					doneCount++
				}
			}
			ui.Column(c.Key("ai-tools-"+msg.ID)).FillWidth().Padding(8, 10).Gap(6).
				Background(c.Theme().Background).Radius(8).Children(func() {
				hdr := ui.ButtonBase(c.Key("ai-tools-toggle-"+msg.ID)).Label("展开工具检索详情").
					Row().FillWidth().AlignItems(ui.Center).Gap(8).Padding(0).Radius(6)
				hdr.Children(func() {
					if runningTool != nil {
						ui.Spinner(c).Size(14, 14)
						ui.Text(c, fmt.Sprintf("检索中（%d/%d）：%s", doneCount, len(msg.Tools), runningTool.Label)).
							FontSize(12).TextColor(c.Theme().Accent).Grow(1).MaxLines(1).Ellipsis("…")
					} else {
						ui.Icon(c, icons["check"]).Size(14, 14).TextColor(c.Theme().Success).Shrink(0)
						ui.Text(c, fmt.Sprintf("已完成 %d 步工具检索", len(msg.Tools))).
							FontSize(12).TextColor(c.Theme().TextMuted).Grow(1).MaxLines(1).Ellipsis("…")
					}
					toggleLabel := "详情"
					if expanded {
						toggleLabel = "收起"
					}
					ui.Text(c, toggleLabel).FontSize(11).TextColor(c.Theme().TextMuted)
				})
				if hdr.Clicked() {
					a.ai.expandedTools[msg.ID] = !expanded
				}
				if expanded {
					for _, t := range msg.Tools {
						status := "完成"
						color := c.Theme().TextMuted
						if t.Running {
							status = "进行中…"
							color = c.Theme().Accent
						} else if t.Failed {
							status = "失败：" + t.Summary
							color = c.Theme().Danger
						} else if t.Summary != "" {
							status = t.Summary
						}
						ui.Text(c, "• "+t.Label+" — "+status).FontSize(12).TextColor(color)
					}
				}
			})
		}

		// Markdown body or thinking spinner
		if strings.TrimSpace(msg.Content) != "" {
			a.renderAIMarkdown(c, msg.ID, msg.Content, linkCtx)
			if msg.Streaming {
				ui.Row(c).Gap(6).AlignItems(ui.Center).Children(func() {
					ui.Spinner(c).Size(12, 12)
					ui.Text(c, "正在流式输出…").FontSize(11).TextColor(c.Theme().TextMuted)
				})
			}
		} else if msg.Streaming {
			ui.Row(c).Gap(8).AlignItems(ui.Center).Children(func() {
				ui.Spinner(c).Size(16, 16)
				ui.Text(c, "思考中…").FontSize(13).TextColor(c.Theme().TextMuted)
			})
		}

		if msg.Error != "" {
			ui.Row(c).FillWidth().Padding(8, 10).Gap(8).AlignItems(ui.Center).
				Background(c.Theme().Surface.Mix(c.Theme().Danger, .12)).Radius(8).Children(func() {
				ui.Icon(c, icons["alert"]).Size(16, 16).TextColor(c.Theme().Danger).Shrink(0)
				ui.Text(c, msg.Error).FontSize(12).TextColor(c.Theme().Danger).Grow(1).Selectable()
			})
		}

		// Top-2 ranked citations with fold/expand toggle
		if len(msg.Citations) > 0 {
			ranked := rankAICitations(msg.Content, msg.Citations)
			expanded := a.ai.expandedCitations[msg.ID]
			visible := ranked
			if !expanded && len(visible) > 2 {
				visible = visible[:2]
			} else if len(visible) > 12 {
				visible = visible[:12]
			}
			hiddenCount := len(ranked) - 2
			ui.Row(c).FillWidth().Wrap().Gap(6).Children(func() {
				for i, cite := range visible {
					cite := cite
					kindLabel := "网页"
					switch cite.Kind {
					case "floor":
						kindLabel = "楼层"
					case "thread":
						kindLabel = "帖子"
					case "user":
						kindLabel = "用户"
					case "board":
						kindLabel = "版面"
					}
					title := strings.TrimSpace(cite.Title)
					if title == "" {
						title = cite.URL
					}
					if r := []rune(title); len(r) > 32 {
						title = string(r[:32]) + "…"
					}
					if a.control(c.Key(fmt.Sprintf("ai-cite-%s-%d", msg.ID, i)), "["+kindLabel+"] "+title, "link", tonal).
						Padding(4, 10).MinHeight(30).Clicked() {
						a.openAICitation(cite)
					}
				}
				if hiddenCount > 0 {
					label := fmt.Sprintf("+%d 更多引用", hiddenCount)
					if expanded {
						label = "收起引用"
					}
					if a.control(c.Key("ai-cite-more-"+msg.ID), label, "", quiet).
						Border(1, c.Theme().Border).Padding(4, 10).MinHeight(30).Clicked() {
						a.ai.expandedCitations[msg.ID] = !expanded
					}
				}
			})
		}

		if !msg.Streaming && strings.TrimSpace(msg.Content) != "" && a.device != nil {
			ui.Row(c).FillWidth().Justify(ui.End).Children(func() {
				body := msg.Content
				if a.control(c.Key("ai-copy-"+msg.ID), "复制回答", "copy", quiet).Padding(4, 10).MinHeight(30).Clicked() {
					a.run("复制回答", func(ctx context.Context) (func(), error) {
						return func() { a.notice("已复制 AI 回答") }, a.device.Copy(body)
					})
				}
			})
		}
	})
}

func (a *App) aiComposerCard(c *ui.Context) {
	ui.Column(c.Key("ai-composer")).FillWidth().Padding(12).Gap(8).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
		if a.ai.pendingQuote != nil {
			a.aiQuoteBox(c, "ai-pending-quote", a.ai.pendingQuote, func() {
				a.ai.pendingQuote = nil
			})
		}
		placeholder := "向 AI 提问…"
		if !a.ai.settings.Configured {
			placeholder = "请先配置 API Key"
		} else if a.ai.pendingQuote != nil {
			placeholder = "针对引用内容提问…"
		}
		a.themedTextArea(c, &a.ai.input).Label("AI 提问输入框").Placeholder(placeholder).
			FillWidth().MinHeight(54).MaxHeight(140).Disabled(a.ai.streaming)

		ui.Row(c).FillWidth().Wrap().Gap(6).AlignItems(ui.Center).Children(func() {
			eff := a.effectiveAIProvider()
			if len(a.ai.settings.Providers) > 0 {
				for _, p := range a.ai.settings.Providers {
					p := p
					short := shortAIProviderName(p.ID, p.Name)
					tone := quiet
					if p.ID == eff.ID && p.HasKey {
						tone = selected
					}
					label := short
					if !p.HasKey {
						label = short + "（未配）"
					}
					btn := a.control(c.Key("ai-pick-"+p.ID), label, "", tone).
						Border(1, c.Theme().Border).Padding(5, 10).MinHeight(32)
					if btn.Clicked() {
						if p.HasKey {
							a.selectAIProviderAsync(p.ID)
						} else {
							a.ai.settingsDraft.selectedProvider = p.ID
							a.syncAISettingsDraft(true)
							a.navigate(Route{Page: "ai-settings"}, true)
						}
					}
				}
			} else {
				if a.control(c.Key("ai-pick-config"), "配置 Key", "settings", tonal).Padding(5, 10).MinHeight(32).Clicked() {
					a.navigate(Route{Page: "ai-settings"}, true)
				}
			}

			webOn := a.aiWebSearchEnabled()
			webTone := quiet
			if webOn {
				webTone = selected
			}
			if a.control(c.Key("ai-web-toggle"), "联网搜索", "globe", webTone).
				Border(1, c.Theme().Border).Padding(5, 10).MinHeight(32).Clicked() {
				next := !webOn
				a.ai.webSearchOverride = &next
			}

			ui.Spacer(c)

			if a.ai.streaming {
				if a.control(c.Key("ai-stop"), "停止生成", "stop", negative).Clicked() {
					a.cancelAIStream()
				}
			} else {
				if a.control(c.Key("ai-send"), "发送提问", "send", filled).
					Disabled(strings.TrimSpace(a.ai.input) == "").Clicked() {
					a.sendAIQuestion(a.ai.input)
				}
			}
		})
	})
}

func fallbackText(primary, fallback string) string {
	if strings.TrimSpace(primary) != "" {
		return primary
	}
	return fallback
}
