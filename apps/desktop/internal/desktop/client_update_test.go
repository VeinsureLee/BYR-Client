package desktop

import (
	"context"
	"runtime"
	"testing"

	"github.com/VeinsureLee/BYR-Client/apps/desktop/internal/bootstrap"
	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/egoist/mygo/ui"
)

func TestDesktopChecksForUpdatesAndWaitsForDownloadConsent(t *testing.T) {
	var packageName string
	switch runtime.GOOS + "/" + runtime.GOARCH {
	case "windows/amd64":
		packageName = "BYR-Client-windows-amd64-setup.exe"
	case "darwin/amd64", "darwin/arm64":
		packageName = "BYR-Client-darwin-universal.zip"
	case "linux/amd64":
		packageName = "BYR-Client-linux-amd64.zip"
	default:
		t.Skip("no GitHub release asset for this desktop target")
	}
	const tag = "v0.7.0"
	download := "https://github.com/VeinsureLee/BYR-Client/releases/download/" + tag + "/" + packageName
	services, err := bootstrap.New(bootstrap.Config{
		ReleaseSource: func(context.Context) (application.ClientRelease, error) {
			return application.ClientRelease{Tag: tag, Assets: map[string]string{packageName: download}}, nil
		},
	})
	if err != nil {
		t.Fatal(err)
	}
	h := &harness{updates: make(chan func(), 16), t: t, device: &testDevice{}}
	h.app = New(services.App, h.device, func(fn func()) { h.updates <- fn })
	h.app.Version = "0.6.4"
	h.view = ui.NewTester(h.app.View, 1200, 900)
	t.Cleanup(h.app.Close)

	h.app.Start()
	h.waitFor(func() bool { return h.app.clientUpdate != nil && !h.app.busy })
	h.has("发现客户端更新")
	h.click("稍后")
	if h.device.opened != "" || h.app.clientUpdate != nil {
		t.Fatal("dismissing the update must not open a download")
	}

	h.app.checkForClientUpdate(true)
	h.waitFor(func() bool { return h.app.clientUpdate != nil })
	h.click("下载更新")
	h.waitFor(func() bool { return !h.app.busy })
	if h.device.opened != download {
		t.Fatalf("opened %q, want %q", h.device.opened, download)
	}
}
