package ui

import (
	"time"

	"gioui.org/layout"
)

// A list lays out focus neighbors as well as visible rows. And even a visible
// row can contain many offscreen blocks. Keep media side effects out of row
// measurement; intersect the local media bounds after the list resolves scroll.
type threadImageUse struct {
	row, top, height int
	raw              string
	next             time.Time
}

func (a *App) finishThreadImages(pos layout.Position, viewport int) {
	end := pos.First + pos.Count
	y := -pos.Offset
	for i := pos.First; i < end; i++ {
		h := a.threadRowSizes[i]
		a.threadRowSizes[i] = y
		y += h
	}
	for _, use := range a.threadImageUses {
		if use.row < pos.First || use.row >= end {
			continue
		}
		top := a.threadRowSizes[use.row] + use.top
		if top < viewport && top+use.height > 0 {
			entry := a.requestImage(use.raw, false)
			a.scheduleImageFrame(entry, use.next)
		}
	}
}

// trackThreadY is for the leading rigid children of a floor. Their heights,
// including optional pinned controls/badges, set the body origin.
func (a *App) trackThreadY(w layout.Widget) layout.FlexChild {
	return layout.Rigid(func(gtx layout.Context) layout.Dimensions {
		dims := w(gtx)
		if a.threadMediaRow >= 0 {
			a.threadMediaY += dims.Size.Y
		}
		return dims
	})
}
