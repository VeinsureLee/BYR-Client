package desktop

import (
	"context"
	"encoding/json"
	"fmt"
	"math"
	"strings"
	"sync"
	"testing"

	"github.com/VeinsureLee/BYR-Client/core/appearance"
	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/egoist/mygo/ui"
)

func readingFixture(t *testing.T, h *harness) Route {
	t.Helper()
	v := desktopLongThread(24)
	v.ID = "42"
	body, err := json.Marshal(v)
	if err != nil {
		t.Fatal(err)
	}
	h.mu.Lock()
	h.overrides = map[string]string{
		"/open/board/Go.json":      strings.Replace(boardFixture(30), `"page_all_count":1,"page_current_count":1`, `"page_all_count":5,"page_current_count":2`, 1),
		"/open/threads/Go/42.json": string(body),
		"/open/threads/Go/49.json": `{"id":49,"title":"读取 A","board_name":"Go","article":[{"id":49,"position":1,"content":"A 的正文"}]}`,
		"/open/threads/Go/50.json": `{"id":50,"title":"读取 B","board_name":"Go","article":[{"id":50,"position":1,"content":"B 的正文"}]}`,
	}
	h.mu.Unlock()
	return Route{Page: "board", Name: "Go", Number: 2, Sub: "archive"}
}

func readingRect(t *testing.T, h *harness, label string) ui.Rect {
	t.Helper()
	r, ok := h.view.Find(label)
	if !ok || r.W <= 0 || r.H <= 0 {
		t.Fatalf("missing bounds for %q: %+v; texts %q", label, r, h.view.Texts())
	}
	return r
}

func readingNear(t *testing.T, what string, got, want, tolerance float32) {
	t.Helper()
	if math.Abs(float64(got-want)) > float64(tolerance) {
		t.Errorf("%s = %.2f DIP, want %.2f ± %.2f", what, got, want, tolerance)
	}
}

func TestDesktopReadingGeometryAndReflow(t *testing.T) {
	h := newHarness(t)
	h.login()
	h.view.SetSize(1100, 760)
	h.goTo(readingFixture(t, h))
	board := readingRect(t, h, "主题列表")
	readingNear(t, "unselected board x", board.X, 24, 1)
	readingNear(t, "unselected board width", board.W, 1052, 1)
	h.click("主题 0")
	state := h.app.desktopListState(h.app.threadListKey())
	state.ScrollTo(3, ui.Start)
	h.view.Frame()
	h.mu.Lock()
	requests := len(h.requests)
	h.mu.Unlock()

	for _, tc := range []struct {
		width           int
		font, dpi, pane float32 // pane=0 means centered single column
	}{
		{1100, 1, 1, 514}, {1031, 1, 1, 0}, {1032, 1, 1, 480},
		{1440, 1, 1, 684}, {1700, 1, 1, 748},
		{1319, 1.3, 1.25, 0}, {1321, 1.3, 1.25, 624.5}, {1440, 1.3, 1.25, 684},
	} {
		t.Run(fmt.Sprintf("%d-font%.1f-dpi%.2f", tc.width, tc.font, tc.dpi), func(t *testing.T) {
			h.view.SetSize(tc.width, 760)
			h.view.SetScale(tc.dpi)
			h.view.SetPreferences(ui.Preferences{TextScale: tc.font})
			h.view.Frame()
			right := readingRect(t, h, "帖子正文")
			if tc.pane == 0 {
				if _, ok := h.view.Find("主题列表"); ok {
					t.Fatal("board list visible below the split threshold")
				}
				readingNear(t, "single reader width", right.W, 760, 1)
				readingNear(t, "single reader x", right.X, (float32(tc.width)-760)/2, 1)
			} else {
				left := readingRect(t, h, "主题列表")
				readingNear(t, "left gutter", left.X, (float32(tc.width)-2*tc.pane-24)/2, 1)
				readingNear(t, "left pane width", left.W, tc.pane, 1)
				readingNear(t, "right pane width", right.W, tc.pane, 1)
				readingNear(t, "pane difference", left.W-right.W, 0, 1/tc.dpi+.01)
				readingNear(t, "pane gap", right.X-left.X-left.W, 24, 1)
			}
			if first, _ := state.Visible(); first != 3 {
				t.Fatalf("reflow moved floor 3 to row %d", first)
			}
		})
	}

	nailong := string(appearance.NailongYellow)
	setNailongMode := func(mode int) {
		t.Helper()
		if err := h.app.Core.UpdatePreferences(context.Background(), application.PreferencePatch{Theme: &mode, ColorScheme: &nailong}); err != nil {
			t.Fatal(err)
		}
		h.view.Frame()
		if want := appearance.Resolve(appearance.NailongYellow, mode == 2); h.app.palette != want {
			t.Fatalf("Nailong palette not applied in reading mode %d", mode)
		}
	}
	setNailongMode(1)
	readingNear(t, "Nailong split board width", readingRect(t, h, "主题列表").W, 684, 1)
	h.click("专注阅读")
	setNailongMode(2)
	if _, ok := h.view.Find("主题列表"); ok {
		t.Fatal("board list visible in focus mode")
	}
	readingNear(t, "focused reader width", readingRect(t, h, "帖子正文").W, 760, 1)
	h.click("返回双栏")
	readingNear(t, "restored right pane", readingRect(t, h, "帖子正文").W, 684, 1)
	if first, _ := state.Visible(); first != 3 {
		t.Fatalf("focus toggle moved floor 3 to row %d", first)
	}
	h.mu.Lock()
	defer h.mu.Unlock()
	if len(h.requests) != requests {
		t.Fatalf("reflow or focus toggle requested %v", h.requests[requests:])
	}
}

