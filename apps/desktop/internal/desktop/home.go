package desktop

import (
	"context"
	"fmt"
	"slices"
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/egoist/mygo/ui"
)

const allBoards = "all-boards"

type sectionCrumb struct {
	label  string
	parent forum.Scalar
}

func (a *App) homeHeader(c *ui.Context) {
	path, root := a.sectionPath()
	if path == "" && a.route.Sub == allBoards {
		path = "全部版面"
	}
	ui.Row(c).Grow(1).MinWidth(0).Wrap().Gap(8).AlignItems(ui.Center).Children(func() {
		ui.Text(c, a.title()).FontSize(a.textSize(c, 20)).FontWeight(600).SingleLine()
		a.control(c.Key("section-picker"), "选择分区", "expand", quiet).
			Disabled(a.busy).PopoverMenuButton(func(m *ui.Menu) {
			m.MaxWidth(320)
			if parent := a.section.Parent; parent != "" {
				if m.Item("返回上级分区").Chosen() {
					a.loadSection(string(parent))
				}
				m.Separator()
			}
			for _, s := range a.sections {
				if m.Item(sectionLabel(s)).ID("section-" + string(s.Name)).Radio(s.Name == root).Chosen() {
					a.loadSection(string(s.Name))
				}
			}
			if len(a.sections) > 0 {
				m.Separator()
			}
			if m.Item("全部版面").Radio(a.route.Sub == allBoards).Chosen() {
				a.loadAllBoards()
			}
		})
		if path != "" {
			ui.Text(c, path).Grow(1).MinWidth(0).FontSize(a.textSize(c, 13)).
				TextColor(c.Theme().TextMuted).MaxLines(1).Ellipsis("…").Tooltip(path)
		}
		a.action(c, "推荐", "hot", tonal, func() {
			a.navigate(Route{Page: "top", Sub: "recommend"}, true)
		})
	})
}

func (a *App) homeView(c *ui.Context) {
	boards := a.boards
	if a.boardFilter != "" {
		boards = nil
		for _, board := range a.boards {
			if has(board.Name+" "+board.Description, a.boardFilter) {
				boards = append(boards, board)
			}
		}
	}
	if len(boards) == 0 && len(a.section.Subsections) == 0 {
		emptyState(c, "board", "没有匹配的版面", "换一个关键词，或选择其他分区。")
		return
	}
	cols := a.directoryColumns(c, boards)
	ui.Scroll(c).Grow(1).FillWidth().TrackScroll(a.homeScrollState()).Children(func() {
		ui.Column(c).FillWidth().Gap(12).Children(func() {
			if len(a.section.Subsections) > 0 {
				ui.Column(c).FillWidth().Gap(6).Children(func() {
					ui.Text(c, "子分区").FontSize(a.textSize(c, 12)).FontWeight(600).TextColor(c.Theme().TextMuted).Padding(2, 4)
					for _, sub := range a.section.Subsections {
						a.sectionRow(c, sub)
					}
				})
			}
			if len(boards) == 0 {
				return
			}
			ui.Column(c.Key("board-directory")).FillWidth().Background(c.Theme().Surface).
				Border(1, c.Theme().Border).Radius(12).Children(func() {
				ui.Row(c).FillWidth().Padding(8, directoryPadding).Gap(directoryGap).AlignItems(ui.Center).Children(func() {
					ui.Textf(c, "版面 · %d", len(boards)).Grow(1).FontSize(a.textSize(c, 12)).TextColor(c.Theme().TextMuted)
					if cols.wide {
						a.directoryStat(c, "今日主题", cols.statWidth)
						a.directoryStat(c, "在线人数", cols.statWidth)
					}
				})
				for _, board := range boards {
					ui.Divider(c)
					a.directoryRow(c, board, cols)
				}
			})
		})
	})
}

func (a *App) homeScrollState() *ui.ScrollState {
	if a.homeScrolls == nil {
		a.homeScrolls = make(map[string]*ui.ScrollState)
	}
	key := string(a.section.Name) + "\x00" + a.boardFilter
	state := a.homeScrolls[key]
	if state == nil {
		state = &ui.ScrollState{}
		a.homeScrolls[key] = state
	}
	return state
}

func sectionLabel(s forum.Section) string {
	if s.Description != "" {
		return s.Description
	}
	return string(s.Name)
}

func (a *App) sectionPath() (path string, root forum.Scalar) {
	var labels []string
	seen := make(map[forum.Scalar]bool)
	for name := a.section.Name; name != "" && !seen[name]; {
		seen[name] = true
		root = name
		crumb, ok := a.sectionCrumbs[name]
		if !ok {
			crumb.label = string(name)
			for _, s := range a.sections {
				if s.Name == name {
					crumb.label = sectionLabel(s)
					break
				}
			}
		}
		labels = append(labels, crumb.label)
		name = crumb.parent
	}
	slices.Reverse(labels)
	return strings.Join(labels, " > "), root
}

func (a *App) showHomeSection(s forum.Section) {
	if s.Name != "" {
		if a.sectionCrumbs == nil {
			a.sectionCrumbs = make(map[forum.Scalar]sectionCrumb)
		}
		a.sectionCrumbs[s.Name] = sectionCrumb{label: sectionLabel(s), parent: s.Parent}
	}
	a.section, a.boards = s, s.Boards
	a.homeAllBoards = false
	a.route.Name, a.route.Sub = string(s.Name), ""
}

