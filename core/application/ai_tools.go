package application

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/VeinsureLee/BYR-Client/core/content"
	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/VeinsureLee/BYR-Client/core/internal/aihttp"
)

const structureCacheTTL = 10 * time.Minute

type cachedStructure struct {
	generation uint64
	loadedAt   time.Time
	sections   []forum.Section
	boards     []boardWithSection
}

type boardWithSection struct {
	SectionID   string
	SectionName string
	Board       forum.Board
}

func forumToolDefs(includeClientWebSearch, includeWebFetch bool) []aihttp.ToolDef {
	defs := []aihttp.ToolDef{
		{
			Name:        "forum_get_structure",
			Description: "获取北邮人论坛分区与版块目录树（含分区ID、中文名、版块英文名与中文简介、版主）。当不确定版面名称或需要查找某类主题对应版面时调用。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"section": map[string]any{"type": "string", "description": "可选，只展开指定分区ID或中文名；省略返回全站分区概览"},
					"refresh": map[string]any{"type": "boolean", "description": "是否强制刷新缓存，默认 false"},
				},
			},
		},
		{
			Name:        "forum_get_traffic",
			Description: "实时查询北邮人论坛全站、指定分区或单个版面的流量信息（在线人数、今日发帖数、总主题数、总文章数），返回分区聚合统计及最活跃 Top-N 版面排行。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"target": map[string]any{"type": "string", "description": "可选：省略或 'all' 查全站；可传分区ID、分区中文名、版块英文名或中文名"},
					"top_n":  map[string]any{"type": "integer", "description": "返回最活跃版面数量，默认 20，上限 50"},
				},
			},
		},
		{
			Name:        "forum_get_hot",
			Description: "快速获取论坛热点列表：今日十大（topten）、版面推荐（recommend）、关注版面时间线（timeline）或收藏版面（favorites）。适合回答「今天有什么热门/新鲜事」。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"kind": map[string]any{
						"type":        "string",
						"enum":        []string{"topten", "recommend", "timeline", "favorites"},
						"description": "热点类型，默认 topten",
					},
					"page": map[string]any{"type": "integer", "description": "分页页码（timeline 有效），默认 1"},
				},
			},
		},
		{
			Name:        "forum_search_articles",
			Description: "按关键词或作者搜索论坛帖子标题列表（不抓正文，速度快）。支持限定单个或多个版面（英文名/中文名/分区名/'top'流量前5版/'all'全站）及天数范围。返回的每条结果包含帖子 board、id 和链接地址。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"keyword":     map[string]any{"type": "string", "description": "标题关键词（与 author 至少提供一个）"},
					"author":      map[string]any{"type": "string", "description": "作者论坛ID（可选）"},
					"boards":      map[string]any{"type": "array", "items": map[string]any{"type": "string"}, "description": "搜索范围：版面英文名/中文名/分区名/'top'/'all'，省略为全站"},
					"day":         map[string]any{"type": "integer", "description": "可选，仅搜索最近 N 天内的帖子"},
					"max_results": map[string]any{"type": "integer", "description": "最多返回条数，默认 25，上限 50"},
				},
			},
		},
		{
			Name:        "forum_get_board_articles",
			Description: "浏览指定版面的最新帖子列表。当关键词搜索命中率低或用户想看某个版面最新动态时调用。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"board": map[string]any{"type": "string", "description": "版面英文名或中文名（如 JobInfo、悄悄话）"},
					"page":  map[string]any{"type": "integer", "description": "页码，默认 1"},
					"count": map[string]any{"type": "integer", "description": "每页条数，默认 20，上限 30"},
				},
				"required": []string{"board"},
			},
		},
		{
			Name:        "forum_get_thread",
			Description: "读取指定帖子的主楼正文及回复楼层。已定位到帖子 board 和 id 后调用此工具获取完整内容。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"board":     map[string]any{"type": "string", "description": "版面英文名或中文名"},
					"id":        map[string]any{"type": "string", "description": "主题 ID"},
					"page":      map[string]any{"type": "integer", "description": "起始页码，默认 1"},
					"max_pages": map[string]any{"type": "integer", "description": "最多连续读取页数，默认 1，上限 3"},
				},
				"required": []string{"board", "id"},
			},
		},
		{
			Name:        "forum_search_threads",
			Description: "按关键词/作者搜索帖子并自动抓取前若干篇帖子的正文与主要评论。适合需要深入汇总多个帖子正文的提问。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"keyword":     map[string]any{"type": "string", "description": "标题关键词（与 author 至少提供一个）"},
					"author":      map[string]any{"type": "string", "description": "作者论坛ID（可选）"},
					"boards":      map[string]any{"type": "array", "items": map[string]any{"type": "string"}, "description": "限定版面或分区，省略为全站"},
					"day":         map[string]any{"type": "integer", "description": "可选，仅搜索最近 N 天"},
					"max_threads": map[string]any{"type": "integer", "description": "最多抓取正文帖子数，默认 4，上限 6"},
				},
			},
		},
		{
			Name:        "forum_get_user",
			Description: "按论坛用户 ID 查询公开资料（昵称、等级、发帖数、积分、在线状态等）。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"uid": map[string]any{"type": "string", "description": "论坛用户 ID"},
				},
				"required": []string{"uid"},
			},
		},
		{
			Name:        "forum_get_collections",
			Description: "查询或按关键词搜索当前登录用户自己收藏的帖子列表（收藏文章）。当用户问「我收藏过什么帖子」「找一下我收藏的某某文章」时调用。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"keyword":     map[string]any{"type": "string", "description": "可选，按标题、版面或作者过滤收藏帖"},
					"page":        map[string]any{"type": "integer", "description": "起始页码，默认 1"},
					"max_pages":   map[string]any{"type": "integer", "description": "最多拉取页数（带关键词搜索时默认 3，上限 5）"},
					"max_results": map[string]any{"type": "integer", "description": "最多返回条数，默认 25，上限 50"},
				},
			},
		},
		{
			Name:        "forum_get_reading_history",
			Description: "查询或按关键词搜索当前登录用户本地的阅读历史记录（最近看过的帖子）。当用户问「我最近看过什么帖」「历史记录里那篇某某帖」时调用。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"keyword": map[string]any{"type": "string", "description": "可选，按标题或版面关键词过滤阅读历史"},
					"limit":   map[string]any{"type": "integer", "description": "最多返回条数，默认 30，上限 100"},
				},
			},
		},
	}
	if includeClientWebSearch {
		defs = append(defs, aihttp.ToolDef{
			Name:        "web_search",
			Description: "搜索与北邮人论坛无关的外部互联网信息（如新闻、技术文档、常识、天气、百科等）。论坛内问题请优先使用 forum_* 工具。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"query":       map[string]any{"type": "string", "description": "搜索关键词"},
					"max_results": map[string]any{"type": "integer", "description": "返回结果数，默认 6"},
				},
				"required": []string{"query"},
			},
		})
	}
	if includeWebFetch {
		defs = append(defs, aihttp.ToolDef{
			Name:        "web_fetch_url",
			Description: "读取指定外部公开网页的正文文本摘要（仅用于非论坛公开网页，读取论坛帖子请用 forum_get_thread）。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"url": map[string]any{"type": "string", "description": "http 或 https 网页地址"},
				},
				"required": []string{"url"},
			},
		})
	}
	return defs
}

