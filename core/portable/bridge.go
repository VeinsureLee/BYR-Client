// Package portable exposes a platform-neutral, bindable surface for the shared
// forum application. The native host provides protected credential storage.
package portable

import (
	"context"
	"encoding/json"
	"errors"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"github.com/VeinsureLee/BYR-Client/core"
	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/VeinsureLee/BYR-Client/core/forum"
)

// CredentialStorage reads and atomically replaces a protected document.
// A missing document is represented by empty bytes.
type CredentialStorage interface {
	Load() ([]byte, error)
	Save(data []byte) error
}

// StreamListener receives incremental JSON events for long-running streaming
// operations such as AI Q&A.
type StreamListener interface {
	OnEvent(payload string)
}

type Bridge struct {
	app     *application.App
	staging string
	session sync.RWMutex

	mu      sync.Mutex
	closed  bool
	pending map[string]*request
}

type request struct {
	context context.Context
	cancel  context.CancelFunc
	started bool
}

// Open configures one application instance with an existing state directory.
// Restore is a separate operation so the host can report its result.
func Open(baseURL, stateDir string, storage CredentialStorage) (*Bridge, error) {
	return OpenWithAI(baseURL, stateDir, storage, nil)
}

// OpenWithAI configures one application instance with separate protected
// storage for device-global AI API keys and per-account AI conversation history.
func OpenWithAI(baseURL, stateDir string, storage CredentialStorage, aiStorage CredentialStorage) (*Bridge, error) {
	if !filepath.IsAbs(stateDir) {
		return nil, errors.New("应用目录必须是绝对路径")
	}
	var credentials application.CredentialStore
	if storage != nil {
		credentials = &credentialStore{storage: storage}
	}
	var aiSecrets application.AISecretStore
	if aiStorage != nil {
		aiSecrets = &aiSecretStore{storage: aiStorage}
	}
	client, err := fixtureClient(baseURL)
	if err != nil {
		return nil, err
	}
	app, err := core.Open(context.Background(), core.Options{
		BaseURL:      baseURL,
		State:        fileState{path: filepath.Join(stateDir, "state.json")},
		HTTPClient:   client,
		Credentials:  credentials,
		AISecrets:    aiSecrets,
		AIHistory:    &fileAIHistoryStore{root: filepath.Join(stateDir, "ai-history")},
		AIMemory:     &fileAIMemoryStore{root: filepath.Join(stateDir, "ai-memory")},
		AIHTTPClient: client,
		AIAllowLocal: baseURL != "",
	})
	if err != nil {
		return nil, err
	}
	return &Bridge{app: app, staging: filepath.Join(stateDir, "media"), pending: make(map[string]*request)}, nil
}

// The production host passes an empty URL. A test host uses an adb-forwarded
// loopback origin and cannot send requests (including image URLs) elsewhere.
func fixtureClient(baseURL string) (*http.Client, error) {
	if baseURL == "" {
		return nil, nil
	}
	origin, err := url.Parse(baseURL)
	if err != nil || origin.Scheme != "http" || !net.ParseIP(origin.Hostname()).IsLoopback() {
		return nil, errors.New("测试论坛必须使用本地回环地址")
	}
	return &http.Client{
		Transport: fixtureTransport{origin.Host, &http.Transport{IdleConnTimeout: 30 * time.Second}},
		Timeout:   30 * time.Second,
	}, nil
}

type fixtureTransport struct {
	host  string
	inner http.RoundTripper
}

func (t fixtureTransport) RoundTrip(request *http.Request) (*http.Response, error) {
	if request.URL.Scheme != "http" || request.URL.Host != t.host {
		return nil, forum.ErrRedirectOrigin
	}
	return t.inner.RoundTrip(request)
}

// Reserve registers the request before it is handed to the host's worker
// thread. Request IDs are unique within a bridge, including across retries.
func (b *Bridge) Reserve(id string) bool {
	b.mu.Lock()
	defer b.mu.Unlock()
	if b.closed || id == "" || b.pending[id] != nil {
		return false
	}
	ctx, cancel := context.WithCancel(context.Background())
	b.pending[id] = &request{context: ctx, cancel: cancel}
	return true
}

func (b *Bridge) begin(id string) (context.Context, func(), error) {
	return b.beginWithTimeout(id, 35*time.Second)
}

func (b *Bridge) beginWithTimeout(id string, timeout time.Duration) (context.Context, func(), error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	if b.closed || id == "" {
		return nil, nil, errInvalidRequest
	}
	r := b.pending[id]
	if r != nil && r.started {
		return nil, nil, errInvalidRequest
	}
	if r == nil {
		ctx, cancel := context.WithCancel(context.Background())
		r = &request{context: ctx, cancel: cancel}
		b.pending[id] = r
	}
	r.started = true
	ctx, cancel := context.WithTimeout(r.context, timeout)
	return ctx, func() {
		cancel()
		r.cancel()
		b.mu.Lock()
		delete(b.pending, id)
		b.mu.Unlock()
	}, nil
}

// Cancel interrupts a reserved or active request. The host still invokes the
// reserved request once so its normal completion releases the reservation.
func (b *Bridge) Cancel(id string) {
	b.mu.Lock()
	defer b.mu.Unlock()
	if r := b.pending[id]; r != nil {
		r.cancel()
	}
}

func (b *Bridge) Close() {
	b.mu.Lock()
	defer b.mu.Unlock()
	b.closed = true
	for _, r := range b.pending {
		r.cancel()
	}
	clear(b.pending)
}

