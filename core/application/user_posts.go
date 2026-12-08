package application

import (
	"context"
	"errors"
	"sort"
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/forum"
)

// UserPostsStepRequest scans one user's historical posts incrementally,
// board-by-board, so profile screens never hammer every board at once.
type UserPostsStepRequest struct {
	Author           string `json:"author"`
	Cursor           int    `json:"cursor"`
	BoardPage        int    `json:"boardPage"`
	MaxBoardsPerStep int    `json:"maxBoardsPerStep"`
	PageSize         int    `json:"pageSize"`
}

// UserPostsStepResult returns either the first board that yielded posts for
// this author, or a progress checkpoint after checking up to MaxBoardsPerStep
// empty boards so the caller can show live progress and keep scanning.
type UserPostsStepResult struct {
	Found            bool            `json:"found"`
	Board            string          `json:"board,omitempty"`
	BoardDescription string          `json:"boardDescription,omitempty"`
	BoardPage        int             `json:"boardPage,omitempty"`
	BoardTotalPages  int             `json:"boardTotalPages,omitempty"`
	Articles         []forum.Article `json:"articles,omitempty"`
	NextCursor       int             `json:"nextCursor"`
	NextBoardPage    int             `json:"nextBoardPage"`
	ScannedBoards    int             `json:"scannedBoards"`
	TotalBoards      int             `json:"totalBoards"`
	LastCheckedBoard string          `json:"lastCheckedBoard,omitempty"`
	HasMore          bool            `json:"hasMore"`
	SkippedErrors    int             `json:"skippedErrors,omitempty"`
}

// SearchUserPostsStep searches one author's historical posts sequentially one
// board at a time. Empty boards are skipped automatically up to
// MaxBoardsPerStep; the moment a board yields posts, scanning stops immediately
// and returns that board's batch so scrolling down triggers the next board.
func (a *App) SearchUserPostsStep(ctx context.Context, req UserPostsStepRequest) (UserPostsStepResult, error) {
	author := strings.TrimSpace(req.Author)
	if author == "" {
		return UserPostsStepResult{}, errors.New("用户 ID 不能为空")
	}
	if strings.HasPrefix(author, "IWhisper") {
		return UserPostsStepResult{}, errors.New("匿名用户无公开历史发帖")
	}
	maxBoards := req.MaxBoardsPerStep
	if maxBoards <= 0 {
		maxBoards = 10
	}
	if maxBoards > 25 {
		maxBoards = 25
	}
	pageSize := req.PageSize
	if pageSize <= 0 {
		pageSize = 20
	}
	if pageSize > 30 {
		pageSize = 30
	}

	requestCtx, credential, generation, err := a.bindSession(ctx)
	if err != nil {
		return UserPostsStepResult{}, err
	}

	snap, err := a.loadStructure(requestCtx, generation, false)
	if err != nil {
		if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
			return UserPostsStepResult{}, sessionErr
		}
		return UserPostsStepResult{}, err
	}
	ordered := orderBoardsForUserScan(snap.boards)
	total := len(ordered)
	idx := req.Cursor
	if idx < 0 {
		idx = 0
	}
	page := req.BoardPage
	if page < 1 {
		page = 1
	}
	if idx >= total {
		return UserPostsStepResult{
			Found:         false,
			NextCursor:    total,
			NextBoardPage: 1,
			ScannedBoards: total,
			TotalBoards:   total,
			HasMore:       false,
		}, nil
	}

	checkedThisStep := 0
	skippedErrors := 0
	lastChecked := ""

	for idx < total && checkedThisStep < maxBoards {
		if err := requestCtx.Err(); err != nil {
			return UserPostsStepResult{}, err
		}
		if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
			return UserPostsStepResult{}, sessionErr
		}

		brd := ordered[idx].Board
		lastChecked = boardDisplayName(brd)
		res, searchErr := a.forum.SearchArticles(requestCtx, forum.Search{
			Board:  brd.Name,
			Author: author,
			Page:   forum.Page{Number: page, Size: pageSize},
		})
		if searchErr != nil {
			if errors.Is(searchErr, context.Canceled) || errors.Is(searchErr, context.DeadlineExceeded) {
				return UserPostsStepResult{}, searchErr
			}
			if errors.Is(searchErr, forum.ErrUnauthenticated) {
				return UserPostsStepResult{}, searchErr
			}
			skippedErrors++
			idx++
			page = 1
			checkedThisStep++
			continue
		}

		if len(res.Articles) > 0 {
			articles := make([]forum.Article, 0, len(res.Articles))
			seen := make(map[string]bool, len(res.Articles))
			for _, art := range res.Articles {
				if art.Board == "" {
					art.Board = brd.Name
				}
				if art.BoardDescription == "" {
					art.BoardDescription = boardDisplayName(brd)
				}
				id := threadIDOf(art)
				key := art.Board + "\x00" + id
				if id != "" && seen[key] {
					continue
				}
				if id != "" {
					seen[key] = true
				}
				articles = append(articles, art)
			}
			totalPages := int(res.Pagination.TotalPages)
			if totalPages < page {
				totalPages = page
			}
			nextCursor := idx + 1
			nextPage := 1
			scanned := idx + 1
			if page < totalPages {
				nextCursor = idx
				nextPage = page + 1
				scanned = idx
			}
			if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
				return UserPostsStepResult{}, sessionErr
			}
			return UserPostsStepResult{
				Found:            true,
				Board:            brd.Name,
				BoardDescription: boardDisplayName(brd),
				BoardPage:        page,
				BoardTotalPages:  totalPages,
				Articles:         articles,
				NextCursor:       nextCursor,
				NextBoardPage:    nextPage,
				ScannedBoards:    scanned,
				TotalBoards:      total,
				LastCheckedBoard: lastChecked,
				HasMore:          nextCursor < total,
				SkippedErrors:    skippedErrors,
			}, nil
		}

		// Empty board: skip immediately and continue to the next board.
		idx++
		page = 1
		checkedThisStep++
	}

	if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
		return UserPostsStepResult{}, sessionErr
	}
	return UserPostsStepResult{
		Found:            false,
		NextCursor:       idx,
		NextBoardPage:    1,
		ScannedBoards:    idx,
		TotalBoards:      total,
		LastCheckedBoard: lastChecked,
		HasMore:          idx < total,
		SkippedErrors:    skippedErrors,
	}, nil
}

// orderBoardsForUserScan prioritizes active boards so historical posts are
// discovered quickly while staying deterministic across cursor steps.
func orderBoardsForUserScan(boards []boardWithSection) []boardWithSection {
	out := append([]boardWithSection(nil), boards...)
	sort.SliceStable(out, func(i, j int) bool {
		a, b := out[i].Board, out[j].Board
		if a.PostTodayCount != b.PostTodayCount {
			return a.PostTodayCount > b.PostTodayCount
		}
		if a.UserOnlineCount != b.UserOnlineCount {
			return a.UserOnlineCount > b.UserOnlineCount
		}
		if a.PostAllCount != b.PostAllCount {
			return a.PostAllCount > b.PostAllCount
		}
		return false
	})
	return out
}
