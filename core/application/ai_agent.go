package application

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"errors"
	"fmt"
	"regexp"
	"strconv"
	"strings"
	"time"

	"github.com/VeinsureLee/BYR-Client/core/internal/aihttp"
)

const (
	maxAgentRounds      = 8
	maxHistoryContext   = 16
	maxToolResultRunes  = 11000
)

func buildAISystemPrompt(now time.Time, webSearchOn bool, nativeWebSearch bool) string {
	var sb strings.Builder
	fmt.Fprintf(&sb, "你是北邮人论坛（BYR BBS）客户端内置的 AI 问答助手。当前日期：%s。\n", now.Format("2006-01-02"))
	sb.WriteString(`工作原则：
1. 你拥有一组只读论坛工具（forum_*），可实时查询分区结构、各版面实时流量与活跃排行、今日十大/推荐/时间线、按关键词或作者搜帖、浏览版面、阅读帖子多页正文与楼层、查询用户资料。所有工具均为只读，绝不虚构不存在的帖子或数据。
2. 回答论坛相关问题时：
   - 问「今天有什么新鲜事/热门」优先用 forum_get_hot(kind="topten")；需要看各模块活跃度用 forum_get_traffic。
   - 问「查某话题/实习/征友/某关键词」优先用 forum_search_articles 定位帖子，必要时再用 forum_get_thread 或 forum_search_threads 阅读正文。
   - 若用户引用了帖子中的某个楼层提问，请优先围绕该引用楼层直接解答；若用户要求结合上下文或分析整帖，再调用 forum_get_thread 读取该帖其他楼层。
   - 若用户引用了某位论坛用户的资料提问，请围绕该用户信息解答；若用户想了解该用户的发帖情况，可调用 forum_search_articles(author=用户ID) 或 forum_get_user 查询。
   - 引用论坛实体时，请务必使用可点击的 Markdown 链接格式，方便用户一键跳转：
     * 帖子：[帖子标题](byr://thread/版面英文名/帖子ID)（例如 [实习分享](byr://thread/JobInfo/12345)）
     * 具体楼层：[#楼层号](byr://thread/版面英文名/帖子ID#pos=楼层号) 或 [3楼](byr://thread/JobInfo/12345#pos=3)（若工具提供了 floorId 可写 #floor=楼层ID&pos=楼层号）；每次引用或点评帖子里的某一楼时都必须加上该楼层链接
     * 论坛用户（非匿名 IWhisper* 用户）：[用户名](byr://user/用户ID)（例如 [zhangsan](byr://user/zhangsan)）；每次提及有明确 ID 的楼主、回复者或被引用人物时都必须加上用户链接
     * 版面：[版面名](byr://board/版面英文名)
`)
	if webSearchOn {
		if nativeWebSearch {
			sb.WriteString("3. 当用户询问与北邮人论坛无关的外部常识、新闻、技术或实时信息时，请使用内置联网搜索获取最新信息，并在回答末尾用标准 Markdown 链接 [标题](https://...) 列出参考来源。\n")
		} else {
			sb.WriteString("3. 当用户询问与北邮人论坛无关的外部常识、新闻、技术或实时信息时，请调用 web_search（必要时配合 web_fetch_url）检索信息，并用标准 Markdown 链接 [标题](https://...) 附上参考网页或浏览器搜索链接。\n")
		}
	} else {
		sb.WriteString("3. 当前用户已关闭站外联网搜索。对于与论坛无关的问题请基于已有知识直接回答，并注明未进行联网检索。\n")
	}
	sb.WriteString("4. 回答应条理清晰、简明直接、使用中文。")
	return sb.String()
}

func isLinkableUserID(uid string) bool {
	uid = strings.TrimSpace(uid)
	return uid != "" && !strings.HasPrefix(uid, "IWhisper") && !strings.ContainsAny(uid, " /?#")
}

