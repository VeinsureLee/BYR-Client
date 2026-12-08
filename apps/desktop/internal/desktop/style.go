package desktop

import (
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/appearance"
	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/VeinsureLee/BYR-Client/core/resources/fonts"
	"github.com/egoist/mygo/ui"
)

// Shared semantic colors keep the native desktop theme aligned with Gio while
// leaving the rendered theme owned by the current desktop window.
func forumTheme(palette appearance.Palette, dark bool, scale float32) *ui.Theme {
	t := *ui.LightTheme()
	if dark {
		t = *ui.DarkTheme()
	}
	t.Background = ui.Hex(appearance.Hex(palette.Background))
	t.Dark = dark
	t.Surface = ui.Hex(appearance.Hex(palette.Surface))
	t.SurfaceHover = ui.Hex(appearance.Hex(palette.SurfaceHover))
	t.SurfacePressed = ui.Hex(appearance.Hex(palette.SurfacePressed))
	t.Border = ui.Hex(appearance.Hex(palette.Border))
	t.Text = ui.Hex(appearance.Hex(palette.Text))
	t.TextMuted = ui.Hex(appearance.Hex(palette.TextMuted))
	// MyGo uses Accent both as foreground ink and as the checkbox fill.
	// Keep its checkmark legible on that ink; forum buttons use the real fill.
	t.Accent = ui.Hex(appearance.Hex(palette.AccentInk))
	t.AccentHover = ui.Hex(appearance.Hex(palette.AccentHover))
	t.AccentPressed = ui.Hex(appearance.Hex(palette.AccentPressed))
	t.AccentText = ui.Hex(appearance.Hex(palette.AccentText))
	if palette.AccentInk != palette.Accent {
		t.AccentHover, t.AccentPressed = t.Accent, t.Accent
		if !dark {
			t.AccentText = t.Surface
		}
	}
	t.Selection = ui.Hex(appearance.Hex(palette.Selection))
	t.Danger = ui.Hex(appearance.Hex(palette.Danger))
	t.Warning = ui.Hex(appearance.Hex(palette.Warning))
	t.Success = ui.Hex(appearance.Hex(palette.Success))
	t.Font, t.FontSize, t.Radius, t.Spacing = fonts.Family, 14*scale, 8, 4
	t.Focus, t.InactiveAccent = t.Accent, t.Accent
	return &t
}

// forumThemeWithPreferences applies the desktop's accessibility settings while
// keeping the user's selected BYR palette. MyGo's Theme.WithPreferences also
// follows the desktop accent, which would otherwise replace the chosen scheme
// whenever the OS exposes one.
func forumThemeWithPreferences(palette appearance.Palette, dark bool, scale float32, prefs ui.Preferences) *ui.Theme {
	prefs.Accent = ui.Transparent
	return forumTheme(palette, dark, scale).WithPreferences(prefs)
}

func (a *App) themedTextInput(c *ui.Context, value *string) ui.Element {
	return a.styleInput(ui.TextInput(c, value))
}

func (a *App) themedTextArea(c *ui.Context, value *string) ui.Element {
	return a.styleInput(ui.TextArea(c, value))
}

func (a *App) styleInput(e ui.Element) ui.Element {
	return e.PlaceholderColor(ui.Hex(appearance.Hex(a.palette.TextFaint))).
		Border(1, ui.Hex(appearance.Hex(a.palette.InputBorder)))
}

// textSize applies the application font scale to explicit typography sizes.
// The system text scale is folded in by View, so each size is scaled once.
func (a *App) textSize(_ *ui.Context, base float32) float32 {
	scale := a.fontScale
	if scale <= 0 {
		scale = 1
	}
	return base * scale
}

func accentSurface(c *ui.Context) ui.Color {
	return c.Theme().Selection
}

func card(c *ui.Context) ui.Element {
	return ui.Column(c).FillWidth().MinWidth(0).Padding(18).Gap(12).
		Background(c.Theme().Surface).Border(1, c.Theme().Border).Radius(14)
}

type buttonTone uint8

const (
	quiet buttonTone = iota
	filled
	tonal
	selected
	destructive
	negative
)

// A composed native control, with one accessible name and keyboard focus.
// SVG icons stay sharp at any DPI; selection never relies on color alone.
func (a *App) control(c *ui.Context, label, icon string, tone buttonTone) ui.Element {
	t, p := c.Theme(), a.palette
	e := ui.ButtonBase(c).Label(label).Row().AlignItems(ui.Center).Justify(ui.Center).
		Padding(8, 12).Gap(7).Radius(8).MinWidth(0).MinHeight(36)
	bg, fg := ui.Transparent, t.TextMuted
	switch tone {
	case filled:
		bg, fg = ui.Hex(appearance.Hex(p.Accent)), ui.Hex(appearance.Hex(p.AccentText))
		if p.AccentBorder.A != 0 {
			e.Border(2, ui.Hex(appearance.Hex(p.AccentBorder))).FocusRingOffset(2)
		}
	case tonal, selected:
		bg, fg = accentSurface(c), t.Accent
	case destructive:
		fg = t.Danger
	case negative:
		bg, fg = t.Surface.Mix(t.Danger, .12), t.Danger
	}
	if e.Pressed() {
		switch tone {
		case filled:
			bg = ui.Hex(appearance.Hex(p.AccentPressed))
		case negative:
			bg = bg.Mix(t.Danger, .14)
		default:
			bg = t.SurfacePressed
		}
	} else if e.Hovered() {
		switch tone {
		case filled:
			bg = ui.Hex(appearance.Hex(p.AccentHover))
		case negative:
			bg = t.Surface.Mix(t.Danger, .16)
		default:
			bg = t.SurfaceHover
		}
	}
	e.Background(bg).TextColor(fg).Selected(tone == selected || tone == negative)
	e.Children(func() {
		if glyph := icons[icon]; glyph != nil {
			ui.Icon(c, glyph).Size(17, 17).Shrink(0)
		}
		ui.Text(c, label).SingleLine()
	})
	return e
}

