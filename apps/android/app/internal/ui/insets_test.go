package ui

import (
	"image"
	"image/color"
	"testing"
	"time"

	"gioui.org/app"
	"gioui.org/f32"
	"gioui.org/gpu/headless"
	"gioui.org/io/input"
	"gioui.org/io/pointer"
	"gioui.org/op"
	"gioui.org/unit"

	"github.com/VeinsureLee/BYR-Client/core/appearance"
	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/VeinsureLee/BYR-Client/core/forum"
)

type recordingSystemBarWindow struct {
	noopInvalidator
	colors []systemBarColors
}

func (w *recordingSystemBarWindow) SetSystemBarColors(status, navigation color.NRGBA) {
	w.colors = append(w.colors, systemBarColors{status: status, navigation: navigation})
}

func TestSystemBarColorsAndSafeViewportFollowRenderedChrome(t *testing.T) {
	a := previewAppWithCore(t)
	t.Cleanup(a.Close)
	window := &recordingSystemBarWindow{}
	a.window = window
	a.thread = sampleThread()
	a.board = forum.Board{Name: "Go"}
	a.compose.ready = true
	board := Route{Page: PageBoard, Name: "Go"}
	thread := Route{Page: PageThread, Name: "Go", ID: "42", readingFrom: &boardReadingSource{
		route: board, board: a.board, generation: a.core.SessionInfo().Generation,
	}}
	var router input.Router
	var ops op.Ops
	small := app.FrameEvent{Size: image.Pt(640, 1080), Metric: unit.Metric{PxPerDp: 2, PxPerSp: 2},
		Insets: app.Insets{Top: 24, Bottom: 24}}
	// A side navigation bar leaves less than the 840dp split threshold here.
	landscape := app.FrameEvent{Size: image.Pt(872, 370), Metric: unit.Metric{PxPerDp: 1, PxPerSp: 1},
		Insets: app.Insets{Top: 24, Right: 48}}
	wide := landscape
	wide.Size.X = 1000
	keyboard := small
	keyboard.Insets.Bottom = 264

	cases := []struct {
		name      string
		event     app.FrameEvent
		safe      image.Rectangle
		stack     []Route
		bottomNav bool
		sideNav   bool
	}{
		{"small tab", small, image.Rect(0, 48, 640, 1032), []Route{{Page: PageSearch}}, true, false},
		{"small reading", small, image.Rect(0, 48, 640, 1032), []Route{board, thread}, false, false},
		{"landscape reading with three-button sidebar", landscape, image.Rect(0, 24, 824, 370), []Route{board, thread}, false, true},
		{"wide split keeps side navigation", wide, image.Rect(0, 24, 952, 370), []Route{board, thread}, false, true},
		{"editing with IME", keyboard, image.Rect(0, 48, 640, 552), []Route{{Page: PageCompose}}, false, false},
		{"back to tab", small, image.Rect(0, 48, 640, 1032), []Route{{Page: PageSearch}}, true, false},
	}
	for _, scheme := range []appearance.Scheme{appearance.BYRBlue, appearance.NailongYellow} {
		for _, mode := range []struct {
			name  string
			theme int
		}{{"light", 1}, {"dark", 2}} {
			schemeName := string(scheme)
			if err := a.core.UpdatePreferences(t.Context(), application.PreferencePatch{ColorScheme: &schemeName, Theme: &mode.theme}); err != nil {
				t.Fatal(err)
			}
			p := appearance.Resolve(scheme, mode.theme == 2)
			for _, tc := range cases {
				t.Run(string(scheme)+"/"+mode.name+"/"+tc.name, func(t *testing.T) {
					a.stack = tc.stack
					event := tc.event
					event.Source, event.Now = router.Source(), time.Now()
					a.LayoutFrame(&ops, event)
					if a.renderPanic != "" {
						t.Fatal(a.renderPanic)
					}
					want := systemBarColors{status: p.Surface, navigation: p.Background}
					if tc.bottomNav {
						want.navigation = p.Surface
					}
					if n := len(window.colors); n == 0 || window.colors[n-1] != want {
						t.Fatalf("window updates %v; want latest %+v", window.colors, want)
					}
					router.Frame(&ops)
					var navButton bool
					nodes := router.AppendSemantics(nil)
					for _, node := range nodes {
						if node.Desc.Gestures&input.ClickGesture != 0 && node.Desc.Label == "发帖" {
							navButton = true
							if !node.Desc.Bounds.In(tc.safe) || node.Desc.Bounds.Empty() {
								t.Errorf("compose nav button at %v outside %v", node.Desc.Bounds, tc.safe)
							}
						}
					}
					if want := tc.bottomNav || tc.sideNav; navButton != want {
						t.Fatalf("compose nav button visible = %t, want %t", navButton, want)
					}
					// Semantic bounds come from individual widgets; hit testing also
					// honors parent clips, including for partially visible list rows.
					sample := f32.Pt(float32(tc.safe.Max.X)+1, float32(tc.safe.Max.Y)/2)
					if tc.safe.Max.Y < event.Size.Y {
						sample = f32.Pt(float32(tc.safe.Max.X)/2, float32(tc.safe.Max.Y)+1)
					}
					if id, ok := router.SemanticAt(sample); ok {
						for _, node := range nodes {
							if node.ID == id && node.Desc.Gestures&input.ClickGesture != 0 {
								t.Errorf("system inset points to click target %+v", node.Desc)
							}
						}
					}
					router.Queue(
						pointer.Event{Source: pointer.Touch, Kind: pointer.Press, Position: sample},
						pointer.Event{Source: pointer.Touch, Kind: pointer.Release, Position: sample},
					)
					n := len(window.colors)
					a.LayoutFrame(&ops, event)
					if a.current() != tc.stack[len(tc.stack)-1] || a.renderPanic != "" {
						t.Fatalf("inset tap changed route to %+v or caused panic %q", a.current(), a.renderPanic)
					}
					if len(window.colors) != n {
						t.Fatalf("unchanged frame resent window options: %v", window.colors[n:])
					}
					router.Frame(&ops)
				})
			}
		}
	}
}

