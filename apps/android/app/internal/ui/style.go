package ui

import (
	"image"
	"image/color"
	"time"

	"gioui.org/io/semantic"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/clip"
	"gioui.org/op/paint"
	"gioui.org/text"
	"gioui.org/unit"
	"gioui.org/widget"
	"gioui.org/widget/material"

	"github.com/VeinsureLee/BYR-Client/core/appearance"
	"github.com/VeinsureLee/BYR-Client/core/forum"
)

// setPalette updates only this App's drawing colors and Material theme.
func (a *App) setPalette(scheme appearance.Scheme, dark bool) {
	p := appearance.Resolve(scheme, dark)
	a.palette = p
	a.theme.Bg, a.theme.Fg = p.Background, p.Text
	a.theme.ContrastBg, a.theme.ContrastFg = p.Accent, p.AccentText
}

func (a *App) checkBox(value *widget.Bool, label string) material.CheckBoxStyle {
	box := material.CheckBox(a.theme, value, label)
	box.IconColor = a.palette.AccentInk
	return box
}

func (a *App) hintColor() color.NRGBA {
	if !a.themed {
		// Preserve the initial (pre-preferences) login appearance.
		return color.NRGBA{R: 0x6C, G: 0x7C, B: 0x93, A: 0xFF}
	}
	return a.palette.TextFaint
}

func (a *App) drawIcon(gtx layout.Context, name string, size unit.Dp, fg color.NRGBA) layout.Dimensions {
	px := gtx.Dp(size)
	gtx.Constraints = layout.Exact(image.Pt(px, px))
	icon := a.icons[name]
	if icon == nil {
		return layout.Dimensions{Size: image.Pt(px, px)}
	}
	return icon.Layout(gtx, fg)
}

const iconButtonSizeDp = 48

func (a *App) iconButton(gtx layout.Context, key, name string) (layout.Dimensions, bool) {
	return a.iconButtonLabel(gtx, key, name, iconDescription(name))
}

func (a *App) iconButtonLabel(gtx layout.Context, key, name, label string) (layout.Dimensions, bool) {
	btn := a.click(key)
	clicked := btn.Clicked(gtx)
	if clicked {
		a.startActionPulse(key)
	}
	dims := btn.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		active := btn.Pressed() || a.actionPulseActive(key, time.Now())
		semantic.Button.Add(gtx.Ops)
		semantic.LabelOp(label).Add(gtx.Ops)
		// A bare glyph centred in an exact 48x48dp hit target. No tile is
		// painted behind it, so it never clashes with the bar colour in any
		// palette; press feedback is the glyph taking the accent colour.
		size := gtx.Dp(unit.Dp(iconButtonSizeDp))
		gtx.Constraints = layout.Exact(image.Pt(size, size))
		fg := a.palette.Text
		if active {
			fg = a.palette.AccentInk
		}
		layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			return a.drawIcon(gtx, name, 22, fg)
		})
		return layout.Dimensions{Size: image.Pt(size, size)}
	})
	return dims, clicked
}

func iconDescription(name string) string {
	switch name {
	case "back":
		return "返回"
	case "more":
		return "更多操作"
	case "star":
		return "收藏主题"
	case "star_on":
		return "已收藏主题"
	case "refresh":
		return "刷新"
	case "check":
		return "全部已读"
	case "close":
		return "关闭"
	}
	return name
}

// menuButton is a full-width, at-least-48dp action row. The visible label and
// the semantic label are the same so a narrow menu remains readable to screen
// readers and to sighted users.
func (a *App) menuButton(gtx layout.Context, key, label, icon string) (layout.Dimensions, bool) {
	btn := a.click(key)
	clicked := btn.Clicked(gtx)
	size := image.Pt(gtx.Constraints.Max.X, gtx.Dp(unit.Dp(48)))
	dims := btn.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		semantic.Button.Add(gtx.Ops)
		semantic.LabelOp(label).Add(gtx.Ops)
		return layout.Stack{}.Layout(gtx,
			layout.Expanded(func(gtx layout.Context) layout.Dimensions {
				bg := a.palette.SurfaceHover
				if btn.Pressed() {
					bg = pressedSurface(bg)
				}
				paint.FillShape(gtx.Ops, bg, clip.RRect{Rect: image.Rectangle{Max: size}, NE: 10, NW: 10, SE: 10, SW: 10}.Op(gtx.Ops))
				return layout.Dimensions{Size: size}
			}),
			layout.Stacked(func(gtx layout.Context) layout.Dimensions {
				return layout.Inset{Top: unit.Dp(14), Bottom: unit.Dp(14), Left: unit.Dp(14), Right: unit.Dp(14)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
					return layout.Flex{Axis: layout.Horizontal, Alignment: layout.Middle}.Layout(gtx,
						layout.Rigid(func(gtx layout.Context) layout.Dimensions {
							return a.drawIcon(gtx, icon, 20, a.palette.TextMuted)
						}),
						layout.Rigid(layout.Spacer{Width: unit.Dp(10)}.Layout),
						layout.Flexed(1, func(gtx layout.Context) layout.Dimensions {
							l := material.Label(a.theme, unit.Sp(15), label)
							l.Color = a.palette.Text
							l.MaxLines = 1
							return l.Layout(gtx)
						}),
					)
				})
			}),
		)
	})
	return dims, clicked
}

