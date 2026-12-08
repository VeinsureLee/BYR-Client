package application

import (
	"context"
	"encoding/json"
	"fmt"
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/internal/aihttp"
)

// aiToolContext carries session-bound identity passed into every modular tool execution.
type aiToolContext struct {
	Credential Credential
	Generation uint64
}

// aiToolModuleEntry represents one pluggable tool registered in the Agent's registry.
type aiToolModuleEntry struct {
	Module     string // "forum" | "personal" | "memory" | "web"
	Definition aihttp.ToolDef
	Label      func(args map[string]any) string
	Run        func(ctx context.Context, tc aiToolContext, rawArgs string) toolOutcome
}

// aiToolRegistry organizes Agent tools by module so new capabilities (forum,
// personal state, memory, external search, future plugins) can be added or
// toggled independently without touching the core agent loop.
type aiToolRegistry struct {
	order []string
	items map[string]aiToolModuleEntry
}

func newAIToolRegistry() *aiToolRegistry {
	return &aiToolRegistry{
		items: make(map[string]aiToolModuleEntry, 16),
	}
}

func (r *aiToolRegistry) Register(entry aiToolModuleEntry) {
	name := strings.TrimSpace(entry.Definition.Name)
	if name == "" {
		return
	}
	if _, exists := r.items[name]; !exists {
		r.order = append(r.order, name)
	}
	r.items[name] = entry
}

func (r *aiToolRegistry) Definitions() []aihttp.ToolDef {
	defs := make([]aihttp.ToolDef, 0, len(r.order))
	for _, name := range r.order {
		defs = append(defs, r.items[name].Definition)
	}
	return defs
}

func (r *aiToolRegistry) Label(name, rawArgs string) string {
	var args map[string]any
	_ = json.Unmarshal([]byte(rawArgs), &args)
	if entry, ok := r.items[name]; ok && entry.Label != nil {
		if label := strings.TrimSpace(entry.Label(args)); label != "" {
			return label
		}
	}
	return toolCallLabel(name, rawArgs)
}

func (r *aiToolRegistry) Execute(ctx context.Context, tc aiToolContext, name, rawArgs string) toolOutcome {
	if entry, ok := r.items[name]; ok && entry.Run != nil {
		return entry.Run(ctx, tc, rawArgs)
	}
	return toolOutcome{Err: fmt.Errorf("未知工具：%s", name)}
}

func argString(args map[string]any, key string) string {
	if v, ok := args[key].(string); ok {
		return strings.TrimSpace(v)
	}
	return ""
}

// buildAgentToolRegistry assembles the enabled tool modules for one AskAI turn.
func (a *App) buildAgentToolRegistry(includeClientWebSearch, includeWebFetch, includeMemory bool) *aiToolRegistry {
	reg := newAIToolRegistry()
	a.registerForumToolModule(reg)
	a.registerPersonalToolModule(reg)
	if includeMemory && a.aiMemory != nil {
		a.registerMemoryToolModule(reg)
	}
	if includeClientWebSearch || includeWebFetch {
		a.registerWebToolModule(reg, includeClientWebSearch, includeWebFetch)
	}
	return reg
}

func (a *App) registerForumToolModule(reg *aiToolRegistry) {
	defs := forumToolDefs(false, false)
	for _, def := range defs {
		if def.Name == "forum_get_collections" || def.Name == "forum_get_reading_history" {
			continue
		}
		toolDef := def
		reg.Register(aiToolModuleEntry{
			Module:     "forum",
			Definition: toolDef,
			Label: func(args map[string]any) string {
				raw, _ := json.Marshal(args)
				return toolCallLabel(toolDef.Name, string(raw))
			},
			Run: func(ctx context.Context, tc aiToolContext, rawArgs string) toolOutcome {
				return a.executeAITool(ctx, tc.Credential.Username, tc.Generation, toolDef.Name, rawArgs)
			},
		})
	}
}