func toolCallLabel(name, rawArgs string) string {
	var args map[string]any
	_ = json.Unmarshal([]byte(rawArgs), &args)
	str := func(k string) string {
		if v, ok := args[k].(string); ok {
			return strings.TrimSpace(v)
		}
		return ""
	}
	switch name {
	case "$web_search":
		return "厂商联网搜索"
	case "forum_get_structure":
		if s := str("section"); s != "" {
			return "查询分区结构：" + s
		}
		return "查询论坛分区结构"
	case "forum_get_traffic":
		if t := str("target"); t != "" && !strings.EqualFold(t, "all") {
			return "查询流量：" + t
		}
		return "查询全站版面流量"
	case "forum_get_hot":
		switch str("kind") {
		case "recommend":
			return "获取版面推荐"
		case "timeline":
			return "获取关注时间线"
		case "favorites":
			return "获取收藏版面"
		default:
			return "获取今日十大"
		}
	case "forum_search_articles":
		if kw := str("keyword"); kw != "" {
			return "搜索帖子：「" + kw + "」"
		}
		if au := str("author"); au != "" {
			return "搜索作者：" + au
		}
		return "搜索论坛帖子"
	case "forum_get_board_articles":
		if b := str("board"); b != "" {
			return "浏览版面：" + b
		}
		return "浏览版面帖子"
	case "forum_get_thread":
		if b, id := str("board"), str("id"); b != "" && id != "" {
			return fmt.Sprintf("阅读帖子 %s/%s", b, id)
		}
		return "阅读帖子正文"
	case "forum_search_threads":
		if kw := str("keyword"); kw != "" {
			return "深搜正文：「" + kw + "」"
		}
		return "搜索并阅读帖子正文"
	case "forum_get_user":
		if u := str("uid"); u != "" {
			return "查询用户：" + u
		}
		return "查询用户资料"
	case "forum_get_collections":
		if kw := str("keyword"); kw != "" {
			return "搜索我的收藏：「" + kw + "」"
		}
		return "查看我的收藏帖"
	case "forum_get_reading_history":
		if kw := str("keyword"); kw != "" {
			return "搜索阅读历史：「" + kw + "」"
		}
		return "查看我的阅读历史"
	case "web_search":
		if q := str("query"); q != "" {
			return "联网搜索：「" + q + "」"
		}
		return "站外联网搜索"
	case "web_fetch_url":
		return "读取外部网页"
	default:
		return "调用工具：" + name
	}
}

type toolOutcome struct {
	Content   string
	Summary   string
	Citations []AICitation
	Err       error
}

func (a *App) executeAITool(ctx context.Context, account string, generation uint64, name, rawArgs string) toolOutcome {
	switch name {
	case "forum_get_structure":
		return a.toolGetStructure(ctx, generation, rawArgs)
	case "forum_get_traffic":
		return a.toolGetTraffic(ctx, generation, rawArgs)
	case "forum_get_hot":
		return a.toolGetHot(ctx, rawArgs)
	case "forum_search_articles":
		return a.toolSearchArticles(ctx, generation, rawArgs)
	case "forum_get_board_articles":
		return a.toolGetBoardArticles(ctx, generation, rawArgs)
	case "forum_get_thread":
		return a.toolGetThread(ctx, generation, rawArgs)
	case "forum_search_threads":
		return a.toolSearchThreads(ctx, generation, rawArgs)
	case "forum_get_user":
		return a.toolGetUser(ctx, rawArgs)
	case "forum_get_collections":
		return a.toolGetCollections(ctx, rawArgs)
	case "forum_get_reading_history":
		return a.toolGetReadingHistory(account, rawArgs)
	case "web_search":
		return a.toolWebSearch(ctx, rawArgs)
	case "web_fetch_url":
		return a.toolWebFetchURL(ctx, rawArgs)
	default:
		return toolOutcome{Err: fmt.Errorf("未知工具：%s", name)}
	}
}

func (a *App) loadStructure(ctx context.Context, generation uint64, refresh bool) (*cachedStructure, error) {
	if !refresh {
		a.aiStructMu.Lock()
		cached := a.aiStruct
		a.aiStructMu.Unlock()
		if cached != nil && cached.generation == generation && time.Since(cached.loadedAt) < structureCacheTTL {
			return cached, nil
		}
	}
	roots, err := a.forum.Sections(ctx)
	if err != nil {
		return nil, err
	}
	type sectionJob struct {
		index int
		name  string
		desc  string
	}
	jobs := make([]sectionJob, 0, len(roots.Sections))
	for i, s := range roots.Sections {
		if string(s.Name) != "" {
			jobs = append(jobs, sectionJob{index: i, name: string(s.Name), desc: s.Description})
		}
	}
	resolved := make([]forum.Section, len(jobs))
	var firstErr error
	var mu sync.Mutex
	var wg sync.WaitGroup
	sem := make(chan struct{}, 6)
	for i, job := range jobs {
		wg.Add(1)
		go func(idx int, j sectionJob) {
			defer wg.Done()
			select {
			case sem <- struct{}{}:
				defer func() { <-sem }()
			case <-ctx.Done():
				return
			}
			sec, secErr := readSectionTree(ctx, a.forum, j.name, "", make(map[string]bool), false)
			if secErr != nil {
				mu.Lock()
				if firstErr == nil {
					firstErr = secErr
				}
				mu.Unlock()
				return
			}
			if sec.Description == "" {
				sec.Description = j.desc
			}
			resolved[idx] = sec
		}(i, job)
	}
	wg.Wait()
	if ctx.Err() != nil {
		return nil, ctx.Err()
	}

	sections := make([]forum.Section, 0, len(resolved))
	flat := make([]boardWithSection, 0, 128)
	seenBoard := make(map[string]bool)
	var collect func(sec forum.Section)
	collect = func(sec forum.Section) {
		secID := string(sec.Name)
		secDesc := sec.Description
		if secDesc == "" {
			secDesc = secID
		}
		for _, b := range sec.Boards {
			if b.Name != "" && !seenBoard[b.Name] {
				seenBoard[b.Name] = true
				flat = append(flat, boardWithSection{SectionID: secID, SectionName: secDesc, Board: b})
			}
		}
		for _, sub := range sec.Subsections {
			collect(sub)
		}
	}
	for _, sec := range resolved {
		if sec.Name == "" && len(sec.Boards) == 0 && len(sec.Subsections) == 0 {
			continue
		}
		sections = append(sections, sec)
		collect(sec)
	}
	if len(sections) == 0 && firstErr != nil {
		return nil, firstErr
	}
	snap := &cachedStructure{
		generation: generation,
		loadedAt:   time.Now(),
		sections:   sections,
		boards:     flat,
	}
	a.aiStructMu.Lock()
	a.aiStruct = snap
	a.aiStructMu.Unlock()
	return snap, nil
}

func normalizeSectionLookup(v string) string {
	v = strings.TrimSpace(strings.ToLower(v))
	v = strings.TrimPrefix(v, "sec-")
	return v
}

func matchSection(sec forum.Section, query string) bool {
	q := normalizeSectionLookup(query)
	if q == "" {
		return false
	}
	if normalizeSectionLookup(string(sec.Name)) == q {
		return true
	}
	desc := strings.ToLower(strings.TrimSpace(sec.Description))
	return desc != "" && (desc == q || strings.Contains(desc, q))
}

