package ui

import (
	"image"
	"image/color"

	"gioui.org/app"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/clip"
	"gioui.org/op/paint"
)

type systemBarColors struct {
	status, navigation color.NRGBA
}

func (a *App) backgroundBars() systemBarColors {
	return systemBarColors{status: a.palette.Background, navigation: a.palette.Background}
}

func (a *App) syncSystemBars(bars systemBarColors) {
	if bars == a.systemBars {
		return
	}
	if window, ok := a.window.(interface {
		SetSystemBarColors(status, navigation color.NRGBA)
	}); ok {
		window.SetSystemBarColors(bars.status, bars.navigation)
		a.systemBars = bars
	}
}

// LayoutFrame keeps all widget and input ops in Gio's safe viewport, including
// when an IME or side navigation bar reduces it. System bars outside the
// surface are colored by the window; translucent bars inside it also get a
// matching paint-only backdrop.
func (a *App) LayoutFrame(ops *op.Ops, event app.FrameEvent) {
	gtx := app.NewContext(ops, event)
	size := gtx.Constraints.Max
	gtx.Constraints = layout.Exact(image.Pt(max(0, size.X), max(0, size.Y)))
	safe := image.Rectangle{Max: gtx.Constraints.Max}
	content := clip.Rect(safe).Push(ops)
	_, bars := a.layout(gtx)
	if bars == (systemBarColors{}) {
		// Layout recovered from a panic. Discard potentially unbalanced ops.
		ops.Reset()
		return
	}
	content.Pop()

	if event.Insets != (app.Insets{}) {
		// NewContext has already translated the origin to the safe viewport.
		origin := image.Pt(event.Metric.Dp(event.Insets.Left), event.Metric.Dp(event.Insets.Top))
		frame := image.Rectangle{Max: event.Size}.Sub(origin)
		fill := func(rect image.Rectangle, c color.NRGBA) {
			if rect = rect.Intersect(frame); !rect.Empty() {
				paint.FillShape(ops, c, clip.Rect(rect).Op())
			}
		}
		x0, y0, x1, y1 := frame.Min.X, frame.Min.Y, frame.Max.X, frame.Max.Y
		x, y := safe.Max.X, safe.Max.Y
		fill(image.Rect(x0, y0, x1, 0), bars.status)
		fill(image.Rect(x0, 0, 0, y), bars.navigation)
		fill(image.Rect(x, 0, x1, y), bars.navigation)
		fill(image.Rect(x0, y, x1, y1), bars.navigation)
	}
	a.syncSystemBars(bars)
}
