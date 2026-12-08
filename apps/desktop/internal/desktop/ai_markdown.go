package desktop

import (
	"context"
	"fmt"
	"net/url"
	"regexp"
	"sort"
	"strconv"
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/egoist/mygo/ui"
)

type aiLinkContext struct {
	defaultBoard  string
	defaultThread string
	knownUsers    map[string]string // display/id -> canonical userID
}

type aiResolvedLink struct {
	label string
	url   string
}

func buildAILinkContext(quote *application.AIQuote, citations []application.AICitation) aiLinkContext {
	ctx := aiLinkContext{knownUsers: make(map[string]string)}
	if quote != nil {
		uid := strings.TrimSpace(quote.UserID)
		author := strings.TrimSpace(quote.Author)
		if uid != "" && !strings.HasPrefix(uid, "IWhisper") {
			ctx.knownUsers[uid] = uid
			if author != "" && author != uid {
				ctx.knownUsers[author] = uid
			}
		}
		if quote.Kind != "user" && quote.Board != "" && quote.ThreadID != "" {
			ctx.defaultBoard = strings.TrimSpace(quote.Board)
			ctx.defaultThread = strings.TrimSpace(quote.ThreadID)
		}
	}
	type threadKey struct{ board, id string }
	citedThreads := make(map[threadKey]bool)
	for _, c := range citations {
		if (c.Kind == "thread" || c.Kind == "floor") && c.Board != "" && c.ThreadID != "" {
			citedThreads[threadKey{c.Board, c.ThreadID}] = true
		}
		if c.Kind == "user" {
			uid := strings.TrimSpace(c.UserID)
			if uid == "" {
				uid = parseForumUserURL(c.URL)
			}
			if uid != "" && !strings.HasPrefix(uid, "IWhisper") {
				ctx.knownUsers[uid] = uid
				if title := strings.TrimSpace(c.Title); title != "" && title != uid {
					ctx.knownUsers[title] = uid
				}
			}
		}
	}
	if ctx.defaultThread == "" && len(citedThreads) == 1 {
		for k := range citedThreads {
			ctx.defaultBoard = k.board
			ctx.defaultThread = k.id
		}
	}
	return ctx
}

var (
	reByrThread = regexp.MustCompile(`^byr://thread/([^/?#]+)/(\d+)(?:\?([^#]*))?$`)
	reWebThread = regexp.MustCompile(`^https?://(?:bbs|m)\.byr\.cn/(?:#!)?article/([^/?#]+)/(\d+)(?:\?([^#]*))?`)
	reByrUser   = regexp.MustCompile(`^byr://user/([A-Za-z0-9_.\-]+)$`)
	reWebUser   = regexp.MustCompile(`^https?://(?:bbs|m)\.byr\.cn/(?:#!)?user/query/([A-Za-z0-9_.\-]+)`)
	reByrBoard  = regexp.MustCompile(`^byr://board/([^/?#]+)$`)
	reWebBoard  = regexp.MustCompile(`^https?://(?:bbs|m)\.byr\.cn/(?:#!)?board/([^/?#]+)`)
	reOrderedLi = regexp.MustCompile(`^\s*(\d+)\.\s+(.*)$`)
	reMdLink    = regexp.MustCompile(`\[([^\]]+)\]\(([^)\s]+)\)`)
	reRawURL    = regexp.MustCompile(`(?:byr://[^\s)\]>]+|https?://[^\s)\]>]+)`)
	reFloorRef  = regexp.MustCompile(`(?:#(\d{1,5})\b|第\s*(\d{1,5})\s*楼)`)
	reAtUser    = regexp.MustCompile(`@([A-Za-z][A-Za-z0-9_.\-]{1,24})`)
)

func parseForumThreadURL(raw string) (board, threadID, floorID string, pos int, ok bool) {
	raw = strings.TrimSpace(raw)
	m := reByrThread.FindStringSubmatch(raw)
	if len(m) == 0 {
		m = reWebThread.FindStringSubmatch(raw)
	}
	if len(m) < 3 {
		return "", "", "", 0, false
	}
	board, threadID = m[1], m[2]
	if len(m) >= 4 && m[3] != "" {
		if q, err := url.ParseQuery(m[3]); err == nil {
			floorID = q.Get("floor")
			if p, err := strconv.Atoi(q.Get("pos")); err == nil && p > 0 {
				pos = p
			}
		}
	}
	return board, threadID, floorID, pos, true
}

