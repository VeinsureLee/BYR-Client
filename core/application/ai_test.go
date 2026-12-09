package application

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"

	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/VeinsureLee/BYR-Client/core/local"
)

type memoryAISecrets struct {
	mu      sync.Mutex
	secrets AISecrets
}

func (m *memoryAISecrets) Load(context.Context) (AISecrets, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	out := AISecrets{
		ProviderKeys: map[string]string{},
		SearchKeys:   map[string]string{},
	}
	for k, v := range m.secrets.ProviderKeys {
		out.ProviderKeys[k] = v
	}
	for k, v := range m.secrets.SearchKeys {
		out.SearchKeys[k] = v
	}
	return out, nil
}

func (m *memoryAISecrets) Save(_ context.Context, s AISecrets) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.secrets = AISecrets{
		ProviderKeys: map[string]string{},
		SearchKeys:   map[string]string{},
	}
	for k, v := range s.ProviderKeys {
		m.secrets.ProviderKeys[k] = v
	}
	for k, v := range s.SearchKeys {
		m.secrets.SearchKeys[k] = v
	}
	return nil
}

type memoryAIHistory struct {
	mu   sync.Mutex
	data map[string]map[string]AIConversation
}

func newMemoryAIHistory() *memoryAIHistory {
	return &memoryAIHistory{data: map[string]map[string]AIConversation{}}
}

func (m *memoryAIHistory) List(_ context.Context, account string) ([]AIConversationSummary, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	bucket := m.data[accountKey(account)]
	out := make([]AIConversationSummary, 0, len(bucket))
	for _, conv := range bucket {
		preview := ""
		if len(conv.Messages) > 0 {
			preview = limitRunes(conv.Messages[len(conv.Messages)-1].Content, 80)
		}
		out = append(out, AIConversationSummary{
			ID:           conv.ID,
			Title:        conv.Title,
			Preview:      preview,
			Provider:     conv.Provider,
			Model:        conv.Model,
			MessageCount: len(conv.Messages),
			CreatedAt:    conv.CreatedAt,
			UpdatedAt:    conv.UpdatedAt,
		})
	}
	return out, nil
}

func (m *memoryAIHistory) Load(_ context.Context, account, id string) (AIConversation, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	conv, ok := m.data[accountKey(account)][id]
	if !ok {
		return AIConversation{}, fmt.Errorf("not found")
	}
	return conv, nil
}

func (m *memoryAIHistory) Save(_ context.Context, account string, conv AIConversation) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	k := accountKey(account)
	if m.data[k] == nil {
		m.data[k] = map[string]AIConversation{}
	}
	m.data[k][conv.ID] = conv
	return nil
}

func (m *memoryAIHistory) Delete(_ context.Context, account, id string) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	delete(m.data[accountKey(account)], id)
	return nil
}

func (m *memoryAIHistory) Clear(_ context.Context, account string) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	delete(m.data, accountKey(account))
	return nil
}

type fakeAIForum struct {
	ForumClient
}

func (f *fakeAIForum) Sections(context.Context) (forum.SectionList, error) {
	return forum.SectionList{
		Sections: forum.List[forum.Section]{
			{Name: "0", Description: "本站站务"},
			{Name: "2", Description: "信息社会"},
		},
	}, nil
}

func (f *fakeAIForum) Section(_ context.Context, name string) (forum.Section, error) {
	switch name {
	case "0":
		return forum.Section{
			Name:        "0",
			Description: "本站站务",
			Boards: forum.List[forum.Board]{
				{Name: "Talking", Description: "谈天说地", UserOnlineCount: 120, PostTodayCount: 450, PostThreadsCount: 5000, PostAllCount: 90000},
			},
		}, nil
	case "2":
		return forum.Section{
			Name:        "2",
			Description: "信息社会",
			Boards: forum.List[forum.Board]{
				{Name: "JobInfo", Description: "毕业生找工作", UserOnlineCount: 80, PostTodayCount: 210, PostThreadsCount: 3000, PostAllCount: 40000},
			},
		}, nil
	default:
		return forum.Section{Name: forum.Scalar(name)}, nil
	}
}