func (a *App) registerPersonalToolModule(reg *aiToolRegistry) {
	defs := forumToolDefs(false, false)
	for _, def := range defs {
		if def.Name != "forum_get_collections" && def.Name != "forum_get_reading_history" {
			continue
		}
		toolDef := def
		reg.Register(aiToolModuleEntry{
			Module:     "personal",
			Definition: toolDef,
			Label: func(args map[string]any) string {
				raw, _ := json.Marshal(args)
				return toolCallLabel(toolDef.Name, string(raw))
			},
			Run: func(ctx context.Context, tc aiToolContext, rawArgs string) toolOutcome {
				return a.executeAITool(ctx, tc.Credential.Username, tc.Generation, toolDef.Name, rawArgs)
			},
		})
	}
}

func (a *App) registerMemoryToolModule(reg *aiToolRegistry) {
	reg.Register(aiToolModuleEntry{
		Module: "memory",
		Definition: aihttp.ToolDef{
			Name:        "memory_save",
			Description: "保存一条关于当前用户的长期记忆（如专业方向、年级、求职/升学兴趣、常逛版面或明确告知的偏好）。仅记录对未来问答有长期价值的信息，切勿保存密码、令牌或一次性临时问题。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"category": map[string]any{
						"type":        "string",
						"enum":        []string{"preference", "fact", "interest", "context"},
						"description": "记忆分类：preference(偏好)/fact(事实)/interest(兴趣)/context(背景)",
					},
					"content": map[string]any{
						"type":        "string",
						"description": "简洁的一句话记忆内容",
					},
				},
				"required": []string{"content"},
			},
		},
		Label: func(_ map[string]any) string { return "更新长期记忆" },
		Run: func(ctx context.Context, tc aiToolContext, rawArgs string) toolOutcome {
			return a.toolMemorySave(ctx, tc.Credential, tc.Generation, rawArgs)
		},
	})
	reg.Register(aiToolModuleEntry{
		Module: "memory",
		Definition: aihttp.ToolDef{
			Name:        "memory_list",
			Description: "按关键词检索或查看当前账号已保存的长期记忆。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"keyword": map[string]any{"type": "string", "description": "可选关键词"},
				},
			},
		},
		Label: func(args map[string]any) string {
			if kw := argString(args, "keyword"); kw != "" {
				return "查询记忆：「" + kw + "」"
			}
			return "读取用户记忆"
		},
		Run: func(ctx context.Context, tc aiToolContext, rawArgs string) toolOutcome {
			return a.toolMemoryList(ctx, tc.Credential, rawArgs)
		},
	})
	reg.Register(aiToolModuleEntry{
		Module: "memory",
		Definition: aihttp.ToolDef{
			Name:        "memory_delete",
			Description: "当用户明确要求“忘掉/删除某条记忆”时，根据记忆 ID 删除对应条目。",
			Parameters: map[string]any{
				"type": "object",
				"properties": map[string]any{
					"id": map[string]any{"type": "string", "description": "要删除的记忆 ID"},
				},
				"required": []string{"id"},
			},
		},
		Label: func(_ map[string]any) string { return "删除指定记忆" },
		Run: func(ctx context.Context, tc aiToolContext, rawArgs string) toolOutcome {
			return a.toolMemoryDelete(ctx, tc.Credential, tc.Generation, rawArgs)
		},
	})
}

func (a *App) registerWebToolModule(reg *aiToolRegistry, includeSearch, includeFetch bool) {
	defs := forumToolDefs(includeSearch, includeFetch)
	for _, def := range defs {
		if def.Name != "web_search" && def.Name != "web_fetch_url" {
			continue
		}
		toolDef := def
		reg.Register(aiToolModuleEntry{
			Module:     "web",
			Definition: toolDef,
			Label: func(args map[string]any) string {
				raw, _ := json.Marshal(args)
				return toolCallLabel(toolDef.Name, string(raw))
			},
			Run: func(ctx context.Context, tc aiToolContext, rawArgs string) toolOutcome {
				return a.executeAITool(ctx, tc.Credential.Username, tc.Generation, toolDef.Name, rawArgs)
			},
		})
	}
}
