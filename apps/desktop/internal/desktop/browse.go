package desktop

import (
	"context"
	"fmt"
	"strconv"
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/egoist/mygo/ui"
)

func (a *App) sectionRow(c *ui.Context, s forum.Section) {
	title := sectionLabel(s)
	active := a.section.Name == s.Name
	e := ui.ButtonBase(c.Key("subsection-"+string(s.Name))).Label("进入子分区 "+title).FillWidth().
		Row().AlignItems(ui.Center).Padding(13, 14).Gap(10).Radius(12).Selected(active)
	bg := c.Theme().Surface
	fg := c.Theme().Text
	switch {
	case active:
		bg = accentSurface(c)
		fg = c.Theme().Accent
	case e.Hovered():
		bg = c.Theme().SurfaceHover
	}
	e.Background(bg).Border(1, c.Theme().Border).TextColor(fg).Children(func() {
		ui.Icon(c, icons["board"]).Size(18, 18).Shrink(0).TextColor(c.Theme().Accent)
		ui.Column(c).Grow(1).MinWidth(0).Gap(2).Children(func() {
			ui.Text(c, title).Bold().MaxLines(1).Ellipsis("…")
			ui.Text(c, "子分区 · 点击进入").FontSize(11).TextColor(c.Theme().TextMuted)
		})
		ui.Icon(c, icons["next"]).Size(16, 16).Shrink(0).TextColor(c.Theme().TextMuted)
	})
	if e.Clicked() {
		a.loadSection(string(s.Name))
	}
}

func boardLabel(b forum.Board) string {
	if b.Description == "" || b.Description == b.Name {
		return b.Name
	}
	return b.Description + " · " + b.Name
}

func (a *App) boardRow(c *ui.Context, b forum.Board) {
	label := boardLabel(b)
	ui.Column(c.Key("board-"+b.Name)).FillWidth().Padding(13, 14).Gap(5).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(12).Children(func() {
		ui.Row(c).FillWidth().Gap(8).AlignItems(ui.Center).Children(func() {
			textLink(c, label, func() { a.navigate(Route{Page: "board", Name: b.Name}, true) }, a.busy)
			if bool(b.IsFavorite) {
				badge(c, "已收藏", c.Theme().Warning)
			}
		})
		ui.Row(c).FillWidth().Wrap().Gap(10).Children(func() {
			ui.Textf(c, "今日主题 %d · 在线 %d", b.ThreadsTodayCount, b.UserOnlineCount).
				FontSize(12).TextColor(c.Theme().TextMuted)
			if b.PostTodayCount > 0 {
				ui.Textf(c, "· 今日发帖 %d", b.PostTodayCount).FontSize(12).TextColor(c.Theme().TextMuted)
			}
			if len(b.Managers) > 0 {
				ui.Text(c, "· 版主 "+b.Managers[0].DisplayName()).FontSize(12).TextColor(c.Theme().TextMuted)
			}
		})
	})
}

// boardReading owns the one source list for the active board-reading flow.
// depth is the index of that board in the existing back stack (or its length
// once Back has returned to the board).
type boardReading struct {
	route        Route
	board        forum.Board
	generation   uint64
	depth        int
	selected     string
	focusMode    bool
	restoreFocus bool
}

func (a *App) checkBoardReadingSession() {
	generation := a.Core.SessionInfo().Generation
	if from := a.boardReading; from != nil && from.generation != generation {
		key := routeArticleListKey(from.route)
		delete(a.listStates, key)
		delete(a.pinnedExpanded, key)
		a.boardReading = nil
	}
	if a.boardLoadedRoute.Page == "board" && a.boardLoadedGeneration != generation {
		a.board = forum.Board{}
		a.boardLoadedRoute = Route{}
	}
}

func (a *App) threadBoardOrigin() *boardReading {
	if from := a.boardReading; from != nil && a.route.Page == "thread" &&
		len(a.back) == from.depth+1 && a.back[from.depth] == from.route {
		return from
	}
	return nil
}

func boardArticleKey(v forum.Article) string {
	return v.Board + "\x00" + string(v.ID)
}