// Call executes a forum use case and returns a JSON data or error envelope.
func (b *Bridge) Call(id, operation, payload string) string {
	ctx, finish, err := b.begin(id)
	if err != nil {
		return reply(nil, err, false)
	}
	defer finish()
	if err := ctx.Err(); err != nil {
		return reply(nil, err, false)
	}

	var args arguments
	if payload != "" {
		if err := json.Unmarshal([]byte(payload), &args); err != nil {
			return reply(nil, errInvalidRequest, false)
		}
	}
	isWrite := remoteWrite(operation)
	changesSession := sessionChange(operation)
	// Pin writes against concurrent account changes, including older use cases
	// that read the current credential when entering the transport.
	switch {
	case changesSession:
		b.session.Lock()
		defer b.session.Unlock()
	case isWrite || operation == "RememberCollection":
		b.session.RLock()
		defer b.session.RUnlock()
	}
	if err := ctx.Err(); err != nil {
		return reply(nil, err, false)
	}
	session := b.app.SessionInfo()
	if args.Generation != 0 && args.Generation != session.Generation {
		return reply(nil, application.ErrStaleSession, false)
	}
	value, err := b.dispatch(ctx, operation, args, session)
	if !changesSession && b.app.SessionInfo().Generation != session.Generation {
		return reply(nil, application.ErrStaleSession, isWrite)
	}
	return reply(value, err, isWrite)
}

// StreamCall executes a long-running streaming operation (such as AskAI) with
// a 5-minute budget and delivers incremental JSON events to listener.
func (b *Bridge) StreamCall(id, operation, payload string, listener StreamListener) string {
	ctx, finish, err := b.beginWithTimeout(id, 5*time.Minute)
	if err != nil {
		return reply(nil, err, false)
	}
	defer finish()
	if err := ctx.Err(); err != nil {
		return reply(nil, err, false)
	}
	var args arguments
	if payload != "" {
		if err := json.Unmarshal([]byte(payload), &args); err != nil {
			return reply(nil, errInvalidRequest, false)
		}
	}
	session := b.app.SessionInfo()
	if args.Generation != 0 && args.Generation != session.Generation {
		return reply(nil, application.ErrStaleSession, false)
	}
	switch operation {
	case "AskAI":
		conv, askErr := b.app.AskAI(ctx, application.AIAskRequest{
			ConversationID: args.ConversationID,
			Question:       args.Question,
			Provider:       args.Provider,
			WebSearch:      args.WebSearch,
			Quote:          args.Quote,
			Generation:     session.Generation,
		}, func(ev application.AIEvent) {
			if listener == nil {
				return
			}
			if raw, mErr := json.Marshal(ev); mErr == nil {
				listener.OnEvent(string(raw))
			}
		})
		if b.app.SessionInfo().Generation != session.Generation {
			return reply(nil, application.ErrStaleSession, false)
		}
		return reply(conv, askErr, false)
	default:
		return reply(nil, errInvalidRequest, false)
	}
}

func sessionChange(operation string) bool {
	switch operation {
	case "Restore", "Login", "Logout", "SwitchAccount", "ForgetAccount":
		return true
	default:
		return false
	}
}

var errInvalidRequest = errors.New("调用参数无效")

type failure struct {
	Code    string `json:"code"`
	Message string `json:"message"`
}

func reply(value any, err error, write bool) string {
	var raw []byte
	if err != nil {
		raw, _ = json.Marshal(map[string]any{"error": describeError(err, write)})
	} else if data, e := json.Marshal(map[string]any{"data": value}); e == nil {
		raw = data
	}
	if raw == nil {
		return `{"error":{"code":"encoding","message":"无法读取处理结果"}}`
	}
	return string(raw)
}

func describeError(err error, write bool) failure {
	var api *forum.APIError
	var httpError *forum.HTTPError
	var decode *forum.DecodeError
	var network net.Error
	var pathError *os.PathError
	transportFailed := errors.As(err, &network) || errors.Is(err, context.DeadlineExceeded)
	responseLost := errors.As(err, &decode) || errors.Is(err, forum.ErrEmptyResponse) || errors.Is(err, forum.ErrResponseTooLarge)
	serverFailed := errors.As(err, &httpError) && httpError.StatusCode >= 500
	switch {
	case write && (transportFailed || responseLost || serverFailed || errors.Is(err, context.Canceled) || errors.Is(err, application.ErrStaleSession)):
		return failure{"commit_unknown", "未能确认论坛是否收到操作，请先刷新核对"}
	case errors.Is(err, context.Canceled):
		return failure{"canceled", "操作已取消"}
	case errors.Is(err, application.ErrStaleSession):
		return failure{"stale_session", "账号会话已切换"}
	case errors.Is(err, application.ErrClientUpdateUnavailable):
		return failure{"update_unavailable", err.Error()}
	case errors.Is(err, forum.ErrUnauthenticated):
		return failure{"unauthenticated", "请重新登录"}
	case errors.As(err, &api):
		return failure{"api", api.Error()}
	case serverFailed:
		return failure{"http", "论坛暂时无法响应"}
	case httpError != nil:
		return failure{"http", httpError.Error()}
	case transportFailed:
		return failure{"network", "无法连接论坛，请检查网络"}
	case responseLost:
		return failure{"decode", "论坛返回的数据无法读取"}
	case errors.As(err, &pathError):
		return failure{"local", "无法读写应用文件"}
	default:
		return failure{"failed", strings.TrimSpace(err.Error())}
	}
}

func remoteWrite(operation string) bool {
	switch operation {
	case "Publish", "DeleteArticle", "React", "SetCollected", "SetFavorite", "UploadAttachment", "DeleteAttachment",
		"SubmitVote", "SubmitBet", "AddBlacklist", "RemoveBlacklist", "SendMail", "ReplyMail", "ForwardMail",
		"DeleteMail", "MarkReferRead", "MarkAllRefersRead":
		return true
	default:
		return false
	}
}
