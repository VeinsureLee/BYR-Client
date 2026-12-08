package application

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"sort"
	"strings"
	"time"
)

const (
	maxAIMemoryEntries        = 60
	maxAIMemoryContentRunes   = 240
	maxCustomInstructionRunes = 800
)

func boolPtr(v bool) *bool { return &v }

func normalizeAIPreferences(p AIUserPreferences) AIUserPreferences {
	switch strings.ToLower(strings.TrimSpace(p.ReplyStyle)) {
	case "concise", "detailed":
		p.ReplyStyle = strings.ToLower(strings.TrimSpace(p.ReplyStyle))
	default:
		p.ReplyStyle = "balanced"
	}
	switch strings.ToLower(strings.TrimSpace(p.Tone)) {
	case "neutral", "academic":
		p.Tone = strings.ToLower(strings.TrimSpace(p.Tone))
	default:
		p.Tone = "friendly"
	}
	p.CustomInstructions = limitRunes(strings.TrimSpace(p.CustomInstructions), maxCustomInstructionRunes)
	if len(p.PreferredBoards) > 0 {
		seen := make(map[string]bool, len(p.PreferredBoards))
		clean := make([]string, 0, min(len(p.PreferredBoards), 12))
		for _, b := range p.PreferredBoards {
			t := strings.TrimSpace(b)
			if t == "" {
				continue
			}
			k := strings.ToLower(t)
			if seen[k] {
				continue
			}
			seen[k] = true
			clean = append(clean, limitRunes(t, 40))
			if len(clean) >= 12 {
				break
			}
		}
		p.PreferredBoards = clean
	}
	if p.AutoMemory == nil {
		p.AutoMemory = boolPtr(true)
	} else {
		v := *p.AutoMemory
		p.AutoMemory = &v
	}
	if p.UseHistoryMemory == nil {
		p.UseHistoryMemory = boolPtr(true)
	} else {
		v := *p.UseHistoryMemory
		p.UseHistoryMemory = &v
	}
	return p
}

func (p AIUserPreferences) autoMemoryEnabled() bool {
	return p.AutoMemory == nil || *p.AutoMemory
}

func (p AIUserPreferences) useHistoryMemoryEnabled() bool {
	return p.UseHistoryMemory == nil || *p.UseHistoryMemory
}

func normalizeMemoryCategory(c string) string {
	switch strings.ToLower(strings.TrimSpace(c)) {
	case "preference", "interest", "context":
		return strings.ToLower(strings.TrimSpace(c))
	default:
		return "fact"
	}
}

func normalizeMemoryState(s AIMemoryState) AIMemoryState {
	s.Preferences = normalizeAIPreferences(s.Preferences)
	if s.Entries == nil {
		s.Entries = []AIMemoryEntry{}
	}
	return s
}

// AIMemory returns the active account's AI user preferences, long-term memory
// entries, and count of cross-conversation history memories.
func (a *App) AIMemory(ctx context.Context) (AIMemoryState, error) {
	requestCtx, credential, _, err := a.bindSession(ctx)
	if err != nil {
		return AIMemoryState{}, err
	}
	var state AIMemoryState
	if a.aiMemory != nil {
		loaded, loadErr := a.aiMemory.Load(requestCtx, credential.Username)
		if loadErr != nil {
			return AIMemoryState{}, loadErr
		}
		state = loaded
	}
	state = normalizeMemoryState(state)
	if a.aiHistory != nil {
		if list, listErr := a.aiHistory.List(requestCtx, credential.Username); listErr == nil {
			state.HistoryMemoryCount = len(list)
		}
	}
	return state, nil
}

// SaveAIPreferences updates the active account's AI preferences (reply style,
// tone, preferred boards, custom instructions, and memory switches).
func (a *App) SaveAIPreferences(ctx context.Context, prefs AIUserPreferences) (AIMemoryState, error) {
	requestCtx, credential, generation, err := a.bindSession(ctx)
	if err != nil {
		return AIMemoryState{}, err
	}
	if a.aiMemory == nil {
		return AIMemoryState{}, errors.New("当前环境未启用 AI 记忆存储")
	}
	state, err := a.aiMemory.Load(requestCtx, credential.Username)
	if err != nil {
		return AIMemoryState{}, err
	}
	state = normalizeMemoryState(state)
	state.Preferences = normalizeAIPreferences(prefs)
	state.UpdatedAt = time.Now().UnixMilli()
	if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
		return AIMemoryState{}, sessionErr
	}
	if err := a.aiMemory.Save(requestCtx, credential.Username, state); err != nil {
		return AIMemoryState{}, err
	}
	if a.aiHistory != nil {
		if list, listErr := a.aiHistory.List(requestCtx, credential.Username); listErr == nil {
			state.HistoryMemoryCount = len(list)
		}
	}
	return state, nil
}