func (a *App) openBoardArticle(source Route, v forum.Article) {
	a.checkBoardReadingSession()
	if threadID(v) == "" {
		return
	}
	r := Route{Page: "thread", Name: boardOf(v, source.Name), ID: threadID(v)}
	if from := a.threadBoardOrigin(); from != nil && from.route == source {
		if from.selected != boardArticleKey(v) && a.prepareNavigation() {
			from.selected = boardArticleKey(v)
			a.enterRoute(r) // Replace the right pane without adding a Back step.
		}
		return
	}
	if a.route != source || a.busy {
		return
	}
	if a.boardLoadedRoute != source {
		a.openArticle(v)
		return
	}
	from := &boardReading{route: source, board: a.board, generation: a.boardLoadedGeneration,
		depth: len(a.back), selected: boardArticleKey(v)}
	if a.navigate(r, true) {
		a.boardReading = from
	}
}

func (a *App) boardView(c *ui.Context, r Route, board forum.Board, width float32, inSplit bool) {
	title := board.Description
	if title == "" {
		title = r.Name
	}
	if inSplit {
		ui.Row(c).FillWidth().Gap(8).AlignItems(ui.Center).Children(func() {
			ui.Text(c, title).Grow(1).MinWidth(0).FontSize(a.textSize(c, 18)).Bold().MaxLines(1).Ellipsis("…")
			ui.Textf(c, "第 %d / %d 页", max(1, r.Number), max(1, int(board.Pagination.TotalPages))).
				FontSize(a.textSize(c, 12)).TextColor(c.Theme().TextMuted).SingleLine().Shrink(0)
		})
		a.boardArticleList(c, r, board.Articles, false)
		return
	}
	ui.Column(c).FillWidth().Padding(14).Gap(7).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14).Children(func() {
		ui.Row(c).FillWidth().Wrap().Gap(10).AlignItems(ui.Center).Children(func() {
			ui.Column(c).Grow(1).MinWidth(0).Gap(3).Children(func() {
				ui.Text(c, title).FontSize(18).Bold().MaxLines(1).Ellipsis("…")
				ui.Textf(c, "%s · 今日主题 %d · 今日发帖 %d · 在线 %d", r.Name,
					board.ThreadsTodayCount, board.PostTodayCount, board.UserOnlineCount).
					FontSize(12).TextColor(c.Theme().TextMuted)
			})
			a.action(c, "在此版发帖", "plus", filled, func() {
				a.navigate(Route{Page: "compose", Name: r.Name}, true)
			})
			label := "收藏版面"
			tone := quiet
			if bool(board.IsFavorite) {
				label, tone = "已收藏版面", selected
			}
			a.action(c, label, "star", tone, func() {
				b := board
				a.run("更新版面收藏", func(ctx context.Context) (func(), error) {
					_, err := a.Core.SetFavorite(ctx, b.Name, "0", !bool(b.IsFavorite))
					return func() {
						a.board.IsFavorite = forum.Flag(!bool(b.IsFavorite))
						if bool(b.IsFavorite) {
							a.notice("已取消版面收藏")
						} else {
							a.notice("已加入版面收藏")
						}
					}, err
				})
			})
		})
		if len(board.Managers) > 0 {
			names := make([]string, 0, len(board.Managers))
			for _, m := range board.Managers {
				names = append(names, m.DisplayName())
			}
			ui.Text(c, "版主："+strings.Join(names, "、")).FontSize(12).TextColor(c.Theme().TextMuted)
		}
	})
	a.boardArticleList(c, r, board.Articles, width >= 700*max(1, a.fontScale))
	a.pagerAt(c, board.Pagination, r.Number, a.pageNumber)
}

