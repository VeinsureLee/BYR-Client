package application

import (
	"context"
	"errors"
	"testing"
)

func TestCheckForClientUpdate(t *testing.T) {
	const prefix = "https://github.com/VeinsureLee/BYR-Client/releases/download/v0.10.0/"
	assets := map[string]string{
		"BYR-Client-android-arm64.apk":       prefix + "BYR-Client-android-arm64.apk",
		"BYR-Client-windows-amd64-setup.exe": prefix + "BYR-Client-windows-amd64-setup.exe",
		"BYR-Client-darwin-universal.zip":    prefix + "BYR-Client-darwin-universal.zip",
		"BYR-Client-linux-amd64.zip":         prefix + "BYR-Client-linux-amd64.zip",
	}
	for _, tt := range []struct {
		name, current, os, arch string
		want                    string
		unavailable, fetched    bool
	}{
		{name: "Android local version", current: "0.9.9.909", os: "android", arch: "arm64", want: assets["BYR-Client-android-arm64.apk"], fetched: true},
		{name: "Windows numeric comparison", current: "v0.9.9", os: "windows", arch: "amd64", want: assets["BYR-Client-windows-amd64-setup.exe"], fetched: true},
		{name: "macOS on Apple Silicon", current: "0.9.0", os: "darwin", arch: "arm64", want: assets["BYR-Client-darwin-universal.zip"], fetched: true},
		{name: "macOS on Intel", current: "0.9.0", os: "darwin", arch: "amd64", want: assets["BYR-Client-darwin-universal.zip"], fetched: true},
		{name: "Linux", current: "0.9.0", os: "linux", arch: "amd64", want: assets["BYR-Client-linux-amd64.zip"], fetched: true},
		{name: "same installed release", current: "0.10.0.1000", os: "android", arch: "arm64", fetched: true},
		{name: "never downgrade", current: "0.10.1", os: "windows", arch: "amd64", fetched: true},
		{name: "unsupported architecture", current: "0.9.0", os: "linux", arch: "arm64", unavailable: true},
		{name: "development version", current: "开发版", os: "windows", arch: "amd64", unavailable: true},
	} {
		t.Run(tt.name, func(t *testing.T) {
			fetched := false
			app := &App{releases: func(context.Context) (ClientRelease, error) {
				fetched = true
				return ClientRelease{Tag: "v0.10.0", Assets: assets}, nil
			}}
			update, err := app.CheckForClientUpdate(t.Context(), tt.current, tt.os, tt.arch)
			if fetched != tt.fetched {
				t.Fatalf("fetched release = %v, want %v", fetched, tt.fetched)
			}
			if tt.unavailable {
				if update != nil || !errors.Is(err, ErrClientUpdateUnavailable) {
					t.Fatalf("update = %+v, err = %v; want unavailable", update, err)
				}
				return
			}
			if err != nil {
				t.Fatal(err)
			}
			if tt.want == "" {
				if update != nil {
					t.Fatalf("unexpected update: %+v", update)
				}
				return
			}
			if update == nil || update.Version != "v0.10.0" || update.DownloadURL != tt.want {
				t.Fatalf("update = %+v, want v0.10.0 and %s", update, tt.want)
			}
		})
	}
}

func TestCheckForClientUpdateRequiresMatchingPackage(t *testing.T) {
	app := &App{releases: func(context.Context) (ClientRelease, error) {
		return ClientRelease{
			Tag: "v0.7.0",
			Assets: map[string]string{
				"BYR-Client-linux-amd64.zip": "https://github.com/VeinsureLee/BYR-Client/releases/download/v0.7.0/BYR-Client-linux-amd64.zip",
			},
		}, nil
	}}
	update, err := app.CheckForClientUpdate(t.Context(), "0.6.4", "android", "arm64")
	if update != nil || !errors.Is(err, ErrClientUpdateUnavailable) {
		t.Fatalf("update = %+v, err = %v; want unavailable", update, err)
	}
}
