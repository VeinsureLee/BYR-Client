package ui

import (
	"bytes"
	"context"
	"io"
	"net/http"
	"path"
	"strings"
	"time"
)

func imageDocument(rawURL string, data []byte, now time.Time) (name, mime string) {
	mime = http.DetectContentType(data)
	ext := map[string]string{
		"image/jpeg": ".jpg", "image/png": ".png", "image/gif": ".gif", "image/webp": ".webp", "image/bmp": ".bmp",
	}[mime]
	if ext == "" {
		return "", "" // Never export an HTML error page as an image.
	}
	fromURL := mediaURLName(rawURL)
	originalExt := path.Ext(fromURL)
	if e := strings.ToLower(originalExt); e == ext || e == ".jpeg" && ext == ".jpg" {
		if stem := safeMediaStem(strings.TrimSuffix(fromURL, originalExt)); stem != "" {
			return stem + e, mime
		}
	}
	return "BYR-" + now.Format("20060102-150405.000") + ext, mime
}

func (a *App) saveImageViewer() {
	if a.busy {
		return
	}
	rawURL := a.imageViewer
	entry := a.viewerImage
	a.imageSaveFeedback = true
	if rawURL == "" || entry == nil || entry.loading {
		a.notice("原图仍在加载，请稍后保存。")
		return
	}
	if entry.err != nil || len(entry.raw) == 0 {
		a.retryAction = func() {
			if a.imageViewer == rawURL {
				a.clearViewerImage()
			}
		}
		a.fail(contentError("原图加载失败，请重试。"))
		return
	}
	saver, ok := a.window.(documentWindow)
	name, mime := imageDocument(rawURL, entry.raw, time.Now())
	if !ok || name == "" {
		a.notice("当前无法保存此图片。")
		return
	}
	data := entry.raw // Immutable bytes of the original, not the decoded preview.
	a.runMedia("选择图片保存位置…", "图片已保存到所选位置", "图片保存失败，请检查所选位置后重试。",
		func() bool { return a.imageViewer == rawURL }, a.saveImageViewer, func(ctx context.Context) error {
			return saver.SaveDocument(ctx, name, mime, func(w io.Writer) error {
				_, err := io.Copy(w, bytes.NewReader(data))
				return err
			})
		})
}
