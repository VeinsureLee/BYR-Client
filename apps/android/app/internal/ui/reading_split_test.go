package ui

import (
	"context"
	"encoding/json"
	"image"
	"net/http"
	"net/http/httptest"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"gioui.org/f32"
	"gioui.org/io/input"
	"gioui.org/io/pointer"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/unit"

	"github.com/VeinsureLee/BYR-Client/core/forum"
)

func TestReadingPaneWidths(t *testing.T) {
	for _, tc := range []struct {
		width       int
		dp, sp      float32
		left, right int
	}{
		{839, 1, 1, 0, 0}, {840, 1, 1, 388, 388}, {841, 1, 1, 388, 389},
		{840, 1, 1.3, 0, 0}, {1062, 1, 1.3, 0, 0}, {1064, 1, 1.3, 500, 500},
		{840, 1, .9, 388, 388}, {1155, 1.375, 1.375, 533, 534},
	} {
		gtx := layout.Context{Constraints: layout.Exact(image.Pt(tc.width, 760)), Metric: unit.Metric{PxPerDp: tc.dp, PxPerSp: tc.sp}}
		if left, right := readingPaneWidths(gtx); left != tc.left || right != tc.right {
			t.Errorf("width=%d metric=%+v: panes %d/%d, want %d/%d", tc.width, gtx.Metric, left, right, tc.left, tc.right)
		}
	}
}

type readingTestFrame struct {
	router input.Router
	ops    op.Ops
	nodes  []input.SemanticNode
}

func (f *readingTestFrame) draw(t *testing.T, a *App, width int, scale float32) {
	t.Helper()
	f.ops.Reset()
	size := image.Pt(width, 760)
	dims := a.Layout(layout.Context{Ops: &f.ops, Source: f.router.Source(), Constraints: layout.Exact(size),
		Metric: unit.Metric{PxPerDp: 1, PxPerSp: scale}, Now: time.Now()})
	if dims.Size != size || a.renderPanic != "" {
		t.Fatalf("layout = %v, panic = %q; want %v", dims.Size, a.renderPanic, size)
	}
	f.router.Frame(&f.ops)
	f.nodes = f.router.AppendSemantics(f.nodes[:0])
}

func (f *readingTestFrame) node(label string) (match input.SemanticDesc) {
	for _, node := range f.nodes {
		if node.Desc.Label == label {
			match = node.Desc
			if match.Gestures&input.ClickGesture != 0 {
				break
			}
		}
	}
	return match
}

func (f *readingTestFrame) tap(t *testing.T, label string) {
	t.Helper()
	node := f.node(label)
	if node.Bounds.Empty() || node.Gestures&input.ClickGesture == 0 {
		t.Fatalf("missing tap target %q (%+v)", label, node)
	}
	p := node.Bounds.Min.Add(node.Bounds.Size().Div(2))
	f.router.Queue(
		pointer.Event{Source: pointer.Touch, Kind: pointer.Press, PointerID: 1, Position: f32.Pt(float32(p.X), float32(p.Y))},
		pointer.Event{Source: pointer.Touch, Kind: pointer.Release, PointerID: 1, Position: f32.Pt(float32(p.X), float32(p.Y))},
	)
}

