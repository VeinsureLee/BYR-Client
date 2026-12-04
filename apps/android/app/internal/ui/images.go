package ui

import (
	"context"
	"image"
	"sort"
	"strings"
	"time"

	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/clip"
	"gioui.org/op/paint"
	"gioui.org/unit"
	"gioui.org/widget"
	"gioui.org/widget/material"

	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/VeinsureLee/BYR-Client/core/resources"
)

const (
	maxImageJobs           = 3
	imageRequestTimeout    = 12 * time.Second
	maxPreviewEntries      = 192
	maxPreviewCacheBytes   = 48 << 20
	maxVisibleAnimatedGIFs = 4
	imageAnimationInterval = 34 * time.Millisecond
)

type mobileImage struct {
	loading bool
	err     error
	raw     []byte // original bytes, only held by the viewer
	ops     []paint.ImageOp
	w, h    int // original aspect ratio (also when ops contain scaled previews)
	bytes   int // decoded RGBA cache cost
	used    uint64
	cancel  context.CancelFunc

	started   time.Time
	frameEnds []time.Duration
	cycle     time.Duration
}

func (m *mobileImage) frame(now time.Time) (int, time.Time) {
	if len(m.ops) < 2 {
		return 0, time.Time{}
	}
	if m.started.IsZero() {
		m.started = now
	}
	index, next := m.frameTime(now)
	if earliest := now.Add(imageAnimationInterval); next.Before(earliest) {
		// Fast GIFs are sampled at <=30fps. Don't wake for a sample that
		// happens to show the same frame after wrapping around the loop.
		if i, other := m.frameTime(earliest); i == index {
			next = other
		} else {
			next = earliest
		}
	}
	return index, next
}

func (m *mobileImage) frameTime(now time.Time) (int, time.Time) {
	elapsed := max(0, now.Sub(m.started))
	position := elapsed % m.cycle
	i := sort.Search(len(m.frameEnds), func(i int) bool { return m.frameEnds[i] > position })
	return i, now.Add(m.frameEnds[i] - position)
}

func (a *App) clearImageCache() {
	for _, entry := range a.images {
		entry.discard()
	}
	clear(a.images)
	a.imageCacheBytes = 0
	clear(a.animated[:])
	a.animationAt = time.Time{}
	a.clearViewerImage()
	if a.window != nil && !a.closed.Load() {
		a.window.Invalidate()
	}
}

func (m *mobileImage) discard() {
	if m.cancel != nil {
		m.cancel()
	}
	// Recorded paint operations own their immutable backing pixel buffers.
	*m = mobileImage{}
}

func (a *App) clearViewerImage() {
	if a.viewerImage != nil {
		a.viewerImage.discard()
		a.viewerImage = nil
	}
}