func TestDesktopReadingSwitchRetryAndBack(t *testing.T) {
	h := newHarness(t)
	h.login()
	h.view.SetSize(1100, 760)
	source := readingFixture(t, h)
	h.goTo(source)
	state := h.app.desktopListState(routeArticleListKey(source))
	state.ScrollTo(7, ui.Start)
	h.view.Frame()
	gate := make(chan struct{})
	var once sync.Once
	release := func() { once.Do(func() { close(gate) }) }
	t.Cleanup(release)
	const pathA, pathB = "/open/threads/Go/49.json", "/open/threads/Go/50.json"
	h.mu.Lock()
	bodyB := h.overrides[pathB]
	h.overrides[pathB] = "{invalid"
	h.gates = map[string]chan struct{}{pathA: gate}
	h.mu.Unlock()
	if err := h.view.Click("主题 7"); err != nil {
		t.Fatal(err)
	}
	h.waitFor(func() bool { return h.count("GET "+pathA) == 1 })
	h.view.Frame()
	if loading := readingRect(t, h, "加载主题"); loading.X < 562 {
		t.Fatalf("loading outside right pane: %+v", loading)
	}
	if !h.view.Focused("主题 7") {
		t.Fatal("entering split did not retain board row focus")
	}
	h.click("主题 8")
	if retry := readingRect(t, h, "重新加载"); retry.X < 562 {
		t.Fatalf("retry outside right pane: %+v", retry)
	}
	if h.app.route.ID != "50" || h.app.boardReading.selected != "Go\x0050" {
		t.Fatalf("selected sibling was lost: route=%+v origin=%+v", h.app.route, h.app.boardReading)
	}
	h.mu.Lock()
	h.overrides[pathB] = bodyB
	h.mu.Unlock()
	h.click("重新加载")
	release()
	h.idle()
	h.has("B 的正文")
	if h.view.HasText("A 的正文") || h.count("GET "+pathB) != 2 {
		t.Fatal("stale A response replaced B, or retry did not read B again")
	}
	if first, _ := state.Visible(); first != 7 {
		t.Fatalf("sibling click moved board row 7 to %d", first)
	}
	h.has("第 2 / 5 页")
	h.has("已选")
	for _, width := range []int{1031, 1440} {
		h.view.SetSize(width, 760)
		h.view.Frame()
	}
	h.has("第 2 / 5 页")
	h.has("已选")
	if first, _ := state.Visible(); first != 7 {
		t.Fatalf("width change moved board row 7 to %d", first)
	}
	h.view.SetSize(1031, 760) // Back also restores the list when hidden.
	h.click("返回")
	if h.app.route != source || h.count("GET /open/board/Go.json") != 1 {
		t.Fatalf("Back did not reuse page 2 archive: route=%+v; requests=%d", h.app.route, h.count("GET /open/board/Go.json"))
	}
	h.has("已选")
	if first, _ := state.Visible(); first != 7 || !h.view.Focused("主题 8") {
		t.Fatalf("Back did not restore scroll and selected focus: row=%d focused=%t", first, h.view.Focused("主题 8"))
	}
	// A thread link not dispatched by the board list stays single, even
	// from the same board page after returning with a selected row.
	h.goTo(Route{Page: "thread", Name: "Go", ID: "50", Sub: "50"})
	if h.view.HasText("专注阅读") || h.view.HasText("主题列表") {
		t.Fatal("direct entry incorrectly inherited the board split")
	}
}

func TestDesktopReadingScrollPanesIndependently(t *testing.T) {
	h := newHarness(t)
	h.login()
	h.view.SetSize(1100, 760)
	source := readingFixture(t, h)
	h.goTo(source)
	h.click("主题 0")
	boardState := h.app.desktopListState(routeArticleListKey(source))
	threadState := h.app.desktopListState(h.app.threadListKey())
	left, right := readingRect(t, h, "主题列表"), readingRect(t, h, "帖子正文")
	h.view.Scroll(right.X+right.W/2, right.Y+right.H/2, 0, 700)
	floor, _ := threadState.Visible()
	if first, _ := boardState.Visible(); floor == 0 || first != 0 {
		t.Fatalf("scrolling right: board=%d, floor=%d", first, floor)
	}
	h.view.Scroll(left.X+left.W/2, left.Y+left.H/2, 0, 700)
	first, _ := boardState.Visible()
	if got, _ := threadState.Visible(); first < 2 || got != floor {
		t.Fatalf("scrolling left: board=%d, floor=%d (want %d)", first, got, floor)
	}
	h.click("返回")
	if got, _ := boardState.Visible(); got != first || !h.view.Focused("主题列表") {
		t.Fatalf("Back should not jump to the off-screen selected row: board=%d (want %d), list focused=%t", got, first, h.view.Focused("主题列表"))
	}
}

