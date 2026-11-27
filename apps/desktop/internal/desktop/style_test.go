package desktop

import (
	"image/color"
	"math"
	"testing"

	"github.com/VeinsureLee/BYR-Client/core/appearance"
	"github.com/egoist/mygo/ui"
)

func TestDesktopThemeMapsSharedAppearancePalettes(t *testing.T) {
	for _, scheme := range appearance.Schemes() {
		for _, dark := range []bool{false, true} {
			palette := appearance.Resolve(scheme, dark)
			theme := forumTheme(palette, dark, 1.2)
			checkmark := palette.AccentText
			if scheme == appearance.NailongYellow && !dark {
				checkmark = palette.Surface
			}
			if theme.Accent != ui.Hex(appearance.Hex(palette.AccentInk)) ||
				theme.AccentText != ui.Hex(appearance.Hex(checkmark)) ||
				theme.Selection != ui.Hex(appearance.Hex(palette.Selection)) {
				t.Errorf("%s dark=%v desktop theme did not map appearance tokens", scheme, dark)
			}
			if theme.Background != ui.Hex(appearance.Hex(palette.Background)) ||
				theme.Surface != ui.Hex(appearance.Hex(palette.Surface)) ||
				theme.Text != ui.Hex(appearance.Hex(palette.Text)) {
				t.Errorf("%s dark=%v desktop theme did not map neutral tokens", scheme, dark)
			}
			if theme.Focus != theme.Accent || math.Abs(float64(theme.FontSize)-16.8) > 0.0001 {
				t.Errorf("%s dark=%v focus/font = %v/%v", scheme, dark, theme.Focus, theme.FontSize)
			}
		}
	}
}

func TestDesktopNailongFilledButtonPaintsBoundaryAndFocusGap(t *testing.T) {
	p := appearance.Resolve(appearance.NailongYellow, false)
	a := &App{palette: p}
	view := ui.NewTester(func(c *ui.Context) {
		c.SetTheme(forumThemeWithPreferences(p, false, 1, c.Preferences()))
		ui.Column(c).Padding(12).Children(func() {
			a.control(c, "发帖", "plus", filled).Width(120)
		})
	}, 160, 80)
	view.SetPreferences(systemAccentPreferences())
	view.Frame()
	r, ok := view.Find("发帖")
	if !ok {
		t.Fatal("missing filled button")
	}
	x, y := int(r.X+r.W/2), int(r.Y)
	assertPixel := func(name string, dy int, want color.NRGBA) {
		t.Helper()
		got := color.NRGBAModel.Convert(view.Image().At(x, y+dy)).(color.NRGBA)
		if got != want {
			t.Errorf("%s at y=%d: got %s, want %s", name, y+dy, appearance.Hex(got), appearance.Hex(want))
		}
	}
	assertPixel("second boundary pixel", 1, p.AccentBorder)
	assertPixel("resting fill", 3, p.Accent)
	view.KeyDown(ui.KeyTab)
	if !view.Focused("发帖") {
		t.Fatal("Tab did not focus the filled button")
	}
	assertPixel("focus ring", -3, p.AccentInk)
	assertPixel("focus gap", -1, p.Background)
	view.Move(float32(x), float32(y+8))
	assertPixel("hover fill", 3, p.AccentHover)
	view.Press(float32(x), float32(y+8))
	assertPixel("pressed fill", 3, p.AccentPressed)
}
