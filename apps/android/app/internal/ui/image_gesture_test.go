package ui

import (
	"context"
	"errors"
	"image"
	"io"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"gioui.org/f32"
	"gioui.org/io/input"
	"gioui.org/io/pointer"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/unit"
)

type recordingImageSaver struct {
	name, mime string
	data       []byte
	err        error
}

func (*recordingImageSaver) Invalidate() {}
func (s *recordingImageSaver) SaveDocument(ctx context.Context, name, mime string, fill func(io.Writer) error) error {
	if err := ctx.Err(); err != nil {
		return err
	}
	s.name, s.mime = name, mime
	if s.err != nil {
		return s.err
	}
	var data strings.Builder
	err := fill(&data)
	s.data = []byte(data.String())
	return err
}

func TestImageGesturePinchZoomAndPan(t *testing.T) {
	var gesture imageGestureState
	scale, pan := float32(1), image.Point{}
	scale, pan = gesture.apply(pointer.Event{Kind: pointer.Press, PointerID: 1, Position: f32.Pt(50, 100)}, scale, pan)
	scale, pan = gesture.apply(pointer.Event{Kind: pointer.Press, PointerID: 2, Position: f32.Pt(150, 100)}, scale, pan)
	scale, pan = gesture.apply(pointer.Event{Kind: pointer.Drag, PointerID: 2, Position: f32.Pt(250, 100)}, scale, pan)
	if scale != 2 {
		t.Fatalf("pinch scale = %v, want 2", scale)
	}
	gesture.apply(pointer.Event{Kind: pointer.Release, PointerID: 2, Position: f32.Pt(250, 100)}, scale, pan)
	scale, pan = gesture.apply(pointer.Event{Kind: pointer.Drag, PointerID: 1, Position: f32.Pt(75, 125)}, scale, pan)
	if scale != 2 || pan.X <= 0 || pan.Y <= 0 {
		t.Fatalf("post-pinch pan = scale:%v offset:%v, want zoomed image panned", scale, pan)
	}
}

func TestImageGestureClampsPinchScaleAndPan(t *testing.T) {
	var gesture imageGestureState
	scale, pan := float32(1), image.Point{}
	gesture.apply(pointer.Event{Kind: pointer.Press, PointerID: 1, Position: f32.Pt(0, 0)}, scale, pan)
	gesture.apply(pointer.Event{Kind: pointer.Press, PointerID: 2, Position: f32.Pt(100, 0)}, scale, pan)
	scale, pan = gesture.apply(pointer.Event{Kind: pointer.Drag, PointerID: 2, Position: f32.Pt(2000, 0)}, scale, pan)
	if scale != maxImageScale {
		t.Fatalf("maximum pinch scale = %v, want %v", scale, maxImageScale)
	}
	if got := clampImageScale(0.01); got != minImageScale {
		t.Fatalf("minimum pinch scale = %v, want %v", got, minImageScale)
	}
	if got, want := clampImagePan(image.Pt(500, -500), image.Pt(800, 400), image.Pt(300, 300)), image.Pt(250, -50); got != want {
		t.Fatalf("clamped pan = %v, want %v", got, want)
	}
	if got := clampImagePan(image.Pt(50, 50), image.Pt(300, 300), image.Pt(300, 300)); got != (image.Point{}) {
		t.Fatalf("fit image pan = %v, want zero", got)
	}
}

func TestImageSaveUsesOriginalEncodedBytes(t *testing.T) {
	a := previewApp(t)
	defer a.Close()
	saver := &recordingImageSaver{}
	a.window = saver
	const original = "https://bbs.example.test/images/post.png"
	data := []byte("\x89PNG\r\n\x1a\noriginal bytes")
	a.openImage("thumb", original)
	a.viewerImage = &mobileImage{raw: append([]byte(nil), data...)}

	a.saveImageViewer()
	waitForIdle(t, a)
	if saver.name == "" || filepath.Ext(saver.name) != ".png" {
		t.Fatalf("saved name = %q, want PNG filename", saver.name)
	}
	if string(saver.data) != string(data) {
		t.Fatalf("saved bytes = %q, want original %q", saver.data, data)
	}
	if saver.mime != "image/png" || a.message != "图片已保存到所选位置" {
		t.Fatalf("save feedback = %q", a.message)
	}
}

