package desktop

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"sync"
	"time"

	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/egoist/mygo/ui"
)

const aiStreamFlushInterval = 30 * time.Millisecond

type aiLiveSession struct {
	localID        string
	conversationID string
	title          string
	generation     uint64
	messages       []aiUIMessage
	assistantID    string
	streaming      bool
	cancel         context.CancelFunc
	updatedAt      int64
}

type aiDeltaCoalescer struct {
	flushMu sync.Mutex
	mu      sync.Mutex
	buf     strings.Builder
	convID  string
	timer   *time.Timer
	flushed bool
	onFlush func(convID, delta string)
}

func (c *aiDeltaCoalescer) Push(convID, delta string) {
	if delta == "" {
		return
	}
	c.mu.Lock()
	if convID != "" {
		c.convID = convID
	}
	c.buf.WriteString(delta)
	if !c.flushed {
		c.flushed = true
		c.mu.Unlock()
		c.Flush()
		return
	}
	if c.timer == nil {
		c.timer = time.AfterFunc(aiStreamFlushInterval, c.Flush)
	}
	c.mu.Unlock()
}

func (c *aiDeltaCoalescer) Flush() {
	c.flushMu.Lock()
	defer c.flushMu.Unlock()
	c.mu.Lock()
	if c.timer != nil {
		c.timer.Stop()
		c.timer = nil
	}
	if c.buf.Len() == 0 {
		c.mu.Unlock()
		return
	}
	out := c.buf.String()
	id := c.convID
	c.buf.Reset()
	c.mu.Unlock()
	c.onFlush(id, out)
}

type aiUITool struct {
	Name    string
	Label   string
	Summary string
	Running bool
	Failed  bool
}

type aiUIMessage struct {
	ID        string
	Role      string
	Content   string
	Quote     *application.AIQuote
	Citations []application.AICitation
	Tools     []aiUITool
	Streaming bool
	Error     string
}

type aiSettingsDraft struct {
	selectedProvider string
	apiKey           string
	showKey          bool
	model            string
	baseURL          string
	showBaseURL      bool
	fetchedModels    map[string][]string
	searchEnabled    bool
	searchEngine     string
	searchKey        string
	showSearchKey    bool
	hydratedProvider string
	hydratedEngine   string
}

type aiMemoryDraft struct {
	replyStyle         string
	tone               string
	preferredBoards    string
	customInstructions string
	autoMemory         bool
	useHistoryMemory   bool
	newCategory        string
	newContent         string
	hydrated           bool
}

type userPostsCache struct {
	started       bool
	cursor        int
	boardPage     int
	hasMore       bool
	scanned       int
	totalBoards   int
	checkingBoard string
	updatedAt     time.Time
	loading       bool
	err           string
	batches       []application.UserPostsBoardBatch
	cancel        context.CancelFunc
	serial        uint64
}

// aiState holds all desktop AI Q&A, settings, history, and memory UI state.
// Streaming requests run on their own cancellable context so reading/navigation
// or switching accounts cleanly stops and discards stale outputs.
type aiState struct {
	settings           application.AISettingsView
	settingsLoaded     bool
	settingsBusy       bool
	selectedProvider   string
	webSearchOverride  *bool
	input              string
	pendingQuote       *application.AIQuote
	conversationID     string
	messages           []aiUIMessage
	streaming          bool
	streamCancel       context.CancelFunc
	streamSerial       uint64
	loadSerial         uint64
	activeSession      *aiLiveSession
	liveSessions       map[string]*aiLiveSession
	chatScroll         ui.ScrollState
	chatStickBottom    bool
	chatScrollPending  bool
	chatError          string
	sidebarOpen        bool
	sidebarUserToggled bool
	historyItems       []application.AIConversationSummary
	historySearch      string
	historyLoaded      bool
	historyLoading     bool
	historyError       string
	expandedTools      map[string]bool
	expandedCitations  map[string]bool
	settingsDraft      aiSettingsDraft
	memoryState        application.AIMemoryState
	memoryLoaded       bool
	memoryLoading      bool
	memoryError        string
	memoryDraft        aiMemoryDraft
}