// AddAIMemory records or updates a durable memory entry for the active account.
func (a *App) AddAIMemory(ctx context.Context, category, content, source string) (AIMemoryState, error) {
	requestCtx, credential, generation, err := a.bindSession(ctx)
	if err != nil {
		return AIMemoryState{}, err
	}
	return a.addAIMemoryBound(requestCtx, credential, generation, category, content, source)
}

func (a *App) addAIMemoryBound(
	ctx context.Context,
	credential Credential,
	generation uint64,
	category, content, source string,
) (AIMemoryState, error) {
	if a.aiMemory == nil {
		return AIMemoryState{}, errors.New("当前环境未启用 AI 记忆存储")
	}
	cleaned := limitRunes(strings.TrimSpace(content), maxAIMemoryContentRunes)
	if cleaned == "" {
		return AIMemoryState{}, errors.New("记忆内容不能为空")
	}
	cat := normalizeMemoryCategory(category)
	src := strings.TrimSpace(source)
	if src != "ai" {
		src = "manual"
	}

	state, err := a.aiMemory.Load(ctx, credential.Username)
	if err != nil {
		return AIMemoryState{}, err
	}
	state = normalizeMemoryState(state)
	nowMs := time.Now().UnixMilli()
	normNew := strings.ToLower(cleaned)
	updatedExisting := false
	for i := range state.Entries {
		if strings.ToLower(strings.TrimSpace(state.Entries[i].Content)) == normNew {
			state.Entries[i].Category = cat
			state.Entries[i].UpdatedAt = nowMs
			updatedExisting = true
			break
		}
	}
	if !updatedExisting {
		entry := AIMemoryEntry{
			ID:        newAIID("mem"),
			Category:  cat,
			Content:   cleaned,
			Source:    src,
			CreatedAt: nowMs,
			UpdatedAt: nowMs,
		}
		state.Entries = append([]AIMemoryEntry{entry}, state.Entries...)
		if len(state.Entries) > maxAIMemoryEntries {
			state.Entries = state.Entries[:maxAIMemoryEntries]
		}
	}
	sort.SliceStable(state.Entries, func(i, j int) bool {
		return state.Entries[i].UpdatedAt > state.Entries[j].UpdatedAt
	})
	state.UpdatedAt = nowMs
	if sessionErr := a.ensureSessionCurrent(ctx, credential, generation); sessionErr != nil {
		return AIMemoryState{}, sessionErr
	}
	if err := a.aiMemory.Save(ctx, credential.Username, state); err != nil {
		return AIMemoryState{}, err
	}
	return state, nil
}

// DeleteAIMemory removes one memory entry from the active account.
func (a *App) DeleteAIMemory(ctx context.Context, id string) (AIMemoryState, error) {
	requestCtx, credential, generation, err := a.bindSession(ctx)
	if err != nil {
		return AIMemoryState{}, err
	}
	return a.deleteAIMemoryBound(requestCtx, credential, generation, id)
}

func (a *App) deleteAIMemoryBound(ctx context.Context, credential Credential, generation uint64, id string) (AIMemoryState, error) {
	if a.aiMemory == nil {
		return AIMemoryState{}, errors.New("当前环境未启用 AI 记忆存储")
	}
	id = strings.TrimSpace(id)
	if id == "" {
		return AIMemoryState{}, errors.New("记忆 ID 不能为空")
	}
	state, err := a.aiMemory.Load(ctx, credential.Username)
	if err != nil {
		return AIMemoryState{}, err
	}
	state = normalizeMemoryState(state)
	kept := make([]AIMemoryEntry, 0, len(state.Entries))
	for _, entry := range state.Entries {
		if entry.ID != id {
			kept = append(kept, entry)
		}
	}
	state.Entries = kept
	state.UpdatedAt = time.Now().UnixMilli()
	if sessionErr := a.ensureSessionCurrent(ctx, credential, generation); sessionErr != nil {
		return AIMemoryState{}, sessionErr
	}
	if err := a.aiMemory.Save(ctx, credential.Username, state); err != nil {
		return AIMemoryState{}, err
	}
	return state, nil
}

