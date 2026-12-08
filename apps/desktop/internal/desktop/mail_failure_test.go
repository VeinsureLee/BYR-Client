package desktop

import "testing"

func TestDesktopFailedPrivateMessageKeepsEditorContent(t *testing.T) {
	h := newHarness(t)
	h.login()
	h.app.route = Route{Page: "mail-compose", Name: "bob"}
	h.app.mailEditor = mailEditor{
		To: "bob", Title: "aBcD-URL_9中文😀TailEN", Content: "正文\nLineA\nLineB", Mode: "send",
	}
	h.mu.Lock()
	h.overrides = map[string]string{"/open/mail/send.json": "{invalid"}
	h.mu.Unlock()
	h.view.Frame()

	h.click("发送信件")
	if !h.app.failed {
		t.Fatalf("send failure not reported: message=%q", h.app.message)
	}
	if got := h.app.mailEditor.Title; got != "aBcD-URL_9中文😀TailEN" {
		t.Fatalf("failed send title = %q, want original text", got)
	}
	if got := h.app.mailEditor.Content; got != "正文\nLineA\nLineB" {
		t.Fatalf("failed send content = %q, want original text", got)
	}
}

func TestDesktopBlacklistAndForwardInputsHaveSeparateBuffers(t *testing.T) {
	h := newHarness(t)
	h.login()
	h.app.forward = "forward-target"
	h.app.route = Route{Page: "blacklist"}
	h.view.Frame()
	h.typeIn("拉黑用户名", "blocked-user")
	if h.app.blacklistUser != "blocked-user" {
		t.Fatalf("blacklist buffer = %q, want blocked-user", h.app.blacklistUser)
	}
	if h.app.forward != "forward-target" {
		t.Fatalf("editing blacklist target changed forward target to %q", h.app.forward)
	}
}

func TestDesktopChatQuickSendSendsAndClearsDraft(t *testing.T) {
	h := newHarness(t)
	h.login()
	h.goTo(Route{Page: "chat", Name: "bob"})

	// Empty chat state must still expose the persistent quick-send bar inside the window.
	h.app.chat = nil
	h.view.Frame()
	h.has("还没有会话消息")
	h.has("发送")
	if rect, ok := h.view.Find("发送"); !ok || rect.W <= 0 || rect.H <= 0 || rect.Y < 0 || rect.Y+rect.H > h.app.windowHeight+1 {
		t.Fatalf("empty chat quick-send button out of bounds: ok=%t rect=%+v windowHeight=%v", ok, rect, h.app.windowHeight)
	}

	inboxBefore := h.count("GET /open/mail/inbox.json")
	outboxBefore := h.count("GET /open/mail/outbox.json")

	typed := "你好[em1] 快捷私信正文"
	h.typeIn("快捷私信", typed)
	content := "[em1]这是一条包含表情的快捷私信首行😀\n第二行补充说明[em2]\n\n第四行结束"
	h.app.chatDraft = content
	h.view.Frame()

	if !isAutoMailTitle("") {
		t.Fatal("empty title should be treated as an auto title")
	}
	if !isAutoMailTitle("【来自Buendia的站内信】") {
		t.Fatal("server-generated mail title should be treated as an auto title")
	}
	for _, placeholder := range []string{"没主题", "无主题", "无标题"} {
		if !isAutoMailTitle(placeholder) {
			t.Fatalf("%q placeholder title should be treated as an auto title", placeholder)
		}
	}
	if isAutoMailTitle("重要通知") {
		t.Fatal("custom mail title should not be treated as an auto title")
	}

	h.click("发送")

	if h.app.failed {
		t.Fatalf("quick send failed unexpectedly: %q", h.app.message)
	}
	if h.app.chatDraft != "" {
		t.Fatalf("chatDraft after send = %q, want empty", h.app.chatDraft)
	}
	if h.app.chatSendUnknown {
		t.Fatal("chatSendUnknown should be false after successful send")
	}

	h.mu.Lock()
	var sendForms []recordedForm
	for _, form := range h.forms {
		if form.path == "/open/mail/send.json" {
			sendForms = append(sendForms, form)
		}
	}
	h.mu.Unlock()
	if len(sendForms) != 1 {
		t.Fatalf("send mail form count = %d, want 1", len(sendForms))
	}
	got := sendForms[0].values
	if got.Get("id") != "bob" {
		t.Fatalf("send id = %q, want bob", got.Get("id"))
	}
	wantTitle := autoQuickMailTitle(h.app.Core.SessionInfo().Username)
	if wantTitle == "" {
		t.Fatal("harness login user has empty username; quick-send title would fall back to the server placeholder")
	}
	if got.Get("title") != wantTitle {
		t.Fatalf("send title = %q, want %q (expression text or body must not become a title)", got.Get("title"), wantTitle)
	}
	if got.Get("content") != content {
		t.Fatalf("send content = %q, want %q", got.Get("content"), content)
	}
	if h.count("GET /open/mail/inbox.json") <= inboxBefore || h.count("GET /open/mail/outbox.json") <= outboxBefore {
		t.Fatalf("chat conversation did not refresh after send: inbox=%d->%d outbox=%d->%d",
			inboxBefore, h.count("GET /open/mail/inbox.json"),
			outboxBefore, h.count("GET /open/mail/outbox.json"))
	}
}

