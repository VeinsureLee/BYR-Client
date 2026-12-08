package application

import (
	"context"
	"errors"
	"sort"
	"strings"

	"github.com/VeinsureLee/BYR-Client/core/forum"
)

// UserPostsStepRequest scans one user's historical posts sequentially (one
// board at a time, concurrency 1) so profile screens stay gentle on the forum.
// Scanning accumulates hits across boards until at least MinPosts (default 4)
// have been collected, or returns a checkpoint after MaxBoardsPerStep boards.
type UserPostsStepRequest struct {
	Author           string `json:"author"`
	Cursor           int    `json:"cursor"`
	BoardPage        int    `json:"boardPage"`
	MinPosts         int    `json:"minPosts"`
	MaxBoardsPerStep int    `json:"maxBoardsPerStep"`
	PageSize         int    `json:"pageSize"`
	Refresh          bool   `json:"refresh"`
}

// UserPostsBoardBatch holds one board page of matching historical posts.
type UserPostsBoardBatch struct {
	Board            string          `json:"board"`
	BoardDescription string          `json:"boardDescription"`
	BoardPage        int             `json:"boardPage"`
	BoardTotalPages  int             `json:"boardTotalPages"`
	Articles         []forum.Article `json:"articles"`
}

// UserPostsStepResult returns one or more non-empty board batches found during
// this sequential step, along with the exact cursor for resuming on scroll.
type UserPostsStepResult struct {
	Found            bool                  `json:"found"`
	CompleteBatch    bool                  `json:"completeBatch"`
	TotalPostsFound  int                   `json:"totalPostsFound"`
	Batches          []UserPostsBoardBatch `json:"batches,omitempty"`
	Board            string                `json:"board,omitempty"`
	BoardDescription string                `json:"boardDescription,omitempty"`
	BoardPage        int                   `json:"boardPage,omitempty"`
	BoardTotalPages  int                   `json:"boardTotalPages,omitempty"`
	Articles         []forum.Article       `json:"articles,omitempty"`
	NextCursor       int                   `json:"nextCursor"`
	NextBoardPage    int                   `json:"nextBoardPage"`
	ScannedBoards    int                   `json:"scannedBoards"`
	TotalBoards      int                   `json:"totalBoards"`
	LastCheckedBoard string                `json:"lastCheckedBoard,omitempty"`
	HasMore          bool                  `json:"hasMore"`
	SkippedErrors    int                   `json:"skippedErrors,omitempty"`
}

// SearchUserPostsStep searches one author's historical posts strictly one board
// at a time (no parallel fan-out). Empty boards are skipped automatically up to
// MaxBoardsPerStep; once accumulated posts reach >= MinPosts (default 4) —
// whether from a single board or summed across multiple boards — scanning stops
// immediately and returns the collected batches.
func (a *App) SearchUserPostsStep(ctx context.Context, req UserPostsStepRequest) (UserPostsStepResult, error) {
	author := strings.TrimSpace(req.Author)
	if author == "" {
		return UserPostsStepResult{}, errors.New("用户 ID 不能为空")
	}
	if strings.HasPrefix(author, "IWhisper") {
		return UserPostsStepResult{}, errors.New("匿名用户无公开历史发帖")
	}
	minPosts := req.MinPosts
	if minPosts <= 0 {
		minPosts = 4
	}
	if minPosts > 20 {
		minPosts = 20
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

	snap, err := a.loadStructure(requestCtx, generation, req.Refresh)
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
			CompleteBatch: true,
			NextCursor:    total,
			NextBoardPage: 1,
			ScannedBoards: total,
			TotalBoards:   total,
			HasMore:       false,
		}, nil
	}

	var collected []UserPostsBoardBatch
	totalFound := 0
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
		checkedThisStep++
		if searchErr != nil {
			if errors.Is(searchErr, context.Canceled) || errors.Is(searchErr, context.DeadlineExceeded) || errors.Is(searchErr, forum.ErrUnauthenticated) {
				return UserPostsStepResult{}, searchErr
			}
			skippedErrors++
			idx++
			page = 1
			continue
		}

		if len(res.Articles) > 0 {
			batch := buildUserPostsBoardBatch(brd, page, res)
			if len(batch.Articles) > 0 {
				collected = append(collected, batch)
				totalFound += len(batch.Articles)
			}
			if page < batch.BoardTotalPages {
				page++
			} else {
				idx++
				page = 1
			}
			if totalFound >= minPosts {
				break
			}
			continue
		}

		// Empty board: skip and advance to the next board sequentially.
		idx++
		page = 1
	}

	if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
		return UserPostsStepResult{}, sessionErr
	}

	scanned := idx
	hasMore := idx < total
	complete := totalFound >= minPosts || !hasMore

	if len(collected) > 0 {
		first := collected[0]
		return UserPostsStepResult{
			Found:            true,
			CompleteBatch:    complete,
			TotalPostsFound:  totalFound,
			Batches:          collected,
			Board:            first.Board,
			BoardDescription: first.BoardDescription,
			BoardPage:        first.BoardPage,
			BoardTotalPages:  first.BoardTotalPages,
			Articles:         first.Articles,
			NextCursor:       idx,
			NextBoardPage:    page,
			ScannedBoards:    scanned,
			TotalBoards:      total,
			LastCheckedBoard: lastChecked,
			HasMore:          hasMore,
			SkippedErrors:    skippedErrors,
		}, nil
	}
	return UserPostsStepResult{
		Found:            false,
		CompleteBatch:    complete,
		TotalPostsFound:  0,
		NextCursor:       idx,
		NextBoardPage:    page,
		ScannedBoards:    scanned,
		TotalBoards:      total,
		LastCheckedBoard: lastChecked,
		HasMore:          hasMore,
		SkippedErrors:    skippedErrors,
	}, nil
}

func buildUserPostsBoardBatch(brd forum.Board, page int, res forum.SearchResults) UserPostsBoardBatch {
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
	return UserPostsBoardBatch{
		Board:            brd.Name,
		BoardDescription: boardDisplayName(brd),
		BoardPage:        page,
		BoardTotalPages:  totalPages,
		Articles:         articles,
	}
}

func orderBoardsForUserScan(boards []boardWithSection) []boardWithSection {
	out := append([]boardWithSection(nil), boards...)
	sort.SliceStable(out, func(i, j int) bool {
		bi, bj := out[i].Board, out[j].Board
		if bi.PostTodayCount != bj.PostTodayCount {
			return bi.PostTodayCount > bj.PostTodayCount
		}
		if bi.ThreadsTodayCount != bj.ThreadsTodayCount {
			return bi.ThreadsTodayCount > bj.ThreadsTodayCount
		}
		if bi.PostAllCount != bj.PostAllCount {
			return bi.PostAllCount > bj.PostAllCount
		}
		return strings.ToLower(bi.Name) < strings.ToLower(bj.Name)
	})
	return out
}
