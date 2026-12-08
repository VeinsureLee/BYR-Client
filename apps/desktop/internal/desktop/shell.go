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
	readingGap      float32 = 24
	readingPaneMin  float32 = 480
)

func (a *App) splitPaneWidth() float32 {
	pane := (a.workspaceWidth(workspaceMax) - readingGap) / 2
	if pane < readingPaneMin*max(1, a.fontScale) {
		return 0
	}
	return pane
}

// Context.Size is already in MyGo's effective content DIPs, including zoom.
func (a *App) workspaceWidth(limit float32) float32 {
	return max(0, min(a.windowWidth-2*workspaceGutter, limit))
}

func pageWidthLimit(page Page) float32 {
	switch page {
	case "login":
		return loginMax
	case "compose", "mail-compose", "settings", "ai-settings", "ai-memory", "accounts":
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
	case "user", "self", "history", "blacklist", "accounts", "settings", "ai-settings", "ai-memory":
		return "self"
	}
	return page
}

func (a *App) pageLayout(page Page) (width, paneWidth float32, origin *boardReading) {
	width = a.workspaceWidth(pageWidthLimit(page))
	if page == "thread" {
		origin = a.threadBoardOrigin()
		if origin != nil && !origin.focusMode {
			paneWidth = a.splitPaneWidth()
			if paneWidth > 0 {
				width = a.workspaceWidth(workspaceMax)
			}
		}
	}
	return
}

func (a *App) shell(c *ui.Context) {
	authenticated := a.Core.SessionInfo().Authenticated
	ui.Column(c).Fill().Children(func() {
		if authenticated {
			a.navigationView(c)
			ui.Divider(c)
			width, _, origin := a.pageLayout(a.route.Page)
			a.pageHeader(c, width, origin)
			ui.Divider(c)
		}
		// Header controls can navigate or toggle focus during the build. Use
		// the resulting route for the body, not the one that drew the header.
		page := a.route.Page
		if !authenticated && page != "accounts" {
			page = "login"
		}
		width, paneWidth, origin := a.pageLayout(page)
		if authenticated && (page == "board" || page == "thread") {
			a.readingWorkspace(c, page, width, paneWidth, origin)
			return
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
			if !a.showPageReadFeedback(c) {
				a.page(c)
				a.pageStatusOverlay(c)
			}
		})
	})
}

func (a *App) readingWorkspace(c *ui.Context, page Page, width, paneWidth float32, from *boardReading) {
	// Keep both pane keys under the same parent in split and single mode.
	// The left list keeps its virtual-list state and row identity on Back.
	ui.Row(c.Key("reading-workspace")).Width(width).AlignSelf(ui.Center).Grow(1).MinHeight(0).
		Gap(readingGap).Children(func() {
		if page == "board" || paneWidth > 0 {
			boardWidth := width
			if paneWidth > 0 {
				boardWidth = paneWidth
			}
			ui.Column(c.Key("board-pane")).Width(boardWidth).MinWidth(0).FillHeight().Padding(16, 0).Gap(14).Children(func() {
				if paneWidth > 0 {
					a.boardView(c, from.route, from.board, boardWidth, true)
				} else if !a.showPageReadFeedback(c) {
					a.boardView(c, a.route, a.board, boardWidth, false)
					a.pageStatusOverlay(c)
				}
			})
		}
		if page == "thread" {
			threadWidth := width
			if paneWidth > 0 {
				threadWidth = paneWidth
			}
			ui.Column(c.Key("thread-pane")).Width(threadWidth).MinWidth(0).FillHeight().Padding(16, 0).Gap(14).Children(func() {
				if !a.showPageReadFeedback(c) {
					a.threadView(c, threadWidth)
					if a.hasLoadedThreadContent() && (a.pageLoading || a.message != "" || a.historyNotice != "") {
						a.threadFeedbackSlot(c)
					}
				}
			})
		}
	})
}

func (a *App) showPageReadFeedback(c *ui.Context) bool {
	if a.pageError != "" {
		a.pageErrorView(c)
		return true
	}
	if a.pageLoading && !a.hasLoadedThreadContent() {
		ui.Column(c).Fill().Center().Gap(16).Children(func() {
			ui.Spinner(c).Size(26, 26)
			ui.Text(c, a.message).TextColor(c.Theme().TextMuted)
		})
		return true
	}
	return false
}

func (a *App) pageStatusOverlay(c *ui.Context) {
	if a.pageLoading {
		ui.Box(c).Absolute().Bottom(56).Left(0).Right(0).Children(func() { a.threadLoadingStrip(c) })
	} else if a.message != "" || a.historyNotice != "" {
		ui.Box(c).Absolute().Bottom(56).Left(0).Right(0).Children(func() { a.statusView(c) })
	}
}

func (a *App) pageHeader(c *ui.Context, width float32, from *boardReading) {
	ui.Row(c.Key("page-header")).FillWidth().Justify(ui.Center).Background(c.Theme().Surface).Children(func() {
		ui.Row(c).Width(width).Padding(8, 0).Gap(10).AlignItems(ui.Center).Children(func() {
			if len(a.back) > 0 {
				if a.control(c, "返回", "back", quiet).Disabled(a.busy && !a.pageLoading).Clicked() {
					a.goBack()
					c.Invalidate()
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
			if from != nil && from == a.threadBoardOrigin() && a.splitPaneWidth() > 0 {
				label := "专注阅读"
				if from.focusMode {
					label = "返回双栏"
				}
				if a.control(c.Key("reading-mode"), label, "board", quiet).Clicked() {
					from.focusMode = !from.focusMode
					c.Invalidate()
				}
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
	a.renderThreadLoading(c, true)
}

func (a *App) threadLoadingStrip(c *ui.Context) {
	a.renderThreadLoading(c, false)
}

func (a *App) renderThreadLoading(c *ui.Context, fillHeight bool) {
	row := ui.Row(c).FillWidth().Padding(8, 12).Gap(8).AlignItems(ui.Center).
		Background(c.Theme().Background).Radius(8)
	if fillHeight {
		row = row.FillHeight()
	}
	row.Children(func() {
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
	case "ai-settings":
		return "AI 模型设置"
	case "ai-memory":
		return "AI 记忆与偏好"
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
					if a.control(c, "重试", "refresh", quiet).Clicked() {
						a.failed = false
						a.message = ""
						a.retryLoad()
					}
				}
				if a.control(c, "关闭提示", "close", quiet).Clicked() {
					a.message = ""
					a.historyNotice = ""
					a.diagnostic = ""
				}
				if a.diagnostic != "" && a.device != nil {
					if a.control(c, "复制诊断", "copy", quiet).Clicked() {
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