func (a *App) startActionPulse(key string) {
	started := time.Now()
	if a.actionPulses == nil {
		a.actionPulses = make(map[string]time.Time)
	}
	a.actionPulses[key] = started
	var tick func()
	tick = func() {
		time.AfterFunc(16*time.Millisecond, func() {
			if a.closed.Load() {
				return
			}
			a.post(func() {
				current, ok := a.actionPulses[key]
				if !ok || !current.Equal(started) {
					return
				}
				if time.Since(started) >= 180*time.Millisecond {
					delete(a.actionPulses, key)
					return
				}
				tick()
			})
		})
	}
	tick()
}

func (a *App) actionPulseActive(key string, now time.Time) bool {
	started, ok := a.actionPulses[key]
	return ok && now.Sub(started) < 180*time.Millisecond
}

// pill draws a compact rounded action and returns whether it was clicked.
// Selection uses the accent tint; negative selections use the danger tint.
func (a *App) pill(gtx layout.Context, key, label, icon string, selected, negative bool) (layout.Dimensions, bool) {
	btn := a.click(key)
	clicked := btn.Clicked(gtx)
	dims := btn.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		m := op.Record(gtx.Ops)
		inner := layout.Inset{Top: unit.Dp(16), Bottom: unit.Dp(16), Left: unit.Dp(15), Right: unit.Dp(15)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			return layout.Flex{Axis: layout.Horizontal, Alignment: layout.Middle}.Layout(gtx,
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					if icon == "" {
						return layout.Dimensions{}
					}
					return a.drawIcon(gtx, icon, 16, a.pillColor(selected, negative))
				}),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					if icon == "" {
						return layout.Dimensions{}
					}
					return layout.Spacer{Width: unit.Dp(5)}.Layout(gtx)
				}),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					l := material.Label(a.theme, unit.Sp(13), label)
					l.Color = a.pillColor(selected, negative)
					return l.Layout(gtx)
				}),
			)
		})
		call := m.Stop()
		size := inner.Size
		bg := a.palette.SurfaceHover
		if selected {
			bg = a.palette.Selection
			if negative {
				bg = a.palette.DangerSoft
			}
		}
		paint.FillShape(gtx.Ops, bg, clip.RRect{Rect: image.Rectangle{Max: size}, NE: 16, NW: 16, SE: 16, SW: 16}.Op(gtx.Ops))
		call.Add(gtx.Ops)
		return inner
	})
	return dims, clicked
}