func newAIState() aiState {
	return aiState{
		sidebarOpen:       true,
		chatStickBottom:   true,
		liveSessions:      make(map[string]*aiLiveSession),
		expandedTools:     make(map[string]bool),
		expandedCitations: make(map[string]bool),
		settingsDraft: aiSettingsDraft{
			fetchedModels: make(map[string][]string),
			searchEnabled: true,
			searchEngine:  "auto",
		},
		memoryDraft: aiMemoryDraft{
			replyStyle:       "balanced",
			tone:             "friendly",
			autoMemory:       true,
			useHistoryMemory: true,
			newCategory:      "preference",
		},
	}
}

func (a *App) detachAIStream() {
	// Detach UI from any currently streaming conversation without cancelling
	// its background AskAI goroutine so the answer completes and can be
	// seamlessly reattached if the user switches back.
	a.ai.activeSession = nil
	a.ai.streamCancel = nil
	a.ai.streamSerial++
	a.ai.streaming = false
}

func (a *App) cancelAIStream() {
	if sess := a.ai.activeSession; sess != nil {
		if sess.cancel != nil {
			sess.cancel()
			sess.cancel = nil
		}
		a.ai.activeSession = nil
	} else if a.ai.streamCancel != nil {
		a.ai.streamCancel()
	}
	a.ai.streamCancel = nil
	a.ai.streamSerial++
	a.ai.streaming = false
}

func (a *App) cancelAIStreamByID(conversationID string) {
	if conversationID == "" {
		return
	}
	if a.ai.activeSession != nil && a.ai.activeSession.conversationID == conversationID {
		a.cancelAIStream()
	}
	if sess := a.ai.liveSessions[conversationID]; sess != nil {
		if sess.cancel != nil {
			sess.cancel()
			sess.cancel = nil
		}
		delete(a.ai.liveSessions, conversationID)
		delete(a.ai.liveSessions, sess.localID)
	}
}

func (a *App) cancelAllAIStreams() {
	a.cancelAIStream()
	for k, sess := range a.ai.liveSessions {
		if sess != nil && sess.cancel != nil {
			sess.cancel()
			sess.cancel = nil
		}
		delete(a.ai.liveSessions, k)
	}
}

func (a *App) isAIConversationStreaming(conversationID string) bool {
	if conversationID == "" {
		return false
	}
	if a.ai.activeSession != nil && a.ai.activeSession.streaming && a.ai.activeSession.conversationID == conversationID {
		return true
	}
	sess := a.ai.liveSessions[conversationID]
	return sess != nil && sess.streaming
}

func (a *App) upsertLiveAIHistoryItem(sess *aiLiveSession) {
	if sess == nil || sess.conversationID == "" || strings.TrimSpace(a.ai.historySearch) != "" {
		return
	}
	for i := range a.ai.historyItems {
		if a.ai.historyItems[i].ID == sess.conversationID {
			a.ai.historyItems[i].UpdatedAt = sess.updatedAt
			if a.ai.historyItems[i].Title == "" && sess.title != "" {
				a.ai.historyItems[i].Title = sess.title
			}
			return
		}
	}
	title := sess.title
	if title == "" {
		title = "新对话"
	}
	item := application.AIConversationSummary{
		ID:           sess.conversationID,
		Title:        title,
		UpdatedAt:    sess.updatedAt,
		MessageCount: len(sess.messages),
	}
	a.ai.historyItems = append([]application.AIConversationSummary{item}, a.ai.historyItems...)
}

func deriveDesktopAITitle(question string, quote *application.AIQuote) string {
	q := strings.TrimSpace(strings.ReplaceAll(question, "\n", " "))
	if q != "" {
		if r := []rune(q); len(r) > 28 {
			return string(r[:28])
		}
		return q
	}
	if quote != nil && strings.TrimSpace(quote.ThreadTitle) != "" {
		return "关于《" + strings.TrimSpace(quote.ThreadTitle) + "》"
	}
	return "新对话"
}

