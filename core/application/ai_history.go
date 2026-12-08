package application

import (
	"context"
	"errors"
	"sort"
	"strings"
)

// ListAIConversations lists account-scoped historical conversations, optionally
// filtered by keyword against conversation title and message content.
func (a *App) ListAIConversations(ctx context.Context, keyword string) ([]AIConversationSummary, error) {
	return runBound(a, ctx, func(requestCtx context.Context, credential Credential) ([]AIConversationSummary, error) {
		if a.aiHistory == nil {
			return nil, nil
		}
		summaries, err := a.aiHistory.List(requestCtx, credential.Username)
		if err != nil {
			return nil, err
		}
		q := strings.ToLower(strings.TrimSpace(keyword))
		if q == "" {
			sortSummaries(summaries)
			return summaries, nil
		}
		matched := make([]AIConversationSummary, 0, len(summaries))
		for _, item := range summaries {
			if strings.Contains(strings.ToLower(item.Title), q) || strings.Contains(strings.ToLower(item.Preview), q) {
				matched = append(matched, item)
				continue
			}
			conv, loadErr := a.aiHistory.Load(requestCtx, credential.Username, item.ID)
			if loadErr != nil {
				continue
			}
			if conversationMatchesKeyword(conv, q) {
				matched = append(matched, item)
			}
		}
		sortSummaries(matched)
		return matched, nil
	})
}

func conversationMatchesKeyword(conv AIConversation, q string) bool {
	if strings.Contains(strings.ToLower(conv.Title), q) {
		return true
	}
	for _, msg := range conv.Messages {
		if strings.Contains(strings.ToLower(msg.Content), q) {
			return true
		}
		if msg.Quote != nil {
			if strings.Contains(strings.ToLower(msg.Quote.ThreadTitle), q) ||
				strings.Contains(strings.ToLower(msg.Quote.Content), q) ||
				strings.Contains(strings.ToLower(msg.Quote.Author), q) ||
				strings.Contains(strings.ToLower(msg.Quote.UserID), q) {
				return true
			}
		}
	}
	return false
}

func sortSummaries(items []AIConversationSummary) {
	sort.SliceStable(items, func(i, j int) bool {
		if items[i].UpdatedAt != items[j].UpdatedAt {
			return items[i].UpdatedAt > items[j].UpdatedAt
		}
		return items[i].ID > items[j].ID
	})
}

// LoadAIConversation loads one full conversation for the current account.
func (a *App) LoadAIConversation(ctx context.Context, id string) (AIConversation, error) {
	id = strings.TrimSpace(id)
	if id == "" {
		return AIConversation{}, errors.New("对话标识不能为空")
	}
	return runBound(a, ctx, func(requestCtx context.Context, credential Credential) (AIConversation, error) {
		if a.aiHistory == nil {
			return AIConversation{}, errors.New("未启用对话历史存储")
		}
		return a.aiHistory.Load(requestCtx, credential.Username, id)
	})
}

// DeleteAIConversation removes one historical conversation for the current account.
func (a *App) DeleteAIConversation(ctx context.Context, id string) error {
	id = strings.TrimSpace(id)
	if id == "" {
		return errors.New("对话标识不能为空")
	}
	_, err := runBound(a, ctx, func(requestCtx context.Context, credential Credential) (struct{}, error) {
		if a.aiHistory == nil {
			return struct{}{}, nil
		}
		return struct{}{}, a.aiHistory.Delete(requestCtx, credential.Username, id)
	})
	return err
}

// ClearAIConversations deletes all historical conversations for the current account
// only when the confirmed session generation still matches.
func (a *App) ClearAIConversations(ctx context.Context, generation uint64) error {
	requestCtx, credential, currentGen, err := a.bindSession(ctx)
	if err != nil {
		return err
	}
	if generation != 0 && generation != currentGen {
		return ErrStaleSession
	}
	if a.aiHistory == nil {
		return nil
	}
	if err := a.aiHistory.Clear(requestCtx, credential.Username); err != nil {
		return err
	}
	return a.ensureSessionCurrent(requestCtx, credential, currentGen)
}