// ClearAIMemory deletes all long-term memory entries for the active account
// while preserving user preferences.
func (a *App) ClearAIMemory(ctx context.Context, generation uint64) (AIMemoryState, error) {
	requestCtx, credential, currentGen, err := a.bindSession(ctx)
	if err != nil {
		return AIMemoryState{}, err
	}
	if generation == 0 || generation != currentGen {
		return AIMemoryState{}, ErrStaleSession
	}
	if a.aiMemory == nil {
		return AIMemoryState{}, nil
	}
	state, err := a.aiMemory.Load(requestCtx, credential.Username)
	if err != nil {
		return AIMemoryState{}, err
	}
	state = normalizeMemoryState(state)
	state.Entries = []AIMemoryEntry{}
	state.UpdatedAt = time.Now().UnixMilli()
	if sessionErr := a.ensureSessionCurrent(requestCtx, credential, currentGen); sessionErr != nil {
		return AIMemoryState{}, sessionErr
	}
	if err := a.aiMemory.Save(requestCtx, credential.Username, state); err != nil {
		return AIMemoryState{}, err
	}
	return state, nil
}

func buildMemoryPromptSection(
	state AIMemoryState,
	recentConversations []AIConversationSummary,
	currentConvID string,
	question string,
) string {
	prefs := normalizeAIPreferences(state.Preferences)
	var sb strings.Builder

	// 1. User preferences & instructions
	var prefLines []string
	switch prefs.ReplyStyle {
	case "concise":
		prefLines = append(prefLines, "回复风格：简洁直接，优先给结论与要点，避免冗长铺垫。")
	case "detailed":
		prefLines = append(prefLines, "回复风格：详尽深入，提供充分依据、背景与多角度分析。")
	default:
		prefLines = append(prefLines, "回复风格：条理清晰、详略得当。")
	}
	switch prefs.Tone {
	case "neutral":
		prefLines = append(prefLines, "表达语气：客观冷静、理性克制。")
	case "academic":
		prefLines = append(prefLines, "表达语气：严谨规范、逻辑严密。")
	default:
		prefLines = append(prefLines, "表达语气：友好自然、亲切易读。")
	}
	if len(prefs.PreferredBoards) > 0 {
		prefLines = append(prefLines, "用户常关注版面："+strings.Join(prefs.PreferredBoards, "、")+"（模糊提问时可优先关注这些版面）。")
	}
	if prefs.CustomInstructions != "" {
		prefLines = append(prefLines, "用户自定义偏好说明："+prefs.CustomInstructions)
	}
	if len(prefLines) > 0 {
		sb.WriteString("\n【用户偏好设置】\n")
		for _, line := range prefLines {
			sb.WriteString("- ")
			sb.WriteString(line)
			sb.WriteByte('\n')
		}
	}

	// 2. Long-term memory entries (keyword-ranked + most recent, token-budgeted)
	if len(state.Entries) > 0 {
		selected := selectRelevantMemories(state.Entries, question, 10)
		sb.WriteString("\n【用户长期记忆】\n")
		for _, m := range selected {
			fmt.Fprintf(&sb, "- [%s | ID:%s] %s\n", memoryCategoryLabel(m.Category), m.ID, m.Content)
		}
	}

	// 3. Cross-conversation history memory ("历史记忆")
	if prefs.useHistoryMemoryEnabled() && len(recentConversations) > 0 {
		added := 0
		for _, c := range recentConversations {
			if c.ID == "" || c.ID == currentConvID {
				continue
			}
			if added == 0 {
				sb.WriteString("\n【近期历史对话记忆（仅供参考，若用户提及“上次/之前聊过”可据此关联）】\n")
			}
			line := strings.TrimSpace(c.Title)
			if preview := strings.TrimSpace(c.Preview); preview != "" && preview != line {
				line += " — " + limitRunes(preview, 64)
			}
			fmt.Fprintf(&sb, "- %s\n", line)
			added++
			if added >= 6 {
				break
			}
		}
	}

	return sb.String()
}