func (a *App) selectAIProviderAsync(providerID string) {
	if providerID == "" || a.closed || a.Core == nil {
		return
	}
	a.ai.selectedProvider = providerID
	a.ai.settings.ActiveProvider = providerID
	go func() {
		view, err := a.Core.SelectAIProvider(a.ctx, providerID)
		if err != nil {
			return
		}
		a.update(func() {
			if a.closed {
				return
			}
			a.ai.settings = view
			a.ai.settingsLoaded = true
		})
	}()
}

func (a *App) cancelAllUserPostScans() {
	for _, entry := range a.userPosts {
		if entry != nil {
			if entry.cancel != nil {
				entry.cancel()
				entry.cancel = nil
			}
			entry.serial++
			entry.loading = false
		}
	}
}

func (a *App) resetAIForAccountSwitch() {
	a.cancelAllAIStreams()
	a.cancelAllUserPostScans()
	a.userPosts = make(map[string]*userPostsCache)
	// Preserve device-global provider settings snapshot (non-secret) while wiping
	// all account-scoped conversations, quotes, drafts, and memory state.
	prevSettings := a.ai.settings
	prevLoaded := a.ai.settingsLoaded
	a.ai = newAIState()
	a.ai.settings = prevSettings
	a.ai.settingsLoaded = prevLoaded
}

func (a *App) refreshAISettingsAsync() {
	if a.closed || a.Core == nil {
		return
	}
	go func() {
		view, err := a.Core.AISettings(a.ctx)
		if err != nil {
			return
		}
		a.update(func() {
			if a.closed {
				return
			}
			a.ai.settings = view
			a.ai.settingsLoaded = true
			a.syncAISettingsDraft(false)
		})
	}()
}

func (a *App) syncAISettingsDraft(force bool) {
	d := &a.ai.settingsDraft
	if d.fetchedModels == nil {
		d.fetchedModels = make(map[string][]string)
	}
	if d.selectedProvider == "" {
		if a.ai.settings.ActiveProvider != "" {
			d.selectedProvider = a.ai.settings.ActiveProvider
		} else if len(a.ai.settings.Providers) > 0 {
			d.selectedProvider = a.ai.settings.Providers[0].ID
		} else {
			d.selectedProvider = "kimi"
		}
	}
	if force || d.hydratedProvider != d.selectedProvider {
		if p, ok := a.findAIProvider(d.selectedProvider); ok {
			d.model = p.Model
			if p.BaseURL == p.DefaultBaseURL {
				d.baseURL = ""
			} else {
				d.baseURL = p.BaseURL
			}
			d.showBaseURL = d.baseURL != ""
			d.apiKey = ""
			d.hydratedProvider = d.selectedProvider
		}
	}
	d.searchEnabled = a.ai.settings.Search.Enabled
	if force || d.hydratedEngine == "" {
		eng := a.ai.settings.Search.Engine
		if eng == "" {
			eng = "auto"
		}
		d.searchEngine = eng
		d.hydratedEngine = eng
	}
}

func (a *App) findAIProvider(id string) (application.AIProviderStatus, bool) {
	for _, p := range a.ai.settings.Providers {
		if p.ID == id {
			return p, true
		}
	}
	if len(a.ai.settings.Providers) > 0 {
		return a.ai.settings.Providers[0], true
	}
	return application.AIProviderStatus{}, false
}

func (a *App) effectiveAIProvider() application.AIProviderStatus {
	id := a.ai.selectedProvider
	if id == "" {
		id = a.ai.settings.ActiveProvider
	}
	for _, p := range a.ai.settings.Providers {
		if p.ID == id && p.HasKey {
			return p
		}
	}
	for _, p := range a.ai.settings.Providers {
		if p.HasKey {
			return p
		}
	}
	if len(a.ai.settings.Providers) > 0 {
		return a.ai.settings.Providers[0]
	}
	return application.AIProviderStatus{ID: "kimi", Name: "Kimi"}
}

func shortAIProviderName(id, fallback string) string {
	switch id {
	case "kimi":
		return "Kimi"
	case "glm":
		return "GLM"
	case "deepseek":
		return "DeepSeek"
	default:
		if fallback != "" {
			return fallback
		}
		return "AI"
	}
}