func formatFloorDeepLink(board, threadID, floorID string, position int) string {
	board = strings.TrimSpace(board)
	threadID = strings.TrimSpace(threadID)
	if board == "" || threadID == "" {
		return ""
	}
	base := fmt.Sprintf("byr://thread/%s/%s", board, threadID)
	floorID = strings.TrimSpace(floorID)
	switch {
	case floorID != "" && position >= 0:
		return fmt.Sprintf("%s#floor=%s&pos=%d", base, floorID, position)
	case floorID != "":
		return fmt.Sprintf("%s#floor=%s", base, floorID)
	case position >= 0:
		return fmt.Sprintf("%s#pos=%d", base, position)
	default:
		return base
	}
}

func formatQuotedUserMessage(question string, quote *AIQuote) string {
	if quote == nil {
		return question
	}
	var sb strings.Builder
	if strings.EqualFold(strings.TrimSpace(quote.Kind), "user") {
		sb.WriteString("【引用论坛用户资料】\n")
		label := strings.TrimSpace(quote.Author)
		uid := strings.TrimSpace(quote.UserID)
		if label != "" && uid != "" && label != uid {
			fmt.Fprintf(&sb, "用户：%s (ID: %s)\n", label, uid)
		} else if uid != "" {
			fmt.Fprintf(&sb, "用户 ID：%s\n", uid)
		} else if label != "" {
			fmt.Fprintf(&sb, "用户：%s\n", label)
		}
		if isLinkableUserID(uid) {
			fmt.Fprintf(&sb, "用户链接：byr://user/%s\n", uid)
		}
		if content := strings.TrimSpace(quote.Content); content != "" {
			fmt.Fprintf(&sb, "资料信息：\n%s\n", limitRunes(content, 2400))
		}
		sb.WriteString("\n【用户提问】\n")
		sb.WriteString(question)
		return sb.String()
	}
	sb.WriteString("【引用帖子楼层】\n")
	if quote.ThreadTitle != "" {
		fmt.Fprintf(&sb, "帖子：《%s》\n", quote.ThreadTitle)
	}
	if quote.Board != "" {
		boardLabel := quote.Board
		if quote.BoardTitle != "" && quote.BoardTitle != quote.Board {
			boardLabel = quote.BoardTitle + " (" + quote.Board + ")"
		}
		fmt.Fprintf(&sb, "版面：%s | 主题ID：%s", boardLabel, quote.ThreadID)
		if quote.Position >= 0 {
			fmt.Fprintf(&sb, " | 楼层：#%d", quote.Position)
		}
		if quote.Author != "" {
			fmt.Fprintf(&sb, " | 作者：%s", quote.Author)
		}
		if isLinkableUserID(quote.UserID) {
			fmt.Fprintf(&sb, " (ID: %s, 用户链接: byr://user/%s)", quote.UserID, quote.UserID)
		}
		sb.WriteByte('\n')
	}
	if floorLink := formatFloorDeepLink(quote.Board, quote.ThreadID, quote.FloorID, quote.Position); floorLink != "" {
		fmt.Fprintf(&sb, "楼层链接：%s\n", floorLink)
	}
	if quote.ThreadURL != "" {
		fmt.Fprintf(&sb, "帖子地址：%s\n", quote.ThreadURL)
	}
	if content := strings.TrimSpace(quote.Content); content != "" {
		fmt.Fprintf(&sb, "楼层内容：\n%s\n", limitRunes(content, 2400))
	}
	sb.WriteString("\n【用户提问】\n")
	sb.WriteString(question)
	return sb.String()
}

func newAIID(prefix string) string {
	var raw [6]byte
	_, _ = rand.Read(raw[:])
	return fmt.Sprintf("%s_%d_%s", prefix, time.Now().UnixMilli(), hex.EncodeToString(raw[:]))
}

func deriveConversationTitle(question string, quote *AIQuote) string {
	q := strings.TrimSpace(question)
	q = strings.ReplaceAll(q, "\n", " ")
	if q != "" {
		return limitRunes(q, 28)
	}
	if quote != nil {
		if strings.EqualFold(strings.TrimSpace(quote.Kind), "user") {
			name := firstNonEmpty(quote.Author, quote.UserID)
			if name != "" {
				return limitRunes("关于用户 "+name, 28)
			}
		}
		if strings.TrimSpace(quote.ThreadTitle) != "" {
			return limitRunes("关于《"+strings.TrimSpace(quote.ThreadTitle)+"》", 28)
		}
	}
	return "新对话"
}

