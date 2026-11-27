package desktop

import (
	"context"

	"github.com/egoist/mygo/ui"
)

const (
	workspaceGutter float32 = 24
	workspaceMax    float32 = 1520
	formMax         float32 = 640
	loginMax        float32 = 440
	readingMax      float32 = 760
)

// Context.Size is already in MyGo's effective content DIPs, including zoom.
func (a *App) workspaceWidth(limit float32) float32 {
	return max(0, min(a.windowWidth-2*workspaceGutter, limit))
}

func pageWidthLimit(page Page) float32 {
	switch page {
	case "login":
		return loginMax
	case "compose", "mail-compose", "settings", "accounts":
		return formMax
	case "thread":
		return readingMax
	default:
		return workspaceMax
	}
}

func navigationGroup(page Page) Page {
	switch page {
	case "home", "board", "thread":
		return "home"
	case "contacts", "chat", "mailbox", "mail", "mail-compose", "refers":
		return "contacts"
	case "user", "self", "history", "blacklist", "accounts", "settings":
		return "self"
	}
	return page
}

func (a *App) shell(c *ui.Context) {
	authenticated := a.Core.SessionInfo().Authenticated
	page := a.route.Page
	if !authenticated && page != "accounts" {
		page = "login"
	}
	width := a.workspaceWidth(pageWidthLimit(page))
	ui.Column(c).Fill().Children(func() {
		if authenticated {
			a.navigationView(c)
			ui.Divider(c)
			a.pageHeader(c, width)
			ui.Divider(c)
		}
		ui.Column(c.Key("page-"+string(page))).Grow(1).Width(width).AlignSelf(ui.Center).
			MinHeight(0).Padding(16, 0).Gap(14).Children(func() {
			if !authenticated {
				a.statusView(c)
				if page == "accounts" {
					a.accountsView(c)
				} else {
					a.loginView(c)
				}
				return
			}
			if a.pageError != "" {
				a.pageErrorView(c)
				return
			}
			if a.pageLoading && !a.hasLoadedThreadContent() {
				ui.Column(c).Fill().Center().Gap(16).Children(func() {
					ui.Spinner(c).Size(26, 26)
					ui.Text(c, a.message).TextColor(c.Theme().TextMuted)
				})
				return
			}
			a.page(c)
			if a.route.Page == "thread" {
				if a.hasLoadedThreadContent() {
					a.threadFeedbackSlot(c)
				}
			} else if a.message != "" || a.historyNotice != "" {
				ui.Box(c).Absolute().Bottom(56).Left(0).Right(0).Children(func() { a.statusView(c) })
			}
		})
	})
}

func (a *App) pageHeader(c *ui.Context, width float32) {
	ui.Row(c.Key("page-header")).FillWidth().Justify(ui.Center).Background(c.Theme().Surface).Children(func() {
		ui.Row(c).Width(width).Padding(8, 0).Gap(10).AlignItems(ui.Center).Children(func() {
			if len(a.back) > 0 {
				if control(c, "返回", "back", quiet).Disabled(a.busy && !a.pageLoading).Clicked() {
					a.goBack()
				}
			}
			if a.route.Page == "home" {
				a.homeHeader(c)
			} else {
				ui.Column(c).Grow(1).MinWidth(0).Gap(3).Children(func() {
					ui.Text(c, "北邮人论坛  /  "+a.breadcrumb()).FontSize(a.textSize(c, 11)).TextColor(c.Theme().TextMuted).SingleLine()
					ui.Text(c, a.title()).FontSize(a.textSize(c, 20)).FontWeight(600).MaxLines(1).Ellipsis("…")
				})
			}
			if a.route.Page != "compose" && a.route.Page != "mail-compose" {
				a.action(c, "刷新", "refresh", quiet, a.refreshCurrent)
			}
		})
	})
}

const threadFeedbackHeight float32 = 72