func memoryCategoryLabel(cat string) string {
	switch cat {
	case "preference":
		return "偏好"
	case "interest":
		return "兴趣"
	case "context":
		return "背景"
	default:
		return "事实"
	}
}

func selectRelevantMemories(entries []AIMemoryEntry, question string, maxCount int) []AIMemoryEntry {
	if len(entries) <= maxCount {
		return entries
	}
	q := strings.ToLower(strings.TrimSpace(question))
	type scored struct {
		entry AIMemoryEntry
		score int
		idx   int
	}
	list := make([]scored, len(entries))
	for i, e := range entries {
		s := 0
		if q != "" {
			lower := strings.ToLower(e.Content)
			for _, token := range strings.Fields(q) {
				if len([]rune(token)) >= 2 && strings.Contains(lower, token) {
					s += 10
				}
			}
		}
		if e.Category == "preference" {
			s += 3
		}
		list[i] = scored{entry: e, score: s, idx: i}
	}
	sort.SliceStable(list, func(i, j int) bool {
		if list[i].score != list[j].score {
			return list[i].score > list[j].score
		}
		return list[i].idx < list[j].idx
	})
	out := make([]AIMemoryEntry, maxCount)
	for i := 0; i < maxCount; i++ {
		out[i] = list[i].entry
	}
	return out
}

// Memory AI tools executed through the modular tool registry.
func (a *App) toolMemorySave(ctx context.Context, credential Credential, generation uint64, rawArgs string) toolOutcome {
	var args struct {
		Category string `json:"category"`
		Content  string `json:"content"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	content := strings.TrimSpace(args.Content)
	if content == "" {
		return toolOutcome{Err: errors.New("记忆内容不能为空")}
	}
	state, err := a.addAIMemoryBound(ctx, credential, generation, args.Category, content, "ai")
	if err != nil {
		return toolOutcome{Err: err}
	}
	return toolOutcome{
		Content: fmt.Sprintf("已记住该条长期记忆（当前共 %d 条记忆）：%s", len(state.Entries), content),
		Summary: "已保存长期记忆",
	}
}

func (a *App) toolMemoryList(ctx context.Context, credential Credential, rawArgs string) toolOutcome {
	var args struct {
		Keyword string `json:"keyword"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	if a.aiMemory == nil {
		return toolOutcome{Content: "当前未启用长期记忆存储。", Summary: "未启用记忆"}
	}
	state, err := a.aiMemory.Load(ctx, credential.Username)
	if err != nil {
		return toolOutcome{Err: err}
	}
	state = normalizeMemoryState(state)
	kw := strings.ToLower(strings.TrimSpace(args.Keyword))
	var sb strings.Builder
	matched := 0
	for _, m := range state.Entries {
		if kw != "" && !strings.Contains(strings.ToLower(m.Content+" "+m.Category), kw) {
			continue
		}
		matched++
		fmt.Fprintf(&sb, "%d. [ID:%s | %s] %s\n", matched, m.ID, memoryCategoryLabel(m.Category), m.Content)
	}
	if matched == 0 {
		return toolOutcome{Content: "（暂无匹配的长期记忆）", Summary: "0 条记忆"}
	}
	return toolOutcome{
		Content: fmt.Sprintf("当前账号长期记忆（共 %d 条）：\n%s", matched, sb.String()),
		Summary: fmt.Sprintf("读取 %d 条记忆", matched),
	}
}

func (a *App) toolMemoryDelete(ctx context.Context, credential Credential, generation uint64, rawArgs string) toolOutcome {
	var args struct {
		ID string `json:"id"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	state, err := a.deleteAIMemoryBound(ctx, credential, generation, args.ID)
	if err != nil {
		return toolOutcome{Err: err}
	}
	return toolOutcome{
		Content: fmt.Sprintf("已删除记忆 %s（剩余 %d 条记忆）。", strings.TrimSpace(args.ID), len(state.Entries)),
		Summary: "已删除记忆",
	}
}
