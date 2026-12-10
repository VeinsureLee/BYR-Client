package desktop

import (
	"context"
	"fmt"
	"strconv"
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/appearance"
	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/VeinsureLee/BYR-Client/core/local"
	"github.com/VeinsureLee/BYR-Client/core/resources/fonts"
	"github.com/egoist/mygo/ui"
)

type profileField struct {
	label string
	value string
}

func userProfileFields(u forum.User) []profileField {
	fields := []profileField{
		{label: "在线状态", value: profileFlag(bool(u.IsOnline), "在线", "离线")},
		{label: "注册状态", value: profileFlag(bool(u.IsRegister), "已注册", "未注册")},
		{label: "生命力", value: string(u.Life)},
		{label: "性别", value: u.Gender},
		{label: "星座", value: u.Astro},
		{label: "主页", value: u.HomePage},
		{label: "QQ", value: string(u.QQ)},
		{label: "MSN", value: u.MSN},
	}
	if !bool(u.IsHide) {
		fields = append(fields,
			profileField{label: "上次登录时间", value: formatTime(u.LastLoginTime)},
			profileField{label: "最后登录 IP", value: u.LastLoginIP},
		)
	}
	fields = append(fields,
		profileField{label: "关注数", value: fmt.Sprintf("%d", u.FollowNum)},
		profileField{label: "粉丝数", value: fmt.Sprintf("%d", u.FansNum)},
		profileField{label: "是否已关注", value: profileFlag(bool(u.IsFollow), "是", "否")},
		profileField{label: "是否为粉丝", value: profileFlag(bool(u.IsFan), "是", "否")},
		profileField{label: "发帖数", value: fmt.Sprintf("%d", u.PostCount)},
		profileField{label: "积分", value: fmt.Sprintf("%d", u.Score)},
		profileField{label: "等级", value: string(u.Level)},
	)
	return fields
}

func profileFlag(value bool, yes, no string) string {
	if value {
		return yes
	}
	return no
}

func (a *App) profileRow(c *ui.Context, field profileField) {
	if strings.TrimSpace(field.label) == "" || strings.TrimSpace(field.value) == "" {
		return
	}
	ui.Row(c).FillWidth().Gap(10).AlignItems(ui.Center).Children(func() {
		ui.Text(c, field.label).FontSize(a.textSize(c, 12)).TextColor(c.Theme().TextMuted).MinWidth(100).MaxWidth(120)
		ui.Text(c, field.value).Grow(1).MinWidth(0).MaxLines(2).Ellipsis("…").TextAlign(ui.End)
	})
}

func (a *App) profileScrollState(key string) *ui.ScrollState {
	if a.homeScrolls == nil {
		a.homeScrolls = make(map[string]*ui.ScrollState)
	}
	fullKey := "profile:" + key
	state := a.homeScrolls[fullKey]
	if state == nil {
		state = &ui.ScrollState{}
		a.homeScrolls[fullKey] = state
	}
	return state
}

