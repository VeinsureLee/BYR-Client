package ui

import (
	"context"
	"errors"
	"io"
	"net/url"
	"path"
	"strings"
	"unicode"
	"unicode/utf8"

	"gioui.org/layout"
	"gioui.org/widget"

	"github.com/VeinsureLee/BYR-Client/apps/android/app/internal/platform"
)

type documentWindow interface {
	SaveDocument(context.Context, string, string, func(io.Writer) error) error
}

func mediaURLName(raw string) string {
	if u, err := url.Parse(raw); err == nil && !strings.HasSuffix(u.Path, "/") {
		return path.Base(u.Path)
	}
	return ""
}

// safeMediaStem retains readable Unicode names but strips directory, reserved
// and invisible formatting characters. Keep room for provider-added suffixes.
func safeMediaStem(name string) string {
	name = path.Base(strings.ReplaceAll(name, "\\", "/"))
	name = strings.Map(func(r rune) rune {
		if unicode.IsControl(r) || unicode.Is(unicode.Cf, r) || r == utf8.RuneError {
			return -1
		}
		if strings.ContainsRune(`:*?"<>|`, r) {
			return '_'
		}
		return r
	}, name)
	if len(name) > 140 {
		name = name[:140]
		for !utf8.ValidString(name) {
			name = name[:len(name)-1]
		}
	}
	return strings.Trim(name, ". /\t")
}

func (a *App) mediaButton(gtx layout.Context, btn *widget.Clickable, label string) layout.Dimensions {
	gtx.Constraints.Min.Y = max(gtx.Constraints.Min.Y, min(gtx.Dp(48), gtx.Constraints.Max.Y))
	gtx.Constraints.Min.X = max(gtx.Constraints.Min.X, min(gtx.Dp(48), gtx.Constraints.Max.X))
	return a.compactButton(gtx, btn, label)
}

func (a *App) mediaBusy() bool { return a.busy && a.mediaRunSerial == a.runSerial }

func (a *App) runMedia(label, success, failure string, active func() bool, retry func(), work func(context.Context) error) {
	if a.busy {
		return
	}
	a.run(label, func(ctx context.Context) (func(), error) {
		err := work(ctx)
		return func() {
			if !active() {
				return
			}
			switch {
			case err == nil:
				a.notice(success)
			case errors.Is(err, context.Canceled):
				a.notice("已取消")
			default:
				a.mediaFailure(err, failure, retry)
			}
		}, nil
	})
	a.mediaRunSerial = a.runSerial
}

func (a *App) mediaFailure(err error, fallback string, retry func()) {
	message := fallback
	switch {
	case errors.Is(err, context.DeadlineExceeded):
		message = "操作超时，请重试。"
	case errors.Is(err, platform.ErrMediaTooLarge):
		message = "文件超过 32 MiB，无法处理。"
	case errors.Is(err, platform.ErrMediaUnavailable):
		message = "系统文件选择器不可用，请返回应用后重试。"
	}
	a.retryAction = retry
	a.fail(contentError(message)) // No paths, URLs, or provider exception details.
}
