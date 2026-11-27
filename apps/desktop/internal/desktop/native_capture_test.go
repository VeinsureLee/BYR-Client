package desktop

import (
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"time"

	"github.com/VeinsureLee/BYR-Client/apps/desktop/internal/bootstrap"
	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/egoist/mygo"
	"github.com/egoist/mygo/ui"
)

// Explicit opt-in native backend regression using a local fixture only.
func captureNativeWindows(dir string) error {
	if err := os.MkdirAll(dir, 0700); err != nil {
		return err
	}
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		body := `{"code":"0000"}`
		switch r.URL.Path {
		case "/open/section.json":
			body = `{"section":[{"name":0,"description":"校园"}]}`
		case "/open/section/0.json":
			body = `{"name":"0","description":"校园","sub_section":["1"],"board":[{"name":"Go","description":"Go 讨论","manager":["fixture"]}]}`
		case "/open/section/1.json":
			body = `{"name":"1","description":"院系","parent":"0","board":[{"name":"CS","description":"计算机学院"}]}`
		case "/open/favorite/0.json":
			body = `{"section":[],"board":[{"name":"Go","description":"Go 讨论"}]}`
		case "/open/widget/topten.json":
			body = `{"article":[{"id":42,"board_name":"Go","title":"原生窗口测试主题","user":{"id":"fixture","level":"用户"}}]}`
		case "/open/favorpost.json":
			body = `{"article":[{"id":42,"group_id":42,"board_name":"Go","title":"原生时间线主题","user":{"id":"fixture","level":"用户"},"post_time":100}],"pagination":{"page_all_count":1,"page_current_count":1}}`
		case "/open/user/getinfo.json":
			body = `{"id":"native-test","user_name":"原生窗口测试","level":"用户","post_count":12}`
		case "/open/mail/inbox.json", "/open/mail/outbox.json":
			body = `{"mail":[{"index":1,"title":"测试私信","user":{"id":"bob"}}]}`
		}
		io.WriteString(w, body)
	}))
	defer server.Close()
	config := bootstrap.Config{BaseURL: server.URL, Credentials: &testCredentials{session: application.Credential{Username: "native-test", Token: "local-fixture"}}}
	pages := []string{"top", "timeline", "favorites", "compose", "search", "contacts", "self", "settings", "home"}
	services, err := bootstrap.New(config)
	if err != nil {
		return err
	}
	var captureErr error
	mygo.App.WhenReady(func() {
		var window *mygo.Window
		a := New(services.App, &testDevice{}, func(fn func()) { window.Update(fn) })
		var renderedPage string
		var renderedBusy bool
		var frames int
		window = mygo.NewWindow(mygo.WindowOptions{Title: "BYR Native Regression", Width: 1100, Height: 760, Hidden: true, Content: ui.View(func(c *ui.Context) {
			a.View(c)
			renderedPage, renderedBusy = string(a.route.Page), a.busy
			frames++
		})})
		window.OnClosed(a.Close)
		window.ShowInactive()
		a.Start()
		go func() {
			defer mygo.App.Quit()
			defer a.close()
			waitFor := func(check func() bool) bool {
				for deadline := time.Now().Add(5 * time.Second); time.Now().Before(deadline); {
					var ready bool
					mygo.RunOnMain(func() { ready = check() })
					if ready {
						return true
					}
					time.Sleep(10 * time.Millisecond)
				}
				return false
			}
			if !waitFor(func() bool { return !a.busy && renderedPage == "home" && !renderedBusy }) {
				captureErr = fmt.Errorf("native home startup timeout")
				return
			}
			for _, page := range pages {
				if os.Getenv("BYR_NATIVE_CLICK") == "1" {
					var before int
					mygo.RunOnMain(func() {
						before = frames
						captureErr = nativeTopNavClick(window, page)
					})
					if captureErr != nil {
						return
					}
					if page == "self" || page == "settings" {
						if !waitFor(func() bool { return frames > before }) {
							captureErr = fmt.Errorf("native 我 menu did not render for %s", page)
							return
						}
						mygo.RunOnMain(func() { captureErr = nativeMeMenuChoose(window, page) })
						if captureErr != nil {
							return
						}
					}
				} else {
					window.Update(func() { a.navigate(Route{Page: Page(page)}, false) })
				}
				if !waitFor(func() bool { return !a.busy && renderedPage == page && !renderedBusy }) {
					captureErr = fmt.Errorf("native %s never finished rendering", page)
					return
				}
				mygo.RunOnMain(func() {
					if a.failed || a.pageError != "" {
						captureErr = fmt.Errorf("native %s failed: %s", page, a.diagnostic)
						return
					}
					if page == "home" && (len(a.sections) == 0 || len(a.boards) == 0) {
						captureErr = fmt.Errorf("native home had no loaded content")
					}
					if page == "top" && len(a.articles) == 0 {
						captureErr = fmt.Errorf("native top-ten had no loaded content")
					}
				})
				if captureErr != nil {
					return
				}
				b, err := window.CapturePage()
				if err != nil {
					captureErr = err
					return
				}
				if err = os.WriteFile(filepath.Join(dir, page+".png"), b, 0600); err != nil {
					captureErr = err
					return
				}
				mygo.RunOnMain(func() {
					fmt.Printf("native page=%s route=%s sections=%d articles=%d status=%q\n", page, a.route.Page, len(a.sections), len(a.articles), a.message)
				})
			}
		}()
	})
	if err = mygo.App.Run(); err != nil {
		return err
	}
	return captureErr
}
