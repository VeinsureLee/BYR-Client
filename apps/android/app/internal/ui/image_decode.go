package ui

import (
	"bytes"
	"context"
	"encoding/binary"
	"image"
	"image/gif"
	_ "image/jpeg"
	_ "image/png"
	"io"
	"time"

	"gioui.org/op/paint"
	"golang.org/x/image/draw"
)

const (
	maxGIFFrames      = 60
	maxImageDimension = 12000
	maxImagePixels    = 24_000_000
	maxPreviewSide    = 1440      // physical pixels; independent of viewport or font changes
	maxPreviewPixels  = 3_000_000 // sum across all textures of a preview
)

type imageReader struct {
	ctx context.Context
	*bytes.Reader
}

func (r imageReader) Read(p []byte) (int, error) {
	if err := r.ctx.Err(); err != nil {
		return 0, err
	}
	return r.Reader.Read(p)
}

func (r imageReader) ReadByte() (byte, error) {
	if err := r.ctx.Err(); err != nil {
		return 0, err
	}
	return r.Reader.ReadByte()
}

func decodeMobileImage(ctx context.Context, b []byte, full bool) (*mobileImage, error) {
	reader := func() imageReader { return imageReader{ctx, bytes.NewReader(b)} }
	cfg, format, err := image.DecodeConfig(reader())
	if err != nil {
		return nil, err
	}
	w, h := cfg.Width, cfg.Height
	if w < 1 || h < 1 || w > maxImageDimension || h > maxImageDimension || int64(w)*int64(h) > maxImagePixels {
		return nil, contentError("图片尺寸过大")
	}
	entry := &mobileImage{w: w, h: h}
	if full {
		entry.raw = b // FetchAsset hands ownership of this immutable buffer to us.
	}
	if format != "gif" {
		img, _, err := image.Decode(reader())
		if err != nil {
			return nil, err
		}
		entry.addImage(img, imageTextureSize(w, h, 1, full))
		return entry, ctx.Err()
	}
	// DecodeAll alone has no limit on frame count or cumulative pixels. Walk
	// the block headers (not the LZW data) before giving it any frame buffers.
	count, err := checkGIFBudget(ctx, b, w, h)
	if err != nil {
		return nil, err
	}
	decoded, err := gif.DecodeAll(reader())
	if err != nil {
		return nil, err
	}
	size := imageTextureSize(w, h, count, full)
	canvas := image.NewRGBA(image.Rect(0, 0, w, h))
	var previous *image.RGBA
	for i, frame := range decoded.Image {
		if err := ctx.Err(); err != nil {
			return nil, err
		}
		disposal := decoded.Disposal[i]
		if disposal == gif.DisposalPrevious && i+1 < count {
			if previous == nil {
				previous = image.NewRGBA(canvas.Bounds())
			}
			// Only this frame's rectangle will be changed by the composition.
			draw.Copy(previous, frame.Bounds().Min, canvas, frame.Bounds(), draw.Src, nil)
		}
		draw.Copy(canvas, frame.Bounds().Min, frame, frame.Bounds(), draw.Over, nil)
		entry.addImage(canvas, size)
		entry.cycle += gifDelay(decoded.Delay[i])
		entry.frameEnds = append(entry.frameEnds, entry.cycle)
		if i+1 == count {
			break
		}
		switch disposal {
		case gif.DisposalBackground:
			draw.Copy(canvas, frame.Bounds().Min, image.Transparent, frame.Bounds(), draw.Src, nil)
		case gif.DisposalPrevious:
			draw.Copy(canvas, frame.Bounds().Min, previous, frame.Bounds(), draw.Src, nil)
		}
	}
	return entry, ctx.Err()
}

