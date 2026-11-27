package desktop

import (
	"fmt"
	"math"
	"slices"
	"testing"

	"github.com/egoist/mygo/ui"
)

func TestDesktopTopNavigationKeyboard(t *testing.T) {
	for _, tc := range []struct {
		width    int
		overflow bool
	}{{720, true}, {1100, false}} {
		t.Run(fmt.Sprint(tc.width), func(t *testing.T) {
			h := newHarness(t)
			h.view.SetSize(tc.width, 480)
			h.login()
			focus := func(label string) {
				t.Helper()
				for i := 0; i < 25 && !h.view.Focused(label); i++ {
					h.view.Key(0, ui.KeyTab)
				}
				if !h.view.Focused(label) {
					t.Fatalf("Tab did not reach %q", label)
				}
			}
			choose := func(trigger, label string) {
				t.Helper()
				focus(trigger)
				h.view.Key(0, ui.KeyEnter)
				menu := h.view.Menu()
				i := slices.Index(menu, label)
				if i < 0 {
					t.Fatalf("%q menu %q is missing %q", trigger, menu, label)
				}
				for range i {
					h.view.Key(0, ui.KeyDown)
				}
			}
			if _, got := h.view.Find("更多"); got != tc.overflow {
				t.Fatalf("More visible = %t, want %t", got, tc.overflow)
			}
			if _, ok := h.view.Find("设置"); ok {
				t.Fatal("Settings should only appear under 我")
			}
			for _, item := range []navItem{
				{"top", "十大", ""}, {"timeline", "时间线", ""}, {"favorites", "收藏", ""},
				{"search", "搜索", ""}, {"contacts", "消息", ""}, {"compose", "发帖", ""},
				{"self", "个人中心", ""}, {"settings", "设置", ""},
			} {
				switch {
				case item.page == "self" || item.page == "settings":
					choose("我", item.label)
				default:
					if _, inline := h.view.Find(item.label); inline {
						focus(item.label)
					} else {
						choose("更多", item.label)
					}
				}
				h.view.Key(0, ui.KeyEnter)
				h.idle()
				if h.app.route.Page != item.page || h.app.pageError != "" {
					t.Fatalf("%q opened %+v (error %q)", item.label, h.app.route, h.app.pageError)
				}
				focus("首页")
				h.view.Key(0, ui.KeyEnter)
				h.idle()
				if h.app.route.Page != "home" {
					t.Fatalf("Home did not return from %q: %+v", item.label, h.app.route)
				}
			}
		})
	}
}

func TestDesktopHomeDirectoryUsesWorkspace(t *testing.T) {
	for _, width := range []int{720, 999, 1000, 1100, 1700} {
		t.Run(fmt.Sprint(width), func(t *testing.T) {
			h := newHarness(t)
			h.view.SetSize(width, 480)
			h.login()
			left := max(workspaceGutter, (float32(width)-workspaceMax)/2)
			check := func(label string, x, w float32) {
				t.Helper()
				r, found := h.view.Find(label)
				if !found || math.Abs(float64(r.X-x)) > 1 || w > 0 && math.Abs(float64(r.W-w)) > 2 {
					t.Errorf("%q bounds %+v, found %t; want x=%.0f width=%.0f", label, r, found, x, w)
				}
			}
			check("分区与版面", left, 0)
			check("Go 讨论 · Go", left+1, float32(width)-2*left-2)
			// One semantic row label and one visible name, not repeated cards/text.
			if got := countText(h.view.Texts(), "Go 讨论 · Go"); got != 1 {
				t.Fatalf("board name appears %d times", got)
			}
		})
	}
}
