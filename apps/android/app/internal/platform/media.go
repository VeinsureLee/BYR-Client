package platform

import (
	"context"
	"errors"
	"io"
	"os"
)

const maxMediaBytes = 32 << 20

var (
	ErrMediaUnavailable = errors.New("系统文件保存不可用")
	ErrMediaTooLarge    = errors.New("文件超过 32 MiB")
	errEmptyMedia       = errors.New("文件内容为空")
)

// stageMedia finishes and closes a bounded private file before it can be
// exported or played. The caller owns removal on success.
func stageMedia(ctx context.Context, dir string, fill func(io.Writer) error) (string, error) {
	if err := ctx.Err(); err != nil {
		return "", err
	}
	f, err := os.CreateTemp(dir, "byr-media-*")
	if err != nil {
		return "", err
	}
	writer := &mediaWriter{ctx: ctx, file: f, remaining: maxMediaBytes}
	writeErr := fill(writer)
	closeErr := f.Close()
	err = errors.Join(writeErr, closeErr, ctx.Err())
	if err == nil && writer.remaining == maxMediaBytes {
		err = errEmptyMedia
	}
	if err != nil {
		_ = os.Remove(f.Name())
		return "", err
	}
	return f.Name(), nil
}

type mediaWriter struct {
	ctx       context.Context
	file      io.Writer
	remaining int
}

func (w *mediaWriter) Write(p []byte) (int, error) {
	if err := w.ctx.Err(); err != nil {
		return 0, err
	}
	if len(p) > w.remaining {
		return 0, ErrMediaTooLarge
	}
	n, err := w.file.Write(p)
	w.remaining -= n
	return n, err
}
