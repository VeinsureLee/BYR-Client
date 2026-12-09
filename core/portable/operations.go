package portable

import (
	"context"
	"errors"

	"github.com/VeinsureLee/BYR-Client/core/appearance"
	"github.com/VeinsureLee/BYR-Client/core/application"
	"github.com/VeinsureLee/BYR-Client/core/content"
	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/VeinsureLee/BYR-Client/core/local"
)

type arguments struct {
	Username   string
	Password   string
	Remember   bool
	Generation uint64
	Name       string
	Board      string
	ID         string
	Page       int
	Size       int
	Directory  string
	Keyword    string
	Author     string
	Favorite   bool
	Collected  bool
	Article    forum.Article
	Choice     string
	Item       string
	Score      int
	Path       string
	Contact    string
	Box        string
	To         string
	Title      string
	Content    string
	Target     string
	Index      string
	Identity   string
	Beta       bool
	EditID     string
	ReplyID    string
	Post       forum.Post
	Draft      local.Draft
	local.PreferencePatch
	Body        string
	Text        string
	Attachments    []forum.Attachment
	Kind           any
	Dark           bool
	Provider       string
	APIKey         string
	ClearKey       bool
	Model          string
	BaseURL        string
	SetActive      bool
	Enabled        *bool
	Engine         string
	ConversationID string
	Question         string
	WebSearch        *bool
	Quote            *application.AIQuote
	Cursor           int
	BoardPage        int
	MinPosts         int
	MaxBoardsPerStep int
	Refresh          bool
	Category         string
	MemoryID         string
	AIPreferences    application.AIUserPreferences
}