func TestDesktopChatQuickSendFailureKeepsDraft(t *testing.T) {
	h := newHarness(t)
	h.login()
	h.goTo(Route{Page: "chat", Name: "bob"})

	draft := "发送失败仍需保留的快捷私信正文"
	h.typeIn("快捷私信", draft)

	// Definite API error: keeps draft, shows error, does not engage commit_unknown lock.
	h.mu.Lock()
	h.overrides = map[string]string{"/open/mail/send.json": `{"code":"0500","msg":"收件人不存在"}`}
	h.mu.Unlock()
	h.click("发送")

	if !h.app.failed {
		t.Fatalf("API send failure not reported: message=%q", h.app.message)
	}
	if h.app.chatDraft != draft {
		t.Fatalf("chatDraft after API failure = %q, want %q", h.app.chatDraft, draft)
	}
	if h.app.chatSendUnknown {
		t.Fatal("definite API error should not set chatSendUnknown")
	}
	h.has("收件人不存在")

	// Uncertain commit (decode error): keeps draft, sets chatSendUnknown, shows danger hint, blocks resend until refresh.
	h.mu.Lock()
	h.overrides["/open/mail/send.json"] = "{invalid"
	h.mu.Unlock()
	h.click("发送")

	if !h.app.failed {
		t.Fatalf("commit_unknown failure not reported: message=%q", h.app.message)
	}
	if h.app.chatDraft != draft {
		t.Fatalf("chatDraft after commit_unknown = %q, want %q", h.app.chatDraft, draft)
	}
	if !h.app.chatSendUnknown {
		t.Fatal("decode error on SendMail should set chatSendUnknown")
	}
	h.has("发送状态未确认，请先刷新会话核实后再试")

	sendCountBefore := h.count("POST /open/mail/send.json")
	h.click("发送")
	if got := h.count("POST /open/mail/send.json"); got != sendCountBefore {
		t.Fatalf("disabled quick send fired duplicate request: before=%d after=%d", sendCountBefore, got)
	}

	// Refreshing the same conversation clears chatSendUnknown while preserving the draft for bob.
	h.mu.Lock()
	delete(h.overrides, "/open/mail/send.json")
	h.mu.Unlock()
	h.click("刷新")
	if h.app.chatSendUnknown {
		t.Fatal("chatSendUnknown was not cleared after conversation refresh")
	}
	if h.app.chatDraft != draft {
		t.Fatalf("chatDraft after same-target refresh = %q, want %q", h.app.chatDraft, draft)
	}

	// Switching to another contact clears draft and unknown state.
	h.app.chatSendUnknown = true
	h.goTo(Route{Page: "chat", Name: "alice"})
	if h.app.chatDraft != "" || h.app.chatDraftTarget != "alice" || h.app.chatSendUnknown {
		t.Fatalf("chat state leaked across contacts: draft=%q target=%q unknown=%t",
			h.app.chatDraft, h.app.chatDraftTarget, h.app.chatSendUnknown)
	}

	// Account reset clears chat draft state completely.
	h.app.chatDraft = "待清理草稿"
	h.app.chatSendUnknown = true
	h.app.resetAccountUI()
	h.idle()
	if h.app.chatDraft != "" || h.app.chatDraftTarget != "" || h.app.chatSendUnknown {
		t.Fatalf("resetAccountUI did not clear chat state: draft=%q target=%q unknown=%t",
			h.app.chatDraft, h.app.chatDraftTarget, h.app.chatSendUnknown)
	}
}