// compactIconAction keeps frequent floor actions icon-first. The description is
// emitted as semantic metadata so the compact visual does not remove the
// accessible action name; counts are shown only when they carry information.
func (a *App) compactIconAction(gtx layout.Context, key, description, icon, selectedIcon string, count int, selected, negative bool) (layout.Dimensions, bool) {
	btn := a.click(key)
	clicked := btn.Clicked(gtx)
	if clicked {
		a.startActionPulse(key)
	}
	iconName := icon
	if selected && selectedIcon != "" {
		iconName = selectedIcon
	}
	fg := a.pillColor(selected, negative)
	bg := a.palette.SurfaceHover
	if selected {
		bg = a.palette.Selection
		if negative {
			bg = a.palette.DangerSoft
		}
	}
	pulse := a.actionPulseActive(key, time.Now())
	if btn.Pressed() || pulse {
		bg = pressedSurface(bg)
	}
	iconSize := unit.Dp(18)
	if btn.Pressed() {
		iconSize = unit.Dp(16)
	} else if started, ok := a.actionPulses[key]; ok && pulse {
		progress := float32(time.Since(started)) / float32(180*time.Millisecond)
		iconSize = unit.Dp(16 + 2*min(1, progress))
	}
	dims := btn.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		semantic.Button.Add(gtx.Ops)
		if description != "" {
			semantic.DescriptionOp(description).Add(gtx.Ops)
		}
		m := op.Record(gtx.Ops)
		inner := layout.Inset{Top: unit.Dp(15), Bottom: unit.Dp(15), Left: unit.Dp(15), Right: unit.Dp(15)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			return layout.Flex{Axis: layout.Horizontal, Alignment: layout.Middle}.Layout(gtx,
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					return a.drawIcon(gtx, iconName, iconSize, fg)
				}),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					if count <= 0 {
						return layout.Dimensions{}
					}
					return layout.Spacer{Width: unit.Dp(4)}.Layout(gtx)
				}),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					if count <= 0 {
						return layout.Dimensions{}
					}
					return a.badgeChip(gtx, itoa(count), bg, fg)
				}),
			)
		})
		call := m.Stop()
		paint.FillShape(gtx.Ops, bg, clip.RRect{Rect: image.Rectangle{Max: inner.Size}, NE: 12, NW: 12, SE: 12, SW: 12}.Op(gtx.Ops))
		call.Add(gtx.Ops)
		return inner
	})
	return dims, clicked
}

func pressedSurface(bg color.NRGBA) color.NRGBA {
	return color.NRGBA{
		R: uint8(int(bg.R) * 82 / 100),
		G: uint8(int(bg.G) * 82 / 100),
		B: uint8(int(bg.B) * 82 / 100),
		A: bg.A,
	}
}

func (a *App) pillColor(selected, negative bool) color.NRGBA {
	if selected {
		if negative {
			return a.palette.Danger
		}
		return a.palette.AccentInk
	}
	return a.palette.TextMuted
}

func (a *App) moduleTabColors(selected bool) (color.NRGBA, color.NRGBA) {
	if selected {
		return a.palette.Selection, a.palette.AccentInk
	}
	return a.palette.SurfaceHover, a.palette.TextMuted
}

func (a *App) filledButtonColors(btn *widget.Clickable, enabled bool) (bg, fg color.NRGBA) {
	switch {
	case !enabled:
		return a.palette.Border, a.palette.TextMuted
	case btn.Pressed():
		return a.palette.AccentPressed, a.theme.ContrastFg
	case btn.Hovered():
		return a.palette.AccentHover, a.theme.ContrastFg
	default:
		return a.theme.ContrastBg, a.theme.ContrastFg
	}
}

func (a *App) paintFilledButton(gtx layout.Context, size image.Point, radius int, bg color.NRGBA) {
	rect := image.Rectangle{Max: size}
	if border := a.palette.AccentBorder; border.A != 0 && gtx.Enabled() {
		stroke := max(1, gtx.Dp(2))
		if min(size.X, size.Y) > 2*stroke {
			paint.FillShape(gtx.Ops, border, clip.UniformRRect(rect, radius).Op(gtx.Ops))
			rect, radius = rect.Inset(stroke), max(0, radius-stroke)
		}
	}
	paint.FillShape(gtx.Ops, bg, clip.UniformRRect(rect, radius).Op(gtx.Ops))
}

// When the ring extends past the hit area, paint it after Clickable.Layout
// so the hit-area clip does not cut it off.
func (a *App) paintButtonFocus(gtx layout.Context, btn *widget.Clickable, size image.Point, radius int) {
	if !gtx.Enabled() || !gtx.Focused(btn) {
		return
	}
	width := max(1, gtx.Dp(2))
	outset := gtx.Dp(2) + width/2
	rect := image.Rectangle{Max: size}.Inset(-outset)
	path := clip.UniformRRect(rect, radius+outset).Path(gtx.Ops)
	paint.FillShape(gtx.Ops, a.palette.AccentInk, clip.Stroke{Path: path, Width: float32(width)}.Op())
}