func TestFrameInsetsPaintOnlySystemSurfaces(t *testing.T) {
	const w, h = 320, 540
	window, err := headless.NewWindow(w, h)
	if err != nil {
		t.Skipf("headless renderer unavailable: %v", err)
	}
	t.Cleanup(window.Release)
	a := previewApp(t)
	t.Cleanup(a.Close)
	var router input.Router
	var ops op.Ops
	event := app.FrameEvent{Size: image.Pt(w, h), Metric: unit.Metric{PxPerDp: 1, PxPerSp: 1},
		Insets: app.Insets{Top: 24, Left: 4, Right: 8, Bottom: 24}, Source: router.Source()}
	img := image.NewRGBA(image.Rect(0, 0, w, h))
	for _, dark := range []bool{false, true} {
		a.setPalette(appearance.NailongYellow, dark)
		for _, page := range []Page{PageSearch, PageThread} {
			a.stack = []Route{{Page: page}}
			event.Now = time.Now()
			a.LayoutFrame(&ops, event)
			if a.renderPanic != "" {
				t.Fatal(a.renderPanic)
			}
			if err := window.Frame(&ops); err != nil {
				t.Fatal(err)
			}
			if err := window.Screenshot(img); err != nil {
				t.Fatal(err)
			}
			bottom := a.palette.Background
			if page == PageSearch {
				bottom = a.palette.Surface
			}
			for point, want := range map[image.Point]color.NRGBA{
				image.Pt(6, 23):    a.palette.Surface, // Status inset.
				image.Pt(6, 24):    a.palette.Surface, // Adjacent top bar.
				image.Pt(6, 515):   bottom,            // Last row of safe content.
				image.Pt(6, 516):   bottom,            // First row of navigation inset.
				image.Pt(w-1, 350): bottom,            // Side navigation inset.
				image.Pt(0, h-1):   bottom,            // Bottom corner.
			} {
				if got := color.NRGBAModel.Convert(img.At(point.X, point.Y)); got != want {
					t.Errorf("dark=%t page=%v pixel %v: got %v, want %v", dark, page, point, got, want)
				}
			}
		}
	}
}