func (f *fakeAIForum) SearchArticles(_ context.Context, s forum.Search) (forum.SearchResults, error) {
	if s.Board == "JobInfo" && strings.Contains(s.Title, "实习") {
		return forum.SearchResults{
			Pagination: forum.Pagination{TotalItems: 1, TotalPages: 1, CurrentPage: 1},
			Articles: forum.List[forum.Article]{
				{ID: "9001", GroupID: "9001", Board: "JobInfo", Title: "暑期实习内推汇总", Author: forum.User{ID: "alice"}, ReplyCount: 15, PostTime: "1730000000"},
			},
		}, nil
	}
	return forum.SearchResults{}, nil
}

func (f *fakeAIForum) Thread(_ context.Context, board, id string, _ forum.Page) (forum.Thread, error) {
	return forum.Thread{
		ID:         forum.Scalar(id),
		Board:      board,
		Title:      "暑期实习内推汇总",
		ReplyCount: 15,
		Pagination: forum.Pagination{CurrentPage: 1, TotalPages: 1},
		Articles: forum.List[forum.Article]{
			{ID: forum.Scalar(id), Position: 0, Author: forum.User{ID: "alice"}, Content: "欢迎投递研发实习[b]岗位[/b]！\n※ 来源:·北邮人论坛", PostTime: "1730000000"},
		},
	}, nil
}

func (f *fakeAIForum) ThreadURL(board, id string) string {
	return fmt.Sprintf("https://bbs.byr.cn/#!article/%s/%s", board, id)
}

func (f *fakeAIForum) TopTen(context.Context) (forum.Widget, error) {
	return forum.Widget{
		Title: "今日十大",
		Articles: forum.List[forum.Article]{
			{ID: "8801", GroupID: "8801", Board: "Talking", Title: "今日热门讨论", Author: forum.User{ID: "bob"}, ReplyCount: 99, PostTime: "1730000000"},
		},
	}, nil
}

func (f *fakeAIForum) Collection(_ context.Context, _ string, _ forum.Page) (forum.Collection, error) {
	return forum.Collection{
		Pagination: forum.Pagination{CurrentPage: 1, TotalPages: 1, TotalItems: 2},
		Entries: forum.List[forum.CollectionEntry]{
			{ID: "7701", Board: "JobInfo", Title: "秋招算法面经收藏", Author: forum.User{ID: "carol"}, ReplyCount: 42, PostTime: "1730000000"},
			{ID: "7702", Board: "Talking", Title: "周末食堂测评", Author: forum.User{ID: "dave"}, ReplyCount: 12, PostTime: "1730000000"},
		},
	}, nil
}

type aiTestTransport struct{ handler http.Handler }

func (t aiTestTransport) RoundTrip(r *http.Request) (*http.Response, error) {
	rec := httptest.NewRecorder()
	t.handler.ServeHTTP(rec, r)
	return rec.Result(), nil
}

type stateCaptureBackend struct {
	mu   sync.Mutex
	raw  []byte
}

func (b *stateCaptureBackend) Load(context.Context) ([]byte, error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	return append([]byte(nil), b.raw...), nil
}

func (b *stateCaptureBackend) Save(_ context.Context, data []byte) error {
	b.mu.Lock()
	defer b.mu.Unlock()
	b.raw = append([]byte(nil), data...)
	return nil
}

func TestAISettingsEncryptsKeysOutOfStateJSON(t *testing.T) {
	backend := &stateCaptureBackend{}
	store, err := local.Open(context.Background(), backend)
	if err != nil {
		t.Fatal(err)
	}
	secrets := &memoryAISecrets{}
	app, err := New(Options{
		Local:        store,
		AISecrets:    secrets,
		ForumFactory: func(TokenSource, func() bool) (ForumClient, error) { return &fakeAIForum{}, nil },
	})
	if err != nil {
		t.Fatal(err)
	}

	view, err := app.SaveAIProvider(context.Background(), SaveAIProviderRequest{
		Provider:  "kimi",
		APIKey:    "sk-kimi-very-secret-token-9999",
		Model:     "kimi-k3.1-pro",
		SetActive: true,
	})
	if err != nil {
		t.Fatal(err)
	}
	if !view.Configured || view.ActiveProvider != "kimi" {
		t.Fatalf("unexpected settings view: %+v", view)
	}
	if strings.Contains(string(backend.raw), "sk-kimi-very-secret-token-9999") {
		t.Fatalf("API key leaked into state.json: %s", string(backend.raw))
	}
	rawView, _ := json.Marshal(view)
	if strings.Contains(string(rawView), "sk-kimi-very-secret-token-9999") {
		t.Fatalf("API key leaked into AISettingsView: %s", string(rawView))
	}
	if !strings.Contains(string(rawView), "sk-k••••9999") {
		t.Fatalf("expected masked key in AISettingsView: %s", string(rawView))
	}
}