// compactButton keeps Material's sizing for the compact actions but gives
// Nailong's light fills the same outline and state colors as the primary ones.
func (a *App) compactButton(gtx layout.Context, btn *widget.Clickable, label string) layout.Dimensions {
	b := material.Button(a.theme, btn, label)
	content := func(gtx layout.Context, fg color.NRGBA) layout.Dimensions {
		l := material.Label(a.theme, b.TextSize, label)
		l.Color, l.Font, l.Alignment = fg, b.Font, text.Middle
		return b.Inset.Layout(gtx, l.Layout)
	}
	if a.palette.AccentBorder.A == 0 {
		return material.ButtonLayout(a.theme, btn).Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			semantic.LabelOp(label).Add(gtx.Ops)
			return content(gtx, b.Color)
		})
	}
	radius := gtx.Dp(b.CornerRadius)
	dims := btn.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		semantic.Button.Add(gtx.Ops)
		semantic.LabelOp(label).Add(gtx.Ops)
		bg, fg := a.filledButtonColors(btn, gtx.Enabled())
		minSize := gtx.Constraints.Min
		return layout.Background{}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			a.paintFilledButton(gtx, gtx.Constraints.Min, radius, bg)
			return layout.Dimensions{Size: gtx.Constraints.Min}
		}, func(gtx layout.Context) layout.Dimensions {
			gtx.Constraints.Min = minSize
			return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
				return content(gtx, fg)
			})
		})
	})
	a.paintButtonFocus(gtx, btn, dims.Size, radius)
	return dims
}

func (a *App) filledPill(gtx layout.Context, key, label, icon string) (layout.Dimensions, bool) {
	btn := a.click(key)
	clicked := btn.Clicked(gtx)
	radius := gtx.Dp(16)
	dims := btn.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		semantic.Button.Add(gtx.Ops)
		bg, fg := a.filledButtonColors(btn, gtx.Enabled())
		m := op.Record(gtx.Ops)
		inner := layout.Inset{Top: unit.Dp(8), Bottom: unit.Dp(8), Left: unit.Dp(13), Right: unit.Dp(14)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			return layout.Flex{Axis: layout.Horizontal, Alignment: layout.Middle}.Layout(gtx,
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					return a.drawIcon(gtx, icon, 16, fg)
				}),
				layout.Rigid(layout.Spacer{Width: unit.Dp(5)}.Layout),
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					l := material.Label(a.theme, unit.Sp(13), label)
					l.Color = fg
					return l.Layout(gtx)
				}),
			)
		})
		call := m.Stop()
		a.paintFilledButton(gtx, inner.Size, radius, bg)
		call.Add(gtx.Ops)
		return inner
	})
	a.paintButtonFocus(gtx, btn, dims.Size, radius)
	return dims, clicked
}

func (a *App) badgeChip(gtx layout.Context, label string, bg, fg color.NRGBA) layout.Dimensions {
	return layout.Inset{Right: unit.Dp(4)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		m := op.Record(gtx.Ops)
		inner := layout.Inset{Top: unit.Dp(2), Bottom: unit.Dp(2), Left: unit.Dp(7), Right: unit.Dp(7)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
			l := material.Label(a.theme, unit.Sp(10), label)
			l.Color = fg
			return l.Layout(gtx)
		})
		call := m.Stop()
		paint.FillShape(gtx.Ops, bg, clip.RRect{Rect: image.Rectangle{Max: inner.Size}, NE: 5, NW: 5, SE: 5, SW: 5}.Op(gtx.Ops))
		call.Add(gtx.Ops)
		return inner
	})
}

func (a *App) avatarCircle(gtx layout.Context, name string, size unit.Dp, bg, fg color.NRGBA) layout.Dimensions {
	px := gtx.Dp(size)
	gtx.Constraints = layout.Exact(image.Pt(px, px))
	paint.FillShape(gtx.Ops, bg, clip.Ellipse(image.Rectangle{Max: image.Pt(px, px)}).Op(gtx.Ops))
	initial := "?"
	if r := []rune(name); len(r) > 0 {
		initial = string(r[0])
	}
	return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		l := material.Label(a.theme, unit.Sp(float32(size)*0.42), initial)
		l.Color = fg
		l.Font.Weight = 700
		return l.Layout(gtx)
	})
}

// iconTile is a rounded accent square holding a small icon, used for boards
// and subsections.
func (a *App) iconTile(gtx layout.Context, icon string, size unit.Dp, bg, fg color.NRGBA) layout.Dimensions {
	px := gtx.Dp(size)
	gtx.Constraints = layout.Exact(image.Pt(px, px))
	paint.FillShape(gtx.Ops, bg, clip.RRect{Rect: image.Rectangle{Max: image.Pt(px, px)}, NE: 12, NW: 12, SE: 12, SW: 12}.Op(gtx.Ops))
	return layout.Center.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		return a.drawIcon(gtx, icon, size*0.48, fg)
	})
}