func findSectionInTree(sections []forum.Section, query string) *forum.Section {
	for i := range sections {
		if matchSection(sections[i], query) {
			return &sections[i]
		}
		if sub := findSectionInTree(sections[i].Subsections, query); sub != nil {
			return sub
		}
	}
	return nil
}

func collectBoardsFromSection(sec forum.Section, seen map[string]bool, out *[]forum.Board) {
	for _, b := range sec.Boards {
		if b.Name != "" && !seen[b.Name] {
			seen[b.Name] = true
			*out = append(*out, b)
		}
	}
	for _, sub := range sec.Subsections {
		collectBoardsFromSection(sub, seen, out)
	}
}

func (a *App) resolveSingleBoardName(ctx context.Context, generation uint64, input string) string {
	raw := strings.TrimSpace(input)
	if raw == "" {
		return ""
	}
	if s, err := a.loadStructure(ctx, generation, false); err == nil {
		lower := strings.ToLower(raw)
		for _, item := range s.boards {
			if strings.EqualFold(item.Board.Name, raw) {
				return item.Board.Name
			}
		}
		for _, item := range s.boards {
			if strings.EqualFold(strings.TrimSpace(item.Board.Description), raw) {
				return item.Board.Name
			}
		}
		for _, item := range s.boards {
			if strings.Contains(strings.ToLower(item.Board.Description), lower) {
				return item.Board.Name
			}
		}
	}
	if list, err := a.forum.SearchBoards(ctx, raw); err == nil && len(list.Boards) > 0 {
		for _, b := range list.Boards {
			if strings.EqualFold(b.Name, raw) || strings.EqualFold(strings.TrimSpace(b.Description), raw) {
				return b.Name
			}
		}
		return list.Boards[0].Name
	}
	return raw
}

