package ui

import (
	"context"
	"image"
	"image/color"
	"testing"
	"time"

	"gioui.org/gpu/headless"
	"gioui.org/io/input"
	"gioui.org/io/key"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/paint"
	"gioui.org/unit"

	"github.com/VeinsureLee/BYR-Client/core/appearance"
	"github.com/VeinsureLee/BYR-Client/core/application"
)

func setThemePreferenceForTest(t *testing.T, a *App, mode int) {
	t.Helper()
	if a.core == nil {
		t.Fatal("theme test app has no shared core")
	}
	if err := a.core.UpdatePreferences(context.Background(), application.PreferencePatch{Theme: &mode}); err != nil {
		t.Fatal(err)
	}
}

func TestAndroidPaletteIsOwnedByEachApp(t *testing.T) {
	t.Parallel()
	light := previewAppWithCore(t)
	dark := previewAppWithCore(t)
	light.applyTheme()
	setThemePreferenceForTest(t, dark, 2)
	pine := string(appearance.Pine)
	if err := dark.core.UpdatePreferences(context.Background(), application.PreferencePatch{ColorScheme: &pine}); err != nil {
		t.Fatal(err)
	}
	dark.applyTheme()
	fresh := previewApp(t)
	for _, tc := range []struct {
		app  *App
		want appearance.Palette
	}{
		{light, appearance.Resolve(appearance.BYRBlue, false)},
		{dark, appearance.Resolve(appearance.Pine, true)},
		{fresh, appearance.Resolve(appearance.BYRBlue, false)},
	} {
		if tc.app.palette != tc.want || tc.app.theme.Bg != tc.want.Background ||
			tc.app.theme.ContrastBg != tc.want.Accent || tc.app.hintColor() == dark.hintColor() && tc.app != dark {
			t.Fatalf("palette from another App: palette=%+v theme=%+v hint=%v", tc.app.palette, tc.app.theme.Palette, tc.app.hintColor())
		}
	}
}

func TestAndroidPaletteChoiceUpdatesLiveThemeWithoutResettingPageState(t *testing.T) {
	server := newInteractionServer(t)
	a := interactionApp(t, server.server.URL)
	defer a.Close()
	theme := 2
	scheme := string(appearance.BYRBlue)
	fontScale := float32(1.2)
	ipv6 := true
	if err := a.core.UpdatePreferences(context.Background(), application.PreferencePatch{
		Theme: &theme, ColorScheme: &scheme, FontScale: &fontScale, IPv6: &ipv6,
	}); err != nil {
		t.Fatal(err)
	}
	a.stack = []Route{{Page: PageHome}}
	a.openSettings()
	renderAppAt(t, a, 420, 700, 1)
	for _, scheme := range appearance.Schemes() {
		if a.clicks["settings-scheme:"+string(scheme)] == nil {
			t.Fatalf("settings omitted the %s palette option", scheme)
		}
	}
	originalStack := append([]Route(nil), a.stack...)

	a.click("settings-scheme:" + string(appearance.Pine)).Click()
	renderAppAt(t, a, 420, 700, 1)
	renderAppAt(t, a, 420, 700, 1)
	got := a.core.Preferences()
	if got.ColorScheme != string(appearance.Pine) || got.Theme != 2 || got.FontScale != 1.2 || !got.IPv6 {
		t.Fatalf("pine selection changed unrelated preferences: %+v", got)
	}
	want := appearance.Resolve(appearance.Pine, true)
	if !a.dark || a.colorScheme != string(appearance.Pine) || a.palette.Accent != want.Accent || a.palette.Selection != want.Selection || a.theme.ContrastFg != want.AccentText {
		t.Fatalf("live pine palette mismatch: dark=%v scheme=%q accent=%v selection=%v contrast=%v want=%+v", a.dark, a.colorScheme, a.palette.Accent, a.palette.Selection, a.theme.ContrastFg, want)
	}
	if len(a.stack) != len(originalStack) || a.stack[0] != originalStack[0] {
		t.Fatalf("palette change navigated away from settings: %+v", a.stack)
	}

	a.click("settings-scheme:" + string(appearance.NailongYellow)).Click()
	renderAppAt(t, a, 420, 700, 1)
	renderAppAt(t, a, 420, 700, 1)
	if want := appearance.Resolve(appearance.NailongYellow, true); a.palette != want || a.theme.ContrastBg != want.Accent {
		t.Fatalf("live dark Nailong palette = %+v, want %+v", a.palette, want)
	}
	a.click("settings-theme:light").Click()
	renderAppAt(t, a, 420, 700, 1)
	renderAppAt(t, a, 420, 700, 1)
	if got := a.core.Preferences(); got.ColorScheme != string(appearance.NailongYellow) || got.Theme != 1 || got.FontScale != fontScale || !got.IPv6 {
		t.Fatalf("selected scheme or unrelated settings lost: %+v", got)
	}
	if want := appearance.Resolve(appearance.NailongYellow, false); a.palette != want || a.theme.ContrastFg != want.AccentText {
		t.Fatalf("live light Nailong palette = %+v, want %+v", a.palette, want)
	}
}

func TestAndroidNailongFilledButtonPaintsBoundaryAndFocusGap(t *testing.T) {
	const w, h, top = 160, 72, 12
	window, err := headless.NewWindow(w, h)
	if err != nil {
		t.Skipf("headless renderer unavailable: %v", err)
	}
	defer window.Release()
	a := previewApp(t)
	var router input.Router
	var ops op.Ops
	gtx := layout.Context{
		Ops: &ops, Source: router.Source(), Now: time.Now(),
		Constraints: layout.Exact(image.Pt(w, h)),
		Metric:      unit.Metric{PxPerDp: 1, PxPerSp: 1},
	}
	frame := func() {
		t.Helper()
		ops.Reset()
		paint.Fill(gtx.Ops, a.palette.Surface)
		layout.Inset{Top: top, Left: 12, Right: 12}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			dims, _ := a.primaryButton(gtx, "post", "发帖")
			return dims
		})
		router.Frame(&ops)
		if err := window.Frame(&ops); err != nil {
			t.Fatal(err)
		}
	}
	a.setPalette(appearance.NailongYellow, false)
	frame()
	gtx.Execute(key.FocusCmd{Tag: a.click("post")})
	for _, dark := range []bool{false, true} {
		a.setPalette(appearance.NailongYellow, dark)
		frame()
		img := image.NewRGBA(image.Rect(0, 0, w, h))
		if err := window.Screenshot(img); err != nil {
			t.Fatal(err)
		}
		p := a.palette
		for dy, want := range map[int]color.NRGBA{-3: p.AccentInk, -1: p.Surface, 1: p.AccentBorder, 3: p.Accent} {
			got := color.NRGBAModel.Convert(img.At(w/2, top+dy)).(color.NRGBA)
			if got != want {
				t.Errorf("dark=%v y=%d: got %s, want %s", dark, top+dy, appearance.Hex(got), appearance.Hex(want))
			}
		}
	}
}