// primaryControl replaces MyGo's PrimaryButton, whose fill is the ink token.
func (a *App) primaryControl(c *ui.Context, label string) ui.Element {
	t := c.Theme()
	return a.control(c, label, "", filled).Padding(t.Space(1.5), t.Space(3.5)).MinHeight(0)
}

// reaction is a compact selected-state control for like/dislike. BYR has no
// cancellation endpoint, so a selected reaction is disabled only by the caller
// when another network action is already running.
func (a *App) reaction(c *ui.Context, label, icon string, isSelected, isNegative bool, run func()) {
	a.reactionDisabled(c, label, icon, isSelected, isNegative, a.busy, run)
}

func (a *App) reactionDisabled(c *ui.Context, label, icon string, isSelected, isNegative, disabled bool, run func()) {
	tone := quiet
	switch {
	case isSelected && isNegative:
		tone = negative
	case isSelected:
		tone = selected
	}
	e := a.control(c, label, icon, tone).Disabled(disabled)
	if e.Clicked() {
		run()
	}
}

// textLink is a title-like button with left alignment, used by list cards.
func textLink(c *ui.Context, label string, run func(), disabled bool) {
	e := ui.ButtonBase(c).Label(label).Row().AlignItems(ui.Center).Justify(ui.Start).
		Grow(1).MinWidth(0).Padding(0).Gap(4).Radius(6).Disabled(disabled)
	if e.Hovered() {
		e.TextColor(c.Theme().Accent)
	} else {
		e.TextColor(c.Theme().Text)
	}
	e.Children(func() { ui.Text(c, label).Bold().MaxLines(2).Ellipsis("…") })
	if e.Clicked() {
		run()
	}
}

func (a *App) action(c *ui.Context, label, icon string, tone buttonTone, run func()) {
	if a.control(c, label, icon, tone).Disabled(a.busy).Clicked() {
		run()
	}
}

func badge(c *ui.Context, label string, color ui.Color) {
	size := max(float32(12), c.Theme().FontSize*0.85)
	ui.Text(c, label).FontSize(size).TextColor(color).Padding(3, 8).
		Background(c.Theme().Surface.Mix(color, .12)).Radius(6).SingleLine()
}

func (a *App) avatar(c *ui.Context, u forum.User, size float32) {
	e := ui.ButtonBase(c).Size(size, size).Shrink(0).Radius(size / 2).
		Background(accentSurface(c)).TextColor(c.Theme().Accent).
		Label("查看用户 " + u.DisplayName()).Disabled(a.busy || u.Anonymous() || u.ID == "")
	e.Children(func() {
		if u.FaceURL != "" {
			ui.Column(c).Size(size, size).Clip().Children(func() { a.image(c, u.FaceURL, size, size, false) })
		} else {
			ui.Row(c).Fill().Center().Children(func() {
				name := strings.TrimSpace(u.DisplayName())
				initial := "?"
				if r := []rune(name); len(r) > 0 {
					initial = strings.ToUpper(string(r[0]))
				}
				ui.Text(c, initial).FontSize(size * .4).Bold()
			})
		}
	})
	if e.Clicked() {
		a.navigate(Route{Page: "user", Name: string(u.ID)}, true)
	}
}

func emptyState(c *ui.Context, icon, title, detail string) {
	ui.Column(c).Grow(1).FillWidth().FillHeight().Center().Padding(32).Gap(10).Children(func() {
		if glyph := icons[icon]; glyph != nil {
			ui.Icon(c, glyph).Size(30, 30).TextColor(c.Theme().TextMuted)
		}
		ui.Text(c, title).Bold().TextColor(c.Theme().TextMuted)
		if detail != "" {
			ui.Text(c, detail).TextColor(c.Theme().TextMuted)
		}
	})
}

func (a *App) emptyRequestState(c *ui.Context, icon, title, detail string) {
	if a.busy && a.pageLoading {
		emptyState(c, "clock", "正在加载…", "请稍候，内容加载完成后会显示在这里。")
		return
	}
	if a.failed {
		emptyState(c, "alert", "加载失败", a.message)
		return
	}
	emptyState(c, icon, title, detail)
}
