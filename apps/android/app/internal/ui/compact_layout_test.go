package ui

import (
	"image"
	"image/color"
	"testing"

	"gioui.org/io/input"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/unit"
	"gioui.org/widget/material"

	"github.com/VeinsureLee/BYR-Client/core/forum"
)

func compactBoardFixture(t *testing.T, count int) *App {
	t.Helper()
	a := previewApp(t)
	a.stack = []Route{{Page: PageHome}, {Page: PageBoard, Name: "Go", Number: 1}}
	a.board = forum.Board{Name: "Go", Description: "Go 讨论", ThreadsTodayCount: 12, UserOnlineCount: 5}
	for i := 0; i < count; i++ {
		a.board.Articles = append(a.board.Articles, forum.Article{
			ID: forum.Scalar(itoa(i + 1)), Board: "Go", Title: "Go 主题 " + itoa(i+1), ReplyCount: 2,
		})
	}
	return a
}

func compactSemantics(t *testing.T, a *App, size image.Point, scale float32) []input.SemanticNode {
	t.Helper()
	var router input.Router
	var ops op.Ops
	dims := a.Layout(layout.Context{
		Ops: &ops, Source: router.Source(), Constraints: layout.Exact(size),
		Metric: unit.Metric{PxPerDp: 1, PxPerSp: scale},
	})
	if dims.Size != size || a.renderPanic != "" {
		t.Fatalf("layout = %v, panic = %q; want viewport %v", dims.Size, a.renderPanic, size)
	}
	router.Frame(&ops)
	return router.AppendSemantics(nil)
}

func requireCompactAction(t *testing.T, nodes []input.SemanticNode, label string, region image.Rectangle) image.Rectangle {
	t.Helper()
	for _, node := range nodes {
		if node.Desc.Label == label && node.Desc.Gestures&input.ClickGesture != 0 {
			bounds := node.Desc.Bounds
			if bounds.Dx() < 48 || bounds.Dy() < 48 || !bounds.In(region) {
				t.Fatalf("%q target %v must be at least 48×48 and within %v", label, bounds, region)
			}
			return bounds
		}
	}
	t.Fatalf("no clickable %q", label)
	return image.Rectangle{}
}

func TestCompactBoardLayoutAtMobileWidths(t *testing.T) {
	for _, tc := range []struct {
		width, margin int
		scale         float32
	}{
		{320, 12, 1.5}, {390, 16, 1}, {420, 16, 1}, {599, 16, 1}, {600, 24, 1},
	} {
		t.Run(itoa(tc.width), func(t *testing.T) {
			const height = 760
			a := compactBoardFixture(t, 2)
			a.board.Articles[1].IsTop = true
			nodes := compactSemantics(t, a, image.Pt(tc.width, height), tc.scale)
			titleCount := 0
			var stats image.Rectangle
			for _, node := range nodes {
				switch {
				case node.Desc.Label == a.board.Description:
					titleCount++
					// Gio labels expose the text clip, not the ink bounds.
					if b := node.Desc.Bounds; b.Empty() || b.Max.X > tc.width || !b.Min.In(image.Rect(0, 0, tc.width, 56)) {
						t.Fatalf("board title not visible in top bar: %v", b)
					}
				case node.Desc.Label == "Go · 今日主题 12 · 在线 5":
					stats = node.Desc.Bounds
				}
			}
			if titleCount != 1 || stats.Empty() || stats.Min.X != tc.margin+14 {
				t.Fatalf("title count = %d, stats bounds = %v, want one title and stats at x=%d", titleCount, stats, tc.margin+14)
			}
			top := image.Rect(0, 0, tc.width, 56)
			back := requireCompactAction(t, nodes, "返回", top)
			favorite := requireCompactAction(t, nodes, "收藏版面", top)
			refresh := requireCompactAction(t, nodes, "刷新", top)
			if back.Max.X >= favorite.Min.X || favorite.Max.X > refresh.Min.X {
				t.Fatalf("top bar actions overlap or are out of order: %v, %v, %v", back, favorite, refresh)
			}
			for _, item := range mobileNavItems {
				b := requireCompactAction(t, nodes, item.label, image.Rect(0, height-80, tc.width, height))
				if height-b.Max.Y > 10 {
					t.Errorf("bottom nav %q is too far from the bottom edge: %v", item.label, b)
				}
			}
			pinned := requireCompactAction(t, nodes, "展开置顶主题", image.Rect(tc.margin, stats.Min.Y, tc.width-tc.margin, height-80))
			if pinned.Max.X != tc.width-tc.margin-10 {
				t.Errorf("pinned group touch bounds %v do not clear the board scrollbar", pinned)
			}
		})
	}
}