func TestReadingSplitSwitchRetryResizeAndBack(t *testing.T) {
	var requests, bRequests atomic.Int64
	started, canceled, release := make(chan struct{}), make(chan struct{}), make(chan struct{})
	var once sync.Once
	unblock := func() { once.Do(func() { close(release) }) }
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		requests.Add(1)
		w.Header().Set("Content-Type", "application/json")
		switch r.URL.Path {
		case "/open/threads/Go/5.json":
			close(started)
			<-r.Context().Done()
			close(canceled)
			<-release
			_ = json.NewEncoder(w).Encode(forum.Thread{ID: "5", Title: "Earlier response", Board: "Go"})
		case "/open/threads/Go/6.json":
			if bRequests.Add(1) == 1 {
				http.Error(w, "temporary", http.StatusBadGateway)
				return
			}
			thread := longThreadFixture(20)
			thread.ID, thread.Title = "6", "Current response"
			for i := range thread.Articles {
				thread.Articles[i].Author = forum.User{}
			}
			_ = json.NewEncoder(w).Encode(thread)
		default:
			_, _ = w.Write([]byte(`{"code":"0000"}`))
		}
	}))
	defer server.Close()
	defer unblock()

	a := compactBoardFixture(t, 30)
	a.core = interactionApp(t, server.URL).core
	defer a.Close()
	a.stack[1].Number = 2
	boardRoute := a.current()
	a.board.Articles[0].IsTop = true
	a.board.Pagination = forum.Pagination{CurrentPage: 2, TotalPages: 4}
	a.setBoardPinnedExpanded(boardRoute, true)
	boardList := a.mobileList(boardListKey(boardRoute))
	boardList.Position = layout.Position{First: 4, Offset: 7}
	var f readingTestFrame
	f.draw(t, a, 840, 1)
	f.tap(t, "Go 主题 5")
	f.draw(t, a, 840, 1)
	select {
	case <-started:
	case <-time.After(3 * time.Second):
		t.Fatal("first read did not start")
	}
	a.busySince = time.Time{} // Render the slow-read UI without sleeping.
	f.draw(t, a, 840, 1)
	left := image.Rect(24, 56, 412, 688)
	right := image.Rect(428, 56, 816, 688)
	if topic := f.node("Go 主题 5"); !topic.Selected || !topic.Bounds.In(left) || topic.Bounds.Empty() {
		t.Fatalf("selected topic not visible in the left pane: %+v", topic)
	}
	if loading := f.node("正在加载主题…").Bounds; loading.Empty() || !loading.Min.In(right) {
		t.Fatalf("loading not confined to right pane: %v", loading)
	}
	topicBefore := f.node("Go 主题 6").Bounds
	f.tap(t, "Go 主题 6")
	f.draw(t, a, 840, 1)
	waitForIdle(t, a)
	select {
	case <-canceled:
	case <-time.After(3 * time.Second):
		t.Fatal("the superseded read was not canceled")
	}
	unblock()
	f.draw(t, a, 840, 1)
	if !a.failed || a.thread.ID != "" || a.current().ID != "6" || len(a.stack) != 3 || a.stack[1] != boardRoute {
		t.Fatalf("failed switch: stack=%+v thread=%q failed=%v", a.stack, a.thread.ID, a.failed)
	}
	if node := f.node("Go 主题 6"); !node.Selected || node.Bounds != topicBefore {
		t.Fatalf("right-hand failure moved or deselected the topic: %+v, before=%v", node, topicBefore)
	}
	if retry := f.node("重试").Bounds; retry.Empty() || !retry.In(right) {
		t.Fatalf("retry not confined to right pane: %v", retry)
	}
	// The selected topic is a no-op (retry is explicit). It never grows the stack.
	f.tap(t, "Go 主题 6")
	f.draw(t, a, 840, 1)
	if bRequests.Load() != 1 || !a.failed || len(a.stack) != 3 {
		t.Fatal("clicking the selected topic retried or navigated")
	}
	f.tap(t, "重试")
	f.draw(t, a, 840, 1)
	waitForIdle(t, a)
	f.draw(t, a, 840, 1)
	if title := f.node("Current response").Bounds; a.failed || a.thread.ID != "6" || bRequests.Load() != 2 || title.Empty() || !title.Min.In(right) {
		t.Fatalf("retry did not load in right pane: thread=%q requests=%d failed=%v title=%v", a.thread.ID, bRequests.Load(), a.failed, title)
	}

	// Navigation must not cancel writes, even when the left pane is clickable.
	finishWrite := make(chan struct{})
	writeCtx := make(chan context.Context, 1)
	a.run("write", func(ctx context.Context) (func(), error) {
		writeCtx <- ctx
		<-finishWrite
		return nil, nil
	})
	ctx := <-writeCtx
	f.tap(t, "Go 主题 5")
	f.draw(t, a, 840, 1)
	writeWasCanceled := ctx.Err() != nil || !a.busy || a.current().ID != "6"
	close(finishWrite)
	waitForIdle(t, a)
	if writeWasCanceled {
		t.Fatal("selecting a sibling interrupted a write")
	}

	readList := a.mobileList(listKey{Page: PageThread, Name: "Go", ID: "6", Number: 1})
	readList.Position.First, readList.Position.Offset = 3, 12
	before := requests.Load()
	for _, tc := range []struct {
		width int
		scale float32
		split bool
	}{
		{840, 1, true}, {839, 1, false}, {840, 1.3, false}, {1064, 1.3, true}, {840, 1, true},
	} {
		f.draw(t, a, tc.width, tc.scale)
		if nav := f.node("搜索").Bounds; !nav.Empty() != tc.split {
			t.Errorf("%dpx at %.1fx: split nav = %v, want %v", tc.width, tc.scale, nav, tc.split)
		}
		if (f.node("Go 主题 6").Label != "") != tc.split {
			t.Errorf("%dpx at %.1fx: source list visibility does not match split=%v", tc.width, tc.scale, tc.split)
		}
		if readList.Position.First != 3 || readList.Position.Offset != 12 || boardList.Position.First != 4 || boardList.Position.Offset != 7 {
			t.Fatalf("resize changed reading position: thread=%+v board=%+v", readList.Position, boardList.Position)
		}
	}
	f.tap(t, "返回")
	f.draw(t, a, 840, 1)
	f.draw(t, a, 840, 1)
	if a.current() != boardRoute || len(a.stack) != 2 || !a.boardPinnedExpanded(boardRoute) ||
		boardList.Position.First != 4 || boardList.Position.Offset != 7 || len(a.board.Articles) != 30 || f.node("第 2 / 4 页").Bounds.Empty() {
		t.Fatalf("board was not restored: route=%+v position=%+v board=%q", a.current(), boardList.Position, a.board.Name)
	}
	if a.busy || requests.Load() != before {
		t.Fatalf("resize/back made requests: before=%d after=%d busy=%t", before, requests.Load(), a.busy)
	}
}

func TestReadingSplitRequiresSourceAndCurrentSession(t *testing.T) {
	a := previewAppWithCore(t)
	defer a.Close()
	board := Route{Page: PageBoard, Name: "Go", Number: 2}
	a.board = forum.Board{Name: "Go", Articles: []forum.Article{{ID: "42", Title: "Board topic"}}}
	a.thread = sampleThread()
	thread := Route{Page: PageThread, Name: "Go", Number: 1, ID: "42"}
	var f readingTestFrame
	for _, page := range []Page{PageSearch, PageRefers, PageHistory, PageBoard} {
		a.stack = []Route{{Page: page, Name: board.Name, Number: board.Number}, thread}
		f.draw(t, a, 840, 1)
		if !f.node("搜索").Bounds.Empty() || !f.node("Board topic").Bounds.Empty() {
			t.Errorf("direct thread from %v acquired a split", page)
		}
	}
	thread.readingFrom = &boardReadingSource{route: board, board: a.board, generation: a.core.SessionInfo().Generation + 1}
	a.stack = []Route{board, thread}
	f.draw(t, a, 840, 1)
	if !f.node("搜索").Bounds.Empty() || !f.node("Board topic").Bounds.Empty() {
		t.Fatal("a board snapshot from a different session was rendered")
	}
}