func TestDesktopReadingMetadataFitsBothLayouts(t *testing.T) {
	h := newHarness(t)
	h.login()
	h.view.SetSize(1100, 760)
	source := readingFixture(t, h)
	thread := desktopLongThread(3)
	thread.ID = "42"
	thread.BoardDescription = strings.Repeat("很长的版面名称", 20)
	thread.LastReplyTime = "1730000000"
	thread.Articles[0].Author.UserName = strings.Repeat("很长的楼主昵称", 20)
	thread.Articles[0].PostTime = "1730000100"
	longName := strings.Repeat("昵称", 48)
	board := forum.Board{Name: "Go", Description: thread.BoardDescription, Articles: []forum.Article{
		{ID: "42", Board: "Go", Title: "带长昵称的主题", Author: forum.User{ID: "alice", UserName: longName}, ReplyCount: 21, PostTime: "1730000001"},
		{ID: "43", Board: "Go", Title: "普通主题", Author: forum.User{ID: "bob"}, ReplyCount: 3, PostTime: "1730001800"},
	}}
	setFixture := func(path string, v any) {
		t.Helper()
		data, err := json.Marshal(v)
		if err != nil {
			t.Fatal(err)
		}
		h.mu.Lock()
		h.overrides[path] = string(data)
		h.mu.Unlock()
	}
	setFixture("/open/board/Go.json", board)
	setFixture("/open/threads/Go/42.json", thread)
	h.goTo(source)
	for _, labels := range [][2]string{{longName, "bob"}, {"21 回复", "3 回复"}, {formatTime(board.Articles[0].PostTime), formatTime(board.Articles[1].PostTime)}} {
		readingNear(t, "full-width metadata alignment", readingRect(t, h, labels[0]).X, readingRect(t, h, labels[1]).X, 1)
	}
	h.click("带长昵称的主题")
	h.view.SetPreferences(ui.Preferences{TextScale: 1.3})
	h.view.SetSize(1321, 760)
	h.view.Frame()
	left, right := readingRect(t, h, "主题列表"), readingRect(t, h, "帖子正文")
	within := func(pane ui.Rect, label string) {
		t.Helper()
		r := readingRect(t, h, label)
		if r.X < pane.X-1 || r.X+r.W > pane.X+pane.W+1 {
			t.Errorf("%q extends outside pane: %+v vs %+v", label, r, pane)
		}
	}
	within(left, longName+" · 21 回复 · "+formatTime(board.Articles[0].PostTime))
	for _, label := range []string{
		"版面：" + thread.BoardDescription + " · Go", thread.Title, "2 回复",
		"最后回复 " + formatTime(thread.LastReplyTime), "查看用户 " + thread.Articles[0].Author.DisplayName(),
		"#1", formatTime(thread.Articles[0].PostTime),
	} {
		within(right, label)
	}
}

func TestDesktopReadingOriginExpiresWithSession(t *testing.T) {
	h := newHarness(t)
	h.login()
	source := readingFixture(t, h)
	h.goTo(source)
	key := routeArticleListKey(source)
	state := h.app.desktopListState(key)
	h.click("主题 0")
	readingRect(t, h, "主题列表")
	if err := h.app.Core.Login(context.Background(), "bob", "pw", false); err != nil {
		t.Fatal(err)
	}
	h.view.Frame()
	if h.app.boardReading != nil || h.view.HasText("主题列表") || h.app.listStates[key] == state {
		t.Fatal("previous session's board origin survived session generation change")
	}
	h.click("返回")
	if h.app.route != source || h.count("GET /open/board/Go.json") != 2 {
		t.Fatal("new session reused the old board snapshot")
	}
}

func TestDesktopReadingAddAccountResetsSource(t *testing.T) {
	h := newHarness(t)
	h.login()
	source := readingFixture(t, h)
	h.goTo(source)
	h.click("主题 0")
	key := routeArticleListKey(source)
	state := h.app.desktopListState(key)
	h.goTo(Route{Page: "accounts"})
	h.click("添加账号")
	h.typeIn("用户名", "bob")
	h.typeIn("密码", "pw")
	h.click("登录")
	if h.app.Core.SessionInfo().Username != "bob" || h.app.route.Page != "home" || len(h.app.back) != 0 ||
		h.app.boardReading != nil || h.app.boardLoadedRoute != (Route{}) || h.app.listStates[key] == state {
		t.Fatal("adding an account retained the previous account's reading session")
	}
}
