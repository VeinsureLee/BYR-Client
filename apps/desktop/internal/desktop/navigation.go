package desktop

import (
	"github.com/egoist/mygo/ui"
)

type navItem struct {
	page        Page
	label, icon string
}

var (
	navHome   = navItem{"home", "首页", "home"}
	navBrowse = []navItem{{"top", "十大", "hot"}, {"timeline", "时间线", "clock"}, {"favorites", "收藏", "star"}}
	navTasks  = []navItem{{"search", "搜索", "search"}, {"contacts", "消息", "message"}, {"compose", "发帖", "plus"}}
	navMe     = navItem{"self", "我", "user"}
	navMore   = navItem{"more", "更多", "more"}
)

const (
	navGap     float32 = 8
	navPadding float32 = 16
	navIconGap float32 = 6
	navIcon    float32 = 18
)

func (a *App) navItemWidth(c *ui.Context, item navItem) float32 {
	w, _ := c.MeasureText(0, ui.Span{Text: item.label, Size: a.textSize(c, 14), Weight: 500})
	return w + 2*navPadding + navIcon + navIconGap + 2 // allow for pixel rounding
}

func (a *App) navigationView(c *ui.Context) {
	width := a.workspaceWidth(workspaceMax)
	active := navigationGroup(a.route.Page)
	if a.route.Page == "thread" && len(a.back) > 0 {
		active = navigationGroup(a.back[0].Page)
	}

	// Reserve the primary destinations. When some browse destinations don't
	// fit, reserve the More trigger as well before deciding how many to keep.
	itemWidth := func(item navItem) float32 { return a.navItemWidth(c, item) + navGap }
	essential := itemWidth(navHome) + itemWidth(navMe) // includes the gap on each side of the spacer
	for _, item := range navTasks {
		essential += itemWidth(item)
	}
	used := essential
	for _, item := range navBrowse {
		used += itemWidth(item)
	}
	visible := len(navBrowse)
	if used > width {
		used = essential + itemWidth(navMore)
		visible = 0
		for _, item := range navBrowse {
			if used+itemWidth(item) > width {
				break
			}
			used += itemWidth(item)
			visible++
		}
	}

	ui.Row(c.Key("top-navigation")).FillWidth().Justify(ui.Center).Background(c.Theme().Surface).Children(func() {
		ui.Row(c).Role(ui.RoleNavigation).Label("主导航").Width(width).Wrap().Padding(6, 0).Gap(navGap).Children(func() {
			a.navDestination(c, navHome, active)
			for _, item := range navBrowse[:visible] {
				a.navDestination(c, item, active)
			}
			if hidden := navBrowse[visible:]; len(hidden) > 0 {
				var current Page
				for _, item := range hidden {
					if item.page == active {
						current = navMore.page
					}
				}
				a.navControl(c, navMore, current).PopoverMenuButton(func(m *ui.Menu) {
					for _, item := range hidden {
						if m.Item(item.label).Radio(active == item.page).Chosen() {
							a.openNavDestination(item.page)
						}
					}
				})
			}
			if used <= width {
				ui.Box(c).Basis(0).MinWidth(0).Grow(1)
			}
			for _, item := range navTasks {
				a.navDestination(c, item, active)
			}
			a.navControl(c, navMe, active).PopoverMenuButton(func(m *ui.Menu) {
				if m.Item("个人中心").Chosen() {
					a.openNavDestination("self")
				}
				if m.Item("设置").Chosen() {
					a.openNavDestination("settings")
				}
			}, ui.PopoverMenuButtonOptions{At: ui.AnchorBottomEnd, Self: ui.AnchorTopEnd})
		})
	})
}

func (a *App) navControl(c *ui.Context, item navItem, active Page) ui.Element {
	e := ui.ButtonBase(c.Key("nav-"+item.page)).Label(item.label).Row().Width(a.navItemWidth(c, item)).Shrink(0).
		Padding(6, navPadding).Gap(navIconGap).MinHeight(38).Radius(8).AlignItems(ui.Center).Justify(ui.Center).
		Selected(active == item.page).Disabled(a.busy)
	fg := c.Theme().Text
	switch {
	case e.Pressed():
		e.Background(c.Theme().SurfacePressed)
	case active == item.page:
		e.Background(accentSurface(c))
		fg = c.Theme().Accent
	case e.Hovered():
		e.Background(c.Theme().SurfaceHover)
	}
	e.TextColor(fg).Children(func() {
		ui.Icon(c, icons[item.icon]).Size(navIcon, navIcon).Shrink(0)
		ui.Text(c, item.label).FontSize(a.textSize(c, 14)).FontWeight(500).SingleLine()
	})
	return e
}

func (a *App) navDestination(c *ui.Context, item navItem, active Page) {
	if a.navControl(c, item, active).Clicked() {
		a.openNavDestination(item.page)
	}
}

func (a *App) openNavDestination(page Page) {
	r := Route{Page: page}
	if page == "compose" && (a.route.Page == "board" || a.route.Page == "thread") {
		r.Name = a.route.Name
	}
	a.navigate(r, false)
}