func (a *App) userView(c *ui.Context) {
	u := a.user
	scrollKey := string(u.ID)
	if a.route.Page == "self" || scrollKey == "" {
		scrollKey = "__self__"
	}
	ui.Scroll(c.Key("profile-scroll-"+scrollKey)).FillWidth().Grow(1).TrackScroll(a.profileScrollState(scrollKey)).Children(func() {
		ui.Column(c).FillWidth().Gap(12).Children(func() {
			ui.Column(c).FillWidth().Padding(18).Gap(12).
				Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
				ui.Row(c).FillWidth().Gap(14).AlignItems(ui.Start).Children(func() {
					a.avatar(c, u, 72)
					ui.Column(c).Grow(1).MinWidth(0).Gap(5).Children(func() {
						ui.Text(c, u.DisplayName()).FontSize(a.textSize(c, 22)).Bold()
						meta := []string{}
						if u.ID != "" {
							meta = append(meta, "ID "+string(u.ID))
						}
						if len(meta) > 0 {
							ui.Text(c, strings.Join(meta, " · ")).FontSize(a.textSize(c, 12)).TextColor(c.Theme().TextMuted)
						}
						ui.Row(c).Wrap().Gap(6).Children(func() {
							badge(c, fmt.Sprintf("发帖 %d", u.PostCount), c.Theme().Accent)
							if u.Score != 0 {
								badge(c, fmt.Sprintf("积分 %d", u.Score), c.Theme().Success)
							}
							if u.Level != "" {
								badge(c, "等级 "+string(u.Level), c.Theme().Warning)
							}
							if bool(u.IsOnline) {
								badge(c, "在线", c.Theme().Success)
							}
						})
					})
				})
				for _, field := range userProfileFields(u) {
					a.profileRow(c, field)
				}
				ui.Divider(c)
				ui.Row(c).FillWidth().Wrap().Gap(6).Children(func() {
					if a.route.Page == "self" {
						for _, item := range []struct {
							page        Page
							label, icon string
						}{
							{"favorites", "我的收藏", "star"},
							{"history", "阅读历史", "clock"},
							{"blacklist", "黑名单", "user"},
							{"accounts", "账号管理", "user"},
							{"contacts", "私信", "mail"},
							{"settings", "设置", "settings"},
						} {
							item := item
							if a.control(c, item.label, item.icon, quiet).Clicked() {
								a.navigate(Route{Page: item.page}, true)
							}
						}
						ui.Spacer(c)
						a.action(c, "退出登录", "back", destructive, a.logout)
					} else {
						if !u.Anonymous() && u.ID != "" {
							a.action(c, "发私信", "send", filled, func() {
								a.navigate(Route{Page: "chat", Name: string(u.ID)}, true)
							})
							a.action(c, "问 AI", "robot", tonal, func() {
								var lines []string
								for _, f := range userProfileFields(u) {
									if strings.TrimSpace(f.value) != "" {
										lines = append(lines, f.label+"："+f.value)
									}
								}
								summary := strings.Join(lines, "\n")
								if summary == "" {
									summary = "北邮人论坛用户 " + string(u.ID)
								}
								a.openAIWithQuote(application.AIQuote{
									Kind:    "user",
									UserID:  string(u.ID),
									Author:  u.DisplayName(),
									Content: summary,
								})
							})
							a.action(c, "加入黑名单", "alert", destructive, func() {
								a.confirm = &confirmation{text: "将 " + u.DisplayName() + " 加入黑名单？", run: func() {
									a.run("加入黑名单", func(ctx context.Context) (func(), error) {
										_, err := a.Core.AddBlacklist(ctx, string(u.ID))
										return func() { a.notice("已加入黑名单") }, err
									})
								}}
							})
						}
						if u.HomePage != "" {
							a.action(c, "个人主页", "link", quiet, func() {
								a.run("打开主页", func(ctx context.Context) (func(), error) { return nil, a.device.Open(u.HomePage) })
							})
						}
					}
				})
			})
			if !u.Anonymous() && u.ID != "" {
				a.userHistoryPostsSection(c, u)
			}
		})
	})
}