func (a *App) aiWebSearchEnabled() bool {
	if a.ai.webSearchOverride != nil {
		return *a.ai.webSearchOverride
	}
	if !a.ai.settingsLoaded {
		return true
	}
	return a.ai.settings.Search.Enabled
}

func (a *App) refreshAIHistoryAsync() {
	if a.closed || a.Core == nil {
		return
	}
	gen := a.Core.SessionInfo().Generation
	keyword := strings.TrimSpace(a.ai.historySearch)
	a.ai.historyLoading = true
	a.ai.historyError = ""
	go func() {
		items, err := a.Core.ListAIConversations(a.ctx, keyword)
		a.update(func() {
			if a.closed || a.Core.SessionInfo().Generation != gen {
				return
			}
			a.ai.historyLoading = false
			a.ai.historyLoaded = true
			if err != nil {
				if !errors.Is(err, context.Canceled) && !errors.Is(err, application.ErrStaleSession) {
					a.ai.historyError = err.Error()
				}
				return
			}
			a.ai.historyItems = items
			for _, sess := range a.ai.liveSessions {
				if sess != nil && sess.streaming && sess.generation == gen {
					a.upsertLiveAIHistoryItem(sess)
				}
			}
		})
	}()
}

func (a *App) loadAIConversationByID(id string) {
	if id == "" || a.closed || a.Core == nil {
		return
	}
	gen := a.Core.SessionInfo().Generation
	// Already viewing this live streaming conversation: keep it attached.
	if a.ai.activeSession != nil && a.ai.activeSession.conversationID == id && a.ai.activeSession.generation == gen {
		return
	}
	// Reattach seamlessly if this conversation is actively streaming in the background.
	if sess := a.ai.liveSessions[id]; sess != nil && sess.streaming && sess.generation == gen {
		a.ai.loadSerial++
		a.ai.activeSession = sess
		a.ai.conversationID = sess.conversationID
		a.ai.messages = sess.messages
		a.ai.streaming = true
		a.ai.streamCancel = sess.cancel
		a.ai.chatError = ""
		a.ai.pendingQuote = nil
		a.ai.chatStickBottom = true
		a.ai.chatScrollPending = true
		return
	}
	a.detachAIStream()
	a.ai.loadSerial++
	loadSerial := a.ai.loadSerial
	a.ai.chatError = ""
	a.ai.pendingQuote = nil
	go func() {
		conv, err := a.Core.LoadAIConversation(a.ctx, id)
		a.update(func() {
			if a.closed || a.Core.SessionInfo().Generation != gen || loadSerial != a.ai.loadSerial {
				return
			}
			if err != nil {
				a.ai.chatError = err.Error()
				return
			}
			a.ai.conversationID = conv.ID
			a.ai.messages = convToUIMessages(conv.Messages)
			a.ai.chatScroll.Y = 0
			a.ai.chatStickBottom = true
			a.ai.chatScrollPending = true
		})
	}()
}

func (a *App) startNewAIChat() {
	a.detachAIStream()
	a.ai.loadSerial++
	a.ai.conversationID = ""
	a.ai.messages = nil
	a.ai.pendingQuote = nil
	a.ai.chatError = ""
	a.ai.chatScroll.Y = 0
	a.ai.chatStickBottom = true
	a.ai.chatScrollPending = false
	a.ai.expandedTools = make(map[string]bool)
	a.ai.expandedCitations = make(map[string]bool)
}

func (a *App) openAIWithQuote(quote application.AIQuote) {
	if a.route.Page != "search" && !a.navigate(Route{Page: "search"}, true) {
		return
	}
	a.switchSearchMode("ai")
	a.startNewAIChat()
	a.ai.input = ""
	q := quote
	a.ai.pendingQuote = &q
	if !a.ai.settingsLoaded {
		a.refreshAISettingsAsync()
	}
	if !a.ai.historyLoaded {
		a.refreshAIHistoryAsync()
	}
}

