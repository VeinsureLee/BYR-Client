package ui

import (
	"image"

	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/clip"
	"gioui.org/unit"

	"github.com/VeinsureLee/BYR-Client/core/forum"
)

const (
	widePageMargin unit.Dp = 24
	readingPaneGap unit.Dp = 16
)

// The board model is replaced, not edited in place (including its Articles
// slice). Keep the loaded value, while its scroll and pinned state continue
// to use the original board route's keys.
type boardReadingSource struct {
	route      Route
	board      forum.Board
	generation uint64
}

func (a *App) readingFromBoard() *boardReadingSource {
	r := a.current()
	source := r.readingFrom
	if r.Page != PageThread || source == nil || len(a.stack) < 2 ||
		a.stack[len(a.stack)-2] != source.route || a.core == nil ||
		a.core.SessionInfo().Generation != source.generation {
		return nil
	}
	return source
}

// The input width is the safe viewport, before layoutPageBody adds its margins.
func readingPaneWidths(gtx layout.Context) (left, right int) {
	width := gtx.Constraints.Max.X
	if width < gtx.Dp(840) {
		return 0, 0
	}
	budget := width - 2*gtx.Dp(widePageMargin) - gtx.Dp(readingPaneGap)
	left = budget / 2
	minWidth := 384 * max(gtx.Metric.PxPerDp, gtx.Metric.PxPerSp)
	if float32(left) < minWidth {
		return 0, 0
	}
	return left, budget - left
}

func (a *App) hasReadingSplit(gtx layout.Context) bool {
	left, _ := readingPaneWidths(gtx)
	return left > 0 && a.readingFromBoard() != nil
}

func (a *App) threadReadStatus() bool {
	return a.threadRetryPage > 0 && (a.busy && a.reading || !a.busy && a.failed)
}

func (a *App) readingSplit(gtx layout.Context, source *boardReadingSource, left, right int) layout.Dimensions {
	return layoutPageBody(gtx, PageBoard, func(gtx layout.Context) layout.Dimensions {
		active := a.current()
		var navigate func()
		// Empty/error states and virtual lists must be clipped to their own pane.
		pane := func(x, width int, content layout.Widget) {
			defer op.Offset(image.Pt(x, 0)).Push(gtx.Ops).Pop()
			size := image.Pt(width, gtx.Constraints.Max.Y)
			defer clip.Rect(image.Rectangle{Max: size}).Push(gtx.Ops).Pop()
			gtx.Constraints = layout.Exact(size)
			content(gtx)
		}
		pane(0, left, func(gtx layout.Context) layout.Dimensions {
			return a.boardList(gtx, source.route, source.board, active,
				func(board, id string) { navigate = func() { a.replaceBoardThread(source, board, id) } },
				func(user string) { navigate = func() { a.openUser(user) } })
		})
		pane(left+gtx.Dp(readingPaneGap), right, a.splitThreadPage)
		// Don't change the thread route or its model during either list's layout.
		if navigate != nil && a.current() == active {
			navigate()
		}
		return layout.Dimensions{Size: gtx.Constraints.Max}
	})
}

func (a *App) splitThreadPage(gtx layout.Context) layout.Dimensions {
	if a.threadReadStatus() && a.thread.ID == "" {
		if a.busy {
			return a.pendingPage(gtx, "正在加载主题…")
		}
		return a.requestErrorPage(gtx)
	}
	if a.message == "" || a.busy && !a.showLoading() {
		return a.threadPage(gtx)
	}
	// Paging and refresh can keep previously loaded floors visible while the
	// status and retry still belong to the detail pane.
	return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
		layout.Rigid(a.statusBar),
		layout.Flexed(1, a.threadPage),
	)
}