func (b *Bridge) dispatch(ctx context.Context, operation string, p arguments, session application.SessionInfo) (any, error) {
	app := b.app
	page := forum.Page{Number: p.Page, Size: p.Size}
	kind, _ := p.Kind.(string)
	switch operation {
	case "SessionInfo":
		return session, nil
	case "Restore":
		err := app.Restore(ctx)
		return app.SessionInfo(), err
	case "Login":
		err := app.Login(ctx, p.Username, p.Password, p.Remember)
		return app.SessionInfo(), err
	case "Logout":
		err := app.Logout(ctx)
		return app.SessionInfo(), err
	case "CheckWebLogin":
		return app.CheckWebLogin(ctx, p.Username, p.Password)
	case "SavedAccounts":
		return app.SavedAccounts(ctx)
	case "SwitchAccount":
		err := app.SwitchAccount(ctx, p.Username)
		return app.SessionInfo(), err
	case "ForgetAccount":
		err := app.ForgetAccount(ctx, p.Username)
		return app.SessionInfo(), err
	case "LoadSections":
		return app.LoadSections(ctx)
	case "LoadSection":
		return app.LoadSection(ctx, p.Name)
	case "LoadSectionTree":
		return app.LoadSectionTree(ctx, p.Name)
	case "LoadBoard":
		return app.LoadBoard(ctx, p.Name, page)
	case "LoadAllBoards":
		return app.LoadAllBoards(ctx)
	case "SearchBoards":
		return app.SearchBoards(ctx, p.Keyword)
	case "LoadTopTen":
		return app.LoadTopTen(ctx)
	case "LoadRecommendations":
		return app.LoadRecommendations(ctx)
	case "LoadTimeline":
		return app.LoadTimeline(ctx, page)
	case "LoadFavorites":
		return app.LoadFavorites(ctx, p.Directory)
	case "LoadFavoriteBoards":
		favorite, boards, err := app.LoadFavoriteBoards(ctx, p.Directory)
		return map[string]any{"favorite": favorite, "boards": boards}, err
	case "SetFavorite":
		return app.SetFavorite(ctx, p.Board, p.Directory, p.Favorite)
	case "LoadCollection":
		return app.LoadCollection(ctx, p.ID, page)
	case "RememberCollection":
		app.RememberCollection(p.Board, p.ID)
		return nil, nil
	case "SetCollected":
		return app.SetCollected(ctx, p.Board, p.ID, p.Collected)
	case "Search":
		return app.Search(ctx, application.SearchRequest{
			Keyword: p.Keyword, Author: p.Author, Board: p.Board, Page: p.Page, Size: p.Size,
		})
	case "ReadThread":
		return b.readThread(ctx, p.Board, p.ID, page, session.Generation)
	case "ReadArticle":
		return app.ReadArticle(ctx, p.Board, p.ID)
	case "DeleteArticle":
		return app.DeleteArticle(ctx, p.Board, p.ID)
	case "ThreadURL":
		return app.ThreadURL(p.Board, p.ID), nil
	case "React":
		reaction, ok := p.Kind.(float64)
		if !ok || (reaction != 0 && reaction != 1) {
			return nil, errInvalidRequest
		}
		return app.React(ctx, p.Board, p.Article, application.ReactionKind(reaction))
	case "LoadVote":
		return app.LoadVote(ctx, p.ID)
	case "SubmitVote":
		return app.SubmitVote(ctx, p.ID, p.Choice)
	case "LoadBet":
		return app.LoadBet(ctx, p.ID)
	case "SubmitBet":
		return app.SubmitBet(ctx, p.ID, p.Item, p.Score)
	case "LoadAttachments":
		return app.LoadAttachments(ctx, p.Board, p.ID)
	case "UploadAttachment":
		return b.upload(ctx, p)
	case "DeleteAttachment":
		return app.DeleteAttachment(ctx, p.Board, p.ID)
	case "LoadDraft":
		draft, found, err := app.LoadDraft(ctx, session, local.DraftKey(p.Board, p.ReplyID, p.EditID))
		return map[string]any{"draft": draft, "found": found}, err
	case "SaveDraft":
		return nil, app.SaveDraft(ctx, session, local.DraftKey(p.Board, p.ReplyID, p.EditID), p.Draft)
	case "DeleteDraft":
		return nil, app.DeleteDraft(ctx, session, local.DraftKey(p.Board, p.ReplyID, p.EditID))
	case "Publish":
		published, err := app.Publish(ctx, p.Post, p.EditID)
		result := map[string]any{"article": published.Article, "localError": ""}
		if published.LocalError != nil {
			result["localError"] = "已发布，但本地草稿清理失败"
		}
		return result, err
	case "RecentHistory":
		return app.RecentHistory(), nil
	case "ClearHistory":
		return nil, app.ClearHistory(ctx, p.Generation)
	case "Contacts":
		return app.Contacts(ctx)
	case "Conversation":
		return app.Conversation(ctx, p.Contact)
	case "LoadMailbox":
		return app.LoadMailbox(ctx, p.Box, page)
	case "ReadMail":
		return app.ReadMail(ctx, p.Box, p.ID)
	case "SendMail":
		return app.SendMail(ctx, p.To, p.Title, p.Content)
	case "ReplyMail":
		return app.ReplyMail(ctx, p.Box, p.ID, p.Title, p.Content)
	case "ForwardMail":
		return app.ForwardMail(ctx, p.Box, p.ID, p.Target)
	case "DeleteMail":
		return app.DeleteMail(ctx, p.Box, p.ID)
	case "LoadRefers":
		return app.LoadRefers(ctx, kind, page)
	case "MarkReferRead":
		return app.MarkReferRead(ctx, kind, p.Index)
	case "MarkAllRefersRead":
		return app.MarkAllRefersRead(ctx, kind)
	case "Self":
		return app.Self(ctx)
	case "LookupUser":
		return app.LookupUser(ctx, p.Identity)
	case "LoadBlacklist":
		return app.LoadBlacklist(ctx, p.Page)
	case "AddBlacklist":
		return app.AddBlacklist(ctx, p.Username)
	case "RemoveBlacklist":
		return app.RemoveBlacklist(ctx, p.Username)
	case "Preferences":
		return app.Preferences(), nil
	case "UpdatePreferences":
		err := app.UpdatePreferences(ctx, p.PreferencePatch)
		return app.Preferences(), err
	case "Palette":
		return appearance.Resolve(appearance.Scheme(app.Preferences().ColorScheme), p.Dark), nil
	case "Version":
		return app.Version(ctx, p.Beta)
	case "ParseContent", "PlainContent":
		body := p.Body
		if body == "" {
			body = p.Text
		}
		parts := content.Parse(body, p.Attachments)
		if operation == "PlainContent" {
			return content.PlainParts(parts), nil
		}
		return parts, nil
	case "AISettings":
		return app.AISettings(ctx)
	case "SaveAIProvider":
		return app.SaveAIProvider(ctx, application.SaveAIProviderRequest{
			Provider:  p.Provider,
			APIKey:    p.APIKey,
			ClearKey:  p.ClearKey,
			Model:     p.Model,
			BaseURL:   p.BaseURL,
			SetActive: p.SetActive,
		})
	case "SelectAIProvider":
		return app.SelectAIProvider(ctx, p.Provider)
	case "SaveAISearchConfig":
		return app.SaveAISearchConfig(ctx, application.SaveAISearchConfigRequest{
			Enabled:  p.Enabled,
			Engine:   p.Engine,
			APIKey:   p.APIKey,
			ClearKey: p.ClearKey,
		})
	case "ListAIModels":
		return app.ListAIModels(ctx, p.Provider, p.APIKey, p.BaseURL)
	case "TestAIConnection":
		return app.TestAIConnection(ctx, p.Provider, p.APIKey, p.BaseURL, p.Model)
	case "ListAIConversations":
		return app.ListAIConversations(ctx, p.Keyword)
	case "LoadAIConversation":
		return app.LoadAIConversation(ctx, p.ConversationID)
	case "DeleteAIConversation":
		return nil, app.DeleteAIConversation(ctx, p.ConversationID)
	case "ClearAIConversations":
		return nil, app.ClearAIConversations(ctx, p.Generation)
	case "AIMemory":
		return app.AIMemory(ctx)
	case "SaveAIPreferences":
		return app.SaveAIPreferences(ctx, p.AIPreferences)
	case "AddAIMemory":
		return app.AddAIMemory(ctx, p.Category, p.Content, "manual")
	case "DeleteAIMemory":
		return app.DeleteAIMemory(ctx, p.MemoryID)
	case "ClearAIMemory":
		return app.ClearAIMemory(ctx, p.Generation)
	case "SearchUserPostsStep":
		return app.SearchUserPostsStep(ctx, application.UserPostsStepRequest{
			Author:           p.Author,
			Cursor:           p.Cursor,
			BoardPage:        p.BoardPage,
			MinPosts:         p.MinPosts,
			MaxBoardsPerStep: p.MaxBoardsPerStep,
			PageSize:         p.Size,
			Refresh:          p.Refresh,
		})
	default:
		return nil, errInvalidRequest
	}
}

func (b *Bridge) readThread(ctx context.Context, board, id string, page forum.Page, generation uint64) (any, error) {
	history := b.app.HistoryReadToken()
	if history.Generation != generation {
		return nil, application.ErrStaleSession
	}
	detail, err := b.app.ReadThread(ctx, board, id, page)
	if err != nil {
		return nil, err
	}
	result := struct {
		application.ThreadDetail
		HistoryWarning string `json:",omitempty"`
	}{ThreadDetail: detail}
	err = b.app.RecordThreadVisit(ctx, history, detail.CanonicalBoard, id, detail.Thread.Title)
	if err != nil && !errors.Is(err, context.Canceled) && !errors.Is(err, application.ErrStaleSession) {
		result.HistoryWarning = "本次阅读历史保存失败"
	}
	return result, nil
}