func parseForumUserURL(raw string) string {
	raw = strings.TrimSpace(raw)
	if m := reByrUser.FindStringSubmatch(raw); len(m) == 2 {
		return m[1]
	}
	if m := reWebUser.FindStringSubmatch(raw); len(m) == 2 {
		return m[1]
	}
	return ""
}

func parseForumBoardURL(raw string) string {
	raw = strings.TrimSpace(raw)
	if m := reByrBoard.FindStringSubmatch(raw); len(m) == 2 {
		return m[1]
	}
	if m := reWebBoard.FindStringSubmatch(raw); len(m) == 2 {
		return m[1]
	}
	return ""
}

func rankAICitations(content string, citations []application.AICitation) []application.AICitation {
	if len(citations) <= 2 {
		return citations
	}
	lower := strings.ToLower(content)
	type scored struct {
		cite  application.AICitation
		score int
		idx   int
	}
	list := make([]scored, 0, len(citations))
	for i, c := range citations {
		s := 10
		switch c.Kind {
		case "floor":
			s = 40
		case "user":
			s = 35
		case "thread":
			s = 30
		case "web":
			s = 25
		case "board":
			s = 15
		}
		if c.URL != "" && strings.Contains(lower, strings.ToLower(c.URL)) {
			s += 100
		}
		if c.Board != "" && c.ThreadID != "" && strings.Contains(lower, strings.ToLower(c.Board+"/"+c.ThreadID)) {
			s += 90
		}
		if c.UserID != "" && strings.Contains(lower, "byr://user/"+strings.ToLower(c.UserID)) {
			s += 85
		}
		if len([]rune(c.Title)) >= 2 && strings.Contains(lower, strings.ToLower(c.Title)) {
			s += 50
		}
		list = append(list, scored{cite: c, score: s, idx: i})
	}
	sort.SliceStable(list, func(i, j int) bool {
		if list[i].score != list[j].score {
			return list[i].score > list[j].score
		}
		return list[i].idx < list[j].idx
	})
	out := make([]application.AICitation, len(list))
	for i, item := range list {
		out[i] = item.cite
	}
	return out
}

type mdBlockKind uint8

const (
	mdParagraph mdBlockKind = iota
	mdHeading
	mdCode
	mdQuote
	mdBullet
	mdOrdered
	mdRule
	mdTable
)

type mdBlock struct {
	kind  mdBlockKind
	level int
	lang  string
	text  string
	items []string
	rows  [][]string
}