func TestImageViewerHandlesPhysicalPinchAndDragEvents(t *testing.T) {
	a := previewApp(t)
	defer a.Close()
	a.openImage("thumb", "original")
	a.viewerImage = fixtureMobileImage(image.NewRGBA(image.Rect(0, 0, 100, 50)))

	var router input.Router
	var ops op.Ops
	gtx := layout.Context{
		Ops:         &ops,
		Source:      router.Source(),
		Constraints: layout.Exact(image.Pt(320, 640)),
		Metric:      unit.Metric{PxPerDp: 1, PxPerSp: 1},
	}
	a.imageViewerLayout(gtx)
	router.Frame(&ops)
	router.Queue(
		pointer.Event{Source: pointer.Touch, Kind: pointer.Press, PointerID: 1, Position: f32.Pt(80, 240)},
		pointer.Event{Source: pointer.Touch, Kind: pointer.Press, PointerID: 2, Position: f32.Pt(160, 240)},
		pointer.Event{Source: pointer.Touch, Kind: pointer.Move, PointerID: 2, Position: f32.Pt(240, 240)},
		pointer.Event{Source: pointer.Touch, Kind: pointer.Release, PointerID: 2, Position: f32.Pt(240, 240)},
	)
	ops.Reset()
	gtx.Ops = &ops
	a.imageViewerLayout(gtx)
	if a.imageScale != 2 {
		t.Fatalf("physical pinch scale = %v, want 2", a.imageScale)
	}
	router.Frame(&ops)
	router.Queue(
		pointer.Event{Source: pointer.Touch, Kind: pointer.Move, PointerID: 1, Position: f32.Pt(120, 240)},
		pointer.Event{Source: pointer.Touch, Kind: pointer.Release, PointerID: 1, Position: f32.Pt(120, 240)},
	)
	ops.Reset()
	gtx.Ops = &ops
	a.imageViewerLayout(gtx)
	if a.imagePan.X <= 0 {
		t.Fatalf("physical drag did not pan zoomed image: %v", a.imagePan)
	}
}

func TestImageSaveFilenameAndMIMEUseOriginalBytes(t *testing.T) {
	now := time.Date(2026, 11, 20, 12, 34, 56, 123000000, time.UTC)
	for _, tt := range []struct{ url, raw, name, mime string }{
		{"https://cdn.example.test/download?oauth_token=secret", "GIF89a", "BYR-20261120-123456.123.gif", "image/gif"},
		{"/img/%E9%A3%8E%E6%99%AF.GIF?ignored=1", "GIF89a", "风景.gif", "image/gif"},
		{"/img/bad.jpg", "GIF89a", "BYR-20261120-123456.123.gif", "image/gif"},
		{"/img/webp", "RIFF1234WEBPVP8 ", "BYR-20261120-123456.123.webp", "image/webp"},
		{"/img/fake.gif", "<html>登录</html>", "", ""},
	} {
		if name, mime := imageDocument(tt.url, []byte(tt.raw), now); name != tt.name || mime != tt.mime {
			t.Errorf("imageDocument(%q) = %q, %q; want %q, %q", tt.url, name, mime, tt.name, tt.mime)
		}
	}
}

func TestImageSaveErrorCanRetryAndPickerCancellationIsNotFailure(t *testing.T) {
	a := previewApp(t)
	defer a.Close()
	saver := &recordingImageSaver{err: errors.New("provider: /private/path")}
	a.window = saver
	a.openImage("thumb", "original")
	a.viewerImage = &mobileImage{raw: []byte("GIF89a")}
	a.saveImageViewer()
	waitForIdle(t, a)
	if !a.failed || !a.imageSaveFeedback || a.retryAction == nil || strings.Contains(a.message, "/private/path") {
		t.Fatalf("save error was not recoverable: %q", a.message)
	}
	saver.err = context.Canceled
	a.retryAction()
	waitForIdle(t, a)
	if a.failed || a.message != "已取消" || a.imageViewer != "original" {
		t.Fatalf("cancel closed viewer or became an error: %q", a.message)
	}
	saver.err = nil
	a.saveImageViewer()
	waitForIdle(t, a)
	if a.failed || string(saver.data) != "GIF89a" {
		t.Fatalf("save retry = %q, %q", a.message, saver.data)
	}
}
