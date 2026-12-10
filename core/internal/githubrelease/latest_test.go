package githubrelease

import (
	"fmt"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestLatestAcceptsOnlyPublishedAssetsFromTheRepository(t *testing.T) {
	const name = "BYR-Client-android-arm64.apk"
	const asset = downloadURL + "v0.7.0/" + name
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodGet || r.Header.Get("Authorization") != "" || r.URL.RawQuery != "" {
			t.Error("unexpected release request")
		}
		fmt.Fprintf(w, `{"tag_name":"v0.7.0","assets":[
			{"name":%q,"state":"uploaded","size":42,"browser_download_url":%q},
			{"name":"external.apk","state":"uploaded","size":42,"browser_download_url":"https://example.invalid/external.apk"},
			{"name":"other-tag.apk","state":"uploaded","size":42,"browser_download_url":%q},
			{"name":"pending.apk","state":"starter","size":42,"browser_download_url":%q},
			{"name":"empty.apk","state":"uploaded","size":0,"browser_download_url":%q}
		]}`, name, asset, downloadURL+"v0.6.4/other-tag.apk", downloadURL+"v0.7.0/pending.apk", downloadURL+"v0.7.0/empty.apk")
	}))
	defer server.Close()
	release, err := latest(t.Context(), server.URL)
	if err != nil || release.Tag != "v0.7.0" || len(release.Assets) != 1 || release.Assets[name] != asset {
		t.Fatalf("release = %+v, err = %v", release, err)
	}
}

func TestLatestHandlesUnavailableReleases(t *testing.T) {
	for _, tt := range []struct {
		name    string
		status  int
		body    string
		wantErr bool
	}{
		{name: "not published", status: http.StatusNotFound},
		{name: "draft", status: http.StatusOK, body: `{"tag_name":"v0.7.0","draft":true}`},
		{name: "prerelease", status: http.StatusOK, body: `{"tag_name":"v0.7.0-rc.1","prerelease":true}`},
		{name: "rate limited", status: http.StatusTooManyRequests, wantErr: true},
		{name: "unexpected format", status: http.StatusOK, body: `{}`, wantErr: true},
	} {
		t.Run(tt.name, func(t *testing.T) {
			server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
				w.WriteHeader(tt.status)
				fmt.Fprint(w, tt.body)
			}))
			defer server.Close()
			release, err := latest(t.Context(), server.URL)
			if (err != nil) != tt.wantErr || release.Tag != "" {
				t.Fatalf("release = %+v, err = %v, wantErr = %v", release, err, tt.wantErr)
			}
		})
	}
}