func (a *App) boardArticleList(c *ui.Context, r Route, articles []forum.Article, alignMetadata bool) {
	if len(articles) == 0 {
		a.emptyRequestState(c, "message", "暂无主题", "这里还没有可显示的主题，稍后刷新试试。")
		return
	}
	pinned := make([]forum.Article, 0, len(articles))
	normal := make([]forum.Article, 0, len(articles))
	for _, article := range articles {
		if bool(article.IsTop) {
			pinned = append(pinned, article)
		} else {
			normal = append(normal, article)
		}
	}

	key := routeArticleListKey(r)
	from := a.boardReading
	if from != nil && (from.route != r || len(a.back) != from.depth && from != a.threadBoardOrigin()) {
		from = nil
	}
	expanded := a.isPinnedExpanded(key)
	rows := len(normal)
	if len(pinned) > 0 {
		rows++
		if expanded {
			rows += len(pinned)
		}
	}
	state := a.desktopListState(key)
	state.Key = func(i int) any {
		if len(pinned) > 0 {
			if i == 0 {
				return "pinned-summary"
			}
			i--
			if expanded {
				if i < len(pinned) {
					return boardArticleKey(pinned[i])
				}
				i -= len(pinned)
			}
		}
		if i >= 0 && i < len(normal) {
			return boardArticleKey(normal[i])
		}
		return i
	}
	restoreFocus := from != nil && from.restoreFocus
	focusRestored := false
	first, last := 0, -1
	if restoreFocus {
		first, last = state.Visible()
	}
	row := func(i int, v forum.Article) {
		active := from != nil && from.selected == boardArticleKey(v)
		// Virtual lists also build off-screen rows. Don't focus a row that
		// was outside the viewport when the user left the list.
		focus := active && restoreFocus && i >= first && i <= last
		a.boardArticleRow(c, r, v, active, focus, alignMetadata)
		focusRestored = focusRestored || focus
	}
	list := ui.List(c.Key(key), state, rows, func(i int) {
		index := i
		if len(pinned) > 0 {
			if i == 0 {
				a.pinnedSummary(c, key, len(pinned))
				return
			}
			i--
			if expanded {
				if i < len(pinned) {
					row(index, pinned[i])
					return
				}
				i -= len(pinned)
			}
		}
		row(index, normal[i])
	}).Label("主题列表").Grow(1).FillWidth().MinHeight(0).Gap(8).Focusable()
	if restoreFocus && !focusRestored {
		// If the selected row was scrolled out of view, keep the saved
		// position and return focus to the list itself instead.
		list.Focus(ui.FocusOptions{PreventScroll: true})
	}
	if from != nil {
		from.restoreFocus = false
	}
}

func (a *App) pinnedSummary(c *ui.Context, key listKey, count int) {
	expanded := a.isPinnedExpanded(key)
	icon, tone := "pin", quiet
	if expanded {
		icon, tone = "down", selected
	}
	label := fmt.Sprintf("置顶主题 · %d", count)
	e := a.control(c, label, icon, tone).Disabled(a.busy && !a.pageLoading)
	if e.Clicked() {
		a.setPinnedExpanded(key, !expanded)
		c.Invalidate()
	}
}

func (a *App) boardArticleRow(c *ui.Context, r Route, v forum.Article, active, restoreFocus, alignMetadata bool) {
	t := c.Theme()
	title := v.Title
	if title == "" {
		title = "无标题"
	}
	e := ui.ButtonBase(c.Key(boardArticleKey(v))).Label(title).Column().FillWidth().
		AlignItems(ui.Start).Padding(12, 14).Gap(4).Radius(12).Selected(active).
		Disabled(a.busy && !a.pageLoading)
	bg, border := t.Surface, t.Border
	if active {
		bg, border = accentSurface(c), t.Accent
	} else if e.Hovered() {
		bg = t.SurfaceHover
	}
	e.Background(bg).Border(1, border).TextColor(t.Text)
	e.Children(func() {
		ui.Row(c).FillWidth().Gap(12).AlignItems(ui.Center).Children(func() {
			ui.Row(c).Grow(1).MinWidth(0).Gap(8).AlignItems(ui.Center).Children(func() {
				if bool(v.IsTop) {
					badge(c, "置顶", t.Warning)
				}
				ui.Text(c, title).Grow(1).MinWidth(0).Bold().MaxLines(2).Ellipsis("…")
				if active {
					badge(c, "已选", t.Accent)
				}
			})
			if alignMetadata {
				scale := max(1, a.fontScale)
				a.boardArticleMeta(c, v.Author.DisplayName()).Width(136 * scale).Shrink(0)
				a.boardArticleMeta(c, fmt.Sprintf("%d 回复", v.ReplyCount)).Width(96 * scale).Shrink(0)
				a.boardArticleMeta(c, formatTime(v.PostTime)).Width(146 * scale).Shrink(0)
			}
		})
		if !alignMetadata {
			meta := []string{v.Author.DisplayName(), fmt.Sprintf("%d 回复", v.ReplyCount)}
			if posted := formatTime(v.PostTime); posted != "" {
				meta = append(meta, posted)
			}
			a.boardArticleMeta(c, strings.Join(meta, " · ")).FillWidth()
		}
	})
	if restoreFocus {
		e.Focus(ui.FocusOptions{PreventScroll: true})
	}
	if e.Clicked() {
		a.openBoardArticle(r, v)
	}
}

