package desktop

import (
	"encoding/json"
	"fmt"
	"math"
	"testing"

	"github.com/VeinsureLee/BYR-Client/core/forum"
)

func TestDesktopHomeReturnRestoresSelectedSectionAndBoardScroll(t *testing.T) {
	for _, size := range [][2]int{{720, 480}, {1100, 760}} {
		t.Run(fmt.Sprintf("%dx%d", size[0], size[1]), func(t *testing.T) {
			h := newHarness(t)
			h.login()
			boards := make(forum.List[forum.Board], 24)
			for i := range boards {
				boards[i] = forum.Board{
					Name: fmt.Sprintf("B%02d", i), Description: fmt.Sprintf("Board %02d", i),
				}
			}
			section := forum.Section{Name: "1", Description: "院系", Parent: "0", Boards: boards}
			data, err := json.Marshal(section)
			if err != nil {
				t.Fatal(err)
			}
			h.mu.Lock()
			h.overrides = map[string]string{
				"/open/section/1.json": string(data),
				"/open/board/B15.json": `{"name":"B15","description":"Board 15"}`,
			}
			h.mu.Unlock()
			h.view.SetSize(size[0], size[1])
			h.goTo(Route{Page: "home", Name: "1"})
			h.view.Scroll(float32(size[0])*0.72, float32(size[1])*0.68, 0, 900)
			h.view.Frame()
			before, found := h.view.Find("Board 15 · B15")
			if !found {
				t.Fatalf("scroll fixture did not render target board; section=%q visible=%q", h.app.section.Name, h.view.Texts())
			}
			if h.app.section.Name != "1" {
				t.Fatalf("selected section before leaving = %q, want 1", h.app.section.Name)
			}

			for _, back := range []string{"返回", "首页"} {
				h.click("Board 15 · B15")
				if h.app.route.Page != "board" || h.app.route.Name != "B15" {
					t.Fatalf("failed to open target board: %+v", h.app.route)
				}
				h.click(back)
				if h.app.route.Page != "home" || h.app.route.Name != "1" || h.app.section.Name != "1" {
					t.Fatalf("%s did not restore home section 1: route=%+v section=%q", back, h.app.route, h.app.section.Name)
				}
				after, found := h.view.Find("Board 15 · B15")
				if !found || math.Abs(float64(after.Y-before.Y)) > .5 {
					t.Fatalf("%s changed board scroll position: before y=%.1f after y=%.1f found=%t", back, before.Y, after.Y, found)
				}
			}
		})
	}
}

func TestDesktopAllBoardsRetainsRouteAndFilter(t *testing.T) {
	h := newHarness(t)
	h.login()
	h.click("选择分区")
	h.click("全部版面")
	checkMode := func() {
		t.Helper()
		if h.app.route.Page != "home" || h.app.route.Name != "" || h.app.route.Sub != allBoards || h.app.section.Name != "" {
			t.Fatalf("all-boards view lost its route: %+v (section %q)", h.app.route, h.app.section.Name)
		}
		h.has("全部版面")
	}
	checkMode()
	h.has("计算机学院 · CS")
	unfilteredScroll := h.app.homeScrollState()
	h.app.boardFilter = "讨论"
	h.view.Frame()
	if unfilteredScroll == h.app.homeScrollState() {
		t.Fatal("filtered directory reused unfiltered scroll state")
	}
	checkFiltered := func() {
		t.Helper()
		checkMode()
		h.has("Go 讨论 · Go")
		if h.view.HasText("计算机学院 · CS") {
			t.Fatal("board filter did not exclude the nonmatching board")
		}
	}
	checkFiltered()
	h.click("Go 讨论 · Go")
	h.click("返回")
	checkFiltered()
	h.click("刷新")
	checkFiltered()
	h.click("十大")
	h.click("首页")
	checkFiltered()
	h.app.boardFilter = ""
	h.view.Frame()
	h.has("计算机学院 · CS")
	if unfilteredScroll != h.app.homeScrollState() {
		t.Fatal("clearing the filter did not restore the original scroll state")
	}
}