// requestImage never queues work for a goroutine to discover later. The UI
// offers only current demand; results hold their slot until consumed so neither
// workers nor decoded images can build up while the UI is busy or suspended.
func (a *App) requestImage(raw string, full bool) *mobileImage {
	if a.closed.Load() || raw == "" {
		return nil
	}
	entry := a.images[raw]
	if full {
		entry = a.viewerImage
	}
	if entry != nil {
		entry.used = a.imageFrame
		return entry
	}
	if a.imageSlots == nil {
		a.imageSlots = make(chan struct{}, maxImageJobs)
	}
	// Arm the notification *before* checking capacity so a canceled job
	// cannot free the last slot between a failed check and setting the flag.
	a.imageWaiting.Add(1)
	select {
	case a.imageSlots <- struct{}{}:
		a.imageWaiting.Add(-1)
	default:
		return nil
	}
	ctx, cancel := context.WithCancel(a.ctx)
	entry = &mobileImage{loading: true, cancel: cancel, used: a.imageFrame}
	if full {
		a.viewerImage = entry
	} else {
		a.images[raw] = entry
	}
	core := a.core
	emoji := strings.HasPrefix(raw, "emoji:")
	var generation uint64
	if core != nil && !emoji {
		generation = core.SessionInfo().Generation
	}
	slots := a.imageSlots
	go func() {
		release := func() { <-slots }
		workCtx, timeout := context.WithTimeout(ctx, imageRequestTimeout)
		defer timeout()
		var data []byte
		var err error
		switch {
		case emoji:
			data, err = resources.Emoji.ReadFile("em/" + strings.TrimPrefix(raw, "emoji:"))
		case core == nil:
			err = contentError("客户端尚未启动")
		default:
			data, err = core.FetchAsset(workCtx, raw)
		}
		var decoded *mobileImage
		if err == nil {
			// Fetches can overlap, but only one job can hold decoder scratch
			// buffers (large sources may not have a server thumbnail).
			select {
			case a.imageDecodeSlot <- struct{}{}:
				decoded, err = decodeMobileImage(workCtx, data, full)
				<-a.imageDecodeSlot
			case <-workCtx.Done():
			}
		}
		if workCtx.Err() != nil {
			decoded, err = nil, workCtx.Err()
		}
		if ctx.Err() == nil {
			select {
			case a.imageResults <- func() {
				defer release()
				defer cancel()
				if ctx.Err() != nil || a.closed.Load() {
					return
				}
				if core != nil && !emoji && (a.core != core || core.SessionInfo().Generation != generation) {
					if full {
						a.clearViewerImage()
					} else {
						delete(a.images, raw)
					}
					return
				}
				used := entry.used
				*entry = mobileImage{err: err, used: used}
				if decoded != nil {
					*entry = *decoded
					entry.used = used
				}
				if !full {
					a.imageCacheBytes += entry.bytes
					a.trimPreviewCache(entry)
				}
			}:
				a.invalidateImages()
				return
			case <-ctx.Done():
			}
		}
		release()
		// Canceling work for offscreen media normally needs no redraw. Wake
		// only if visible demand couldn't start because the slots were full.
		if a.imageWaiting.Load() > 0 {
			a.invalidateImages()
		}
	}()
	return entry
}

func (a *App) invalidateImages() {
	if a.window != nil && !a.closed.Load() {
		a.window.Invalidate()
	}
}

func (a *App) trimPreviewCache(keep *mobileImage) {
	for len(a.images) > maxPreviewEntries || a.imageCacheBytes > maxPreviewCacheBytes {
		var oldest *mobileImage
		var key string
		for url, entry := range a.images {
			if entry == keep || entry.loading {
				continue
			}
			if oldest == nil || entry.used < oldest.used {
				key, oldest = url, entry
			}
		}
		if oldest == nil {
			return
		}
		a.imageCacheBytes -= oldest.bytes
		delete(a.images, key)
	}
}

type contentError string

func (e contentError) Error() string { return string(e) }

func imageNow(gtx layout.Context) time.Time {
	if gtx.Now.IsZero() {
		return time.Now()
	}
	return gtx.Now
}

func (a *App) beginImageLayoutFrame() {
	a.imageFrame++
	a.imageWaiting.Store(0)
	a.animationAt = time.Time{}
	clear(a.animated[:])
}

func (a *App) commitImageFrame(gtx layout.Context) {
	for raw, entry := range a.images {
		if entry.loading && entry.used != a.imageFrame {
			entry.discard()
			delete(a.images, raw)
		}
	}
	if !a.animationAt.IsZero() {
		// Gio owns the one-shot deadline and suppresses rendering when the
		// surface is unavailable. Nothing repeats without another visible frame.
		gtx.Execute(op.InvalidateCmd{At: a.animationAt})
	}
}

func (a *App) scheduleImageFrame(entry *mobileImage, next time.Time) {
	if next.IsZero() {
		return
	}
	for i, seen := range a.animated {
		if seen == entry {
			return
		}
		if seen == nil {
			a.animated[i] = entry
			if a.animationAt.IsZero() || next.Before(a.animationAt) {
				a.animationAt = next
			}
			return
		}
	}
}

// previewImage records demand separately while Gio measures thread rows (even
// hidden rows, and blocks below the bottom of partially visible long rows).
func (a *App) previewImage(gtx layout.Context, raw string, y, height int) paint.ImageOp {
	if a.measuringEmpty || raw == "" {
		return paint.ImageOp{}
	}
	entry := a.images[raw]
	var next time.Time
	var src paint.ImageOp
	if entry != nil && len(entry.ops) != 0 {
		var index int
		index, next = entry.frame(imageNow(gtx))
		src = entry.ops[index]
	}
	if a.threadMediaRow >= 0 {
		if entry == nil || entry.loading || entry.used != a.imageFrame || !next.IsZero() {
			a.threadImageUses = append(a.threadImageUses, threadImageUse{
				row: a.threadMediaRow, top: a.threadMediaY + y, height: height, raw: raw, next: next,
			})
		}
	} else {
		a.requestImage(raw, false)
		a.scheduleImageFrame(entry, next)
	}
	return src
}