func (a *App) showAllBoards(boards []forum.Board) {
	a.section, a.boards = forum.Section{}, boards
	a.homeAllBoards = true
	a.route.Name, a.route.Sub = "", allBoards
}

func (a *App) loadHome(r Route) {
	// Explicit routes (including Back) take precedence over the last directory
	// selection, which is used when opening Home from the main navigation.
	if r.Name == "" && r.Sub == "" {
		if a.homeAllBoards {
			r.Sub = allBoards
		} else {
			r.Name = string(a.section.Name)
		}
	}
	a.loadData("加载分区与版面", func(ctx context.Context) (func(), error) {
		out, err := a.Core.LoadSections(ctx)
		if err != nil {
			return nil, err
		}
		if r.Sub == allBoards {
			boards, err := a.Core.LoadAllBoards(ctx)
			return func() {
				a.sections = out.Sections
				a.showAllBoards(boards)
			}, err
		}
		name := r.Name
		if name == "" && len(out.Sections) > 0 {
			name = string(out.Sections[0].Name)
		}
		var section forum.Section
		if name != "" {
			section, err = a.Core.LoadSection(ctx, name)
		}
		return func() {
			a.sections = out.Sections
			a.showHomeSection(section)
		}, err
	})
}

func (a *App) loadSection(name string) {
	a.loadData("加载分区", func(ctx context.Context) (func(), error) {
		v, err := a.Core.LoadSection(ctx, name)
		return func() { a.showHomeSection(v) }, err
	})
}

func (a *App) loadAllBoards() {
	a.loadData("加载全部版面", func(ctx context.Context) (func(), error) {
		out, err := a.Core.LoadAllBoards(ctx)
		return func() { a.showAllBoards(out) }, err
	})
}

const (
	directoryPadding float32 = 14
	directoryGap     float32 = 16
)

type directoryColumns struct {
	wide      bool
	statWidth float32
}

func (a *App) directoryColumns(c *ui.Context, boards []forum.Board) directoryColumns {
	font := a.textSize(c, 12)
	measure := func(label string) float32 {
		w, _ := c.MeasureText(0, ui.Span{Text: label, Size: font})
		return w
	}
	stat := max(measure("今日主题"), measure("在线人数"))
	// Allow for the widest possible number in this directory, including a
	// sign if present. Measure the digit advance once per font, not per row.
	chars := 1
	for _, b := range boards {
		chars = max(chars, len(fmt.Sprint(b.ThreadsTodayCount)), len(fmt.Sprint(b.UserOnlineCount)))
	}
	var digit float32
	for _, r := range "0123456789-" {
		digit = max(digit, measure(string(r)))
	}
	stat = max(stat, float32(chars)*digit) + 4
	// Reserve a readable name column before deciding to stack the stats.
	need := max(240, a.textSize(c, 240)) + 2*(stat+directoryPadding+directoryGap) + 2
	return directoryColumns{wide: a.workspaceWidth(workspaceMax) >= need, statWidth: stat}
}

func (a *App) directoryStat(c *ui.Context, text string, width float32) {
	ui.Text(c, text).Width(width).Shrink(0).FontSize(a.textSize(c, 12)).TextAlign(ui.End).
		TextColor(c.Theme().TextMuted).SingleLine()
}

func (a *App) directoryRow(c *ui.Context, b forum.Board, cols directoryColumns) {
	label := boardLabel(b)
	row := ui.ButtonBase(c.Key("directory-"+b.Name)).Label(label).FillWidth().Row().AlignItems(ui.Center).
		MinHeight(54).Padding(8, directoryPadding).Gap(directoryGap).Disabled(a.busy)
	if row.Pressed() {
		row.Background(c.Theme().SurfacePressed)
	} else if row.Hovered() {
		row.Background(c.Theme().SurfaceHover)
	}
	row.Children(func() {
		ui.Column(c).Grow(1).MinWidth(0).Gap(3).Children(func() {
			ui.Text(c, label).FontSize(a.textSize(c, 14)).FontWeight(600).MaxLines(2).Ellipsis("…")
			var detail []string
			if !cols.wide {
				detail = append(detail, fmt.Sprintf("今日主题 %d · 在线 %d", b.ThreadsTodayCount, b.UserOnlineCount))
			}
			if bool(b.IsFavorite) {
				detail = append(detail, "已收藏")
			}
			if b.PostTodayCount > 0 {
				detail = append(detail, fmt.Sprintf("今日发帖 %d", b.PostTodayCount))
			}
			if len(b.Managers) > 0 {
				detail = append(detail, "版主 "+b.Managers[0].DisplayName())
			}
			if len(detail) != 0 {
				ui.Text(c, strings.Join(detail, " · ")).FontSize(a.textSize(c, 12)).TextColor(c.Theme().TextMuted).
					MaxLines(2).Ellipsis("…")
			}
		})
		if cols.wide {
			a.directoryStat(c, fmt.Sprint(b.ThreadsTodayCount), cols.statWidth)
			a.directoryStat(c, fmt.Sprint(b.UserOnlineCount), cols.statWidth)
		}
	})
	if row.Clicked() {
		a.navigate(Route{Page: "board", Name: b.Name}, true)
	}
}