func (a *App) sendAIQuestion(raw string) {
	question := strings.TrimSpace(raw)
	if question == "" || a.ai.streaming || a.closed || a.Core == nil {
		return
	}
	if !a.ai.settings.Configured {
		a.navigate(Route{Page: "ai-settings"}, true)
		return
	}
	gen := a.Core.SessionInfo().Generation
	quote := a.ai.pendingQuote
	a.ai.pendingQuote = nil
	a.ai.input = ""
	a.ai.chatError = ""

	userID := fmt.Sprintf("u-%d", time.Now().UnixNano())
	assistantID := fmt.Sprintf("a-%d", time.Now().UnixNano())
	a.ai.messages = append(a.ai.messages,
		aiUIMessage{
			ID:      userID,
			Role:    "user",
			Content: question,
			Quote:   quote,
		},
		aiUIMessage{
			ID:        assistantID,
			Role:      "assistant",
			Streaming: true,
		},
	)

	webSearch := a.aiWebSearchEnabled()
	req := application.AIAskRequest{
		ConversationID: a.ai.conversationID,
		Question:       question,
		Provider:       a.ai.selectedProvider,
		WebSearch:      &webSearch,
		Quote:          quote,
		Generation:     gen,
	}

	ctx, cancel := context.WithCancel(a.ctx)
	a.ai.streamCancel = cancel
	a.ai.streamSerial++
	a.ai.loadSerial++
	a.ai.streaming = true
	a.ai.chatStickBottom = true
	a.ai.chatScrollPending = true

	if a.ai.liveSessions == nil {
		a.ai.liveSessions = make(map[string]*aiLiveSession)
	}
	sess := &aiLiveSession{
		localID:        assistantID,
		conversationID: a.ai.conversationID,
		title:          deriveDesktopAITitle(question, quote),
		generation:     gen,
		messages:       a.ai.messages,
		assistantID:    assistantID,
		streaming:      true,
		cancel:         cancel,
		updatedAt:      time.Now().UnixMilli(),
	}
	a.ai.activeSession = sess
	a.ai.liveSessions[sess.localID] = sess
	if sess.conversationID != "" {
		a.ai.liveSessions[sess.conversationID] = sess
	}

	updateAssistant := func(fn func(*aiUIMessage)) {
		for i := len(sess.messages) - 1; i >= 0; i-- {
			if sess.messages[i].ID == assistantID {
				fn(&sess.messages[i])
				return
			}
		}
	}

	bindConvID := func(id string) {
		if id == "" || sess.conversationID == id {
			return
		}
		if sess.conversationID != "" && a.ai.liveSessions[sess.conversationID] == sess {
			delete(a.ai.liveSessions, sess.conversationID)
		}
		sess.conversationID = id
		if sess.streaming {
			a.ai.liveSessions[id] = sess
		}
		a.upsertLiveAIHistoryItem(sess)
	}

	syncActiveView := func() {
		if a.ai.activeSession != sess {
			return
		}
		if sess.conversationID != "" {
			a.ai.conversationID = sess.conversationID
		}
		a.ai.messages = sess.messages
	}

	applyEvent := func(ev application.AIEvent) {
		a.update(func() {
			if a.closed || a.Core.SessionInfo().Generation != gen {
				return
			}
			sess.updatedAt = time.Now().UnixMilli()
			if ev.ConversationID != "" {
				bindConvID(ev.ConversationID)
			}
			if ev.Title != "" && sess.title == "" {
				sess.title = ev.Title
			}
			switch ev.Type {
			case "delta":
				if ev.Delta != "" {
					updateAssistant(func(m *aiUIMessage) { m.Content += ev.Delta })
				}
			case "reset_content":
				updateAssistant(func(m *aiUIMessage) { m.Content = "" })
			case "tool_start":
				if ev.Tool != nil {
					t := aiUITool{Name: ev.Tool.Name, Label: ev.Tool.Label, Running: true}
					updateAssistant(func(m *aiUIMessage) { m.Tools = append(m.Tools, t) })
				}
			case "tool_done":
				if ev.Tool != nil {
					done := aiUITool{
						Name:    ev.Tool.Name,
						Label:   ev.Tool.Label,
						Summary: ev.Tool.Summary,
						Running: false,
						Failed:  ev.Tool.Failed,
					}
					updateAssistant(func(m *aiUIMessage) {
						for i := len(m.Tools) - 1; i >= 0; i-- {
							if m.Tools[i].Running && (m.Tools[i].Label == done.Label || m.Tools[i].Name == done.Name) {
								m.Tools[i] = done
								return
							}
						}
						m.Tools = append(m.Tools, done)
					})
				}
			case "citations":
				if len(ev.Citations) > 0 {
					cites := append([]application.AICitation(nil), ev.Citations...)
					updateAssistant(func(m *aiUIMessage) { m.Citations = cites })
				}
			case "done":
				updateAssistant(func(m *aiUIMessage) {
					if ev.Message != nil && strings.TrimSpace(ev.Message.Content) != "" {
						m.Content = ev.Message.Content
					}
					if len(ev.Citations) > 0 {
						m.Citations = append([]application.AICitation(nil), ev.Citations...)
					}
					m.Streaming = false
				})
			case "error":
				if ev.Error != "" {
					updateAssistant(func(m *aiUIMessage) {
						m.Streaming = false
						m.Error = ev.Error
					})
				}
			}
			syncActiveView()
		})
	}

	coalescer := &aiDeltaCoalescer{
		onFlush: func(convID, delta string) {
			applyEvent(application.AIEvent{
				Type:           "delta",
				ConversationID: convID,
				Delta:          delta,
			})
		},
	}

	go func() {
		conv, err := a.Core.AskAI(ctx, req, func(ev application.AIEvent) {
			if ev.Type == "delta" {
				coalescer.Push(ev.ConversationID, ev.Delta)
				return
			}
			coalescer.Flush()
			applyEvent(ev)
		})
		coalescer.Flush()
		a.update(func() {
			if a.closed || a.Core.SessionInfo().Generation != gen {
				return
			}
			sess.streaming = false
			sess.cancel = nil
			sess.updatedAt = time.Now().UnixMilli()
			if conv.ID != "" {
				bindConvID(conv.ID)
			}
			delete(a.ai.liveSessions, sess.localID)
			if sess.conversationID != "" && a.ai.liveSessions[sess.conversationID] == sess {
				delete(a.ai.liveSessions, sess.conversationID)
			}
			if err != nil {
				if errors.Is(err, context.Canceled) {
					updateAssistant(func(m *aiUIMessage) {
						if strings.TrimSpace(m.Content) == "" {
							m.Content = "（已停止生成）"
						} else if !strings.HasSuffix(m.Content, "（已停止生成）") {
							m.Content += "\n\n（已停止生成）"
						}
						m.Streaming = false
					})
				} else if !errors.Is(err, application.ErrStaleSession) {
					updateAssistant(func(m *aiUIMessage) {
						m.Streaming = false
						m.Error = err.Error()
					})
				}
			} else if len(conv.Messages) > 0 {
				sess.messages = convToUIMessages(conv.Messages)
			} else {
				updateAssistant(func(m *aiUIMessage) { m.Streaming = false })
			}
			if a.ai.activeSession == sess {
				a.ai.streaming = false
				a.ai.streamCancel = nil
				a.ai.activeSession = nil
				if conv.ID != "" {
					a.ai.conversationID = conv.ID
				}
				a.ai.messages = sess.messages
				if a.ai.chatStickBottom && (a.ai.chatScroll.MaxY <= 0 || a.ai.chatScroll.Y >= a.ai.chatScroll.MaxY-48) {
					a.ai.chatScrollPending = true
				}
			}
			a.refreshAIHistoryAsync()
		})
	}()
}