func TestCompactReadingActionsAtLargeFont(t *testing.T) {
	a := previewApp(t)
	a.thread = sampleThread()
	a.prepareThreadContent(a.thread)
	a.stack = []Route{{Page: PageHome}, {Page: PageThread, Name: "Go", ID: "42", Number: 1}}
	nodes := compactSemantics(t, a, image.Pt(320, 760), 1.5)
	for _, label := range []string{"返回", "收藏主题", "更多操作"} {
		requireCompactAction(t, nodes, label, image.Rect(0, 0, 320, 56))
	}
	for _, node := range nodes {
		if node.Desc.Label == "分区" && node.Desc.Gestures&input.ClickGesture != 0 {
			t.Fatal("reading view should not show the bottom navigation")
		}
	}
}

func assertCompactIconCentered(t *testing.T, img *image.RGBA, target image.Rectangle, fg color.RGBA, label string) {
	t.Helper()
	var ink image.Rectangle
	for y := target.Min.Y; y < target.Max.Y; y++ {
		for x := target.Min.X; x < target.Max.X; x++ {
			if img.RGBAAt(x, y) == fg {
				ink = ink.Union(image.Rect(x, y, x+1, y+1))
			}
		}
	}
	// The ink can be off-center within the vector viewport (e.g. the back chevron).
	center := func(r image.Rectangle) image.Point { return r.Min.Add(r.Size().Div(2)) }
	delta := center(ink).Sub(center(target))
	if ink.Empty() || delta.X < -4 || delta.X > 4 || delta.Y < -4 || delta.Y > 4 {
		t.Errorf("%q icon ink %v is not centered in %v", label, ink, target)
	}
}

func TestCompactBoardSurfacesAlignAt420(t *testing.T) {
	for _, count := range []int{1, 40} {
		t.Run(itoa(count), func(t *testing.T) {
			const width, height = 420, 760
			a := compactBoardFixture(t, count)
			nodes := compactSemantics(t, a, image.Pt(width, height), 1)
			var header, topic image.Rectangle
			for _, node := range nodes {
				switch {
				case node.Desc.Label == "Go · 今日主题 12 · 在线 5":
					header = node.Desc.Bounds
				case node.Desc.Label == "Go 主题 1" && node.Desc.Gestures&input.ClickGesture != 0:
					topic = node.Desc.Bounds
				}
			}
			if header.Empty() || topic.Empty() {
				t.Fatalf("missing header or first row: %v, %v", header, topic)
			}
			state := a.mobileList(listKey{Page: PageBoard, Name: "Go", Number: 1})
			if state.Position.BeforeEnd != (count > 1) {
				t.Fatalf("list position %+v does not match the %d-row fixture", state.Position, count)
			}
			const left, right = 16, width - 16
			trackWidth := int(material.List(a.theme, state).Width())
			if want := right - trackWidth - 14; topic.Max.X != want {
				t.Fatalf("first row hit box ends at %d, want %d with room for scrollbar", topic.Max.X, want)
			}
			img := renderAppRGBA(t, a, width, height)
			if count == 1 {
				for _, label := range []string{"返回", "收藏版面", "刷新"} {
					target := requireCompactAction(t, nodes, label, image.Rect(0, 0, width, 56))
					assertCompactIconCentered(t, img, target, color.RGBA(a.theme.Fg), label)
				}
			}
			for _, y := range []int{header.Min.Y + 4, topic.Min.Y + topic.Dy()/2} {
				for _, x := range []int{left, right - 1} {
					if got := img.RGBAAt(x, y); got != color.RGBA(a.palette.Surface) {
						t.Errorf("surface does not reach (%d,%d) in 388dp column; pixel = %v", x, y, got)
					}
				}
				for _, x := range []int{left - 1, right} {
					if got := img.RGBAAt(x, y); got != color.RGBA(a.theme.Bg) {
						t.Errorf("surface extends outside 388dp column at (%d,%d); pixel = %v", x, y, got)
					}
				}
			}
		})
	}
}