func (a *App) boardArticleMeta(c *ui.Context, label string) ui.Element {
	return ui.Text(c, label).MinWidth(0).FontSize(a.textSize(c, 12)).
		TextColor(c.Theme().TextMuted).MaxLines(1).Ellipsis("…")
}

func (a *App) articleRow(c *ui.Context, v forum.Article) {
	ui.Column(c.Key(string(v.ID)+v.Board)).FillWidth().Padding(12, 14).Gap(6).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(12).Children(func() {
		ui.Row(c).FillWidth().Gap(10).AlignItems(ui.Start).Children(func() {
			a.avatar(c, v.Author, 32)
			ui.Column(c).Grow(1).MinWidth(0).Gap(3).Children(func() {
				ui.Row(c).FillWidth().Wrap().Gap(6).AlignItems(ui.Center).Children(func() {
					if bool(v.IsTop) {
						badge(c, "置顶", c.Theme().Warning)
					}
					title := v.Title
					if title == "" {
						title = "无标题"
					}
					textLink(c, title, func() { a.openArticle(v) }, a.busy)
				})
				meta := []string{}
				if v.Author.DisplayName() != "" {
					meta = append(meta, v.Author.DisplayName())
				}
				if v.Board != "" {
					meta = append(meta, v.Board)
				}
				if a.route.Page != "timeline" && v.ReplyCount > 0 {
					meta = append(meta, fmt.Sprintf("%d 回复", v.ReplyCount))
				}
				if t := formatTime(v.PostTime); t != "" {
					meta = append(meta, t)
				}
				if len(meta) > 0 {
					ui.Text(c, strings.Join(meta, " · ")).FontSize(12).
						TextColor(c.Theme().TextMuted).MaxLines(1).Ellipsis("…")
				}
			})
			ui.Icon(c, icons["next"]).Size(15, 15).TextColor(c.Theme().TextMuted).Shrink(0)
		})
	})
}

func (a *App) articleList(c *ui.Context, articles []forum.Article) {
	if len(articles) == 0 {
		a.emptyRequestState(c, "message", "暂无主题", "这里还没有可显示的主题，稍后刷新试试。")
		return
	}
	key := a.articleListKey()
	state := a.desktopListState(key)
	state.Key = func(i int) any {
		if i >= 0 && i < len(articles) {
			v := articles[i]
			return string(v.Board) + "\x00" + string(v.ID)
		}
		return i
	}
	ui.List(c.Key("articles-"+string(a.route.Page)+a.route.Name+strconv.Itoa(a.route.Number)), state, len(articles), func(i int) {
		a.articleRow(c, articles[i])
	}).Grow(1).FillWidth().Gap(8)
}
func (a *App) timelineView(c *ui.Context) {
	ui.Row(c).FillWidth().Wrap().Gap(10).AlignItems(ui.Center).Children(func() {
		ui.Column(c).Grow(1).Gap(2).Children(func() {
			ui.Text(c, "全部帖子").FontSize(16).Bold()
			ui.Text(c, "按发帖时间倒序排列").FontSize(12).TextColor(c.Theme().TextMuted)
		})
		if a.pagination.TotalItems > 0 {
			badge(c, fmt.Sprintf("%d 条", a.pagination.TotalItems), c.Theme().Accent)
		}
	})
	if len(a.articles) == 0 {
		a.emptyRequestState(c, "clock", "时间线为空", "论坛没有返回可显示的帖子，稍后刷新试试。")
		return
	}
	a.articleList(c, a.articles)
	a.pager(c, a.pagination, a.pageNumber)
}
func (a *App) loadFavorites() {
	r := a.route
	a.loadData("加载收藏", func(ctx context.Context) (func(), error) {
		switch r.Sub {
		case "collection":
			v, err := a.Core.LoadCollection(ctx, "", forum.Page{Number: r.Number})
			return func() { a.collection = v }, err
		default:
			v, err := a.Core.LoadFavorites(ctx, "0")
			return func() { a.favorites = v }, err
		}
	})
}
func favoriteTreeEmpty(f forum.Favorite) bool {
	if len(f.Sections) > 0 || len(f.Boards) > 0 {
		return false
	}
	for _, child := range f.SubFavorites {
		if !favoriteTreeEmpty(child) {
			return false
		}
	}
	return true
}