func convToUIMessages(msgs []application.AIMessage) []aiUIMessage {
	out := make([]aiUIMessage, 0, len(msgs))
	for idx, m := range msgs {
		id := m.ID
		if id == "" {
			id = fmt.Sprintf("m-%d", idx)
		}
		tools := make([]aiUITool, 0, len(m.Tools))
		for _, t := range m.Tools {
			tools = append(tools, aiUITool{
				Name:    t.Name,
				Label:   t.Label,
				Summary: t.Summary,
				Failed:  t.Failed,
			})
		}
		out = append(out, aiUIMessage{
			ID:        id,
			Role:      m.Role,
			Content:   m.Content,
			Quote:     m.Quote,
			Citations: append([]application.AICitation(nil), m.Citations...),
			Tools:     tools,
			Error:     m.Error,
		})
	}
	return out
}

func (a *App) loadAIMemoryAsync() {
	if a.closed || a.Core == nil {
		return
	}
	gen := a.Core.SessionInfo().Generation
	a.ai.memoryLoading = true
	a.ai.memoryError = ""
	go func() {
		state, err := a.Core.AIMemory(a.ctx)
		a.update(func() {
			if a.closed || a.Core.SessionInfo().Generation != gen {
				return
			}
			a.ai.memoryLoading = false
			a.ai.memoryLoaded = true
			if err != nil {
				if !errors.Is(err, context.Canceled) && !errors.Is(err, application.ErrStaleSession) {
					a.ai.memoryError = err.Error()
				}
				return
			}
			a.applyAIMemoryState(state)
		})
	}()
}