func parseMarkdownBlocks(raw string) []mdBlock {
	lines := strings.Split(strings.ReplaceAll(raw, "\r\n", "\n"), "\n")
	var blocks []mdBlock
	i := 0
	for i < len(lines) {
		line := lines[i]
		trimmed := strings.TrimSpace(line)
		if trimmed == "" {
			i++
			continue
		}
		if strings.HasPrefix(trimmed, "```") {
			lang := strings.TrimSpace(strings.TrimPrefix(trimmed, "```"))
			i++
			var codeLines []string
			for i < len(lines) && !strings.HasPrefix(strings.TrimSpace(lines[i]), "```") {
				codeLines = append(codeLines, lines[i])
				i++
			}
			if i < len(lines) {
				i++
			}
			blocks = append(blocks, mdBlock{kind: mdCode, lang: lang, text: strings.Join(codeLines, "\n")})
			continue
		}
		if trimmed == "---" || trimmed == "***" || trimmed == "___" {
			blocks = append(blocks, mdBlock{kind: mdRule})
			i++
			continue
		}
		if strings.HasPrefix(trimmed, "#") {
			level := 0
			for level < len(trimmed) && level < 6 && trimmed[level] == '#' {
				level++
			}
			if level > 0 && level < len(trimmed) && trimmed[level] == ' ' {
				blocks = append(blocks, mdBlock{kind: mdHeading, level: level, text: strings.TrimSpace(trimmed[level+1:])})
				i++
				continue
			}
		}
		if strings.HasPrefix(trimmed, ">") {
			var qLines []string
			for i < len(lines) && strings.HasPrefix(strings.TrimSpace(lines[i]), ">") {
				q := strings.TrimSpace(strings.TrimPrefix(strings.TrimSpace(lines[i]), ">"))
				qLines = append(qLines, q)
				i++
			}
			blocks = append(blocks, mdBlock{kind: mdQuote, text: strings.Join(qLines, "\n")})
			continue
		}
		if strings.HasPrefix(trimmed, "|") && i+1 < len(lines) && isTableDividerLine(lines[i+1]) {
			var rows [][]string
			rows = append(rows, splitTableRow(trimmed))
			i += 2
			for i < len(lines) && strings.HasPrefix(strings.TrimSpace(lines[i]), "|") {
				rows = append(rows, splitTableRow(strings.TrimSpace(lines[i])))
				i++
			}
			blocks = append(blocks, mdBlock{kind: mdTable, rows: rows})
			continue
		}
		if strings.HasPrefix(trimmed, "- ") || strings.HasPrefix(trimmed, "* ") || strings.HasPrefix(trimmed, "• ") {
			var items []string
			for i < len(lines) {
				t := strings.TrimSpace(lines[i])
				switch {
				case strings.HasPrefix(t, "- "):
					items = append(items, strings.TrimSpace(t[2:]))
					i++
				case strings.HasPrefix(t, "* "):
					items = append(items, strings.TrimSpace(t[2:]))
					i++
				case strings.HasPrefix(t, "• "):
					items = append(items, strings.TrimSpace(strings.TrimPrefix(t, "• ")))
					i++
				default:
					goto doneBullet
				}
			}
		doneBullet:
			blocks = append(blocks, mdBlock{kind: mdBullet, items: items})
			continue
		}
		if m := reOrderedLi.FindStringSubmatch(line); len(m) == 3 {
			var items []string
			for i < len(lines) {
				m2 := reOrderedLi.FindStringSubmatch(lines[i])
				if len(m2) != 3 {
					break
				}
				items = append(items, m2[1]+". "+strings.TrimSpace(m2[2]))
				i++
			}
			blocks = append(blocks, mdBlock{kind: mdOrdered, items: items})
			continue
		}
		var para []string
		for i < len(lines) {
			t := strings.TrimSpace(lines[i])
			if t == "" || strings.HasPrefix(t, "```") || strings.HasPrefix(t, "#") ||
				strings.HasPrefix(t, ">") || strings.HasPrefix(t, "- ") || strings.HasPrefix(t, "* ") ||
				t == "---" || t == "***" || reOrderedLi.MatchString(lines[i]) {
				break
			}
			para = append(para, lines[i])
			i++
		}
		blocks = append(blocks, mdBlock{kind: mdParagraph, text: strings.Join(para, "\n")})
	}
	return blocks
}

func isTableDividerLine(line string) bool {
	t := strings.TrimSpace(line)
	if !strings.Contains(t, "|") || !strings.Contains(t, "-") {
		return false
	}
	for _, r := range t {
		if r != '|' && r != '-' && r != ':' && r != ' ' && r != '\t' {
			return false
		}
	}
	return true
}

func splitTableRow(line string) []string {
	t := strings.Trim(strings.TrimSpace(line), "|")
	raw := strings.Split(t, "|")
	cells := make([]string, len(raw))
	for i, cell := range raw {
		cells[i] = strings.TrimSpace(cell)
	}
	return cells
}