// AskAI runs a multi-turn streaming tool-calling AI Q&A session bound to the
// current authenticated forum account and persists conversation history.
func (a *App) AskAI(ctx context.Context, req AIAskRequest, onEvent func(AIEvent)) (AIConversation, error) {
	question := strings.TrimSpace(req.Question)
	if question == "" {
		return AIConversation{}, errors.New("请输入提问内容")
	}
	emit := func(ev AIEvent) {
		if onEvent != nil {
			onEvent(ev)
		}
	}

	requestCtx, credential, generation, err := a.bindSession(ctx)
	if err != nil {
		return AIConversation{}, err
	}
	if req.Generation != 0 && req.Generation != generation {
		return AIConversation{}, ErrStaleSession
	}

	endpoint, spec, err := a.resolveEndpoint(requestCtx, req.Provider, "", "", "")
	if err != nil {
		return AIConversation{}, err
	}

	now := time.Now()
	nowMs := now.UnixMilli()

	var conv AIConversation
	if id := strings.TrimSpace(req.ConversationID); id != "" && a.aiHistory != nil {
		loaded, loadErr := a.aiHistory.Load(requestCtx, credential.Username, id)
		if loadErr == nil {
			conv = loaded
		}
	}
	if conv.ID == "" {
		conv = AIConversation{
			ID:        newAIID("conv"),
			Title:     deriveConversationTitle(question, req.Quote),
			Provider:  endpoint.Provider,
			Model:     endpoint.Model,
			CreatedAt: nowMs,
			UpdatedAt: nowMs,
		}
	} else {
		conv.Provider = endpoint.Provider
		conv.Model = endpoint.Model
		conv.UpdatedAt = nowMs
	}

	var quoteCopy *AIQuote
	if req.Quote != nil {
		cp := *req.Quote
		if !strings.EqualFold(strings.TrimSpace(cp.Kind), "user") && cp.ThreadURL == "" && cp.Board != "" && cp.ThreadID != "" {
			cp.ThreadURL = a.forum.ThreadURL(cp.Board, cp.ThreadID)
		}
		quoteCopy = &cp
	}

	emit(AIEvent{
		Type:           "start",
		ConversationID: conv.ID,
		Title:          conv.Title,
		Provider:       endpoint.Provider,
		Model:          endpoint.Model,
	})

	webOn := webSearchEnabled(a.local.Preferences().AI)
	if req.WebSearch != nil {
		webOn = *req.WebSearch
	}
	useNativeWeb := webOn && spec.NativeWebSearch
	useClientWeb := webOn && !spec.NativeWebSearch
	tools := forumToolDefs(useClientWeb, webOn)

	llmMessages := make([]aihttp.Message, 0, len(conv.Messages)+3)
	llmMessages = append(llmMessages, aihttp.Message{
		Role:    "system",
		Content: buildAISystemPrompt(now, webOn, useNativeWeb),
	})

	historyStart := 0
	if len(conv.Messages) > maxHistoryContext {
		historyStart = len(conv.Messages) - maxHistoryContext
	}
	for _, msg := range conv.Messages[historyStart:] {
		if msg.Role != "user" && msg.Role != "assistant" {
			continue
		}
		text := msg.Content
		if msg.Role == "user" && msg.Quote != nil {
			text = formatQuotedUserMessage(msg.Content, msg.Quote)
		}
		if strings.TrimSpace(text) == "" {
			continue
		}
		llmMessages = append(llmMessages, aihttp.Message{Role: msg.Role, Content: text})
	}
	llmMessages = append(llmMessages, aihttp.Message{
		Role:    "user",
		Content: formatQuotedUserMessage(question, quoteCopy),
	})

	var traces []AIToolTrace
	citations := make([]AICitation, 0, 8)
	citeSeen := make(map[string]bool)
	addCitation := func(c AICitation) {
		key := fmt.Sprintf("%s\x00%s\x00%s\x00%s\x00%s\x00%d\x00%s",
			c.Kind, c.URL, c.Board, c.ThreadID, c.FloorID, c.Position, c.UserID)
		if strings.Trim(key, "\x000") == "" || citeSeen[key] {
			return
		}
		citeSeen[key] = true
		citations = append(citations, c)
	}
	if quoteCopy != nil {
		if strings.EqualFold(strings.TrimSpace(quoteCopy.Kind), "user") {
			if isLinkableUserID(quoteCopy.UserID) {
				addCitation(AICitation{
					Kind:     "user",
					Title:    firstNonEmpty(quoteCopy.Author, quoteCopy.UserID),
					URL:      "byr://user/" + strings.TrimSpace(quoteCopy.UserID),
					UserID:   strings.TrimSpace(quoteCopy.UserID),
					Subtitle: "ID " + strings.TrimSpace(quoteCopy.UserID),
				})
			}
		} else if quoteCopy.Board != "" && quoteCopy.ThreadID != "" {
			addCitation(AICitation{
				Kind:     "floor",
				Title:    fmt.Sprintf("#%d %s", quoteCopy.Position, firstNonEmpty(quoteCopy.ThreadTitle, "引用楼层")),
				URL:      formatFloorDeepLink(quoteCopy.Board, quoteCopy.ThreadID, quoteCopy.FloorID, quoteCopy.Position),
				Board:    quoteCopy.Board,
				ThreadID: quoteCopy.ThreadID,
				FloorID:  quoteCopy.FloorID,
				Position: quoteCopy.Position,
				Subtitle: fmt.Sprintf("%s · #%d", quoteCopy.Board, quoteCopy.Position),
			})
			if isLinkableUserID(quoteCopy.UserID) {
				addCitation(AICitation{
					Kind:     "user",
					Title:    firstNonEmpty(quoteCopy.Author, quoteCopy.UserID),
					URL:      "byr://user/" + strings.TrimSpace(quoteCopy.UserID),
					UserID:   strings.TrimSpace(quoteCopy.UserID),
					Subtitle: fmt.Sprintf("#%d 作者", quoteCopy.Position),
				})
			}
		}
	}

	var answerBuilder strings.Builder
	var runErr error

	for round := 0; round < maxAgentRounds; round++ {
		if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
			runErr = sessionErr
			break
		}
		roundHasOutput := false
		res, chatErr := a.aiHTTP().ChatStream(requestCtx, endpoint, aihttp.ChatRequest{
			Messages:        llmMessages,
			Tools:           tools,
			NativeWebSearch: useNativeWeb,
		}, func(delta aihttp.StreamDelta) {
			if delta.Content != "" {
				roundHasOutput = true
				answerBuilder.WriteString(delta.Content)
				emit(AIEvent{
					Type:           "delta",
					ConversationID: conv.ID,
					Delta:          delta.Content,
				})
			}
		})
		for _, wc := range res.WebCitations {
			addCitation(AICitation{
				Kind:     "web",
				Title:    firstNonEmpty(wc.Title, wc.URL),
				URL:      wc.URL,
				Subtitle: limitRunes(wc.Snippet, 60),
			})
		}
		if chatErr != nil {
			runErr = chatErr
			break
		}
		if len(res.ToolCalls) == 0 {
			if !roundHasOutput && res.Content != "" {
				answerBuilder.WriteString(res.Content)
				emit(AIEvent{Type: "delta", ConversationID: conv.ID, Delta: res.Content})
			}
			break
		}

		// Model requested tool calls; append assistant message and execute tools.
		llmMessages = append(llmMessages, aihttp.Message{
			Role:             "assistant",
			Content:          res.Content,
			ReasoningContent: res.ReasoningContent,
			ToolCalls:        res.ToolCalls,
		})
		if res.Content != "" && !strings.HasSuffix(answerBuilder.String(), "\n") {
			answerBuilder.WriteString("\n\n")
			emit(AIEvent{Type: "delta", ConversationID: conv.ID, Delta: "\n\n"})
		}

		for _, tc := range res.ToolCalls {
			if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
				runErr = sessionErr
				break
			}
			label := toolCallLabel(tc.Function.Name, tc.Function.Arguments)
			trace := AIToolTrace{Name: tc.Function.Name, Label: label}
			emit(AIEvent{Type: "tool_start", ConversationID: conv.ID, Tool: &trace})

			// Kimi's $web_search builtin_function requires echoing arguments verbatim.
			if tc.Function.Name == "$web_search" {
				trace.Summary = "已由 Kimi 联网检索"
				traces = append(traces, trace)
				emit(AIEvent{Type: "tool_done", ConversationID: conv.ID, Tool: &trace})
				llmMessages = append(llmMessages, aihttp.Message{
					Role:       "tool",
					ToolCallID: tc.ID,
					Name:       tc.Function.Name,
					Content:    tc.Function.Arguments,
				})
				continue
			}

			outcome := a.executeAITool(requestCtx, generation, tc.Function.Name, tc.Function.Arguments)
			for _, cite := range outcome.Citations {
				addCitation(cite)
			}
			toolPayload := outcome.Content
			if outcome.Err != nil {
				trace.Failed = true
				trace.Summary = firstNonEmpty(outcome.Summary, outcome.Err.Error())
				if toolPayload == "" {
					toolPayload = "工具调用失败：" + outcome.Err.Error()
				}
			} else {
				trace.Summary = outcome.Summary
			}
			traces = append(traces, trace)
			emit(AIEvent{Type: "tool_done", ConversationID: conv.ID, Tool: &trace})
			if len(citations) > 0 {
				emit(AIEvent{Type: "citations", ConversationID: conv.ID, Citations: citations})
			}

			llmMessages = append(llmMessages, aihttp.Message{
				Role:       "tool",
				ToolCallID: tc.ID,
				Name:       tc.Function.Name,
				Content:    limitRunes(toolPayload, maxToolResultRunes),
			})
		}
		if runErr != nil {
			break
		}
		// On the final round, tell the model to synthesize a direct answer without more tools.
		if round == maxAgentRounds-2 {
			tools = nil
			useNativeWeb = false
		}
	}

	if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
		return AIConversation{}, sessionErr
	}

	finalText := strings.TrimSpace(answerBuilder.String())
	if runErr != nil && finalText == "" {
		emit(AIEvent{Type: "error", ConversationID: conv.ID, Error: runErr.Error()})
		return conv, runErr
	}
	if errors.Is(runErr, context.Canceled) && finalText != "" {
		finalText += "\n\n（已停止生成）"
	}
	if finalText == "" {
		finalText = "（AI 未返回文本内容）"
	}

	extractMarkdownCitations(finalText, a.forum.ThreadURL, addCitation)

	doneMs := time.Now().UnixMilli()
	userMsg := AIMessage{
		ID:        newAIID("msg"),
		Role:      "user",
		Content:   question,
		Quote:     quoteCopy,
		CreatedAt: nowMs,
	}
	assistantMsg := AIMessage{
		ID:        newAIID("msg"),
		Role:      "assistant",
		Content:   finalText,
		Citations: citations,
		Tools:     traces,
		CreatedAt: doneMs,
	}
	if runErr != nil && !errors.Is(runErr, context.Canceled) {
		assistantMsg.Error = runErr.Error()
	}

	conv.Messages = append(conv.Messages, userMsg, assistantMsg)
	conv.UpdatedAt = doneMs

	if a.aiHistory != nil {
		// Re-check session right before writing history so a switched account
		// can never receive the previous account's AI conversation.
		if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
			return AIConversation{}, sessionErr
		}
		saveCtx := requestCtx
		if errors.Is(runErr, context.Canceled) {
			// Persist partial answer stopped by user without failing on canceled ctx.
			saveCtx = context.Background()
		}
		_ = a.aiHistory.Save(saveCtx, credential.Username, conv)
	}

	emit(AIEvent{
		Type:           "done",
		ConversationID: conv.ID,
		Title:          conv.Title,
		Message:        &assistantMsg,
		Citations:      citations,
		Provider:       endpoint.Provider,
		Model:          endpoint.Model,
	})
	if errors.Is(runErr, context.Canceled) {
		return conv, nil
	}
	return conv, runErr
}