func (a *App) favoritesView(c *ui.Context) {
	ui.Row(c).FillWidth().Wrap().Gap(6).Children(func() {
		for _, v := range []struct{ key, label, icon string }{
			{"", "版面", "board"},
			{"collection", "文章收藏", "star"},
		} {
			tone := quiet
			if a.route.Sub == v.key {
				tone = selected
			}
			if a.control(c, v.label, v.icon, tone).Clicked() {
				a.route.Sub = v.key
				a.route.Number = 1
				a.loadFavorites()
			}
		}
	})
	switch a.route.Sub {
	case "collection":
		if len(a.collection.Entries) == 0 {
			a.emptyRequestState(c, "star", "还没有收藏文章", "在帖子阅读页点击收藏，文章就会出现在这里。")
			return
		}
		ui.Scroll(c).FillWidth().Grow(1).Children(func() {
			ui.Column(c).FillWidth().Gap(8).Children(func() {
				for _, e := range a.collection.Entries {
					e := e
					ui.Column(c.Key("collection-"+string(e.ID))).FillWidth().Padding(12, 14).Gap(6).
						Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(12).Children(func() {
						ui.Row(c).FillWidth().Gap(8).AlignItems(ui.Center).Children(func() {
							textLink(c, e.Title, func() {
								a.Core.RememberCollection(e.Board, string(e.ID))
								a.navigate(Route{Page: "thread", Name: e.Board, ID: string(e.ID)}, true)
							}, a.busy)
							a.action(c, "取消收藏", "trash", destructive, func() {
								board, id := e.Board, string(e.ID)
								a.confirm = &confirmation{text: "取消收藏这篇文章？", run: func() {
									a.run("取消收藏", func(ctx context.Context) (func(), error) {
										_, err := a.Core.SetCollected(ctx, board, id, false)
										return func() { a.loadFavorites() }, err
									})
								}}
							})
						})
						ui.Textf(c, "%s · 回复 %d · %s", e.Board, e.ReplyCount, formatTime(e.PostTime)).
							FontSize(12).TextColor(c.Theme().TextMuted)
					})
				}
			})
		})
		a.pager(c, a.collection.Pagination, a.pageNumber)
	default:
		if favoriteTreeEmpty(a.favorites) {
			a.emptyRequestState(c, "star", "还没有收藏版面", "在版面页点击收藏，常用版面会集中在这里。")
			return
		}
		ui.Scroll(c).FillWidth().Grow(1).Children(func() {
			ui.Column(c).FillWidth().Gap(6).Children(func() {
				var tree func(forum.Favorite)
				tree = func(f forum.Favorite) {
					for _, s := range f.Sections {
						label := s.Description
						if label == "" {
							label = string(s.Name)
						}
						ui.Column(c).FillWidth().Padding(12, 14).Gap(5).
							Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(12).Children(func() {
							textLink(c, "分区 · "+label, func() { a.navigate(Route{Page: "home", Name: string(s.Name)}, true) }, a.busy)
						})
					}
					for _, b := range f.Boards {
						a.boardRow(c, b)
					}
					for _, sub := range f.SubFavorites {
						tree(sub)
					}
				}
				tree(a.favorites)
			})
		})
	}
}