// buildInlineSpansAndLinks parses inline Markdown emphasis (**bold**, *italic*,
// `code`, [label](url)) and auto-detects clickable forum floors/users/URLs.
func buildInlineSpansAndLinks(c *ui.Context, text string, linkCtx aiLinkContext) ([]ui.Span, []aiResolvedLink) {
	var spans []ui.Span
	var links []aiResolvedLink
	seenLink := make(map[string]bool)
	addLink := func(label, target string) {
		key := label + "\x00" + target
		if target == "" || seenLink[key] {
			return
		}
		seenLink[key] = true
		links = append(links, aiResolvedLink{label: label, url: target})
	}

	accent := c.Theme().Accent
	muted := c.Theme().TextMuted

	pushPlainWithEntities := func(s string, weight int, italic bool) {
		if s == "" {
			return
		}
		// Auto-detect raw URLs, #N floors, @users, and known user mentions.
		if matches := reRawURL.FindAllString(s, -1); len(matches) > 0 {
			for _, u := range matches {
				u = strings.TrimRight(u, ".,;!?。，；！？")
				addLink(u, u)
			}
		}
		if linkCtx.defaultBoard != "" && linkCtx.defaultThread != "" {
			for _, m := range reFloorRef.FindAllStringSubmatch(s, -1) {
				num := m[1]
				if num == "" {
					num = m[2]
				}
				if num != "" {
					addLink("#"+num+"楼", fmt.Sprintf("byr://thread/%s/%s?pos=%s", linkCtx.defaultBoard, linkCtx.defaultThread, num))
				}
			}
		}
		for _, m := range reAtUser.FindAllStringSubmatch(s, -1) {
			uid := m[1]
			if !strings.HasPrefix(uid, "IWhisper") {
				addLink("@"+uid, "byr://user/"+uid)
			}
		}
		for name, uid := range linkCtx.knownUsers {
			if len([]rune(name)) >= 2 && strings.Contains(s, name) {
				addLink(name, "byr://user/"+uid)
			}
		}
		spans = append(spans, ui.Span{Text: s, Weight: weight, Italic: italic})
	}

	i := 0
	for i < len(text) {
		// Markdown link [label](url)
		if text[i] == '[' {
			if loc := reMdLink.FindStringSubmatchIndex(text[i:]); loc != nil && loc[0] == 0 {
				label := text[i+loc[2] : i+loc[3]]
				target := text[i+loc[4] : i+loc[5]]
				addLink(label, target)
				spans = append(spans, ui.Span{Text: label, Color: accent, Underline: true, Weight: 600})
				i += loc[1]
				continue
			}
		}
		// Inline code `...`
		if text[i] == '`' {
			if end := strings.IndexByte(text[i+1:], '`'); end >= 0 {
				code := text[i+1 : i+1+end]
				spans = append(spans, ui.Span{Text: code, Color: accent, Weight: 500})
				i += end + 2
				continue
			}
		}
		// Bold **...**
		if strings.HasPrefix(text[i:], "**") {
			if end := strings.Index(text[i+2:], "**"); end > 0 {
				pushPlainWithEntities(text[i+2:i+2+end], 700, false)
				i += end + 4
				continue
			}
		}
		// Strikethrough ~~...~~
		if strings.HasPrefix(text[i:], "~~") {
			if end := strings.Index(text[i+2:], "~~"); end > 0 {
				spans = append(spans, ui.Span{Text: text[i+2 : i+2+end], Color: muted})
				i += end + 4
				continue
			}
		}
		// Italic *...*
		if text[i] == '*' && !strings.HasPrefix(text[i:], "**") {
			if end := strings.IndexByte(text[i+1:], '*'); end > 0 {
				pushPlainWithEntities(text[i+1:i+1+end], 400, true)
				i += end + 2
				continue
			}
		}
		// Consume until next special marker
		next := len(text)
		for _, ch := range []byte{'[', '`', '*', '~'} {
			if idx := strings.IndexByte(text[i+1:], ch); idx >= 0 && i+1+idx < next {
				next = i + 1 + idx
			}
		}
		pushPlainWithEntities(text[i:next], 400, false)
		i = next
	}
	return spans, links
}

