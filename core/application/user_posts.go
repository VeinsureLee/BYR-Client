package application

import (
	"context"
	"errors"
	"sort"
	"strings"
	"sync"

	"github.com/VeinsureLee/BYR-Client/core/forum"
)

// UserPostsStepRequest scans one user's historical posts incrementally in small
// parallel board windows (default 4 boards at a time) so profile screens load
// quickly without hammering every board at once.
type UserPostsStepRequest struct {
	Author           string `json:"author"`
	Cursor           int    `json:"cursor"`
	BoardPage        int    `json:"boardPage"`
	BatchSize        int    `json:"batchSize"`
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

// UserPostsStepResult returns one or more non-empty board batches found in the
// current parallel window, or a progress checkpoint after skipping up to
// MaxBoardsPerStep empty boards.
type UserPostsStepResult struct {
	Found            bool                  `json:"found"`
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

// SearchUserPostsStep searches one author's historical posts in parallel windows
// of BatchSize (default 4) boards. Empty windows are skipped automatically up to
// MaxBoardsPerStep. Within a window, if a single board bursts out >= BatchSize
// posts (or cumulative posts reach >= BatchSize) or has additional pages, the
// step stops there so the UI is never flooded with dozens of posts at once.
func (a *App) SearchUserPostsStep(ctx context.Context, req UserPostsStepRequest) (UserPostsStepResult, error) {
	author := strings.TrimSpace(req.Author)
	if author == "" {
		return UserPostsStepResult{}, errors.New("用户 ID 不能为空")
	}
	if strings.HasPrefix(author, "IWhisper") {
		return UserPostsStepResult{}, errors.New("匿名用户无公开历史发帖")
	}
	batchSize := req.BatchSize
	if batchSize <= 0 {
		batchSize = 4
	}
	if batchSize > 8 {
		batchSize = 8
	}
	maxBoards := req.MaxBoardsPerStep
	if maxBoards <= 0 {
		maxBoards = 16
	}
	if maxBoards > 32 {
		maxBoards = 32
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

	// Continuation page (> 1) of a multi-page board runs alone first.
	if page > 1 {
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
			if errors.Is(searchErr, context.Canceled) || errors.Is(searchErr, context.DeadlineExceeded) || errors.Is(searchErr, forum.ErrUnauthenticated) {
				return UserPostsStepResult{}, searchErr
			}
			skippedErrors++
			idx++
			page = 1
			checkedThisStep++
		} else if len(res.Articles) > 0 {
			batch := buildUserPostsBoardBatch(brd, page, res)
			nextCursor := idx + 1
			nextPage := 1
			scanned := idx + 1
			if page < batch.BoardTotalPages {
				nextCursor = idx
				nextPage = page + 1
				scanned = idx
			}
			if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
				return UserPostsStepResult{}, sessionErr
			}
			return buildUserPostsStepResult([]UserPostsBoardBatch{batch}, nextCursor, nextPage, scanned, total, lastChecked, skippedErrors), nil
		} else {
			idx++
			page = 1
			checkedThisStep++
		}
	}

	type probeOutcome struct {
		board forum.Board
		res   forum.SearchResults
		err   error
	}

	for idx < total && checkedThisStep < maxBoards {
		if err := requestCtx.Err(); err != nil {
			return UserPostsStepResult{}, err
		}
		if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
			return UserPostsStepResult{}, sessionErr
		}

		remainingBudget := maxBoards - checkedThisStep
		windowLen := min(batchSize, min(total-idx, remainingBudget))
		if windowLen <= 0 {
			break
		}
		outcomes := make([]probeOutcome, windowLen)
		var wg sync.WaitGroup
		for k := 0; k < windowLen; k++ {
			brd := ordered[idx+k].Board
			wg.Add(1)
			go func(slot int, b forum.Board) {
				defer wg.Done()
				res, searchErr := a.forum.SearchArticles(requestCtx, forum.Search{
					Board:  b.Name,
					Author: author,
					Page:   forum.Page{Number: 1, Size: pageSize},
				})
				outcomes[slot] = probeOutcome{board: b, res: res, err: searchErr}
			}(k, brd)
		}
		wg.Wait()

		for _, out := range outcomes {
			if out.err != nil && (errors.Is(out.err, context.Canceled) || errors.Is(out.err, context.DeadlineExceeded) || errors.Is(out.err, forum.ErrUnauthenticated)) {
				return UserPostsStepResult{}, out.err
			}
		}

		var collected []UserPostsBoardBatch
		totalArticles := 0
		nextCursor := idx + windowLen
		nextPage := 1
		scanned := idx + windowLen

		for k, out := range outcomes {
			lastChecked = boardDisplayName(out.board)
			if out.err != nil {
				skippedErrors++
				continue
			}
			if len(out.res.Articles) == 0 {
				continue
			}
			batch := buildUserPostsBoardBatch(out.board, 1, out.res)
			if len(batch.Articles) == 0 {
				continue
			}
			collected = append(collected, batch)
			totalArticles += len(batch.Articles)
			if batch.BoardTotalPages > 1 {
				nextCursor = idx + k
				nextPage = 2
				scanned = idx + k
				break
			}
			// Compare burst post count against batchSize (4): if a single board
			// (or accumulated window hits) already yields >= 4 posts, stop here
			// rather than dumping dozens of posts at once.
			if totalArticles >= batchSize {
				nextCursor = idx + k + 1
				nextPage = 1
				scanned = idx + k + 1
				break
			}
		}

		if len(collected) > 0 {
			if sessionErr := a.ensureSessionCurrent(requestCtx, credential, generation); sessionErr != nil {
				return UserPostsStepResult{}, sessionErr
			}
			return buildUserPostsStepResult(collected, nextCursor, nextPage, scanned, total, lastChecked, skippedErrors), nil
		}

		idx += windowLen
		checkedThisStep += windowLen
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

func buildUserPostsStepResult(
	batches []UserPostsBoardBatch,
	nextCursor, nextPage, scanned, total int,
	lastChecked string,
	skippedErrors int,
) UserPostsStepResult {
	first := batches[0]
	return UserPostsStepResult{
		Found:            true,
		Batches:          batches,
		Board:            first.Board,
		BoardDescription: first.BoardDescription,
		BoardPage:        first.BoardPage,
		BoardTotalPages:  first.BoardTotalPages,
		Articles:         first.Articles,
		NextCursor:       nextCursor,
		NextBoardPage:    nextPage,
		ScannedBoards:    scanned,
		TotalBoards:      total,
		LastCheckedBoard: lastChecked,
		HasMore:          nextCursor < total,
		SkippedErrors:    skippedErrors,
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