func (e *mobileImage) addImage(img image.Image, size image.Point) {
	// Always own a normalized, immutable RGBA (in particular, GIF canvas is
	// reused). NewImageOp now allocates just one persistent texture identity.
	rgba := image.NewRGBA(image.Rectangle{Max: size})
	if img.Bounds().Size() == size {
		draw.Draw(rgba, rgba.Bounds(), img, img.Bounds().Min, draw.Src)
	} else {
		draw.ApproxBiLinear.Scale(rgba, rgba.Bounds(), img, img.Bounds(), draw.Src, nil)
	}
	e.ops = append(e.ops, paint.NewImageOp(rgba))
	e.bytes += len(rgba.Pix)
}

func imageTextureSize(w, h, frames int, full bool) image.Point {
	if full {
		return image.Pt(w, h)
	}
	// Fit inside both the preview side limit and the per-animation pixel limit.
	lo, hi := 1, min(max(w, h), maxPreviewSide)
	for lo < hi {
		mid := (lo + hi + 1) / 2
		x, y := max(1, w*mid/max(w, h)), max(1, h*mid/max(w, h))
		if x*y*frames <= maxPreviewPixels {
			lo = mid
		} else {
			hi = mid - 1
		}
	}
	return image.Pt(max(1, w*lo/max(w, h)), max(1, h*lo/max(w, h)))
}

func gifDelay(ticks int) time.Duration {
	if ticks == 0 {
		return 100 * time.Millisecond
	}
	return time.Duration(ticks) * 10 * time.Millisecond
}

// checkGIFBudget bounds the logical canvases we compose, including GIFs with
// tiny update rectangles, and verifies frame rectangles before DecodeAll.
func checkGIFBudget(ctx context.Context, data []byte, w, h int) (int, error) {
	r := bytes.NewReader(data)
	var header [13]byte
	if _, err := io.ReadFull(r, header[:]); err != nil {
		return 0, err
	}
	skip := func(n int) bool {
		if n > r.Len() {
			return false
		}
		_, _ = r.Seek(int64(n), io.SeekCurrent)
		return true
	}
	skipTable := func(flags byte) bool {
		return flags&0x80 == 0 || skip(3<<(1+flags&7))
	}
	skipBlocks := func() error {
		for {
			if err := ctx.Err(); err != nil {
				return err
			}
			n, err := r.ReadByte()
			if err != nil || !skip(int(n)) {
				return io.ErrUnexpectedEOF
			}
			if n == 0 {
				return nil
			}
		}
	}
	if !skipTable(header[10]) {
		return 0, io.ErrUnexpectedEOF
	}
	frames := 0
	for {
		if err := ctx.Err(); err != nil {
			return 0, err
		}
		kind, err := r.ReadByte()
		if err != nil {
			return 0, io.ErrUnexpectedEOF
		}
		switch kind {
		case 0x3b: // trailer
			if frames == 0 {
				return 0, contentError("GIF 没有可显示的帧")
			}
			return frames, nil
		case 0x21: // extension label, then sub-blocks
			if !skip(1) {
				return 0, io.ErrUnexpectedEOF
			}
		case 0x2c: // image descriptor, optional palette, LZW minimum code size
			var desc [9]byte
			if _, err := io.ReadFull(r, desc[:]); err != nil {
				return 0, err
			}
			x, y := int(binary.LittleEndian.Uint16(desc[:])), int(binary.LittleEndian.Uint16(desc[2:]))
			fw, fh := int(binary.LittleEndian.Uint16(desc[4:])), int(binary.LittleEndian.Uint16(desc[6:]))
			if fw == 0 || fh == 0 || x+fw > w || y+fh > h {
				return 0, contentError("GIF 帧尺寸无效")
			}
			frames++
			if frames > maxGIFFrames || int64(frames)*int64(w)*int64(h) > maxImagePixels {
				return 0, contentError("GIF 帧数或总像素过多")
			}
			if !skipTable(desc[8]) || !skip(1) {
				return 0, io.ErrUnexpectedEOF
			}
		default:
			return 0, contentError("GIF 数据无效")
		}
		if err := skipBlocks(); err != nil {
			return 0, err
		}
	}
}