func (a *App) secondaryButton(gtx layout.Context, key, label string) (layout.Dimensions, bool) {
	btn := a.click(key)
	clicked := btn.Clicked(gtx)
	size := image.Pt(gtx.Constraints.Max.X, gtx.Dp(unit.Dp(48)))
	dims := btn.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		gtx.Constraints = layout.Exact(size)
		paint.FillShape(gtx.Ops, a.palette.Border, clip.RRect{Rect: image.Rectangle{Max: size}, NE: 12, NW: 12, SE: 12, SW: 12}.Op(gtx.Ops))
		paint.FillShape(gtx.Ops, a.palette.Surface, clip.RRect{Rect: image.Rect(1, 1, size.X-1, size.Y-1), NE: 11, NW: 11, SE: 11, SW: 11}.Op(gtx.Ops))
		labelMacro := op.Record(gtx.Ops)
		l := material.Label(a.theme, unit.Sp(15), label)
		l.Color = a.palette.AccentInk
		l.Alignment = text.Middle
		labelDims := l.Layout(gtx)
		labelCall := labelMacro.Stop()
		op.Offset(image.Pt((size.X-labelDims.Size.X)/2, (size.Y-labelDims.Size.Y)/2)).Add(gtx.Ops)
		labelCall.Add(gtx.Ops)
		return layout.Dimensions{Size: size}
	})
	return dims, clicked
}

// tile paints a bordered card, optionally with the accent selection tint.
func (a *App) tile(gtx layout.Context, selected bool, content layout.Widget) layout.Dimensions {
	m := op.Record(gtx.Ops)
	inner := layout.Inset{Top: unit.Dp(13), Bottom: unit.Dp(13), Left: unit.Dp(14), Right: unit.Dp(14)}.Layout(gtx, content)
	call := m.Stop()
	size := inner.Size
	bg, border := a.palette.Surface, a.palette.Border
	if selected {
		bg, border = a.palette.Selection, a.palette.Selection
	}
	paint.FillShape(gtx.Ops, border, clip.RRect{Rect: image.Rectangle{Max: size}, NE: 13, NW: 13, SE: 13, SW: 13}.Op(gtx.Ops))
	paint.FillShape(gtx.Ops, bg, clip.RRect{Rect: image.Rect(1, 1, size.X-1, size.Y-1), NE: 12, NW: 12, SE: 12, SW: 12}.Op(gtx.Ops))
	call.Add(gtx.Ops)
	return layout.Dimensions{Size: size}
}

// articleTile is the shared thread row used by boards, timelines and search.
func (a *App) articleTile(gtx layout.Context, key string, v forum.Article, fallbackBoard string) layout.Dimensions {
	return a.articleRow(gtx, key, v, fallbackBoard, articleRowOptions{openThread: a.openThread, openUser: a.openUser})
}

type articleRowOptions struct {
	trailing   unit.Dp
	selected   bool
	openThread func(board, id string)
	openUser   func(user string)
}