func (a *App) userHistoryPostsSection(c *ui.Context, u forum.User) {
	authorID := string(u.ID)
	cacheKey := authorID
	if a.route.Page == "self" {
		cacheKey = "__self__"
	}
	st := a.userPostsStateFor(cacheKey)
	totalPosts := 0
	for _, b := range st.batches {
		totalPosts += len(b.Articles)
	}

	ui.Column(c.Key("profile-posts-"+cacheKey)).FillWidth().Padding(16).Gap(10).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
		ui.Row(c).FillWidth().Wrap().Gap(8).AlignItems(ui.Center).Children(func() {
			ui.Column(c).Grow(1).MinWidth(0).Gap(2).Children(func() {
				ui.Text(c, "历史发帖").FontSize(16).Bold()
				subtitle := "按版面顺序逐个查找，单次凑满 4 篇即停，可按需继续加载"
				if st.started {
					updated := ""
					if !st.updatedAt.IsZero() {
						updated = " · 更新于 " + st.updatedAt.Format("15:04")
					}
					if st.totalBoards > 0 {
						subtitle = fmt.Sprintf("已检查 %d / %d 个版面 · 已找到 %d 篇%s", st.scanned, st.totalBoards, totalPosts, updated)
					} else {
						subtitle = "正在准备版面目录…"
					}
				}
				ui.Text(c, subtitle).FontSize(12).TextColor(c.Theme().TextMuted)
			})
			if !st.started {
				if a.control(c.Key("profile-posts-load"), "查看历史发帖", "search", filled).Clicked() {
					a.loadNextUserPostsBatch(cacheKey, authorID, false)
				}
			} else {
				if a.control(c.Key("profile-posts-refresh"), "更新历史发帖", "refresh", quiet).Disabled(st.loading).Clicked() {
					a.refreshUserPostsCache(cacheKey, authorID)
				}
			}
		})

		for _, batch := range st.batches {
			batch := batch
			boardTitle := batch.BoardDescription
			if strings.TrimSpace(boardTitle) == "" {
				boardTitle = batch.Board
			}
			header := fmt.Sprintf("%s（%s）", boardTitle, batch.Board)
			if batch.BoardTotalPages > 1 {
				header = fmt.Sprintf("%s（%s · 第 %d/%d 页）", boardTitle, batch.Board, batch.BoardPage, batch.BoardTotalPages)
			}
			ui.Column(c.Key(fmt.Sprintf("upost-batch-%s-%d", batch.Board, batch.BoardPage))).FillWidth().
				Background(c.Theme().Background).Border(1, c.Theme().Border).Radius(10).Children(func() {
				ui.Row(c).FillWidth().Padding(8, 12).AlignItems(ui.Center).Children(func() {
					textLink(c, header, func() {
						a.navigate(Route{Page: "board", Name: batch.Board}, true)
					}, a.busy)
					ui.Textf(c, "%d 篇", len(batch.Articles)).FontSize(11).TextColor(c.Theme().TextMuted)
				})
				for _, art := range batch.Articles {
					art := art
					ui.Divider(c)
					ui.Column(c.Key("upost-"+batch.Board+"-"+string(art.ID))).FillWidth().Padding(8, 12).Gap(3).Children(func() {
						title := strings.TrimSpace(art.Title)
						if title == "" {
							title = "未命名主题"
						}
						textLink(c, title, func() {
							a.openArticle(art)
						}, a.busy)
						meta := []string{}
						if t := formatTime(art.PostTime); t != "" {
							meta = append(meta, t)
						}
						meta = append(meta, fmt.Sprintf("%d 回复", art.ReplyCount))
						ui.Text(c, strings.Join(meta, " · ")).FontSize(11).TextColor(c.Theme().TextMuted)
					})
				}
			})
		}

		if st.started {
			switch {
			case st.loading:
				ui.Row(c).FillWidth().Gap(8).AlignItems(ui.Center).Children(func() {
					ui.Spinner(c).Size(16, 16)
					label := "正在顺序查找历史发帖…"
					if st.totalBoards > 0 {
						checking := st.checkingBoard
						if checking == "" {
							checking = "…"
						}
						label = fmt.Sprintf("顺序查找中（已查 %d/%d · %s）", st.scanned, st.totalBoards, checking)
					}
					ui.Text(c, label).FontSize(12).TextColor(c.Theme().TextMuted).Grow(1)
					if a.control(c.Key("profile-posts-stop"), "停止查找", "stop", quiet).Clicked() {
						if st.cancel != nil {
							st.cancel()
							st.cancel = nil
						}
						st.serial++
						st.loading = false
					}
				})
			case st.err != "":
				ui.Row(c).FillWidth().Gap(8).AlignItems(ui.Center).Children(func() {
					ui.Text(c, st.err).FontSize(12).TextColor(c.Theme().Danger).Grow(1)
					if a.control(c.Key("profile-posts-retry"), "重试", "refresh", quiet).Clicked() {
						a.loadNextUserPostsBatch(cacheKey, authorID, false)
					}
				})
			case st.hasMore:
				if a.control(c.Key("profile-posts-more"), "继续查找下一批", "search", tonal).Clicked() {
					a.loadNextUserPostsBatch(cacheKey, authorID, false)
				}
			default:
				doneMsg := fmt.Sprintf("已检查全部 %d 个版面", st.totalBoards)
				if totalPosts == 0 {
					doneMsg = fmt.Sprintf("已检查全部 %d 个版面，未找到公开历史发帖", st.totalBoards)
				}
				ui.Text(c, doneMsg).FontSize(12).TextColor(c.Theme().TextMuted)
			}
		}
	})
}
func (a *App) logout() {
	a.confirm = &confirmation{text: "退出当前账号？已保存的草稿和历史会保留。", run: func() {
		a.run("退出登录", func(ctx context.Context) (func(), error) {
			err := a.Core.Logout(ctx)
			return func() { a.resetAccountUI() }, err
		})
	}}
}
func (a *App) historyView(c *ui.Context) {
	entries := a.Core.RecentHistory()
	ui.Row(c).FillWidth().Wrap().Gap(8).AlignItems(ui.Center).Children(func() {
		ui.Column(c).Grow(1).Gap(2).Children(func() {
			ui.Text(c, "最近阅读").FontSize(a.textSize(c, 16)).Bold()
			ui.Textf(c, "保留最近 %d 条阅读记录", len(entries)).FontSize(a.textSize(c, 12)).TextColor(c.Theme().TextMuted)
		})
		a.action(c, "清空阅读历史", "trash", destructive, a.requestClearHistory)
	})
	if len(entries) == 0 {
		emptyState(c, "clock", "还没有阅读记录", "打开主题后会在这里留下最近阅读记录。")
		return
	}
	ui.Scroll(c).FillWidth().Grow(1).Children(func() {
		ui.Column(c).FillWidth().Gap(7).Children(func() {
			for _, e := range entries {
				e := e
				ui.Column(c.Key("history-"+e.Board+"-"+e.ID)).FillWidth().Padding(11, 13).Gap(4).
					Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(10).Children(func() {
					textLink(c, e.Title, func() {
						a.navigate(Route{Page: "thread", Name: e.Board, ID: e.ID}, true)
					}, a.busy)
					ui.Text(c, e.Board).FontSize(a.textSize(c, 12)).TextColor(c.Theme().TextMuted)
				})
			}
		})
	})
}
func (a *App) requestClearHistory() {
	info := a.Core.SessionInfo()
	generation := info.Generation
	clear := func() {
		if a.Core.SessionInfo().Generation != generation {
			a.retryLoad = nil
			a.fail(fmt.Errorf("账号已切换，未清空最近阅读"))
			return
		}
		a.run("清空阅读历史", func(ctx context.Context) (func(), error) {
			err := a.Core.ClearHistory(ctx, generation)
			return func() {
				a.retryLoad = nil
				a.notice("最近阅读已清空")
			}, err
		})
	}
	a.retryLoad = clear
	a.confirm = &confirmation{
		text: fmt.Sprintf("只清空当前账号 %s 的本机最近阅读记录；草稿、偏好和其他账号数据会保留。", info.Username),
		run:  clear,
	}
}

