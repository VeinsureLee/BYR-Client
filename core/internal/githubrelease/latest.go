// Package githubrelease reads public BYR Client releases without forum credentials.
package githubrelease

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"time"

	"github.com/VeinsureLee/BYR-Client/core/application"
)

const (
	latestURL   = "https://api.github.com/repos/VeinsureLee/BYR-Client/releases/latest"
	downloadURL = "https://github.com/VeinsureLee/BYR-Client/releases/download/"
)

var releaseClient = &http.Client{
	Timeout: 10 * time.Second,
	CheckRedirect: func(*http.Request, []*http.Request) error {
		return http.ErrUseLastResponse
	},
}

func Latest(ctx context.Context) (application.ClientRelease, error) {
	return latest(ctx, latestURL)
}

func latest(ctx context.Context, endpoint string) (application.ClientRelease, error) {
	var release application.ClientRelease
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return release, err
	}
	req.Header.Set("Accept", "application/vnd.github+json")
	req.Header.Set("User-Agent", "BYR-Client")
	resp, err := releaseClient.Do(req)
	if err != nil {
		return release, err
	}
	defer resp.Body.Close()
	if resp.StatusCode == http.StatusNotFound {
		return release, nil
	}
	if resp.StatusCode != http.StatusOK {
		return release, fmt.Errorf("GitHub releases returned HTTP %d", resp.StatusCode)
	}

	const maxResponseBytes = 2 << 20
	body, err := io.ReadAll(io.LimitReader(resp.Body, maxResponseBytes+1))
	if err != nil {
		return release, err
	}
	if len(body) > maxResponseBytes {
		return release, errors.New("GitHub release response is too large")
	}
	var result struct {
		Tag        string `json:"tag_name"`
		Draft      bool   `json:"draft"`
		Prerelease bool   `json:"prerelease"`
		Assets     []struct {
			Name  string `json:"name"`
			State string `json:"state"`
			Size  int64  `json:"size"`
			URL   string `json:"browser_download_url"`
		} `json:"assets"`
	}
	if err := json.Unmarshal(body, &result); err != nil {
		return release, err
	}
	if result.Draft || result.Prerelease {
		return release, nil
	}
	if result.Tag == "" {
		return release, errors.New("GitHub release did not include a tag")
	}

	release.Tag = result.Tag
	release.Assets = make(map[string]string, len(result.Assets))
	prefix := downloadURL + url.PathEscape(result.Tag) + "/"
	for _, asset := range result.Assets {
		if asset.Name != "" && asset.State == "uploaded" && asset.Size > 0 && asset.URL == prefix+url.PathEscape(asset.Name) {
			release.Assets[asset.Name] = asset.URL
		}
	}
	return release, nil
}