var (
	reMarkdownLink = regexp.MustCompile(`\[([^\]]+)\]\(([^)\s]+)\)`)
	reBYRThreadURL = regexp.MustCompile(`(?i)^(?:byr://thread/|https?://bbs\.byr\.cn/(?:#!)?article/)([^/\s?#]+)/(\d+)(?:#([^\s)]+))?`)
	reBYRUserURL   = regexp.MustCompile(`(?i)^(?:byr://user/|https?://bbs\.byr\.cn/(?:#!)?user/query/)([^/\s?#]+)`)
	reBYRBoardURL  = regexp.MustCompile(`(?i)^(?:byr://board/|https?://bbs\.byr\.cn/(?:#!)?board/)([^/\s?#]+)`)
)

func parseFloorFragment(fragment string) (floorID string, pos int, hasFloor bool) {
	if fragment == "" {
		return "", 0, false
	}
	pos = -1
	for _, part := range strings.Split(fragment, "&") {
		kv := strings.SplitN(part, "=", 2)
		if len(kv) != 2 {
			continue
		}
		k := strings.ToLower(strings.TrimSpace(kv[0]))
		v := strings.TrimSpace(kv[1])
		switch k {
		case "floor", "id":
			if v != "" {
				floorID = v
				hasFloor = true
			}
		case "pos", "position":
			if n, err := strconv.Atoi(v); err == nil && n >= 0 {
				pos = n
				hasFloor = true
			}
		}
	}
	if pos < 0 {
		pos = 0
	}
	return floorID, pos, hasFloor
}