func TestAskAIExecutesForumToolsQuotesAndIsolatesAccountHistory(t *testing.T) {
	store, err := local.Open(context.Background(), nil)
	if err != nil {
		t.Fatal(err)
	}
	secrets := &memoryAISecrets{}
	history := newMemoryAIHistory()

	var callCount int
	var capturedSystemPrompt string
	var capturedUserPrompt string
	var sawToolResultTraffic bool
	var sawToolResultSearch bool

	hc := &http.Client{Transport: aiTestTransport{handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var body struct {
			Messages []struct {
				Role    string `json:"role"`
				Content string `json:"content"`
				Name    string `json:"name"`
			} `json:"messages"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		callCount++
		w.Header().Set("Content-Type", "text/event-stream")
		if callCount == 1 {
			capturedSystemPrompt = body.Messages[0].Content
			capturedUserPrompt = body.Messages[len(body.Messages)-1].Content
			fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"tc1\",\"type\":\"function\",\"function\":{\"name\":\"forum_get_traffic\",\"arguments\":\"{\\\"target\\\":\\\"all\\\"}\"}}]}}]}\n\n")
			fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":1,\"id\":\"tc2\",\"type\":\"function\",\"function\":{\"name\":\"forum_search_articles\",\"arguments\":\"{\\\"keyword\\\":\\\"实习\\\",\\\"boards\\\":[\\\"毕业生找工作\\\"]}\"}}]},\"finish_reason\":\"tool_calls\"}]}\n\n")
			fmt.Fprint(w, "data: [DONE]\n\n")
			return
		}
		for _, m := range body.Messages {
			if m.Role == "tool" && strings.Contains(m.Content, "谈天说地") && strings.Contains(m.Content, "今日 450") {
				sawToolResultTraffic = true
			}
			if m.Role == "tool" && strings.Contains(m.Content, "暑期实习内推汇总") && strings.Contains(m.Content, "bbs.byr.cn/#!article/JobInfo/9001") {
				sawToolResultSearch = true
			}
		}
		fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"content\":\"目前最活跃版面是谈天说地，实习推荐看 [暑期实习内推汇总](byr://thread/JobInfo/9001)。\"},\"finish_reason\":\"stop\"}]}\n\n")
		fmt.Fprint(w, "data: [DONE]\n\n")
	})}}

	app, err := New(Options{
		Local:        store,
		AISecrets:    secrets,
		AIHistory:    history,
		AIHTTPClient: hc,
		AIAllowLocal: true,
		ForumFactory: func(TokenSource, func() bool) (ForumClient, error) { return &fakeAIForum{}, nil },
	})
	if err != nil {
		t.Fatal(err)
	}
	// Sign in as userA
	app.mu.Lock()
	app.session = Credential{Username: "userA", Token: "tokA"}
	app.generation = 1
	app.mu.Unlock()

	if _, err := app.SaveAIProvider(context.Background(), SaveAIProviderRequest{
		Provider:  "deepseek",
		APIKey:    "sk-ds-test-1234",
		BaseURL:   "https://mock.ds.test",
		SetActive: true,
	}); err != nil {
		t.Fatal(err)
	}

	var events []AIEvent
	conv, err := app.AskAI(context.Background(), AIAskRequest{
		Question: "看看最活跃的版面和实习帖子，并结合我引用的楼层分析",
		Quote: &AIQuote{
			Board:       "JobInfo",
			ThreadID:    "9001",
			ThreadTitle: "暑期实习内推汇总",
			Position:    2,
			Author:      "bob",
			Content:     "请问这个岗位招大三吗？",
		},
	}, func(ev AIEvent) {
		events = append(events, ev)
	})
	if err != nil {
		t.Fatal(err)
	}
	if !sawToolResultTraffic || !sawToolResultSearch {
		t.Fatalf("expected traffic=%v search=%v tool results", sawToolResultTraffic, sawToolResultSearch)
	}
	if !strings.Contains(capturedSystemPrompt, "北邮人论坛") || !strings.Contains(capturedUserPrompt, "请问这个岗位招大三吗？") {
		t.Fatalf("missing prompt context: user=%q", capturedUserPrompt)
	}
	if len(conv.Messages) != 2 || !strings.Contains(conv.Messages[1].Content, "谈天说地") {
		t.Fatalf("unexpected conversation messages: %+v", conv.Messages)
	}
	// Verify thread citation URL is preserved
	hasThreadCite := false
	for _, c := range conv.Messages[1].Citations {
		if c.Kind == "thread" && c.Board == "JobInfo" && c.ThreadID == "9001" && strings.Contains(c.URL, "JobInfo/9001") {
			hasThreadCite = true
		}
	}
	if !hasThreadCite {
		t.Fatalf("expected JobInfo/9001 thread citation: %+v", conv.Messages[1].Citations)
	}
	// Verify streaming events included tool_start, tool_done, delta, done
	seenTypes := map[string]bool{}
	for _, ev := range events {
		seenTypes[ev.Type] = true
	}
	for _, want := range []string{"start", "tool_start", "tool_done", "delta", "done"} {
		if !seenTypes[want] {
			t.Fatalf("missing event type %q in %+v", want, seenTypes)
		}
	}

	// Verify history search works for userA
	hits, err := app.ListAIConversations(context.Background(), "大三")
	if err != nil || len(hits) != 1 || hits[0].ID != conv.ID {
		t.Fatalf("expected history search hit for quoted text: %+v err=%v", hits, err)
	}

	// Switch to userB -> must NOT see userA's conversations, but CAN still use global API key!
	app.mu.Lock()
	app.session = Credential{Username: "userB", Token: "tokB"}
	app.generation = 2
	app.mu.Unlock()

	userBList, err := app.ListAIConversations(context.Background(), "")
	if err != nil || len(userBList) != 0 {
		t.Fatalf("account isolation broken: userB saw %+v", userBList)
	}
	settingsB, err := app.AISettings(context.Background())
	if err != nil || !settingsB.Configured {
		t.Fatalf("expected device-global API key to remain configured after account switch: %+v", settingsB)
	}
}

func TestAskAIKimiNativeWebSearchAndCancellation(t *testing.T) {
	store, err := local.Open(context.Background(), nil)
	if err != nil {
		t.Fatal(err)
	}
	secrets := &memoryAISecrets{}
	history := newMemoryAIHistory()

	var rounds int
	var sawLegacyBuiltin bool
	var sawStandardWebTool bool
	hc := &http.Client{Transport: aiTestTransport{handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var body struct {
			Tools []map[string]any `json:"tools"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		rawTools, _ := json.Marshal(body.Tools)
		if strings.Contains(string(rawTools), `"builtin_function"`) || strings.Contains(string(rawTools), `"$web_search"`) {
			sawLegacyBuiltin = true
		}
		if strings.Contains(string(rawTools), `"web_search"`) {
			sawStandardWebTool = true
		}
		rounds++
		w.Header().Set("Content-Type", "text/event-stream")
		fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"content\":\"参考外部资料 [示例百科](https://example.org/info)。\"},\"finish_reason\":\"stop\"}]}\n\n")
		fmt.Fprint(w, "data: [DONE]\n\n")
	})}}

	app, err := New(Options{
		Local:        store,
		AISecrets:    secrets,
		AIHistory:    history,
		AIHTTPClient: hc,
		AIAllowLocal: true,
		ForumFactory: func(TokenSource, func() bool) (ForumClient, error) { return &fakeAIForum{}, nil },
	})
	if err != nil {
		t.Fatal(err)
	}
	app.mu.Lock()
	app.session = Credential{Username: "kimiUser", Token: "tokK"}
	app.generation = 1
	app.mu.Unlock()

	if _, err := app.SaveAIProvider(context.Background(), SaveAIProviderRequest{
		Provider:  "kimi",
		APIKey:    "sk-kimi-12345678",
		BaseURL:   "https://mock.kimi.test/v1",
		SetActive: true,
	}); err != nil {
		t.Fatal(err)
	}

	conv, err := app.AskAI(context.Background(), AIAskRequest{
		Question: "帮我查一个站外问题",
	}, nil)
	if err != nil {
		t.Fatal(err)
	}
	if sawLegacyBuiltin {
		t.Fatal("kimi must not send retired builtin_function $web_search")
	}
	if !sawStandardWebTool || rounds != 1 {
		t.Fatalf("expected standard web_search tool for kimi (saw=%v rounds=%d)", sawStandardWebTool, rounds)
	}
	foundWebCite := false
	for _, c := range conv.Messages[1].Citations {
		if c.Kind == "web" && c.URL == "https://example.org/info" {
			foundWebCite = true
		}
	}
	if !foundWebCite {
		t.Fatalf("expected external web citation extracted from markdown link: %+v", conv.Messages[1].Citations)
	}

	// Stale generation must fail before starting any network call.
	if _, err := app.AskAI(context.Background(), AIAskRequest{
		Question:   "stale",
		Generation: 99,
	}, nil); err != ErrStaleSession {
		t.Fatalf("expected ErrStaleSession, got %v", err)
	}
}