func (a *App) applyAIMemoryState(state application.AIMemoryState) {
	a.ai.memoryState = state
	p := state.Preferences
	d := &a.ai.memoryDraft
	if p.ReplyStyle != "" {
		d.replyStyle = p.ReplyStyle
	} else {
		d.replyStyle = "balanced"
	}
	if p.Tone != "" {
		d.tone = p.Tone
	} else {
		d.tone = "friendly"
	}
	d.preferredBoards = strings.Join(p.PreferredBoards, ", ")
	d.customInstructions = p.CustomInstructions
	d.autoMemory = p.AutoMemory == nil || *p.AutoMemory
	d.useHistoryMemory = p.UseHistoryMemory == nil || *p.UseHistoryMemory
	if d.newCategory == "" {
		d.newCategory = "preference"
	}
	d.hydrated = true
}

func (a *App) userPostsStateFor(key string) *userPostsCache {
	if a.userPosts == nil {
		a.userPosts = make(map[string]*userPostsCache)
	}
	if st, ok := a.userPosts[key]; ok {
		return st
	}
	st := &userPostsCache{boardPage: 1, hasMore: true}
	a.userPosts[key] = st
	return st
}

// loadNextUserPostsBatch sequentially scans boards 1-by-1 and stops as soon as
// at least 4 new posts are found (or all boards are scanned).
func (a *App) loadNextUserPostsBatch(cacheKey, authorID string, forceRefresh bool) {
	authorID = strings.TrimSpace(authorID)
	if authorID == "" || strings.HasPrefix(authorID, "IWhisper") || a.closed || a.Core == nil {
		return
	}
	st := a.userPostsStateFor(cacheKey)
	if st.loading || !st.hasMore {
		return
	}
	gen := a.Core.SessionInfo().Generation
	st.started = true
	st.loading = true
	st.err = ""
	if st.cancel != nil {
		st.cancel()
	}
	ctx, cancel := context.WithCancel(a.ctx)
	st.cancel = cancel
	st.serial++
	serial := st.serial
	cursor := st.cursor
	boardPage := max(1, st.boardPage)

	go func() {
		const targetPosts = 4
		addedTotal := 0
		refreshFlag := forceRefresh
		for addedTotal < targetPosts {
			remaining := max(1, targetPosts-addedTotal)
			step, err := a.Core.SearchUserPostsStep(ctx, application.UserPostsStepRequest{
				Author:           authorID,
				Cursor:           cursor,
				BoardPage:        boardPage,
				MinPosts:         remaining,
				MaxBoardsPerStep: 6,
				PageSize:         20,
				Refresh:          refreshFlag,
			})
			refreshFlag = false
			if err != nil {
				a.update(func() {
					if a.closed || st.serial != serial || a.Core.SessionInfo().Generation != gen {
						return
					}
					st.loading = false
					st.cancel = nil
					if !errors.Is(err, context.Canceled) && !errors.Is(err, application.ErrStaleSession) {
						st.err = err.Error()
					}
				})
				return
			}
			cursor = step.NextCursor
			boardPage = max(1, step.NextBoardPage)
			batches := step.Batches
			if len(batches) == 0 && step.Found && len(step.Articles) > 0 {
				batches = []application.UserPostsBoardBatch{{
					Board:            step.Board,
					BoardDescription: step.BoardDescription,
					BoardPage:        step.BoardPage,
					BoardTotalPages:  step.BoardTotalPages,
					Articles:         step.Articles,
				}}
			}
			for _, b := range batches {
				addedTotal += len(b.Articles)
			}
			hasMore := step.HasMore
			complete := step.CompleteBatch
			a.update(func() {
				if a.closed || st.serial != serial || a.Core.SessionInfo().Generation != gen {
					return
				}
				st.cursor = step.NextCursor
				st.boardPage = max(1, step.NextBoardPage)
				st.scanned = step.ScannedBoards
				st.totalBoards = step.TotalBoards
				st.checkingBoard = step.LastCheckedBoard
				st.hasMore = hasMore
				st.updatedAt = time.Now()
				for _, b := range batches {
					if len(b.Articles) == 0 {
						continue
					}
					dup := false
					for _, existing := range st.batches {
						if existing.Board == b.Board && existing.BoardPage == b.BoardPage {
							dup = true
							break
						}
					}
					if !dup {
						st.batches = append(st.batches, b)
					}
				}
			})
			if !hasMore || complete {
				break
			}
		}
		a.update(func() {
			if a.closed || st.serial != serial || a.Core.SessionInfo().Generation != gen {
				return
			}
			st.loading = false
			st.cancel = nil
		})
	}()
}

