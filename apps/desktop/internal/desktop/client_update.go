package desktop

import (
	"context"
	"errors"
	"runtime"

	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/egoist/mygo/ui"
)

func (a *App) checkForClientUpdate(manual bool) {
	if a.closed || a.checkingClientUpdate || a.clientUpdate != nil {
		return
	}
	a.checkingClientUpdate = true
	version := a.Version
	go func() {
		update, err := a.Core.CheckForClientUpdate(a.ctx, version, runtime.GOOS, runtime.GOARCH)
		if a.ctx.Err() != nil {
			return
		}
		a.update(func() {
			if a.closed {
				return
			}
			a.checkingClientUpdate = false
			a.clientUpdate = update
			if !manual || update != nil {
				return
			}
			switch {
			case err == nil:
				a.notice("当前没有更新的稳定版本")
			case errors.Is(err, application.ErrClientUpdateUnavailable):
				a.notice(err.Error())
			default:
				a.notice("检查更新失败，请稍后重试")
			}
		})
	}()
}

func (a *App) clientUpdateModal(c *ui.Context) {
	update := a.clientUpdate
	if update == nil || a.busy || a.confirm != nil || a.imageView != "" || a.infoText != "" ||
		(a.route.Page == "compose" && a.editor.LinkOpen) {
		return
	}
	open := true
	ui.Modal(c, &open, func() {
		ui.Text(c, "发现客户端更新").FontSize(17).Bold()
		ui.Textf(c, "当前版本 %s · 最新版本 %s", a.Version, update.Version)
		ui.Text(c, "是否通过浏览器下载 GitHub 上的更新包？").MaxWidth(420)
		ui.Row(c).Gap(12).Children(func() {
			if ui.Button(c, "稍后").Clicked() {
				a.clientUpdate = nil
			}
			if a.primaryControl(c, "下载更新").Clicked() {
				a.clientUpdate = nil
				a.run("打开更新下载", func(context.Context) (func(), error) {
					return nil, a.device.Open(update.DownloadURL)
				})
			}
		})
	})
	if !open {
		a.clientUpdate = nil
	}
}