func (a *App) articleRow(gtx layout.Context, key string, v forum.Article, fallbackBoard string, opts articleRowOptions) layout.Dimensions {
	board := v.Board
	if board == "" {
		board = fallbackBoard
	}
	title := v.Title
	if title == "" {
		title = "无标题"
	}
	author := v.Author.DisplayName()
	meta := ""
	if board != fallbackBoard {
		meta += " · " + board
	}
	if v.ReplyCount > 0 {
		meta += " · " + itoa(int(v.ReplyCount)) + " 回复"
	}
	if t := formatTime(v.PostTime); t != "" {
		meta += " · " + t
	}
	return layout.Inset{Bottom: unit.Dp(8)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		return a.cardWithTrailingInset(gtx, opts.trailing, opts.selected, func(gtx layout.Context) layout.Dimensions {
			return layout.Flex{Axis: layout.Horizontal, Alignment: layout.Middle}.Layout(gtx,
				layout.Rigid(func(gtx layout.Context) layout.Dimensions {
					avatar := func(gtx layout.Context) layout.Dimensions {
						return a.avatar(gtx, v.Author, 34)
					}
					if v.Author.Anonymous() || v.Author.ID == "" {
						return avatar(gtx)
					}
					btn := a.click("article-user:" + key + ":" + string(v.ID))
					clicked := btn.Clicked(gtx)
					dims := btn.Layout(gtx, avatar)
					if clicked {
						opts.openUser(string(v.Author.ID))
					}
					return dims
				}),
				layout.Rigid(layout.Spacer{Width: unit.Dp(11)}.Layout),
				layout.Flexed(1, func(gtx layout.Context) layout.Dimensions {
					return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
						layout.Rigid(func(gtx layout.Context) layout.Dimensions {
							btn := a.click("article:" + key + ":" + string(v.ID))
							clicked := btn.Clicked(gtx)
							dims := btn.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
								semantic.Button.Add(gtx.Ops)
								semantic.LabelOp(title).Add(gtx.Ops)
								semantic.SelectedOp(opts.selected).Add(gtx.Ops)
								return layout.Flex{Axis: layout.Horizontal, Alignment: layout.Middle}.Layout(gtx,
									layout.Flexed(1, func(gtx layout.Context) layout.Dimensions {
										return layout.Flex{Axis: layout.Horizontal, Alignment: layout.Middle}.Layout(gtx,
											layout.Rigid(func(gtx layout.Context) layout.Dimensions {
												if !bool(v.IsTop) {
													return layout.Dimensions{}
												}
												return a.badgeChip(gtx, "置顶", a.palette.WarningSoft, a.palette.Warning)
											}),
											layout.Rigid(func(gtx layout.Context) layout.Dimensions {
												l := material.Label(a.theme, unit.Sp(15), title)
												l.Font.Weight = 600
												l.MaxLines = 2
												l.Truncator = "…"
												return l.Layout(gtx)
											}),
										)
									}),
									layout.Rigid(func(gtx layout.Context) layout.Dimensions {
										if opts.selected {
											return a.drawIcon(gtx, "check", 16, a.palette.AccentInk)
										}
										return a.drawIcon(gtx, "next", 16, a.palette.TextMuted)
									}),
								)
							})
							if clicked {
								opts.openThread(board, threadID(v))
							}
							return dims
						}),
						layout.Rigid(func(gtx layout.Context) layout.Dimensions {
							return layout.Flex{Axis: layout.Horizontal, Alignment: layout.Middle}.Layout(gtx,
								layout.Rigid(func(gtx layout.Context) layout.Dimensions {
									name := func(gtx layout.Context) layout.Dimensions {
										l := material.Label(a.theme, unit.Sp(12), author)
										l.Color = a.palette.TextMuted
										l.MaxLines = 1
										return l.Layout(gtx)
									}
									if v.Author.Anonymous() || v.Author.ID == "" {
										return name(gtx)
									}
									btn := a.click("article-author:" + key + ":" + string(v.ID))
									clicked := btn.Clicked(gtx)
									dims := btn.Layout(gtx, name)
									if clicked {
										opts.openUser(string(v.Author.ID))
									}
									return dims
								}),
								layout.Rigid(func(gtx layout.Context) layout.Dimensions {
									if meta == "" {
										return layout.Dimensions{}
									}
									l := material.Label(a.theme, unit.Sp(12), meta)
									l.Color = a.palette.TextMuted
									l.MaxLines = 1
									l.Truncator = "…"
									return l.Layout(gtx)
								}),
							)
						}),
					)
				}),
			)
		})
	})
}

func (a *App) sectionTitle(gtx layout.Context, title, detail string) layout.Dimensions {
	return layout.Inset{Top: unit.Dp(6), Bottom: unit.Dp(6)}.Layout(gtx, func(gtx layout.Context) layout.Dimensions {
		return layout.Flex{Axis: layout.Vertical}.Layout(gtx,
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				l := material.Label(a.theme, unit.Sp(13), title)
				l.Font.Weight = 700
				return l.Layout(gtx)
			}),
			layout.Rigid(func(gtx layout.Context) layout.Dimensions {
				if detail == "" {
					return layout.Dimensions{}
				}
				l := material.Label(a.theme, unit.Sp(11), detail)
				l.Color = a.palette.TextMuted
				return l.Layout(gtx)
			}),
		)
	})
}

func itoa(n int) string {
	if n == 0 {
		return "0"
	}
	var buf [20]byte
	i := len(buf)
	neg := n < 0
	if neg {
		n = -n
	}
	for n > 0 {
		i--
		buf[i] = byte('0' + n%10)
		n /= 10
	}
	if neg {
		i--
		buf[i] = '-'
	}
	return string(buf[i:])
}