func TestExtractMarkdownCitationsIncludesFloorsUsersAndBoards(t *testing.T) {
	text := "综合 [#2](byr://thread/JobInfo/9001#floor=9002&pos=2) 和 [bob](byr://user/bob) 以及 [求职版](byr://board/JobInfo)，忽略 [匿名](byr://user/IWhisper123)。"
	var got []AICitation
	extractMarkdownCitations(text, func(b, id string) string {
		return "https://bbs.byr.cn/#!article/" + b + "/" + id
	}, func(c AICitation) {
		got = append(got, c)
	})
	var sawFloor, sawUser, sawBoard, sawAnon bool
	for _, c := range got {
		switch {
		case c.Kind == "floor" && c.Board == "JobInfo" && c.ThreadID == "9001" && c.FloorID == "9002" && c.Position == 2:
			sawFloor = true
		case c.Kind == "user" && c.UserID == "bob":
			sawUser = true
		case c.Kind == "board" && c.Board == "JobInfo":
			sawBoard = true
		case c.Kind == "user" && strings.HasPrefix(c.UserID, "IWhisper"):
			sawAnon = true
		}
	}
	if !sawFloor || !sawUser || !sawBoard || sawAnon {
		t.Fatalf("unexpected extracted citations (floor=%v user=%v board=%v anon=%v): %+v", sawFloor, sawUser, sawBoard, sawAnon, got)
	}

	floorMsg := formatQuotedUserMessage("总结一下", &AIQuote{
		Board:    "JobInfo",
		ThreadID: "9001",
		FloorID:  "9002",
		Position: 2,
		UserID:   "bob",
		Author:   "Bob",
		Content:  "请问招大三吗",
	})
	if !strings.Contains(floorMsg, "byr://thread/JobInfo/9001#floor=9002&pos=2") || !strings.Contains(floorMsg, "byr://user/bob") {
		t.Fatalf("expected floor and user deep-links in quoted prompt, got:\n%s", floorMsg)
	}
}