func (a *App) renderAIMarkdown(c *ui.Context, msgID, content string, linkCtx aiLinkContext) {
	blocks := parseMarkdownBlocks(content)
	if len(blocks) == 0 {
		ui.Text(c, content).FillWidth().Selectable()
		return
	}
	ui.Column(c.Key("ai-md-"+msgID)).FillWidth().Gap(8).Children(func() {
		for idx, b := range blocks {
			idx, b := idx, b
			switch b.kind {
			case mdHeading:
				size := a.textSize(c, 16)
				switch b.level {
				case 1:
					size = a.textSize(c, 20)
				case 2:
					size = a.textSize(c, 18)
				}
				spans, links := buildInlineSpansAndLinks(c, b.text, linkCtx)
				for i := range spans {
					spans[i].Size = size
					spans[i].Weight = 700
				}
				ui.RichText(c, spans...).FillWidth().Selectable()
				a.renderInlineLinkRow(c, fmt.Sprintf("%s-h-%d", msgID, idx), links)
			case mdParagraph:
				spans, links := buildInlineSpansAndLinks(c, b.text, linkCtx)
				ui.RichText(c, spans...).FillWidth().Selectable()
				a.renderInlineLinkRow(c, fmt.Sprintf("%s-p-%d", msgID, idx), links)
			case mdQuote:
				ui.Row(c).FillWidth().Gap(10).Children(func() {
					ui.Box(c).Width(3).FillHeight().Background(c.Theme().Accent).Radius(2)
					ui.Column(c).Grow(1).MinWidth(0).Gap(4).Padding(4, 0).Children(func() {
						spans, links := buildInlineSpansAndLinks(c, b.text, linkCtx)
						for i := range spans {
							if spans[i].Color == (ui.Color{}) {
								spans[i].Color = c.Theme().TextMuted
							}
						}
						ui.RichText(c, spans...).FillWidth().Selectable()
						a.renderInlineLinkRow(c, fmt.Sprintf("%s-q-%d", msgID, idx), links)
					})
				})
			case mdCode:
				ui.Column(c.Key(fmt.Sprintf("ai-code-%s-%d", msgID, idx))).FillWidth().Padding(10, 12).Gap(6).
					Background(c.Theme().Background).Border(1, c.Theme().Border).Radius(8).Children(func() {
					ui.Row(c).FillWidth().AlignItems(ui.Center).Children(func() {
						lang := b.lang
						if lang == "" {
							lang = "code"
						}
						ui.Text(c, lang).FontSize(11).Bold().TextColor(c.Theme().TextMuted)
						ui.Spacer(c)
						if a.device != nil {
							code := b.text
							if a.control(c.Key(fmt.Sprintf("copy-code-%s-%d", msgID, idx)), "复制代码", "copy", quiet).
								Padding(4, 8).MinHeight(28).Clicked() {
								a.run("复制代码", func(ctx context.Context) (func(), error) {
									return func() { a.notice("代码已复制") }, a.device.Copy(code)
								})
							}
						}
					})
					ui.Text(c, b.text).FontSize(a.textSize(c, 13)).FillWidth().Selectable()
				})
			case mdBullet, mdOrdered:
				ui.Column(c).FillWidth().Gap(4).Children(func() {
					for itemIdx, item := range b.items {
						prefix := "• "
						if b.kind == mdOrdered {
							prefix = ""
						}
						spans, links := buildInlineSpansAndLinks(c, prefix+item, linkCtx)
						ui.RichText(c, spans...).FillWidth().Selectable()
						a.renderInlineLinkRow(c, fmt.Sprintf("%s-li-%d-%d", msgID, idx, itemIdx), links)
					}
				})
			case mdTable:
				ui.Column(c).FillWidth().Border(1, c.Theme().Border).Radius(8).Children(func() {
					for rIdx, row := range b.rows {
						if rIdx > 0 {
							ui.Divider(c)
						}
						bg := ui.Transparent
						if rIdx == 0 {
							bg = c.Theme().Background
						}
						ui.Row(c).FillWidth().Padding(6, 10).Gap(10).Background(bg).Children(func() {
							for _, cell := range row {
								txt := ui.Text(c, cell).Grow(1).MinWidth(0).FontSize(a.textSize(c, 12)).Selectable()
								if rIdx == 0 {
									txt.Bold()
								}
							}
						})
					}
				})
			case mdRule:
				ui.Divider(c)
			}
		}
	})
}

func (a *App) renderInlineLinkRow(c *ui.Context, key string, links []aiResolvedLink) {
	if len(links) == 0 {
		return
	}
	if len(links) > 6 {
		links = links[:6]
	}
	ui.Row(c.Key("links-"+key)).FillWidth().Wrap().Gap(6).Children(func() {
		for i, item := range links {
			item := item
			label := item.label
			if r := []rune(label); len(r) > 28 {
				label = string(r[:28]) + "…"
			}
			e := ui.ButtonBase(c.Key(fmt.Sprintf("%s-%d", key, i))).Label("打开 "+item.label).Row().
				AlignItems(ui.Center).Padding(3, 8).Gap(4).Radius(6).MinHeight(26).
				Background(accentSurface(c)).TextColor(c.Theme().Accent)
			if e.Hovered() {
				e.Background(c.Theme().SurfaceHover)
			}
			e.Children(func() {
				ui.Icon(c, icons["link"]).Size(13, 13).Shrink(0)
				ui.Text(c, label).FontSize(a.textSize(c, 12)).SingleLine()
			})
			if e.Clicked() {
				a.openAILinkURL(item.url, item.label)
			}
		}
	})
}