func (a *App) refreshUserPostsCache(cacheKey, authorID string) {
	st := a.userPostsStateFor(cacheKey)
	if st.cancel != nil {
		st.cancel()
		st.cancel = nil
	}
	st.serial++
	st.loading = false
	st.err = ""
	st.cursor = 0
	st.boardPage = 1
	st.hasMore = true
	st.scanned = 0
	st.totalBoards = 0
	st.checkingBoard = ""
	st.updatedAt = time.Time{}
	st.batches = nil
	a.loadNextUserPostsBatch(cacheKey, authorID, true)
}

func (a *App) openAICitation(cite application.AICitation) {
	switch cite.Kind {
	case "floor", "thread":
		if cite.Board != "" && cite.ThreadID != "" {
			page := 1
			if cite.Position > 0 {
				page = (cite.Position-1)/30 + 1
			}
			a.navigate(Route{Page: "thread", Name: cite.Board, ID: cite.ThreadID, Sub: cite.FloorID, Number: page}, true)
			return
		}
	case "user":
		uid := strings.TrimSpace(cite.UserID)
		if uid == "" {
			uid = parseForumUserURL(cite.URL)
		}
		if uid != "" {
			a.navigate(Route{Page: "user", Name: uid}, true)
			return
		}
	case "board":
		if cite.Board != "" {
			a.navigate(Route{Page: "board", Name: cite.Board}, true)
			return
		}
	}
	a.openAILinkURL(cite.URL, cite.Title)
}

func (a *App) openAILinkURL(rawURL, fallbackLabel string) {
	rawURL = strings.TrimSpace(rawURL)
	if rawURL == "" {
		return
	}
	if board, threadID, floorID, pos, ok := parseForumThreadURL(rawURL); ok {
		page := 1
		if pos > 0 {
			page = (pos-1)/30 + 1
		}
		a.navigate(Route{Page: "thread", Name: board, ID: threadID, Sub: floorID, Number: page}, true)
		return
	}
	if uid := parseForumUserURL(rawURL); uid != "" {
		a.navigate(Route{Page: "user", Name: uid}, true)
		return
	}
	if board := parseForumBoardURL(rawURL); board != "" {
		a.navigate(Route{Page: "board", Name: board}, true)
		return
	}
	if (strings.HasPrefix(rawURL, "https://") || strings.HasPrefix(rawURL, "http://")) && a.device != nil {
		urlToOpen := rawURL
		a.run("打开链接", func(ctx context.Context) (func(), error) {
			return nil, a.device.Open(urlToOpen)
		})
	} else if fallbackLabel != "" {
		a.notice("不支持的链接：" + fallbackLabel)
	}
}

func (a *App) openForumUserProfile(u forum.User) {
	if u.Anonymous() || u.ID == "" {
		return
	}
	a.navigate(Route{Page: "user", Name: string(u.ID)}, true)
}