func (a *App) threadFeedbackSlot(c *ui.Context) {
	ui.Box(c).FillWidth().Height(threadFeedbackHeight).Children(func() {
		if a.pageLoading {
			a.threadLoadingSlot(c)
		} else if a.message != "" || a.historyNotice != "" {
			a.threadStatusView(c)
		}
	})
}

func (a *App) threadLoadingSlot(c *ui.Context) {
	ui.Row(c).Fill().Padding(8, 12).Gap(8).AlignItems(ui.Center).
		Background(c.Theme().Background).Radius(8).Children(func() {
		ui.Spinner(c).Size(16, 16)
		ui.Text(c, a.message).FontSize(a.textSize(c, 12)).TextColor(c.Theme().TextMuted)
	})
}

func (a *App) breadcrumb() string {
	switch a.route.Page {
	case "thread", "board":
		return a.route.Name
	case "compose":
		if a.editor.EditID != "" {
			return "编辑帖子"
		}
		if a.editor.ReplyID != "" {
			return "回复帖子"
		}
		return "写点什么"
	case "top":
		return "热门讨论"
	case "timeline":
		return "全部帖子 · 按时间"
	case "favorites":
		return "我的收藏"
	case "search":
		return "搜索论坛"
	default:
		return "我的社区"
	}
}

func (a *App) statusView(c *ui.Context) {
	a.renderStatusView(c, false)
}

func (a *App) threadStatusView(c *ui.Context) {
	a.renderStatusView(c, true)
}

func (a *App) renderStatusView(c *ui.Context, reserved bool) {
	message := a.message
	if message == "" {
		message = a.historyNotice
	}
	if message == "" || a.pageError != "" || a.pageLoading {
		return
	}
	color, icon := c.Theme().Success, "check"
	if a.busy {
		color, icon = c.Theme().Accent, "clock"
	} else if a.failed {
		color, icon = c.Theme().Danger, "alert"
	} else if a.message == "" && a.historyNotice != "" {
		color, icon = c.Theme().Warning, "alert"
	}
	content := func() {
		ui.Row(c).FillWidth().Gap(10).AlignItems(ui.Center).Children(func() {
			ui.Icon(c, icons[icon]).Size(16, 16).Shrink(0)
			if reserved {
				ui.Text(c, message).Selectable().Grow(1).MaxLines(1).Ellipsis("…")
			} else {
				ui.Text(c, message).Selectable().Grow(1).MaxLines(3)
			}
			if !a.busy {
				if a.failed && a.retryLoad != nil {
					if control(c, "重试", "refresh", quiet).Clicked() {
						a.failed = false
						a.message = ""
						a.retryLoad()
					}
				}
				if control(c, "关闭提示", "close", quiet).Clicked() {
					a.message = ""
					a.historyNotice = ""
					a.diagnostic = ""
				}
				if a.diagnostic != "" && a.device != nil {
					if control(c, "复制诊断", "copy", quiet).Clicked() {
						detail := a.diagnostic
						a.run("复制诊断", func(ctx context.Context) (func(), error) {
							return func() { a.notice("诊断信息已复制") }, a.device.Copy(detail)
						})
					}
				}
			}
		})
		if a.failed && a.diagnostic != "" && a.message != a.diagnostic {
			if reserved {
				ui.Text(c, a.diagnostic).FontSize(11).TextColor(c.Theme().TextMuted).
					FillWidth().Selectable().MaxLines(1).Ellipsis("…")
			} else {
				ui.Text(c, a.diagnostic).FontSize(11).TextColor(c.Theme().TextMuted).FillWidth().Selectable()
			}
		}
	}
	if reserved {
		ui.Column(c).FillWidth().FillHeight().Padding(9, 24).Gap(4).
			Background(c.Theme().Surface.Mix(color, .07)).TextColor(color).Children(content)
		return
	}
	ui.Column(c).FillWidth().Padding(9, 24).Gap(4).
		Background(c.Theme().Surface.Mix(color, .07)).TextColor(color).Children(content)
}