func (a *App) avatar(gtx layout.Context, user forum.User, size unit.Dp) layout.Dimensions {
	px := gtx.Dp(size)
	gtx.Constraints = layout.Exact(image.Pt(px, px))
	src := a.previewImage(gtx, user.FaceURL, 0, px)
	if src.Size().X == 0 {
		return a.avatarCircle(gtx, user.DisplayName(), size, a.palette.Selection, a.palette.AccentInk)
	}
	defer clip.Ellipse(image.Rectangle{Max: image.Pt(px, px)}).Push(gtx.Ops).Pop()
	return widget.Image{Src: src, Fit: widget.Cover, Position: layout.Center}.Layout(gtx)
}

func (a *App) postBody(gtx layout.Context, body string, attachments []forum.Attachment) layout.Dimensions {
	return a.postBodyContent(gtx, buildThreadContent(body, attachments))
}

func (a *App) inlineEmoji(gtx layout.Context, raw, fallback string) layout.Dimensions {
	return a.inlineEmojiAt(gtx, raw, fallback, 0)
}

func (a *App) inlineEmojiAt(gtx layout.Context, raw, fallback string, y int) layout.Dimensions {
	size := gtx.Dp(24)
	gtx.Constraints = layout.Exact(image.Pt(size, size))
	src := a.previewImage(gtx, raw, y, size)
	if src.Size().X != 0 {
		return widget.Image{Src: src, Fit: widget.Contain, Position: layout.Center}.Layout(gtx)
	}
	if e := a.images[raw]; e != nil && e.err != nil {
		return material.Caption(a.theme, fallback).Layout(gtx)
	}
	return layout.Dimensions{Size: gtx.Constraints.Min}
}

func (a *App) inlineImage(gtx layout.Context, raw string, fullURLs ...string) layout.Dimensions {
	fullURL := raw
	if len(fullURLs) > 0 && fullURLs[0] != "" {
		fullURL = fullURLs[0]
	}
	return a.inlineImageAt(gtx, raw, fullURL, 0)
}

func (a *App) inlineImageAt(gtx layout.Context, raw, fullURL string, y int) layout.Dimensions {
	w := gtx.Constraints.Max.X
	if w <= 0 {
		w = gtx.Dp(320)
	}
	// The protocol doesn't include aspect ratios. Use the same slot before
	// and after loading, then contain (never crop) the image in that slot.
	slot := image.Pt(w, min(w*3/4, gtx.Dp(360)))
	if a.threadMediaRow < 0 {
		if entry := a.images[raw]; entry != nil && len(entry.ops) > 0 && entry.w > 0 && entry.h > 0 {
			scale := min(float64(w)/float64(entry.w), float64(gtx.Dp(480))/float64(entry.h))
			slot = image.Pt(max(1, int(float64(entry.w)*scale)), max(1, int(float64(entry.h)*scale)))
		}
	}
	gtx.Constraints = layout.Exact(slot)
	src := a.previewImage(gtx, raw, y, slot.Y)
	if src.Size().X == 0 {
		message := "图片加载中…"
		if e := a.images[raw]; e != nil && e.err != nil {
			message = "[图片加载失败]"
		}
		paint.FillShape(gtx.Ops, a.palette.SurfaceHover, clip.UniformRRect(image.Rectangle{Max: slot}, gtx.Dp(12)).Op(gtx.Ops))
		return layout.Center.Layout(gtx, material.Caption(a.theme, message).Layout)
	}
	btn := a.click("image:" + raw)
	clicked := btn.Clicked(gtx)
	dims := btn.Layout(gtx, widget.Image{Src: src, Fit: widget.Contain, Position: layout.Center}.Layout)
	if clicked {
		a.openImage(raw, fullURL)
	}
	return dims
}
