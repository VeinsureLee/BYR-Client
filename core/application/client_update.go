package application

import (
	"context"
	"errors"
	"slices"
	"strconv"
	"strings"
)

var ErrClientUpdateUnavailable = errors.New("当前没有适用于此客户端的更新包")

// ClientRelease describes a stable release and its published download URLs.
type ClientRelease struct {
	Tag    string
	Assets map[string]string
}

type ReleaseSource func(context.Context) (ClientRelease, error)

type ClientUpdate struct {
	Version     string `json:"version"`
	DownloadURL string `json:"downloadUrl"`
}

// CheckForClientUpdate is installation-wide and does not use the forum session.
// A nil result means the source has no newer stable release.
func (a *App) CheckForClientUpdate(ctx context.Context, currentVersion, goos, goarch string) (*ClientUpdate, error) {
	current, valid := parseClientVersion(currentVersion, goos == "android")
	asset := clientUpdateAsset(goos, goarch)
	if !valid || asset == "" || a.releases == nil {
		return nil, ErrClientUpdateUnavailable
	}
	release, err := a.releases(ctx)
	if err != nil {
		return nil, err
	}
	if release.Tag == "" {
		return nil, nil
	}
	latest, valid := parseClientVersion(release.Tag, false)
	if !valid {
		return nil, ErrClientUpdateUnavailable
	}
	if slices.Compare(latest[:], current[:]) <= 0 {
		return nil, nil
	}
	download := release.Assets[asset]
	if download == "" {
		return nil, ErrClientUpdateUnavailable
	}
	return &ClientUpdate{Version: release.Tag, DownloadURL: download}, nil
}

func parseClientVersion(value string, allowAndroidBuildSuffix bool) ([3]uint64, bool) {
	var version [3]uint64
	parts := strings.Split(strings.TrimPrefix(value, "v"), ".")
	// Older Android APKs append the numeric version code to versionName.
	if allowAndroidBuildSuffix && len(parts) == 4 {
		if _, err := strconv.ParseUint(parts[3], 10, 64); err != nil {
			return version, false
		}
		parts = parts[:3]
	}
	if len(parts) != len(version) {
		return version, false
	}
	for i, part := range parts {
		var err error
		version[i], err = strconv.ParseUint(part, 10, 64)
		if err != nil {
			return version, false
		}
	}
	return version, true
}

// Package names follow the Release workflow's published artifacts.
func clientUpdateAsset(goos, goarch string) string {
	switch goos + "/" + goarch {
	case "android/arm64":
		return "BYR-Client-android-arm64.apk"
	case "windows/amd64":
		return "BYR-Client-windows-amd64-setup.exe"
	case "darwin/amd64", "darwin/arm64":
		return "BYR-Client-darwin-universal.zip"
	case "linux/amd64":
		return "BYR-Client-linux-amd64.zip"
	default:
		return ""
	}
}