func TestAskAICollectionsReadingHistoryAndDSMLRecovery(t *testing.T) {
	store, err := local.Open(context.Background(), nil)
	if err != nil {
		t.Fatal(err)
	}
	if err := store.Visit(context.Background(), "alice", local.History{
		Board: "JobInfo", ID: "6601", Title: "大厂实习经验回顾", VisitedAt: 1730000100,
	}); err != nil {
		t.Fatal(err)
	}
	if err := store.Visit(context.Background(), "otherUser", local.History{
		Board: "Talking", ID: "6602", Title: "别人看过的隐私帖", VisitedAt: 1730000200,
	}); err != nil {
		t.Fatal(err)
	}

	var rounds int
	var sawCollections, sawHistory, sawHot bool
	hc := &http.Client{Transport: aiTestTransport{handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var body struct {
			Messages []struct {
				Role    string `json:"role"`
				Name    string `json:"name"`
				Content string `json:"content"`
			} `json:"messages"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		rounds++
		w.Header().Set("Content-Type", "text/event-stream")
		if rounds == 1 {
			// Simulate DeepSeek leaking raw DSML XML instead of structured tool_calls!
			leaked := "先查一下：< | | DSML | | invoke name=\"forum_get_collections\">< | | DSML | | parameter name=\"keyword\" string=\"true\">算法</ | | DSML | | parameter></ | | DSML | | invoke>< | | DSML | | invoke name=\"forum_get_reading_history\">< | | DSML | | parameter name=\"keyword\" string=\"true\">实习</ | | DSML | | parameter></ | | DSML | | invoke>< | | DSML | | invoke name=\"forum_get_hot\">< | | DSML | | parameter name=\"kind\" string=\"true\">topten</ | | DSML | | parameter></ | | DSML | | invoke>"
			b, _ := json.Marshal(leaked)
			fmt.Fprintf(w, "data: {\"choices\":[{\"delta\":{\"content\":%s},\"finish_reason\":\"stop\"}]}\n\n", string(b))
			fmt.Fprint(w, "data: [DONE]\n\n")
			return
		}
		for _, m := range body.Messages {
			if m.Role == "tool" && strings.Contains(m.Content, "秋招算法面经收藏") && !strings.Contains(m.Content, "周末食堂测评") {
				sawCollections = true
			}
			if m.Role == "tool" && strings.Contains(m.Content, "大厂实习经验回顾") && !strings.Contains(m.Content, "别人看过的隐私帖") {
				sawHistory = true
			}
			if m.Role == "tool" && strings.Contains(m.Content, "今日热门讨论") {
				sawHot = true
			}
		}
		fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"content\":\"为你找到收藏 [秋招算法面经收藏](byr://thread/JobInfo/7701) 和历史 [大厂实习经验回顾](byr://thread/JobInfo/6601)。\"},\"finish_reason\":\"stop\"}]}\n\n")
		fmt.Fprint(w, "data: [DONE]\n\n")
	})}}

	app, err := New(Options{
		Local:        store,
		AISecrets:    &memoryAISecrets{},
		AIHistory:    newMemoryAIHistory(),
		AIHTTPClient: hc,
		AIAllowLocal: true,
		ForumFactory: func(TokenSource, func() bool) (ForumClient, error) { return &fakeAIForum{}, nil },
	})
	if err != nil {
		t.Fatal(err)
	}
	app.mu.Lock()
	app.session = Credential{Username: "alice", Token: "tokA"}
	app.generation = 1
	app.mu.Unlock()
	if _, err := app.SaveAIProvider(context.Background(), SaveAIProviderRequest{
		Provider: "deepseek", APIKey: "sk-ds-test-1234", BaseURL: "https://mock.ds.test", SetActive: true,
	}); err != nil {
		t.Fatal(err)
	}

	var streamed strings.Builder
	sawReset := false
	conv, err := app.AskAI(context.Background(), AIAskRequest{
		Question: "搜一下我收藏的算法帖和我看过的实习历史",
	}, func(ev AIEvent) {
		switch ev.Type {
		case "delta":
			streamed.WriteString(ev.Delta)
		case "reset_content":
			sawReset = true
			streamed.Reset()
		}
	})
	if err != nil {
		t.Fatal(err)
	}
	if !sawCollections || !sawHistory || !sawHot {
		t.Fatalf("expected all 3 recovered tools to execute (collections=%v history=%v hot=%v)", sawCollections, sawHistory, sawHot)
	}
	if !sawReset {
		t.Fatal("expected reset_content event separating pre-tool chatter from final answer")
	}
	if strings.Contains(streamed.String(), "DSML") || strings.Contains(conv.Messages[1].Content, "DSML") {
		t.Fatalf("DSML leaked into output: streamed=%q final=%q", streamed.String(), conv.Messages[1].Content)
	}
	if !strings.Contains(conv.Messages[1].Content, "秋招算法面经收藏") || !strings.Contains(conv.Messages[1].Content, "大厂实习经验回顾") {
		t.Fatalf("unexpected final answer: %q", conv.Messages[1].Content)
	}
}

func TestSelectAIProviderAndAskAIRememberLastUsedModel(t *testing.T) {
	store, err := local.Open(context.Background(), nil)
	if err != nil {
		t.Fatal(err)
	}
	secrets := &memoryAISecrets{}
	history := newMemoryAIHistory()
	hc := &http.Client{Transport: aiTestTransport{handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Content-Type", "text/event-stream")
		fmt.Fprint(w, "data: {\"choices\":[{\"delta\":{\"content\":\"好的\"},\"finish_reason\":\"stop\"}]}\n\n")
		fmt.Fprint(w, "data: [DONE]\n\n")
	})}}
	app, err := New(Options{
		Local:        store,
		AISecrets:    secrets,
		AIHistory:    history,
		AIHTTPClient: hc,
		AIAllowLocal: true,
		ForumFactory: func(TokenSource, func() bool) (ForumClient, error) { return &fakeAIForum{}, nil },
	})
	if err != nil {
		t.Fatal(err)
	}
	app.mu.Lock()
	app.session = Credential{Username: "alice", Token: "tokA"}
	app.generation = 1
	app.mu.Unlock()

	if _, err := app.SaveAIProvider(context.Background(), SaveAIProviderRequest{
		Provider: "kimi", APIKey: "sk-kimi-1234", BaseURL: "https://mock.kimi.test/v1", SetActive: true,
	}); err != nil {
		t.Fatal(err)
	}
	if _, err := app.SaveAIProvider(context.Background(), SaveAIProviderRequest{
		Provider: "deepseek", APIKey: "sk-ds-1234", BaseURL: "https://mock.ds.test/v1",
	}); err != nil {
		t.Fatal(err)
	}

	view, err := app.SelectAIProvider(context.Background(), "deepseek")
	if err != nil {
		t.Fatal(err)
	}
	if view.ActiveProvider != "deepseek" {
		t.Fatalf("SelectAIProvider active = %q, want deepseek", view.ActiveProvider)
	}

	// Asking explicitly with kimi must also update the remembered last-used provider to kimi.
	if _, err := app.AskAI(context.Background(), AIAskRequest{
		Question: "测试自动记住模型",
		Provider: "kimi",
	}, nil); err != nil {
		t.Fatal(err)
	}
	after, err := app.AISettings(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	if after.ActiveProvider != "kimi" {
		t.Fatalf("after AskAI with kimi, active = %q, want kimi", after.ActiveProvider)
	}
}

func TestAIHistoryRecoversInterruptedInProgressMessageAsTruncated(t *testing.T) {
	store, err := local.Open(context.Background(), nil)
	if err != nil {
		t.Fatal(err)
	}
	history := newMemoryAIHistory()
	app, err := New(Options{
		Local:        store,
		AIHistory:    history,
		ForumFactory: func(TokenSource, func() bool) (ForumClient, error) { return &fakeAIForum{}, nil },
	})
	if err != nil {
		t.Fatal(err)
	}
	app.mu.Lock()
	app.session = Credential{Username: "alice", Token: "tokA"}
	app.generation = 1
	app.mu.Unlock()

	// Simulate an abrupt background OS kill leaving an in-progress checkpoint on disk.
	if err := history.Save(context.Background(), "alice", AIConversation{
		ID:       "conv_killed",
		Title:    "中断测试",
		Provider: "kimi",
		Model:    "kimi-k2",
		Messages: []AIMessage{
			{ID: "u1", Role: "user", Content: "帮我总结今天十大"},
			{ID: "a1", Role: "assistant", Content: "今天十大的主要话题包括：1. 校招", InProgress: true},
		},
	}); err != nil {
		t.Fatal(err)
	}

	loaded, err := app.LoadAIConversation(context.Background(), "conv_killed")
	if err != nil {
		t.Fatal(err)
	}
	if len(loaded.Messages) != 2 {
		t.Fatalf("messages = %d, want 2", len(loaded.Messages))
	}
	msg := loaded.Messages[1]
	if msg.InProgress || !msg.Truncated {
		t.Fatalf("expected finalized truncated message, got inProgress=%v truncated=%v", msg.InProgress, msg.Truncated)
	}
	if !strings.Contains(msg.Content, "今天十大的主要话题包括：1. 校招") || !strings.Contains(msg.Content, "已保留已生成内容") {
		t.Fatalf("unexpected recovered content: %q", msg.Content)
	}
}