func extractMarkdownCitations(text string, threadURL func(board, id string) string, add func(AICitation)) {
	matches := reMarkdownLink.FindAllStringSubmatch(text, 32)
	for _, m := range matches {
		label := strings.TrimSpace(m[1])
		target := strings.TrimSpace(m[2])
		if target == "" {
			continue
		}
		if tm := reBYRThreadURL.FindStringSubmatch(target); len(tm) == 4 {
			board, id, frag := tm[1], tm[2], tm[3]
			if floorID, pos, hasFloor := parseFloorFragment(frag); hasFloor {
				add(AICitation{
					Kind:     "floor",
					Title:    firstNonEmpty(label, fmt.Sprintf("%s #%d", board, pos)),
					URL:      formatFloorDeepLink(board, id, floorID, pos),
					Board:    board,
					ThreadID: id,
					FloorID:  floorID,
					Position: pos,
					Subtitle: fmt.Sprintf("%s · #%d", board, pos),
				})
				continue
			}
			add(AICitation{
				Kind:     "thread",
				Title:    firstNonEmpty(label, board+"/"+id),
				URL:      threadURL(board, id),
				Board:    board,
				ThreadID: id,
				Subtitle: board,
			})
			continue
		}
		if um := reBYRUserURL.FindStringSubmatch(target); len(um) == 2 && isLinkableUserID(um[1]) {
			uid := strings.TrimSpace(um[1])
			add(AICitation{
				Kind:     "user",
				Title:    firstNonEmpty(label, uid),
				URL:      "byr://user/" + uid,
				UserID:   uid,
				Subtitle: "ID " + uid,
			})
			continue
		}
		if bm := reBYRBoardURL.FindStringSubmatch(target); len(bm) == 2 {
			board := strings.TrimSpace(bm[1])
			add(AICitation{
				Kind:  "board",
				Title: firstNonEmpty(label, board),
				URL:   "byr://board/" + board,
				Board: board,
			})
			continue
		}
		if strings.HasPrefix(target, "https://") || strings.HasPrefix(target, "http://") {
			add(AICitation{
				Kind:  "web",
				Title: firstNonEmpty(label, target),
				URL:   target,
			})
		}
	}
}
