package application

import (
	"encoding/json"
	"fmt"
	"regexp"
	"strconv"
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/internal/aihttp"
)

// DeepSeek models can occasionally leak internal DSML tool-call markup directly
// into message.content (e.g. `<｜DSML｜invoke name="...">` or
// `< | | DSML | | parameter name="...">`). These helpers detect, suppress from
// live streaming, parse back into structured ToolCalls when possible, and strip
// residual markup from final responses.
var (
	reDSMLTagStart = regexp.MustCompile(`(?i)<\s*/?(?:\s*[|｜]\s*)+DSML(?:\s*[|｜]\s*)+`)
	reDSMLBlock    = regexp.MustCompile(`(?is)<\s*(?:\s*[|｜]\s*)+DSML(?:\s*[|｜]\s*)+(?:function_calls|calls|invoke)\b[\s\S]*?(?:<\s*/\s*(?:\s*[|｜]\s*)+DSML(?:\s*[|｜]\s*)+(?:function_calls|calls|invoke)\s*>|$)`)
	reDSMLAnyTag   = regexp.MustCompile(`(?is)<\s*/?(?:\s*[|｜]\s*)+DSML(?:\s*[|｜]\s*)+[^>]*>`)
	reDSMLInvoke   = regexp.MustCompile(`(?is)<\s*(?:\s*[|｜]\s*)+DSML(?:\s*[|｜]\s*)+invoke\b[^>]*name\s*=\s*"([^"]+)"[^>]*>([\s\S]*?)<\s*/\s*(?:\s*[|｜]\s*)+DSML(?:\s*[|｜]\s*)+invoke\s*>`)
	reDSMLParam    = regexp.MustCompile(`(?is)<\s*(?:\s*[|｜]\s*)+DSML(?:\s*[|｜]\s*)+parameter\b[^>]*name\s*=\s*"([^"]+)"([^>]*)>([\s\S]*?)<\s*/\s*(?:\s*[|｜]\s*)+DSML(?:\s*[|｜]\s*)+parameter\s*>`)
	reDSMLStrAttr  = regexp.MustCompile(`(?i)string\s*=\s*"(true|false)"`)
)

// dsmlStreamFilter suppresses leaked DSML markup during incremental SSE streaming
// while passing normal Markdown text through immediately.
type dsmlStreamFilter struct {
	pending    string
	suppressed bool
}

func (f *dsmlStreamFilter) Push(chunk string) string {
	if chunk == "" || f.suppressed {
		return ""
	}
	f.pending += chunk
	if loc := reDSMLTagStart.FindStringIndex(f.pending); loc != nil {
		safe := f.pending[:loc[0]]
		f.pending = ""
		f.suppressed = true
		return safe
	}
	// Hold back only a trailing `<...` fragment that could still grow into a DSML tag.
	lastLT := strings.LastIndexByte(f.pending, '<')
	if lastLT >= 0 {
		tail := f.pending[lastLT:]
		if couldBeDSMLPrefix(tail) {
			safe := f.pending[:lastLT]
			f.pending = tail
			return safe
		}
	}
	out := f.pending
	f.pending = ""
	return out
}

func (f *dsmlStreamFilter) Flush() string {
	if f.suppressed || f.pending == "" {
		f.pending = ""
		return ""
	}
	out := stripDSMLMarkup(f.pending)
	f.pending = ""
	return out
}

func couldBeDSMLPrefix(tail string) bool {
	if len(tail) > 32 || !strings.HasPrefix(tail, "<") {
		return false
	}
	if strings.ContainsAny(tail, "\n>") {
		return false
	}
	// After '<', valid DSML prefixes only contain whitespace, '/', '|', '｜', and letters of "DSML".
	rest := tail[1:]
	for _, r := range rest {
		switch {
		case r == ' ' || r == '\t' || r == '/' || r == '|' || r == '｜':
		case strings.ContainsRune("DSMLdsml", r):
		default:
			return false
		}
	}
	return true
}

// parseLeakedDSMLToolCalls recovers structured OpenAI-style ToolCalls when a
// model leaks DSML `<invoke>` XML into content instead of delta.tool_calls.
func parseLeakedDSMLToolCalls(content string) []aihttp.ToolCall {
	if !reDSMLTagStart.MatchString(content) {
		return nil
	}
	matches := reDSMLInvoke.FindAllStringSubmatch(content, 8)
	if len(matches) == 0 {
		return nil
	}
	calls := make([]aihttp.ToolCall, 0, len(matches))
	for i, m := range matches {
		name := strings.TrimSpace(m[1])
		if name == "" {
			continue
		}
		body := m[2]
		params := make(map[string]any)
		for _, pm := range reDSMLParam.FindAllStringSubmatch(body, 16) {
			key := strings.TrimSpace(pm[1])
			attrs := pm[2]
			rawVal := strings.TrimSpace(pm[3])
			if key == "" {
				continue
			}
			forceString := false
			if sm := reDSMLStrAttr.FindStringSubmatch(attrs); len(sm) == 2 {
				forceString = strings.EqualFold(sm[1], "true")
			}
			if forceString {
				params[key] = rawVal
				continue
			}
			params[key] = parseDSMLTypedValue(rawVal)
		}
		argBytes, err := json.Marshal(params)
		if err != nil {
			argBytes = []byte("{}")
		}
		calls = append(calls, aihttp.ToolCall{
			ID:   fmt.Sprintf("dsml_call_%d", i+1),
			Type: "function",
			Function: aihttp.ToolCallFunction{
				Name:      name,
				Arguments: string(argBytes),
			},
		})
	}
	return calls
}

func parseDSMLTypedValue(raw string) any {
	if raw == "" {
		return ""
	}
	if json.Valid([]byte(raw)) {
		var parsed any
		if err := json.Unmarshal([]byte(raw), &parsed); err == nil {
			return parsed
		}
	}
	if n, err := strconv.Atoi(raw); err == nil {
		return n
	}
	if b, err := strconv.ParseBool(raw); err == nil {
		return b
	}
	return raw
}

func stripDSMLMarkup(text string) string {
	if text == "" || !reDSMLTagStart.MatchString(text) {
		return text
	}
	cleaned := reDSMLBlock.ReplaceAllString(text, "")
	cleaned = reDSMLAnyTag.ReplaceAllString(cleaned, "")
	return strings.TrimSpace(cleaned)
}