func (a *App) blacklistView(c *ui.Context) {
	ui.Column(c).FillWidth().Padding(12).Gap(8).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(12).Children(func() {
		ui.Text(c, "添加黑名单").FontSize(14).Bold()
		ui.Row(c).FillWidth().Gap(8).Children(func() {
			a.themedTextInput(c, &a.blacklistUser).Label("拉黑用户名").Placeholder("用户名").Grow(1)
			a.action(c, "添加到黑名单", "plus", filled, func() {
				id := strings.TrimSpace(a.blacklistUser)
				if id == "" {
					return
				}
				a.run("添加黑名单", func(ctx context.Context) (func(), error) {
					_, err := a.Core.AddBlacklist(ctx, id)
					return func() { a.blacklistUser = ""; a.load() }, err
				})
			})
		})
	})
	if len(a.blacklist.Users) == 0 {
		a.emptyRequestState(c, "user", "黑名单为空", "被拉黑的用户会显示在这里。")
		return
	}
	ui.Scroll(c).FillWidth().Grow(1).Children(func() {
		ui.Column(c).FillWidth().Gap(7).Children(func() {
			for _, u := range a.blacklist.Users {
				u := u
				ui.Row(c.Key("blocked-"+string(u.ID))).FillWidth().Padding(11, 13).Gap(10).
					Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(10).
					AlignItems(ui.Center).Children(func() {
					a.avatar(c, u, 30)
					ui.Column(c).Grow(1).MinWidth(0).Gap(2).Children(func() {
						ui.Text(c, u.DisplayName()).Bold().MaxLines(1).Ellipsis("…")
						if u.ID != "" {
							ui.Text(c, string(u.ID)).FontSize(a.textSize(c, 12)).TextColor(c.Theme().TextMuted)
						}
					})
					a.action(c, "移出黑名单", "close", destructive, func() {
						a.run("移出黑名单", func(ctx context.Context) (func(), error) {
							_, err := a.Core.RemoveBlacklist(ctx, string(u.ID))
							return func() { a.load() }, err
						})
					})
				})
			}
		})
	})
	a.pager(c, a.blacklist.Pagination, a.pageNumber)
}
func (a *App) settingsView(c *ui.Context) {
	p := a.Core.Preferences()
	save := func(patch local.PreferencePatch) {
		if err := a.Core.UpdatePreferences(context.Background(), patch); err != nil {
			a.fail(err)
		}
	}
	dark := p.Theme == 2
	if p.Theme == 0 && a.SystemDark != nil {
		dark = a.SystemDark()
	}
	ui.Scroll(c).FillWidth().Grow(1).Children(func() {
		ui.Column(c).FillWidth().Gap(12).Children(func() {
			ui.Column(c).FillWidth().Padding(16).Gap(10).
				Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
				ui.Text(c, "外观").FontSize(16).Bold()
				ui.Text(c, "显示模式").FontSize(12).TextColor(c.Theme().TextMuted)
				ui.Row(c).FillWidth().Wrap().Gap(12).Children(func() {
					for i, label := range []string{"跟随系统", "浅色", "深色"} {
						if ui.Radio(c, &p.Theme, i, label).Changed() {
							theme := p.Theme
							save(local.PreferencePatch{Theme: &theme})
						}
					}
				})
				ui.Text(c, "配色").FontSize(12).TextColor(c.Theme().TextMuted)
				ui.Row(c).FillWidth().Wrap().Gap(8).Children(func() {
					for _, scheme := range appearance.Schemes() {
						scheme := scheme
						selected := p.ColorScheme == string(scheme)
						palette := appearance.Resolve(scheme, dark)
						border, background := c.Theme().Border, c.Theme().SurfaceHover
						if selected {
							border, background = c.Theme().Accent, accentSurface(c)
						}
						e := ui.ButtonBase(c.Key("appearance-scheme-"+string(scheme))).
							Label("选择配色 "+appearance.Name(scheme)).Row().AlignItems(ui.Center).
							Padding(6, 10).Gap(6).Radius(8).MinHeight(40).Selected(selected).
							Background(background).Border(1, border).TextColor(c.Theme().Text)
						e.Children(func() {
							ui.Text(c, "●").FontSize(18).Bold().TextColor(ui.Hex(appearance.Hex(palette.Accent)))
							ui.Text(c, appearance.Name(scheme)).FontSize(12).SingleLine()
							if selected {
								ui.Text(c, "✓").Bold().TextColor(c.Theme().Accent)
							}
						})
						if e.Disabled(a.busy).Clicked() {
							value := string(scheme)
							p.ColorScheme = value
							save(local.PreferencePatch{ColorScheme: &value})
						}
					}
				})
				ui.Divider(c)
				ui.Row(c).FillWidth().Wrap().Gap(8).AlignItems(ui.Center).Children(func() {
					ui.Text(c, "字号").Grow(1)
					a.action(c, "减小字号", "back", quiet, func() {
						p.FontScale -= .1
						value := p.FontScale
						save(local.PreferencePatch{FontScale: &value})
					})
					ui.Textf(c, "%.0f%%", p.FontScale*100).FontSize(13).Bold()
					a.action(c, "增大字号", "next", quiet, func() {
						p.FontScale += .1
						value := p.FontScale
						save(local.PreferencePatch{FontScale: &value})
					})
				})
			})
			ui.Column(c).FillWidth().Padding(16).Gap(10).
				Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
				ui.Text(c, "AI 助手").FontSize(16).Bold()
				aiSub := "配置 Kimi、GLM、DeepSeek 密钥与站外联网搜索"
				if a.ai.settings.Configured {
					aiSub = "已配置 · 当前默认 " + shortAIProviderName(a.ai.settings.ActiveProvider, a.ai.settings.ActiveProvider)
				}
				ui.Row(c).FillWidth().Wrap().Gap(8).AlignItems(ui.Center).Children(func() {
					ui.Column(c).Grow(1).MinWidth(0).Gap(2).Children(func() {
						ui.Text(c, "AI 模型与 API Key").FontSize(14).Bold()
						ui.Text(c, aiSub).FontSize(12).TextColor(c.Theme().TextMuted)
					})
					if a.control(c.Key("settings-ai-config"), "配置 API Key", "robot", tonal).Clicked() {
						a.navigate(Route{Page: "ai-settings"}, true)
					}
				})
				ui.Divider(c)
				ui.Row(c).FillWidth().Wrap().Gap(8).AlignItems(ui.Center).Children(func() {
					ui.Column(c).Grow(1).MinWidth(0).Gap(2).Children(func() {
						ui.Text(c, "AI 记忆与偏好").FontSize(14).Bold()
						ui.Text(c, "管理长期记忆、跨对话历史记忆与回答风格").FontSize(12).TextColor(c.Theme().TextMuted)
					})
					if a.control(c.Key("settings-ai-memory"), "管理记忆与偏好", "star", quiet).Clicked() {
						a.navigate(Route{Page: "ai-memory"}, true)
					}
				})
			})
			ui.Column(c).FillWidth().Padding(16).Gap(10).
				Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
				ui.Text(c, "网络").FontSize(16).Bold()
				if ui.Checkbox(c, &p.IPv6, "使用 IPv6 论坛地址").Changed() {
					value := p.IPv6
					save(local.PreferencePatch{IPv6: &value})
				}
				ui.Text(c, "切换后会在下一次请求生效。").FontSize(12).TextColor(c.Theme().TextMuted)
			})
			ui.Column(c).FillWidth().Padding(16).Gap(10).
				Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
				ui.Text(c, "存储与缓存").FontSize(16).Bold()
				ui.Text(c, "清除可重新获取的图片缓存和动画；不会清除已保存图片、草稿、账号或偏好。")
				ui.Row(c).FillWidth().Wrap().Gap(8).Children(func() {
					a.action(c, "清除缓存", "trash", quiet, func() {
						a.clearImages()
						a.notice("已清除缓存")
					})
					a.action(c, "清空最近阅读", "trash", destructive, a.requestClearHistory)
				})
			})
			ui.Column(c).FillWidth().Padding(16).Gap(10).
				Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
				ui.Text(c, "关于").FontSize(16).Bold()
				ui.Text(c, "BYR Client · "+a.Version).FontSize(12).TextColor(c.Theme().TextMuted)
				ui.Row(c).FillWidth().Wrap().Gap(6).Children(func() {
					label := "检查客户端更新"
					if a.checkingClientUpdate {
						label = "正在检查更新"
					}
					if a.control(c, label, "refresh", quiet).Disabled(a.checkingClientUpdate).Clicked() {
						a.checkForClientUpdate(true)
					}
					a.action(c, "查看论坛发布信息", "clock", quiet, func() {
						a.run("查询发布信息", func(ctx context.Context) (func(), error) {
							v, err := a.Core.Version(ctx, false)
							return func() {
								var text strings.Builder
								for _, version := range v.Versions {
									fmt.Fprintf(&text, "%s\n%s\n%s\n", version.Version, version.Changelog, version.URL)
								}
								a.notice(text.String())
							}, err
						})
					})
					a.action(c, "字体许可证", "message", quiet, func() { a.infoText = fonts.License })
					ui.Spacer(c)
					a.action(c, "退出登录", "back", destructive, a.logout)
				})
			})
		})
	})
}
func (a *App) voteView(c *ui.Context) {
	v := a.vote
	ui.Column(c).FillWidth().Padding(16).Gap(10).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
		ui.Row(c).FillWidth().Wrap().Gap(8).AlignItems(ui.Center).Children(func() {
			ui.Text(c, v.Title).FontSize(18).Bold().Grow(1)
			if bool(v.IsEnd) {
				badge(c, "已结束", c.Theme().Danger)
			} else {
				badge(c, "进行中", c.Theme().Success)
			}
		})
		if v.End != "" {
			ui.Text(c, "截止："+string(v.End)).FontSize(12).TextColor(c.Theme().TextMuted)
		}
		for _, option := range v.Options {
			ui.Row(c).FillWidth().Padding(8, 10).Gap(8).
				Background(c.Theme().SurfaceHover).Radius(8).Children(func() {
				ui.Radio(c, &a.choice, string(option.ID), option.Label).
					Disabled(a.busy || bool(v.IsEnd) || bool(v.IsDeleted))
				ui.Spacer(c)
				ui.Textf(c, "%d 票", option.Num).FontSize(12).TextColor(c.Theme().TextMuted)
			})
		}
		if a.primaryControl(c, "提交投票").Disabled(a.busy || a.choice == "" || bool(v.IsEnd) || bool(v.IsDeleted)).Clicked() {
			id, choice := a.route.ID, a.choice
			a.run("提交投票", func(ctx context.Context) (func(), error) {
				updated, err := a.Core.SubmitVote(ctx, id, choice)
				return func() { a.vote = updated; a.notice("投票已提交") }, err
			})
		}
	})
}
func (a *App) betView(c *ui.Context) {
	v := a.bet
	ui.Column(c).FillWidth().Padding(16).Gap(10).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
		ui.Text(c, v.Title).FontSize(18).Bold()
		if v.Description != "" {
			ui.Text(c, v.Description).FontSize(13).TextColor(c.Theme().TextMuted)
		}
		ui.Row(c).Wrap().Gap(6).Children(func() {
			if v.End != "" {
				badge(c, "截止 "+string(v.End), c.Theme().Warning)
			}
			badge(c, fmt.Sprintf("可用积分 %d", v.Score), c.Theme().Accent)
		})
		for _, item := range v.Items {
			ui.Row(c).FillWidth().Padding(8, 10).Gap(8).
				Background(c.Theme().SurfaceHover).Radius(8).Children(func() {
				ui.Radio(c, &a.choice, string(item.ID), item.Label).Disabled(a.busy)
				ui.Spacer(c)
				ui.Text(c, string(item.Percent)).FontSize(12).TextColor(c.Theme().TextMuted)
			})
		}
		ui.Row(c).FillWidth().Wrap().Gap(8).AlignItems(ui.End).Children(func() {
			a.themedTextInput(c, &a.score).Label("竞猜积分").Placeholder("积分").Width(180).Disabled(a.busy)
			if a.primaryControl(c, "提交竞猜").Disabled(a.busy || a.choice == "").Clicked() {
				id, choice := a.route.ID, a.choice
				score, err := strconv.Atoi(a.score)
				if err != nil || score <= 0 {
					a.notice("请输入大于 0 的积分")
					return
				}
				a.run("提交竞猜", func(ctx context.Context) (func(), error) {
					updated, err := a.Core.SubmitBet(ctx, id, choice, score)
					return func() { a.bet = updated; a.notice("竞猜已提交") }, err
				})
			}
		})
	})
}
