package desktop

import (
	"context"
	"fmt"
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/egoist/mygo/ui"
)

func (a *App) aiMemoryView(c *ui.Context) {
	if !a.ai.memoryLoaded && !a.ai.memoryLoading {
		a.loadAIMemoryAsync()
	}
	d := &a.ai.memoryDraft
	state := a.ai.memoryState

	ui.Scroll(c.Key("ai-memory-scroll")).FillWidth().Grow(1).Children(func() {
		ui.Column(c).FillWidth().Gap(12).Padding(0, 0, 72, 0).Children(func() {
			if a.ai.memoryLoading {
				ui.Row(c).Gap(8).AlignItems(ui.Center).Children(func() {
					ui.Spinner(c).Size(16, 16)
					ui.Text(c, "正在加载记忆与偏好…").FontSize(12).TextColor(c.Theme().TextMuted)
				})
			}
			if a.ai.memoryError != "" {
				ui.Text(c, a.ai.memoryError).FontSize(12).TextColor(c.Theme().Danger)
			}

			// User preferences & memory switches card
			ui.Column(c).FillWidth().Padding(16).Gap(12).
				Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
				ui.Text(c, "回答偏好与个性化设置").FontSize(16).Bold()
				ui.Text(c, "按当前论坛账号隔离保存，每次向 AI 提问时都会自动参考这里的偏好与长期记忆。").
					FontSize(12).TextColor(c.Theme().TextMuted)

				ui.Text(c, "回答详略").FontSize(13).Bold()
				ui.Row(c).FillWidth().Wrap().Gap(8).Children(func() {
					for _, opt := range []struct{ id, label string }{
						{"concise", "简明扼要"},
						{"balanced", "适中均衡"},
						{"detailed", "详细展开"},
					} {
						opt := opt
						tone := quiet
						if d.replyStyle == opt.id {
							tone = selected
						}
						if a.control(c.Key("ai-pref-style-"+opt.id), opt.label, "", tone).
							Border(1, c.Theme().Border).Disabled(a.busy).Clicked() {
							d.replyStyle = opt.id
						}
					}
				})

				ui.Text(c, "沟通语气").FontSize(13).Bold()
				ui.Row(c).FillWidth().Wrap().Gap(8).Children(func() {
					for _, opt := range []struct{ id, label string }{
						{"friendly", "自然友好"},
						{"neutral", "客观中立"},
						{"academic", "严谨学术"},
					} {
						opt := opt
						tone := quiet
						if d.tone == opt.id {
							tone = selected
						}
						if a.control(c.Key("ai-pref-tone-"+opt.id), opt.label, "", tone).
							Border(1, c.Theme().Border).Disabled(a.busy).Clicked() {
							d.tone = opt.id
						}
					}
				})

				a.themedTextInput(c, &d.preferredBoards).Label("常关注版面（逗号或空格分隔）").
					Placeholder("如：JobInfo, Talking, Python").FillWidth().Disabled(a.busy)

				a.themedTextArea(c, &d.customInstructions).Label("自定义固定要求（可选）").
					Placeholder("例如：优先给出结论与原帖链接，涉及招聘信息注明薪资与地点").
					FillWidth().MinHeight(72).MaxHeight(140).Disabled(a.busy)

				ui.Divider(c)
				ui.Checkbox(c, &d.autoMemory, "自动长期记忆（允许 AI 在对话中自动记住专业、关注方向与偏好）").Disabled(a.busy)
				ui.Checkbox(c, &d.useHistoryMemory, fmt.Sprintf("跨对话历史记忆（开启新对话时关联近期历史脉络，当前已记录 %d 条历史对话）", state.HistoryMemoryCount)).Disabled(a.busy)

				ui.Row(c).Gap(8).Children(func() {
					if a.control(c.Key("ai-memory-save-prefs"), "保存偏好设置", "check", filled).
						Disabled(a.busy || !d.hydrated).Clicked() {
						autoMem := d.autoMemory
						histMem := d.useHistoryMemory
						prefs := application.AIUserPreferences{
							ReplyStyle:         d.replyStyle,
							Tone:               d.tone,
							PreferredBoards:    splitBoardPreferenceList(d.preferredBoards),
							CustomInstructions: strings.TrimSpace(d.customInstructions),
							AutoMemory:         &autoMem,
							UseHistoryMemory:   &histMem,
						}
						a.run("保存 AI 偏好", func(ctx context.Context) (func(), error) {
							updated, err := a.Core.SaveAIPreferences(ctx, prefs)
							return func() {
								a.applyAIMemoryState(updated)
								a.notice("已保存 AI 偏好设置")
							}, err
						})
					}
				})
			})

			// Long-term memory list & add form
			ui.Column(c).FillWidth().Padding(16).Gap(10).
				Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
				ui.Row(c).FillWidth().AlignItems(ui.Center).Children(func() {
					ui.Column(c).Grow(1).Gap(2).Children(func() {
						ui.Textf(c, "长期记忆库（%d）", len(state.Entries)).FontSize(16).Bold()
						ui.Text(c, "可手动补充，也可由 AI 在对话中自动记录，随时删除。").
							FontSize(12).TextColor(c.Theme().TextMuted)
					})
					if len(state.Entries) > 0 {
						if a.control(c.Key("ai-memory-clear"), "清空长期记忆", "trash", destructive).Disabled(a.busy).Clicked() {
							gen := a.Core.SessionInfo().Generation
							a.confirm = &confirmation{
								text: "清空当前账号的所有长期记忆条目？（回答风格与偏好设置会保留）",
								run: func() {
									a.run("清空长期记忆", func(ctx context.Context) (func(), error) {
										updated, err := a.Core.ClearAIMemory(ctx, gen)
										return func() {
											a.applyAIMemoryState(updated)
											a.notice("已清空长期记忆")
										}, err
									})
								},
							}
						}
					}
				})

				ui.Row(c).FillWidth().Wrap().Gap(6).Children(func() {
					for _, cat := range []struct{ id, label string }{
						{"preference", "偏好"},
						{"interest", "关注方向"},
						{"fact", "个人信息"},
						{"context", "长期背景"},
					} {
						cat := cat
						tone := quiet
						if d.newCategory == cat.id {
							tone = selected
						}
						if a.control(c.Key("ai-mem-cat-"+cat.id), cat.label, "", tone).
							Border(1, c.Theme().Border).Padding(4, 10).MinHeight(30).Clicked() {
							d.newCategory = cat.id
						}
					}
				})

				ui.Row(c).FillWidth().Gap(8).AlignItems(ui.End).Children(func() {
					in := a.themedTextInput(c, &d.newContent).Label("添加一条长期记忆").
						Placeholder("例如：我是研二学生，重点关注后端/AI 岗位校招").Grow(1).Disabled(a.busy)
					submit := func() {
						content := strings.TrimSpace(d.newContent)
						if content == "" || a.busy {
							return
						}
						cat := d.newCategory
						a.run("添加长期记忆", func(ctx context.Context) (func(), error) {
							updated, err := a.Core.AddAIMemory(ctx, cat, content, "manual")
							return func() {
								d.newContent = ""
								a.applyAIMemoryState(updated)
								a.notice("已添加到长期记忆")
							}, err
						})
					}
					if in.Submitted() {
						submit()
					}
					if a.control(c.Key("ai-memory-add"), "添加记忆", "plus", filled).
						Disabled(a.busy || strings.TrimSpace(d.newContent) == "").Clicked() {
						submit()
					}
				})

				if len(state.Entries) == 0 && !a.ai.memoryLoading {
					ui.Text(c, "暂无保存的长期记忆。").FontSize(12).TextColor(c.Theme().TextMuted).Padding(4, 0)
				} else {
					for _, entry := range state.Entries {
						entry := entry
						catLabel := "信息"
						switch entry.Category {
						case "preference":
							catLabel = "偏好"
						case "interest":
							catLabel = "关注"
						case "context":
							catLabel = "背景"
						}
						srcLabel := "手动添加"
						if entry.Source == "ai" {
							srcLabel = "AI 记录"
						}
						ui.Row(c.Key("ai-mem-item-"+entry.ID)).FillWidth().Padding(10, 12).Gap(10).AlignItems(ui.Center).
							Background(c.Theme().Background).Border(1, c.Theme().Border).Radius(10).Children(func() {
							ui.Column(c).Grow(1).MinWidth(0).Gap(2).Children(func() {
								ui.Text(c, catLabel+" · "+srcLabel).FontSize(11).Bold().TextColor(c.Theme().Accent)
								ui.Text(c, entry.Content).FontSize(a.textSize(c, 13)).FillWidth().Selectable()
							})
							if a.control(c.Key("ai-mem-del-"+entry.ID), "删除记忆", "trash", destructive).
								Padding(4, 8).MinHeight(30).Disabled(a.busy).Clicked() {
								id := entry.ID
								text := entry.Content
								a.confirm = &confirmation{
									text: "删除长期记忆「" + text + "」？",
									run: func() {
										a.run("删除记忆", func(ctx context.Context) (func(), error) {
											updated, err := a.Core.DeleteAIMemory(ctx, id)
											return func() {
												a.applyAIMemoryState(updated)
												a.notice("已删除该条记忆")
											}, err
										})
									},
								}
							}
						})
					}
				}
			})
		})
	})
}

func splitBoardPreferenceList(raw string) []string {
	fields := strings.FieldsFunc(raw, func(r rune) bool {
		return r == ',' || r == '，' || r == ' ' || r == '\t' || r == '\n' || r == ';' || r == '；'
	})
	seen := make(map[string]bool, len(fields))
	var out []string
	for _, f := range fields {
		t := strings.TrimSpace(f)
		if t == "" {
			continue
		}
		k := strings.ToLower(t)
		if seen[k] {
			continue
		}
		seen[k] = true
		out = append(out, t)
	}
	return out
}
