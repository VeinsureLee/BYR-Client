package ui

import (
	"context"
	"image"
	"image/color"
	"testing"

	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/unit"
	"gioui.org/widget/material"

	"github.com/VeinsureLee/BYR-Client/core/appearance"
	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/VeinsureLee/BYR-Client/core/content"
	"github.com/VeinsureLee/BYR-Client/core/forum"
)

func TestThreadRunningTextUses25spBaselineSpacing(t *testing.T) {
	a := previewApp(t)
	for _, body := range []string{"甲乙丙丁", "[b]甲[/b]乙丙丁", "甲[url=https://example.org]乙[/url]丙丁"} {
		t.Run(body, func(t *testing.T) {
			pc := buildThreadContent(body, nil)
			for _, scale := range []float32{1, 1.3} {
				metric := unit.Metric{PxPerDp: 1, PxPerSp: scale}
				height := func(width unit.Sp) int {
					var ops op.Ops
					gtx := layout.Context{Ops: &ops, Metric: metric,
						Constraints: layout.Constraints{Max: image.Pt(metric.Sp(width), 200)}}
					return a.threadParagraph(gtx, pc, 0).Size.Y
				}
				if delta := height(36) - height(90); delta != metric.Sp(25) {
					t.Errorf("scale %.1f: adding one wrapped line added %dpx, want %dpx", scale, delta, metric.Sp(25))
				}
			}
		})
	}
}

func TestThreadTextSelectionSurvivesReflow(t *testing.T) {
	a := previewApp(t)
	pc := buildThreadContent("这是一段可选择的正文。", nil)
	var ops op.Ops
	gtx := layout.Context{Ops: &ops, Metric: unit.Metric{PxPerDp: 1, PxPerSp: 1},
		Constraints: layout.Constraints{Max: image.Pt(300, 200)}}
	a.postBodyContent(gtx, pc)
	state := pc.blocks[0].selection
	if state == nil {
		t.Fatal("running text is not selectable")
	}
	state.SetCaret(4, 7)
	ops.Reset()
	gtx.Constraints.Max.X = 120
	a.postBodyContent(gtx, pc)
	if pc.blocks[0].selection != state || state.SelectedText() != "可选择" {
		t.Fatalf("selection was lost during reflow: %q", state.SelectedText())
	}
}

func TestThreadRichContentRetainsLinkAttachmentAndQuoteOrder(t *testing.T) {
	pc := buildThreadContent("前[url=https://example.org]链接[/url][upload=1][/upload][quote]引用[/quote]",
		[]forum.Attachment{{Files: []forum.File{{Name: "example.pdf", URL: "https://example.org/example.pdf"}}}})
	if len(pc.blocks) != 3 || pc.blocks[0].kind != threadParagraphBlock || pc.blocks[1].kind != threadFileBlock || pc.blocks[2].kind != threadParagraphBlock {
		t.Fatalf("unexpected block order: %+v", pc.blocks)
	}
	first := pc.blocks[0].runs
	if len(first) != 2 || first[0].text != "前" || first[1].kind != content.Link || first[1].url != "https://example.org" {
		t.Fatalf("inline link was lost or moved: %+v", first)
	}
	if pc.blocks[1].part.Text != "example.pdf" || !pc.blocks[2].runs[0].style.Quote || pc.plain != "前链接example.pdf引用" {
		t.Fatalf("attachment, quote, or copyable text was lost: %+v", pc)
	}
}

func TestThreadFloorsShareContinuousSurface(t *testing.T) {
	for _, tc := range []struct {
		name   string
		scheme appearance.Scheme
		mode   int
	}{
		{"blue/light", appearance.BYRBlue, 1},
		{"blue/dark", appearance.BYRBlue, 2},
		{"nailong/light", appearance.NailongYellow, 1},
		{"nailong/dark", appearance.NailongYellow, 2},
	} {
		t.Run(tc.name, func(t *testing.T) {
			const width, height = 420, 760
			a := previewAppWithCore(t)
			defer a.Close()
			scheme := string(tc.scheme)
			if err := a.core.UpdatePreferences(context.Background(), application.PreferencePatch{
				Theme: &tc.mode, ColorScheme: &scheme,
			}); err != nil {
				t.Fatal(err)
			}
			palette := appearance.Resolve(tc.scheme, tc.mode == 2)
			a.thread = longThreadFixture(20)
			a.thread.Articles[0].Content = "第一楼"
			a.stack = []Route{{Page: PageHome}, {Page: PageThread, Name: "Go", ID: "1", Number: 1}}
			a.prepareThreadContent(a.thread)
			state := a.mobileList(listKey{Page: PageThread, Name: "Go", ID: "1", Number: 1})
			state.Position.First = 1 // Start at the first floor, not the header.
			img := renderAppRGBA(t, a, width, height)
			var ops op.Ops
			const margin = 16
			track := int(material.List(a.theme, state).Width())
			floor := a.postCard(layout.Context{Ops: &ops, Metric: unit.Metric{PxPerDp: 1, PxPerSp: 1},
				Constraints: layout.Constraints{Max: image.Pt(width-2*margin-track, height)}}, 0, a.thread.Articles[0])
			boundary := 56 + 4 + floor.Size.Y
			for _, y := range []int{boundary - 1, boundary, boundary + 1} {
				if got := img.RGBAAt(margin, y); got != color.RGBA(palette.Surface) {
					t.Fatalf("outer edge of floors at y=%d = %v, want %v", y, got, palette.Surface)
				}
				want := palette.Surface
				if y == boundary {
					want = palette.Border
				}
				if got := img.RGBAAt(width/2, y); got != color.RGBA(want) {
					t.Fatalf("floor boundary pixel at y=%d = %v, want %v", y, got, want)
				}
			}
		})
	}
}
