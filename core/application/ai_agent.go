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
1. 你拥有一组只读论坛工具（forum_*），可实时查询分区结构、各版面实时流量与活跃排行、今日十大/推荐/时间线、按关键词或作者搜帖、浏览版面、阅读帖子多页正文与楼层、查询用户资料，以及搜索当前登录账号自己的收藏文章（forum_get_collections）和本地阅读历史（forum_get_reading_history）。所有工具均为只读，绝不虚构不存在的帖子或数据。
2. 回答论坛相关问题时：
   - 问「今天有什么新鲜事/热门」优先用 forum_get_hot(kind="topten")；需要看各模块活跃度用 forum_get_traffic。
   - 问「查某话题/实习/征友/某关键词」优先用 forum_search_articles 定位帖子，必要时再用 forum_get_thread 或 forum_search_threads 阅读正文。
   - 问「我收藏过什么帖子/找一下我收藏的某某帖」调用 forum_get_collections；问「我最近看过什么帖子/浏览历史里那篇某某帖」调用 forum_get_reading_history；找到帖子后如需正文再调用 forum_get_thread。
   - 若用户引用了帖子中的某个楼层提问，请优先围绕该引用楼层直接解答；若用户要求结合上下文或分析整帖，再调用 forum_get_thread 读取该帖其他楼层。
   - 若用户引用了某位论坛用户的资料提问，请围绕该用户信息解答；若用户想了解该用户的发帖情况，可调用 forum_search_articles(author=用户ID) 或 forum_get_user 查询。
   - 工具调用阶段只需直接发起工具调用，不要在正文中输出任何 XML / DSML / 伪代码调用标签；拿到工具结果后再生成最终面向用户的中文回答。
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
	a.rememberLastAIProvider(requestCtx, endpoint.Provider)

	now := time.Now()
	nowMs := now.UnixMilli()

	var conv AIConversation
	if id := strings.TrimSpace(req.ConversationID); id != "" && a.aiHistory != nil {
		loaded, loadErr := a.aiHistory.Load(requestCtx, credential.Username, id)
		if loadErr == nil {
			conv, _ = a.finalizeInterruptedConversation(requestCtx, credential.Username, loaded)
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
	stopTracking := a.trackAIConversation(conv.ID)
	defer stopTracking()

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

	var memState AIMemoryState
	if a.aiMemory != nil {
		if loadedMem, memErr := a.aiMemory.Load(requestCtx, credential.Username); memErr == nil {
			memState = loadedMem
		}
	}
	memState = normalizeMemoryState(memState)
	var recentHistory []AIConversationSummary
	if a.aiHistory != nil && memState.Preferences.useHistoryMemoryEnabled() {
		if summaries, listErr := a.aiHistory.List(requestCtx, credential.Username); listErr == nil {
			recentHistory = summaries
		}
	}

	registry := a.buildAgentToolRegistry(useClientWeb, webOn, memState.Preferences.autoMemoryEnabled())
	tools := registry.Definitions()

	systemPrompt := buildAISystemPrompt(now, webOn, useNativeWeb)
	if memBlock := buildMemoryPromptSection(memState, recentHistory, conv.ID, question); memBlock != "" {
		systemPrompt += "\n" + memBlock
	}
	if memState.Preferences.autoMemoryEnabled() && a.aiMemory != nil {
		systemPrompt += "\n5. 当用户明确透露长期有效的个人背景、兴趣方向或回复偏好（或明确要求记住/忘掉某件事）时，可调用 memory_save / memory_delete 更新长期记忆。"
	}

	llmMessages := make([]aihttp.Message, 0, len(conv.Messages)+3)
	llmMessages = append(llmMessages, aihttp.Message{
		Role:    "system",
		Content: systemPrompt,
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
	// Preserve a clean copy of the pre-tool conversation so a final synthesis round
	// can summarize tool facts without leaving raw tool_calls/tool messages when
	// tools are omitted (which triggers DeepSeek DSML tag leakage).
	baseMessages := append([]aihttp.Message(nil), llmMessages...)
	var gatheredFacts []string
	synthesisMode := false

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
	userMsg := AIMessage{
		ID:        newAIID("msg"),
		Role:      "user",
		Content:   question,
		Quote:     quoteCopy,
		CreatedAt: nowMs,
	}
	assistantMsgID := newAIID("msg")
	baseConvMessages := append([]AIMessage(nil), conv.Messages...)
	lastCheckpointAt := time.Time{}
	lastCheckpointLen := 0
	saveCheckpoint := func(inProgress bool, truncated bool, content string, errMsg string, useBg bool) {
		if a.aiHistory == nil {
			return
		}
		if a.ensureSessionCurrent(context.Background(), credential, generation) != nil {
			return
		}
		ts := time.Now().UnixMilli()
		snap := conv
		snap.UpdatedAt = ts
		snap.Messages = make([]AIMessage, 0, len(baseConvMessages)+2)
		snap.Messages = append(snap.Messages, baseConvMessages...)
		snap.Messages = append(snap.Messages, userMsg, AIMessage{
			ID:         assistantMsgID,
			Role:       "assistant",
			Content:    content,
			Citations:  append([]AICitation(nil), citations...),
			Tools:      append([]AIToolTrace(nil), traces...),
			CreatedAt:  ts,
			Error:      errMsg,
			InProgress: inProgress,
			Truncated:  truncated,
		})
		saveCtx := requestCtx
		if useBg || saveCtx.Err() != nil {
			saveCtx = context.Background()
		}
		_ = a.aiHistory.Save(saveCtx, credential.Username, snap)
		lastCheckpointAt = time.Now()
		lastCheckpointLen = len(content)
	}
	// Persist the turn immediately so an abrupt background kill preserves the
	// user's question and recovers cleanly as a truncated conversation.
	saveCheckpoint(true, false, "", "", false)

	for round := 0; round < maxAgentRounds; round++ {
		if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
			runErr = sessionErr
			break
		}
		roundHasOutput := false
		streamFilter := &dsmlStreamFilter{}
		res, chatErr := a.aiHTTP().ChatStream(requestCtx, endpoint, aihttp.ChatRequest{
			Messages:        llmMessages,
			Tools:           tools,
			NativeWebSearch: useNativeWeb,
		}, func(delta aihttp.StreamDelta) {
			if delta.Content != "" {
				safe := streamFilter.Push(delta.Content)
				if safe != "" {
					roundHasOutput = true
					answerBuilder.WriteString(safe)
					emit(AIEvent{
						Type:           "delta",
						ConversationID: conv.ID,
						Delta:          safe,
					})
					if lastCheckpointLen == 0 || answerBuilder.Len()-lastCheckpointLen >= 240 || time.Since(lastCheckpointAt) >= 1200*time.Millisecond {
						saveCheckpoint(true, false, strings.TrimSpace(stripDSMLMarkup(answerBuilder.String())), "", false)
					}
				}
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

		roundCalls := res.ToolCalls
		if len(roundCalls) == 0 && !synthesisMode && round < maxAgentRounds-1 {
			if recovered := parseLeakedDSMLToolCalls(res.Content); len(recovered) > 0 {
				roundCalls = recovered
			}
		}

		if len(roundCalls) == 0 {
			if flushed := streamFilter.Flush(); flushed != "" {
				roundHasOutput = true
				answerBuilder.WriteString(flushed)
				emit(AIEvent{Type: "delta", ConversationID: conv.ID, Delta: flushed})
			}
			cleaned := stripDSMLMarkup(res.Content)
			if !roundHasOutput && cleaned != "" {
				roundHasOutput = true
				answerBuilder.WriteString(cleaned)
				emit(AIEvent{Type: "delta", ConversationID: conv.ID, Delta: cleaned})
			}
			// If the model emitted only raw DSML markup with no prose answer, hand off
			// cleanly to a tool-free synthesis turn so the user gets a real answer.
			if strings.TrimSpace(answerBuilder.String()) == "" && !synthesisMode && len(gatheredFacts) > 0 && round < maxAgentRounds-1 {
				synthesisMode = true
				tools = nil
				useNativeWeb = false
				llmMessages = buildSynthesisMessages(baseMessages, gatheredFacts)
				continue
			}
			break
		}

		// Tool-calling phase: clear any pre-tool chatter so tool execution and final
		// answer generation stay cleanly separated in the UI and saved transcript.
		if answerBuilder.Len() > 0 {
			answerBuilder.Reset()
			emit(AIEvent{Type: "reset_content", ConversationID: conv.ID})
		}

		llmMessages = append(llmMessages, aihttp.Message{
			Role:             "assistant",
			Content:          stripDSMLMarkup(res.Content),
			ReasoningContent: res.ReasoningContent,
			ToolCalls:        roundCalls,
		})

		for _, tc := range roundCalls {
			if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
				runErr = sessionErr
				break
			}
			label := registry.Label(tc.Function.Name, tc.Function.Arguments)
			trace := AIToolTrace{Name: tc.Function.Name, Label: label}
			emit(AIEvent{Type: "tool_start", ConversationID: conv.ID, Tool: &trace})

			outcome := registry.Execute(requestCtx, aiToolContext{
				Credential: credential,
				Generation: generation,
			}, tc.Function.Name, tc.Function.Arguments)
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
			saveCheckpoint(true, false, strings.TrimSpace(stripDSMLMarkup(answerBuilder.String())), "", false)

			trimmedPayload := limitRunes(toolPayload, maxToolResultRunes)
			gatheredFacts = append(gatheredFacts, fmt.Sprintf("### %s\n%s", label, limitRunes(trimmedPayload, 3200)))
			llmMessages = append(llmMessages, aihttp.Message{
				Role:       "tool",
				ToolCallID: tc.ID,
				Name:       tc.Function.Name,
				Content:    trimmedPayload,
			})
		}
		if runErr != nil {
			break
		}
		// Before the final round, transition cleanly to a tool-free synthesis prompt
		// (without raw tool_calls/tool messages) so models never leak DSML markup.
		if round == maxAgentRounds-2 {
			synthesisMode = true
			tools = nil
			useNativeWeb = false
			llmMessages = buildSynthesisMessages(baseMessages, gatheredFacts)
		}
	}

	if sessionErr := a.ensureSessionCurrent(context.Background(), credential, generation); sessionErr != nil {
		return AIConversation{}, sessionErr
	}

	finalText := strings.TrimSpace(stripDSMLMarkup(answerBuilder.String()))
	canceled := errors.Is(runErr, context.Canceled)
	truncated := false
	if runErr != nil && !canceled && finalText == "" {
		saveCheckpoint(false, false, "", runErr.Error(), true)
		emit(AIEvent{Type: "error", ConversationID: conv.ID, Error: runErr.Error()})
		return conv, runErr
	}
	if canceled {
		truncated = true
		if finalText != "" {
			finalText += "\n\n（已停止生成）"
		} else {
			finalText = "（已停止生成）"
		}
	} else if runErr != nil && finalText != "" {
		truncated = true
		finalText += "\n\n（生成中断，已保留已生成内容）"
	}
	if finalText == "" {
		finalText = "（AI 未返回文本内容）"
	}

	extractMarkdownCitations(finalText, a.forum.ThreadURL, addCitation)

	doneMs := time.Now().UnixMilli()
	assistantMsg := AIMessage{
		ID:        assistantMsgID,
		Role:      "assistant",
		Content:   finalText,
		Citations: citations,
		Tools:     traces,
		CreatedAt: doneMs,
		Truncated: truncated,
	}
	if runErr != nil && !canceled {
		assistantMsg.Error = runErr.Error()
	}

	conv.Messages = make([]AIMessage, 0, len(baseConvMessages)+2)
	conv.Messages = append(conv.Messages, baseConvMessages...)
	conv.Messages = append(conv.Messages, userMsg, assistantMsg)
	conv.UpdatedAt = doneMs

	if a.aiHistory != nil {
		// Re-check session right before writing history so a switched account
		// can never receive the previous account's AI conversation.
		if sessionErr := a.ensureSessionCurrent(context.Background(), credential, generation); sessionErr != nil {
			return AIConversation{}, sessionErr
		}
		saveCtx := requestCtx
		if canceled || saveCtx.Err() != nil {
			// Persist partial answer stopped/interrupted without failing on canceled ctx.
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
	if canceled {
		return conv, nil
	}
	return conv, runErr
}

func buildSynthesisMessages(base []aihttp.Message, facts []string) []aihttp.Message {
	out := make([]aihttp.Message, 0, len(base)+1)
	out = append(out, base...)
	if len(facts) == 0 {
		return out
	}
	var sb strings.Builder
	sb.WriteString("【已检索到的工具结果汇总】\n")
	for _, f := range facts {
		sb.WriteString(f)
		sb.WriteString("\n\n")
	}
	sb.WriteString("请严格根据以上已检索结果直接撰写清晰、完整的最终中文回答，保留帖子的 Markdown 链接（含楼层与用户链接），不要再调用任何工具或输出任何调用标签。")
	out = append(out, aihttp.Message{
		Role:    "user",
		Content: limitRunes(sb.String(), 18000),
	})
	return out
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