func (a *App) toolGetStructure(ctx context.Context, generation uint64, rawArgs string) toolOutcome {
	var args struct {
		Section string `json:"section"`
		Refresh bool   `json:"refresh"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	snap, err := a.loadStructure(ctx, generation, args.Refresh)
	if err != nil {
		return toolOutcome{Err: err}
	}
	var b strings.Builder
	if target := strings.TrimSpace(args.Section); target != "" {
		sec := findSectionInTree(snap.sections, target)
		if sec == nil {
			return toolOutcome{Content: fmt.Sprintf("未找到分区「%s」。可用根分区：%s", target, summarizeRootSections(snap.sections)), Summary: "未找到分区"}
		}
		writeSectionStructure(&b, *sec, 0)
		return toolOutcome{Content: b.String(), Summary: fmt.Sprintf("已展开分区 %s", sec.Description)}
	}
	fmt.Fprintf(&b, "北邮人论坛共 %d 个根分区、%d 个版面：\n", len(snap.sections), len(snap.boards))
	for _, sec := range snap.sections {
		var boards []forum.Board
		collectBoardsFromSection(sec, map[string]bool{}, &boards)
		fmt.Fprintf(&b, "- 分区 %s（%s，共 %d 版）：", sec.Name, sec.Description, len(boards))
		limit := min(len(boards), 18)
		names := make([]string, 0, limit)
		for i := 0; i < limit; i++ {
			if boards[i].Description != "" {
				names = append(names, fmt.Sprintf("%s(%s)", boards[i].Description, boards[i].Name))
			} else {
				names = append(names, boards[i].Name)
			}
		}
		b.WriteString(strings.Join(names, "、"))
		if len(boards) > limit {
			fmt.Fprintf(&b, " 等共%d版", len(boards))
		}
		b.WriteByte('\n')
	}
	return toolOutcome{
		Content: b.String(),
		Summary: fmt.Sprintf("获取 %d 分区 / %d 版面", len(snap.sections), len(snap.boards)),
	}
}

func summarizeRootSections(sections []forum.Section) string {
	parts := make([]string, 0, len(sections))
	for _, s := range sections {
		parts = append(parts, fmt.Sprintf("%s(%s)", s.Description, s.Name))
	}
	return strings.Join(parts, "、")
}

func writeSectionStructure(b *strings.Builder, sec forum.Section, depth int) {
	indent := strings.Repeat("  ", depth)
	fmt.Fprintf(b, "%s[分区 %s] %s\n", indent, sec.Name, sec.Description)
	for _, board := range sec.Boards {
		fmt.Fprintf(b, "%s  - %s (%s)\n", indent, board.Description, board.Name)
	}
	for _, sub := range sec.Subsections {
		writeSectionStructure(b, sub, depth+1)
	}
}

type sectionTrafficSummary struct {
	ID         string
	Name       string
	BoardCount int
	Online     int
	TodayPosts int
	Threads    int
	Posts      int
}

func (a *App) toolGetTraffic(ctx context.Context, generation uint64, rawArgs string) toolOutcome {
	var args struct {
		Target string `json:"target"`
		TopN   int    `json:"top_n"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	topN := args.TopN
	if topN <= 0 {
		topN = 20
	}
	if topN > 50 {
		topN = 50
	}
	// Always refresh structure for live traffic numbers.
	snap, err := a.loadStructure(ctx, generation, true)
	if err != nil {
		return toolOutcome{Err: err}
	}

	target := strings.TrimSpace(args.Target)
	if target != "" && !strings.EqualFold(target, "all") {
		// Check if target is a single board first.
		for _, item := range snap.boards {
			if strings.EqualFold(item.Board.Name, target) || strings.EqualFold(strings.TrimSpace(item.Board.Description), target) {
				detail, detailErr := a.forum.Board(ctx, item.Board.Name, forum.Page{Number: 1, Size: 1})
				if detailErr == nil && detail.Name != "" {
					item.Board = detail
				}
				text := fmt.Sprintf("版面 %s（%s，所属分区：%s）实时流量：\n- 当前在线：%d 人\n- 今日发帖：%d（今日主题：%d）\n- 总主题数：%d\n- 总文章数：%d\n- 历史最高在线：%d",
					item.Board.Description, item.Board.Name, item.SectionName,
					item.Board.UserOnlineCount, item.Board.PostTodayCount, item.Board.ThreadsTodayCount,
					item.Board.PostThreadsCount, item.Board.PostAllCount, item.Board.UserOnlineMaxCount)
				return toolOutcome{
					Content: text,
					Summary: fmt.Sprintf("%s 在线 %d / 今日 %d", item.Board.Name, item.Board.UserOnlineCount, item.Board.PostTodayCount),
					Citations: []AICitation{{
						Kind:     "board",
						Title:    boardDisplayName(item.Board),
						Board:    item.Board.Name,
						Subtitle: fmt.Sprintf("在线 %d · 今日 %d", item.Board.UserOnlineCount, item.Board.PostTodayCount),
					}},
				}
			}
		}
		if sec := findSectionInTree(snap.sections, target); sec != nil {
			var boards []forum.Board
			collectBoardsFromSection(*sec, map[string]bool{}, &boards)
			boards = a.hydrateZeroTrafficBoards(ctx, boards, 24)
			return formatTrafficReport(fmt.Sprintf("分区 %s（%s）", sec.Description, sec.Name), nil, boards, topN)
		}
		return toolOutcome{
			Content: fmt.Sprintf("未找到名为「%s」的分区或版面。可用根分区：%s", target, summarizeRootSections(snap.sections)),
			Summary: "未找到目标节点",
		}
	}

	secSummaries := make([]sectionTrafficSummary, 0, len(snap.sections))
	allBoards := make([]forum.Board, 0, len(snap.boards))
	for _, sec := range snap.sections {
		var boards []forum.Board
		collectBoardsFromSection(sec, map[string]bool{}, &boards)
		sum := sectionTrafficSummary{ID: string(sec.Name), Name: sec.Description, BoardCount: len(boards)}
		for _, brd := range boards {
			sum.Online += int(brd.UserOnlineCount)
			sum.TodayPosts += int(brd.PostTodayCount)
			sum.Threads += int(brd.PostThreadsCount)
			sum.Posts += int(brd.PostAllCount)
		}
		secSummaries = append(secSummaries, sum)
	}
	for _, item := range snap.boards {
		allBoards = append(allBoards, item.Board)
	}
	sort.SliceStable(secSummaries, func(i, j int) bool {
		if secSummaries[i].TodayPosts != secSummaries[j].TodayPosts {
			return secSummaries[i].TodayPosts > secSummaries[j].TodayPosts
		}
		return secSummaries[i].Online > secSummaries[j].Online
	})
	return formatTrafficReport("全站实时流量", secSummaries, allBoards, topN)
}

func (a *App) hydrateZeroTrafficBoards(ctx context.Context, boards []forum.Board, maxHydrate int) []forum.Board {
	hasStats := false
	for _, b := range boards {
		if b.UserOnlineCount > 0 || b.PostTodayCount > 0 || b.PostAllCount > 0 {
			hasStats = true
			break
		}
	}
	if hasStats || len(boards) == 0 || len(boards) > maxHydrate {
		return boards
	}
	out := append([]forum.Board(nil), boards...)
	var wg sync.WaitGroup
	sem := make(chan struct{}, 6)
	for i := range out {
		wg.Add(1)
		go func(idx int) {
			defer wg.Done()
			select {
			case sem <- struct{}{}:
				defer func() { <-sem }()
			case <-ctx.Done():
				return
			}
			if detail, err := a.forum.Board(ctx, out[idx].Name, forum.Page{Number: 1, Size: 1}); err == nil && detail.Name != "" {
				out[idx] = detail
			}
		}(i)
	}
	wg.Wait()
	return out
}

func formatTrafficReport(title string, sections []sectionTrafficSummary, boards []forum.Board, topN int) toolOutcome {
	totalOnline, totalToday, totalThreads, totalPosts := 0, 0, 0, 0
	for _, b := range boards {
		totalOnline += int(b.UserOnlineCount)
		totalToday += int(b.PostTodayCount)
		totalThreads += int(b.PostThreadsCount)
		totalPosts += int(b.PostAllCount)
	}
	sorted := append([]forum.Board(nil), boards...)
	sort.SliceStable(sorted, func(i, j int) bool {
		if sorted[i].PostTodayCount != sorted[j].PostTodayCount {
			return sorted[i].PostTodayCount > sorted[j].PostTodayCount
		}
		if sorted[i].UserOnlineCount != sorted[j].UserOnlineCount {
			return sorted[i].UserOnlineCount > sorted[j].UserOnlineCount
		}
		return sorted[i].PostAllCount > sorted[j].PostAllCount
	})

	var sb strings.Builder
	fmt.Fprintf(&sb, "%s（共 %d 个版面）\n", title, len(boards))
	fmt.Fprintf(&sb, "汇总：在线 %d 人 | 今日发帖 %d | 总主题 %d | 总文章 %d\n\n", totalOnline, totalToday, totalThreads, totalPosts)
	if len(sections) > 0 {
		sb.WriteString("【分区流量聚合】\n")
		for _, s := range sections {
			fmt.Fprintf(&sb, "- %s (%s, %d版): 在线 %d | 今日 %d | 主题 %d | 文章 %d\n",
				s.Name, s.ID, s.BoardCount, s.Online, s.TodayPosts, s.Threads, s.Posts)
		}
		sb.WriteByte('\n')
	}
	limit := min(len(sorted), topN)
	fmt.Fprintf(&sb, "【最活跃 Top %d 版面】\n", limit)
	citations := make([]AICitation, 0, min(limit, 5))
	for i := 0; i < limit; i++ {
		brd := sorted[i]
		fmt.Fprintf(&sb, "%d. %s (%s, 链接:byr://board/%s): 在线 %d | 今日 %d | 主题 %d | 文章 %d\n",
			i+1, boardDisplayName(brd), brd.Name, brd.Name, brd.UserOnlineCount, brd.PostTodayCount, brd.PostThreadsCount, brd.PostAllCount)
		if i < 5 {
			citations = append(citations, AICitation{
				Kind:     "board",
				Title:    boardDisplayName(brd),
				Board:    brd.Name,
				Subtitle: fmt.Sprintf("在线 %d · 今日 %d", brd.UserOnlineCount, brd.PostTodayCount),
			})
		}
	}
	return toolOutcome{
		Content:   sb.String(),
		Summary:   fmt.Sprintf("已统计 %d 版面（今日 %d 帖 / 在线 %d）", len(boards), totalToday, totalOnline),
		Citations: citations,
	}
}

func (a *App) toolGetHot(ctx context.Context, rawArgs string) toolOutcome {
	var args struct {
		Kind string `json:"kind"`
		Page int    `json:"page"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	kind := strings.ToLower(strings.TrimSpace(args.Kind))
	if kind == "" {
		kind = "topten"
	}
	page := max(1, args.Page)
	switch kind {
	case "recommend":
		rec, err := a.forum.Recommendations(ctx)
		if err != nil {
			return toolOutcome{Err: err}
		}
		return a.formatArticleSummaries("版面推荐", rec.Articles, "", 20)
	case "timeline":
		list, err := a.forum.FavorPosts(ctx, forum.Page{Number: page, Size: 20})
		if err != nil {
			return toolOutcome{Err: err}
		}
		return a.formatArticleSummaries(fmt.Sprintf("关注版面时间线（第 %d 页）", page), list.Articles, "", 20)
	case "favorites":
		fav, err := a.forum.Favorites(ctx, "0")
		if err != nil {
			return toolOutcome{Err: err}
		}
		boards := flattenFavoriteBoardValues(fav)
		var sb strings.Builder
		fmt.Fprintf(&sb, "已收藏 %d 个版面：\n", len(boards))
		cites := make([]AICitation, 0, min(len(boards), 8))
		for _, brd := range boards {
			fmt.Fprintf(&sb, "- %s (%s)\n", boardDisplayName(brd), brd.Name)
			if len(cites) < 8 && brd.Name != "" {
				cites = append(cites, AICitation{Kind: "board", Title: boardDisplayName(brd), Board: brd.Name})
			}
		}
		return toolOutcome{Content: sb.String(), Summary: fmt.Sprintf("共 %d 个收藏版面", len(boards)), Citations: cites}
	default:
		top, err := a.forum.TopTen(ctx)
		if err != nil {
			return toolOutcome{Err: err}
		}
		return a.formatArticleSummaries("今日十大热门主题", top.Articles, "", 15)
	}
}

func (a *App) resolveBoardScope(ctx context.Context, generation uint64, requested []string) (label string, boards []string, err error) {
	cleaned := make([]string, 0, len(requested))
	for _, r := range requested {
		if t := strings.TrimSpace(r); t != "" {
			cleaned = append(cleaned, t)
		}
	}
	if len(cleaned) == 0 {
		return "全站", nil, nil
	}
	for _, item := range cleaned {
		if strings.EqualFold(item, "all") {
			return "全站", nil, nil
		}
	}
	snap, err := a.loadStructure(ctx, generation, false)
	if err != nil {
		return "", nil, err
	}
	for _, item := range cleaned {
		if strings.EqualFold(item, "top") {
			sorted := make([]forum.Board, 0, len(snap.boards))
			for _, b := range snap.boards {
				sorted = append(sorted, b.Board)
			}
			sort.SliceStable(sorted, func(i, j int) bool {
				if sorted[i].PostTodayCount != sorted[j].PostTodayCount {
					return sorted[i].PostTodayCount > sorted[j].PostTodayCount
				}
				return sorted[i].UserOnlineCount > sorted[j].UserOnlineCount
			})
			limit := min(5, len(sorted))
			names := make([]string, 0, limit)
			for i := 0; i < limit; i++ {
				names = append(names, sorted[i].Name)
			}
			return fmt.Sprintf("流量前 %d 版", limit), names, nil
		}
	}
	seen := make(map[string]bool)
	names := make([]string, 0, len(cleaned))
	for _, item := range cleaned {
		if sec := findSectionInTree(snap.sections, item); sec != nil {
			var secBoards []forum.Board
			collectBoardsFromSection(*sec, map[string]bool{}, &secBoards)
			for _, b := range secBoards {
				if b.Name != "" && !seen[b.Name] {
					seen[b.Name] = true
					names = append(names, b.Name)
				}
			}
			continue
		}
		resolved := a.resolveSingleBoardName(ctx, generation, item)
		if resolved != "" && !seen[resolved] {
			seen[resolved] = true
			names = append(names, resolved)
		}
	}
	if len(names) == 0 {
		return "", nil, errors.New("未能解析指定的搜索版面")
	}
	preview := strings.Join(names[:min(len(names), 5)], ", ")
	if len(names) > 5 {
		preview += "…"
	}
	return fmt.Sprintf("指定 %d 版（%s）", len(names), preview), names, nil
}

func (a *App) runForumSearch(ctx context.Context, generation uint64, keyword, author string, boards []string, day, maxResults int) (scopeLabel string, articles []forum.Article, truncated bool, failedBoards int, err error) {
	keyword = strings.TrimSpace(keyword)
	author = strings.TrimSpace(author)
	if keyword == "" && author == "" {
		return "", nil, false, 0, errors.New("keyword 与 author 至少需提供一个")
	}
	if maxResults <= 0 {
		maxResults = 25
	}
	if maxResults > 50 {
		maxResults = 50
	}
	scopeLabel, targetBoards, err := a.resolveBoardScope(ctx, generation, boards)
	if err != nil {
		return "", nil, false, 0, err
	}
	if len(targetBoards) == 0 {
		snap, sErr := a.loadStructure(ctx, generation, false)
		if sErr != nil {
			return "", nil, false, 0, sErr
		}
		targetBoards = make([]string, 0, len(snap.boards))
		for _, item := range snap.boards {
			targetBoards = append(targetBoards, item.Board.Name)
		}
	}
	dayStr := ""
	if day > 0 {
		dayStr = strconv.Itoa(day)
	}
	query := forum.Search{
		Title:  keyword,
		Author: author,
		Day:    dayStr,
		Page:   forum.Page{Number: 1, Size: min(maxResults, 30)},
	}
	results, failed, firstErr, authErr := searchBoards(ctx, a.forum, targetBoards, query)
	if authErr != nil {
		return "", nil, false, failed, authErr
	}
	if len(results) == 0 && firstErr != nil {
		return "", nil, false, failed, firstErr
	}
	seen := make(map[string]bool)
	merged := make([]forum.Article, 0, maxResults)
	totalMatched := 0
	for _, r := range results {
		totalMatched += r.total
		for _, art := range r.articles {
			if art.Board == "" {
				art.Board = r.board
			}
			id := threadIDOf(art)
			key := art.Board + "\x00" + id
			if seen[key] {
				continue
			}
			seen[key] = true
			merged = append(merged, art)
		}
	}
	sortArticles(merged)
	if len(merged) > maxResults || totalMatched > maxResults {
		truncated = true
	}
	if len(merged) > maxResults {
		merged = merged[:maxResults]
	}
	return scopeLabel, merged, truncated, failed, nil
}

func (a *App) toolSearchArticles(ctx context.Context, generation uint64, rawArgs string) toolOutcome {
	var args struct {
		Keyword    string   `json:"keyword"`
		Author     string   `json:"author"`
		Boards     []string `json:"boards"`
		Day        int      `json:"day"`
		MaxResults int      `json:"max_results"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	scope, articles, truncated, failed, err := a.runForumSearch(ctx, generation, args.Keyword, args.Author, args.Boards, args.Day, args.MaxResults)
	if err != nil {
		return toolOutcome{Err: err}
	}
	header := fmt.Sprintf("搜索范围：%s | 关键词：%s", scope, args.Keyword)
	if strings.TrimSpace(args.Author) != "" {
		header += " | 作者：" + strings.TrimSpace(args.Author)
	}
	if failed > 0 {
		header += fmt.Sprintf("（%d 个版面暂不可用）", failed)
	}
	out := a.formatArticleSummaries(header, articles, "", len(articles))
	if truncated {
		out.Content += "\n提示：命中结果较多已截断，可传 boards 限定版面、day 缩小时间范围或使用更具体关键词。\n"
	}
	return out
}

func (a *App) toolGetBoardArticles(ctx context.Context, generation uint64, rawArgs string) toolOutcome {
	var args struct {
		Board string `json:"board"`
		Page  int    `json:"page"`
		Count int    `json:"count"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	boardName := a.resolveSingleBoardName(ctx, generation, args.Board)
	if boardName == "" {
		return toolOutcome{Err: errors.New("版面名称不能为空")}
	}
	page := max(1, args.Page)
	count := args.Count
	if count <= 0 {
		count = 20
	}
	if count > 30 {
		count = 30
	}
	board, err := a.forum.Board(ctx, boardName, forum.Page{Number: page, Size: count})
	if err != nil {
		return toolOutcome{Err: err}
	}
	header := fmt.Sprintf("版面 %s (%s) 第 %d/%d 页（在线 %d | 今日 %d）",
		boardDisplayName(board), board.Name, max(1, int(board.Pagination.CurrentPage)), max(1, int(board.Pagination.TotalPages)),
		board.UserOnlineCount, board.PostTodayCount)
	return a.formatArticleSummaries(header, board.Articles, board.Name, count)
}

func (a *App) toolGetThread(ctx context.Context, generation uint64, rawArgs string) toolOutcome {
	var args struct {
		Board    string `json:"board"`
		ID       string `json:"id"`
		Page     int    `json:"page"`
		MaxPages int    `json:"max_pages"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	boardName := a.resolveSingleBoardName(ctx, generation, args.Board)
	id := strings.TrimSpace(args.ID)
	if boardName == "" || id == "" {
		return toolOutcome{Err: errors.New("读取帖子需要 board 和 id")}
	}
	startPage := max(1, args.Page)
	maxPages := args.MaxPages
	if maxPages <= 0 {
		maxPages = 1
	}
	if maxPages > 3 {
		maxPages = 3
	}

	var first forum.Thread
	var allFloors []forum.Article
	seen := make(map[string]bool)
	for p := startPage; p < startPage+maxPages; p++ {
		t, err := a.forum.Thread(ctx, boardName, id, forum.Page{Number: p, Size: 20})
		if err != nil {
			if p == startPage {
				return toolOutcome{Err: err}
			}
			break
		}
		if p == startPage {
			first = t
		}
		for _, art := range t.Articles {
			aid := string(art.ID)
			if aid != "" && seen[aid] {
				continue
			}
			if aid != "" {
				seen[aid] = true
			}
			allFloors = append(allFloors, art)
		}
		totalPages := int(t.Pagination.TotalPages)
		if totalPages <= 0 || p >= totalPages {
			break
		}
	}
	canonicalBoard := strings.TrimSpace(first.Board)
	if canonicalBoard == "" {
		canonicalBoard = boardName
	}
	threadURL := a.forum.ThreadURL(canonicalBoard, id)
	var sb strings.Builder
	fmt.Fprintf(&sb, "主题：%s\n版面：%s (%s, 链接:byr://board/%s) | 帖子ID：%s | 帖子链接：byr://thread/%s/%s | 网页链接：%s\n作者：%s | 回复数：%d | 共 %d 页\n\n",
		first.Title, first.BoardDescription, canonicalBoard, canonicalBoard, id, canonicalBoard, id, threadURL,
		formatAuthorWithLink(first.Author), first.ReplyCount, max(1, int(first.Pagination.TotalPages)))
	const maxFloorChars = 900
	const maxTotalChars = 9000
	for i, floor := range allFloors {
		if sb.Len() > maxTotalChars {
			fmt.Fprintf(&sb, "…（其余 %d 层已省略）\n", len(allFloors)-i)
			break
		}
		plain := cleanArticlePlainText(floor)
		plain = limitRunes(plain, maxFloorChars)
		floorLink := formatFloorDeepLink(canonicalBoard, id, string(floor.ID), int(floor.Position))
		fmt.Fprintf(&sb, "[#%d | 楼层链接:%s | 作者:%s | 时间:%s | 赞:%d 踩:%d]\n%s\n\n",
			floor.Position, floorLink, formatAuthorWithLink(floor.Author), formatEpoch(string(floor.PostTime)),
			floor.LikeSum, floor.VotedownSum, plain)
	}
	return toolOutcome{
		Content: sb.String(),
		Summary: fmt.Sprintf("读取 %s/%s（%d 层）", canonicalBoard, id, len(allFloors)),
		Citations: []AICitation{{
			Kind:     "thread",
			Title:    first.Title,
			URL:      threadURL,
			Board:    canonicalBoard,
			ThreadID: id,
			Subtitle: fmt.Sprintf("%s · %d 回复", canonicalBoard, first.ReplyCount),
		}},
	}
}

func (a *App) toolSearchThreads(ctx context.Context, generation uint64, rawArgs string) toolOutcome {
	var args struct {
		Keyword    string   `json:"keyword"`
		Author     string   `json:"author"`
		Boards     []string `json:"boards"`
		Day        int      `json:"day"`
		MaxThreads int      `json:"max_threads"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	maxThreads := args.MaxThreads
	if maxThreads <= 0 {
		maxThreads = 4
	}
	if maxThreads > 6 {
		maxThreads = 6
	}
	scope, articles, truncated, _, err := a.runForumSearch(ctx, generation, args.Keyword, args.Author, args.Boards, args.Day, maxThreads*2)
	if err != nil {
		return toolOutcome{Err: err}
	}
	if len(articles) == 0 {
		return toolOutcome{Content: fmt.Sprintf("在 %s 未搜索到匹配帖子。", scope), Summary: "0 条命中"}
	}
	targets := articles[:min(len(articles), maxThreads)]
	type fetchedThread struct {
		art    forum.Article
		thread forum.Thread
		err    error
	}
	fetched := make([]fetchedThread, len(targets))
	var wg sync.WaitGroup
	sem := make(chan struct{}, 4)
	for i, art := range targets {
		wg.Add(1)
		go func(idx int, item forum.Article) {
			defer wg.Done()
			select {
			case sem <- struct{}{}:
				defer func() { <-sem }()
			case <-ctx.Done():
				return
			}
			tid := threadIDOf(item)
			t, tErr := a.forum.Thread(ctx, item.Board, tid, forum.Page{Number: 1, Size: 10})
			fetched[idx] = fetchedThread{art: item, thread: t, err: tErr}
		}(i, art)
	}
	wg.Wait()

	var sb strings.Builder
	fmt.Fprintf(&sb, "搜索范围：%s | 关键词：%s | 抓取 %d 篇帖子正文：\n\n", scope, args.Keyword, len(targets))
	citations := make([]AICitation, 0, len(targets))
	for _, f := range fetched {
		tid := threadIDOf(f.art)
		board := f.art.Board
		if f.thread.Board != "" {
			board = f.thread.Board
		}
		threadURL := a.forum.ThreadURL(board, tid)
		title := f.thread.Title
		if title == "" {
			title = f.art.Title
		}
		citations = append(citations, AICitation{
			Kind:     "thread",
			Title:    title,
			URL:      threadURL,
			Board:    board,
			ThreadID: tid,
			Subtitle: fmt.Sprintf("%s · %s", board, f.art.Author.DisplayName()),
		})
		fmt.Fprintf(&sb, "=== 《%s》 [%s/%s] 帖子链接:byr://thread/%s/%s | 网页:%s ===\n", title, board, tid, board, tid, threadURL)
		if f.err != nil {
			fmt.Fprintf(&sb, "（正文抓取失败：%v）\n\n", f.err)
			continue
		}
		limitFloors := min(len(f.thread.Articles), 6)
		for idx := 0; idx < limitFloors; idx++ {
			fl := f.thread.Articles[idx]
			floorLink := formatFloorDeepLink(board, tid, string(fl.ID), int(fl.Position))
			fmt.Fprintf(&sb, "  #%d (%s) %s：%s\n", fl.Position, floorLink, formatAuthorWithLink(fl.Author), limitRunes(cleanArticlePlainText(fl), 380))
		}
		sb.WriteByte('\n')
	}
	if truncated {
		sb.WriteString("提示：还有更多命中帖子未全部展开，可用 forum_get_thread 查看更多楼层或限定版面缩小范围。\n")
	}
	return toolOutcome{
		Content:   sb.String(),
		Summary:   fmt.Sprintf("抓取 %d 篇帖子正文", len(targets)),
		Citations: citations,
	}
}

func (a *App) toolGetUser(ctx context.Context, rawArgs string) toolOutcome {
	var args struct {
		UID string `json:"uid"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	uid := strings.TrimSpace(args.UID)
	if uid == "" {
		return toolOutcome{Err: errors.New("用户 ID 不能为空")}
	}
	u, err := a.forum.User(ctx, uid)
	if err != nil {
		return toolOutcome{Err: err}
	}
	online := "离线"
	if bool(u.IsOnline) {
		online = "在线"
	}
	userLinkLine := ""
	var cites []AICitation
	userID := strings.TrimSpace(string(u.ID))
	if isLinkableUserID(userID) {
		userLinkLine = fmt.Sprintf(" | 用户链接：byr://user/%s", userID)
		cites = append(cites, AICitation{
			Kind:     "user",
			Title:    firstNonEmpty(u.DisplayName(), userID),
			URL:      "byr://user/" + userID,
			UserID:   userID,
			Subtitle: fmt.Sprintf("ID %s · %s", userID, online),
		})
	}
	text := fmt.Sprintf("用户：%s (ID: %s%s)\n状态：%s | 等级：%s | 生命力：%s\n发帖数：%d | 积分：%d | 关注：%d | 粉丝：%d\n性别：%s | 星座：%s",
		u.DisplayName(), u.ID, userLinkLine, online, u.Level, u.Life,
		u.PostCount, u.Score, u.FollowNum, u.FansNum, u.Gender, u.Astro)
	return toolOutcome{Content: text, Summary: "已查询用户 " + uid, Citations: cites}
}

func (a *App) toolGetCollections(ctx context.Context, rawArgs string) toolOutcome {
	var args struct {
		Keyword    string `json:"keyword"`
		Page       int    `json:"page"`
		MaxPages   int    `json:"max_pages"`
		MaxResults int    `json:"max_results"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	keyword := strings.TrimSpace(args.Keyword)
	kwLower := strings.ToLower(keyword)
	startPage := max(1, args.Page)
	maxPages := args.MaxPages
	if maxPages <= 0 {
		if kwLower != "" {
			maxPages = 3
		} else {
			maxPages = 1
		}
	}
	if maxPages > 5 {
		maxPages = 5
	}
	maxResults := args.MaxResults
	if maxResults <= 0 {
		maxResults = 25
	}
	if maxResults > 50 {
		maxResults = 50
	}

	var matched []forum.CollectionEntry
	seen := make(map[string]bool)
	pagesRead := 0
	totalPages := 1
	for p := startPage; p < startPage+maxPages; p++ {
		col, err := a.forum.Collection(ctx, "", forum.Page{Number: p, Size: 30})
		if err != nil {
			if p == startPage {
				return toolOutcome{Err: err}
			}
			break
		}
		pagesRead++
		if tp := int(col.Pagination.TotalPages); tp > totalPages {
			totalPages = tp
		}
		for _, entry := range col.Entries {
			board := strings.TrimSpace(entry.Board)
			tid := strings.TrimSpace(string(entry.ID))
			key := board + "\x00" + tid
			if tid != "" && seen[key] {
				continue
			}
			if kwLower != "" {
				hay := strings.ToLower(entry.Title + " " + board + " " + entry.Author.DisplayName() + " " + string(entry.Author.ID))
				if !strings.Contains(hay, kwLower) {
					continue
				}
			}
			if tid != "" {
				seen[key] = true
			}
			matched = append(matched, entry)
			if len(matched) >= maxResults {
				break
			}
		}
		if len(matched) >= maxResults || p >= totalPages || len(col.Entries) == 0 {
			break
		}
	}

	var sb strings.Builder
	if keyword != "" {
		fmt.Fprintf(&sb, "我的收藏文章（搜索关键词「%s」，已检查 %d/%d 页，共命中 %d 篇）：\n", keyword, pagesRead, totalPages, len(matched))
	} else {
		fmt.Fprintf(&sb, "我的收藏文章（第 %d 页起，共返回 %d 篇，总 %d 页）：\n", startPage, len(matched), totalPages)
	}
	if len(matched) == 0 {
		sb.WriteString("（暂无匹配的收藏文章）\n")
		return toolOutcome{Content: sb.String(), Summary: "0 篇收藏命中"}
	}
	cites := make([]AICitation, 0, min(len(matched), 8))
	for i, entry := range matched {
		board := strings.TrimSpace(entry.Board)
		tid := strings.TrimSpace(string(entry.ID))
		url := ""
		if board != "" && tid != "" {
			url = a.forum.ThreadURL(board, tid)
		}
		fmt.Fprintf(&sb, "%d. 《%s》 | 版面:%s | ID:%s | 作者:%s | 回复:%d | 时间:%s | 帖子链接:byr://thread/%s/%s | 网页:%s\n",
			i+1, entry.Title, board, tid, formatAuthorWithLink(entry.Author), entry.ReplyCount,
			formatEpoch(firstNonEmpty(string(entry.PostTime), string(entry.CreatedTime))), board, tid, url)
		if i < 8 && board != "" && tid != "" {
			cites = append(cites, AICitation{
				Kind:     "thread",
				Title:    entry.Title,
				URL:      url,
				Board:    board,
				ThreadID: tid,
				Subtitle: fmt.Sprintf("收藏 · %s", board),
			})
		}
	}
	return toolOutcome{
		Content:   sb.String(),
		Summary:   fmt.Sprintf("返回 %d 篇收藏文章", len(matched)),
		Citations: cites,
	}
}

func (a *App) toolGetReadingHistory(account, rawArgs string) toolOutcome {
	var args struct {
		Keyword string `json:"keyword"`
		Limit   int    `json:"limit"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	keyword := strings.TrimSpace(args.Keyword)
	kwLower := strings.ToLower(keyword)
	limit := args.Limit
	if limit <= 0 {
		limit = 30
	}
	if limit > 100 {
		limit = 100
	}

	entries := a.local.History(account)
	matched := make([]struct {
		Board     string
		ID        string
		Title     string
		VisitedAt int64
	}, 0, min(len(entries), limit))
	for _, h := range entries {
		if kwLower != "" {
			hay := strings.ToLower(h.Title + " " + h.Board)
			if !strings.Contains(hay, kwLower) {
				continue
			}
		}
		matched = append(matched, struct {
			Board     string
			ID        string
			Title     string
			VisitedAt int64
		}{Board: h.Board, ID: h.ID, Title: h.Title, VisitedAt: h.VisitedAt})
		if len(matched) >= limit {
			break
		}
	}

	var sb strings.Builder
	if keyword != "" {
		fmt.Fprintf(&sb, "我的本地阅读历史（搜索关键词「%s」，共命中 %d 条）：\n", keyword, len(matched))
	} else {
		fmt.Fprintf(&sb, "我的最近阅读历史（共 %d 条，按最近访问排序）：\n", len(matched))
	}
	if len(matched) == 0 {
		sb.WriteString("（暂无匹配的阅读历史记录）\n")
		return toolOutcome{Content: sb.String(), Summary: "0 条阅读历史"}
	}
	cites := make([]AICitation, 0, min(len(matched), 8))
	for i, h := range matched {
		board := strings.TrimSpace(h.Board)
		tid := strings.TrimSpace(h.ID)
		url := ""
		if board != "" && tid != "" {
			url = a.forum.ThreadURL(board, tid)
		}
		visited := ""
		if h.VisitedAt > 0 {
			visited = formatEpoch(strconv.FormatInt(h.VisitedAt, 10))
		}
		fmt.Fprintf(&sb, "%d. 《%s》 | 版面:%s | ID:%s | 浏览时间:%s | 帖子链接:byr://thread/%s/%s | 网页:%s\n",
			i+1, h.Title, board, tid, visited, board, tid, url)
		if i < 8 && board != "" && tid != "" {
			cites = append(cites, AICitation{
				Kind:     "thread",
				Title:    firstNonEmpty(h.Title, board+"/"+tid),
				URL:      url,
				Board:    board,
				ThreadID: tid,
				Subtitle: fmt.Sprintf("历史 · %s", board),
			})
		}
	}
	return toolOutcome{
		Content:   sb.String(),
		Summary:   fmt.Sprintf("返回 %d 条阅读历史", len(matched)),
		Citations: cites,
	}
}

func (a *App) toolWebSearch(ctx context.Context, rawArgs string) toolOutcome {
	var args struct {
		Query      string `json:"query"`
		MaxResults int    `json:"max_results"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	query := strings.TrimSpace(args.Query)
	if query == "" {
		return toolOutcome{Err: errors.New("搜索关键词不能为空")}
	}
	prefs := a.local.Preferences().AI
	secrets, _ := a.loadAISecrets(ctx)
	res, err := a.aiHTTP().SearchWeb(
		ctx,
		prefs.SearchEngine,
		secrets.SearchKeys[aihttp.SearchEngineBocha],
		secrets.SearchKeys[aihttp.SearchEngineTavily],
		query,
		args.MaxResults,
	)
	var sb strings.Builder
	cites := make([]AICitation, 0, len(res.Hits)+1)
	if err != nil && len(res.Hits) == 0 {
		fmt.Fprintf(&sb, "外部搜索失败（%s）：%v\n", res.Engine, err)
		if res.BrowserSearchURL != "" {
			fmt.Fprintf(&sb, "可引导用户在手机浏览器中查看：%s\n", res.BrowserSearchURL)
			cites = append(cites, AICitation{
				Kind:     "web",
				Title:    "在浏览器中搜索「" + query + "」",
				URL:      res.BrowserSearchURL,
				Subtitle: "外部浏览器搜索",
			})
		}
		return toolOutcome{Content: sb.String(), Summary: "联网搜索失败", Citations: cites, Err: err}
	}
	if len(res.Hits) == 0 {
		fmt.Fprintf(&sb, "未获取到直接搜索结果。%s\n浏览器搜索地址：%s\n", res.Warning, res.BrowserSearchURL)
		if res.BrowserSearchURL != "" {
			cites = append(cites, AICitation{
				Kind:     "web",
				Title:    "在浏览器中搜索「" + query + "」",
				URL:      res.BrowserSearchURL,
				Subtitle: "打开系统浏览器",
			})
		}
		return toolOutcome{Content: sb.String(), Summary: "无直接结果（已附浏览器搜索链接）", Citations: cites}
	}
	fmt.Fprintf(&sb, "外部网页搜索结果（引擎：%s，关键词：%s）：\n", res.Engine, query)
	for i, hit := range res.Hits {
		fmt.Fprintf(&sb, "%d. %s\n   链接：%s\n   摘要：%s\n", i+1, hit.Title, hit.URL, hit.Snippet)
		cites = append(cites, AICitation{
			Kind:     "web",
			Title:    hit.Title,
			URL:      hit.URL,
			Subtitle: limitRunes(hit.Snippet, 60),
		})
	}
	return toolOutcome{
		Content:   sb.String(),
		Summary:   fmt.Sprintf("命中 %d 条网页结果", len(res.Hits)),
		Citations: cites,
	}
}

func (a *App) toolWebFetchURL(ctx context.Context, rawArgs string) toolOutcome {
	var args struct {
		URL string `json:"url"`
	}
	_ = json.Unmarshal([]byte(rawArgs), &args)
	excerpt, err := a.aiHTTP().FetchURL(ctx, args.URL, 3500)
	if err != nil {
		return toolOutcome{Err: err}
	}
	text := fmt.Sprintf("网页标题：%s\n链接：%s\n正文摘要：\n%s", excerpt.Title, excerpt.URL, excerpt.Content)
	return toolOutcome{
		Content: text,
		Summary: "已读取网页：" + limitRunes(excerpt.Title, 24),
		Citations: []AICitation{{
			Kind:  "web",
			Title: firstNonEmpty(excerpt.Title, excerpt.URL),
			URL:   excerpt.URL,
		}},
	}
}

func (a *App) formatArticleSummaries(header string, articles []forum.Article, fallbackBoard string, limit int) toolOutcome {
	if limit <= 0 || limit > len(articles) {
		limit = len(articles)
	}
	var sb strings.Builder
	sb.WriteString(header)
	sb.WriteByte('\n')
	if limit == 0 {
		sb.WriteString("（暂无匹配帖子）\n")
		return toolOutcome{Content: sb.String(), Summary: "0 条结果"}
	}
	cites := make([]AICitation, 0, min(limit, 8))
	for i := 0; i < limit; i++ {
		art := articles[i]
		board := strings.TrimSpace(art.Board)
		if board == "" {
			board = fallbackBoard
		}
		tid := threadIDOf(art)
		url := ""
		if board != "" && tid != "" {
			url = a.forum.ThreadURL(board, tid)
		}
		fmt.Fprintf(&sb, "%d. 《%s》 | 版面:%s | ID:%s | 作者:%s | 回复:%d | 时间:%s | 帖子链接:byr://thread/%s/%s | 网页:%s\n",
			i+1, art.Title, board, tid, formatAuthorWithLink(art.Author), art.ReplyCount, formatEpoch(string(art.PostTime)), board, tid, url)
		if i < 8 && board != "" && tid != "" {
			cites = append(cites, AICitation{
				Kind:     "thread",
				Title:    art.Title,
				URL:      url,
				Board:    board,
				ThreadID: tid,
				Subtitle: fmt.Sprintf("%s · %s · %d 回复", board, art.Author.DisplayName(), art.ReplyCount),
			})
		}
	}
	return toolOutcome{
		Content:   sb.String(),
		Summary:   fmt.Sprintf("返回 %d 条帖子", limit),
		Citations: cites,
	}
}

func formatAuthorWithLink(u forum.User) string {
	name := strings.TrimSpace(u.DisplayName())
	uid := strings.TrimSpace(string(u.ID))
	if isLinkableUserID(uid) {
		if name != "" && name != uid {
			return fmt.Sprintf("%s (ID:%s, byr://user/%s)", name, uid, uid)
		}
		return fmt.Sprintf("%s (byr://user/%s)", uid, uid)
	}
	return firstNonEmpty(name, uid, "匿名")
}

func threadIDOf(art forum.Article) string {
	if s := strings.TrimSpace(string(art.GroupID)); s != "" && s != "0" {
		return s
	}
	return strings.TrimSpace(string(art.ID))
}

func boardDisplayName(b forum.Board) string {
	if s := strings.TrimSpace(b.Description); s != "" {
		return s
	}
	return strings.TrimSpace(b.Name)
}

func cleanArticlePlainText(art forum.Article) string {
	parts := content.Parse(art.Content, art.Attachments)
	plain := strings.TrimSpace(content.PlainParts(parts))
	if plain == "" {
		plain = strings.TrimSpace(art.Content)
	}
	// Trim trailing BYR signature/source lines ("※ 来源:·北邮人论坛...") to save tokens.
	if idx := strings.Index(plain, "※ 来源:"); idx > 0 {
		plain = strings.TrimSpace(plain[:idx])
	}
	if idx := strings.Index(plain, "※ 修改:"); idx > 0 {
		plain = strings.TrimSpace(plain[:idx])
	}
	return plain
}

func formatEpoch(raw string) string {
	raw = strings.TrimSpace(raw)
	n, err := strconv.ParseInt(raw, 10, 64)
	if err != nil || n <= 0 {
		return raw
	}
	if n > 100_000_000_000 {
		n /= 1000
	}
	return time.Unix(n, 0).Format("2006-01-02 15:04")
}

func limitRunes(s string, maxLen int) string {
	r := []rune(strings.TrimSpace(s))
	if len(r) <= maxLen {
		return string(r)
	}
	return string(r[:maxLen]) + "…"
}

func firstNonEmpty(values ...string) string {
	for _, v := range values {
		if t := strings.TrimSpace(v); t != "" {
			return t
		}
	}
	return ""
}
