package application

import (
	"context"
	"strings"
	"sync"
	"testing"

	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/VeinsureLee/BYR-Client/core/local"
)

type stepScanForum struct {
	ForumClient
	mu           sync.Mutex
	calls        []string
	sectionCalls int
}

func (f *stepScanForum) Sections(context.Context) (forum.SectionList, error) {
	f.mu.Lock()
	f.sectionCalls++
	f.mu.Unlock()
	return forum.SectionList{
		Sections: forum.List[forum.Section]{{Name: "0", Description: "主分区"}},
	}, nil
}

func (f *stepScanForum) Section(_ context.Context, _ string) (forum.Section, error) {
	return forum.Section{
		Name:        "0",
		Description: "主分区",
		Boards: forum.List[forum.Board]{
			{Name: "EmptyOne", Description: "空版一", PostTodayCount: 100},
			{Name: "EmptyTwo", Description: "空版二", PostTodayCount: 90},
			{Name: "HitBoardA", Description: "命中版甲", PostTodayCount: 80},
			{Name: "EmptyThree", Description: "空版三", PostTodayCount: 70},
			{Name: "BurstBoard", Description: "爆发版", PostTodayCount: 60},
			{Name: "HitBoardB", Description: "命中版乙", PostTodayCount: 50},
		},
	}, nil
}

func (f *stepScanForum) SearchArticles(_ context.Context, s forum.Search) (forum.SearchResults, error) {
	f.mu.Lock()
	f.calls = append(f.calls, s.Board)
	f.mu.Unlock()
	switch s.Board {
	case "HitBoardA":
		if s.Page.Number == 1 {
			return forum.SearchResults{
				Pagination: forum.Pagination{CurrentPage: 1, TotalPages: 2, TotalItems: 2},
				Articles:   forum.List[forum.Article]{{ID: "10", GroupID: "10", Title: "甲版第一页"}},
			}, nil
		}
		return forum.SearchResults{
			Pagination: forum.Pagination{CurrentPage: 2, TotalPages: 2, TotalItems: 2},
			Articles:   forum.List[forum.Article]{{ID: "11", GroupID: "11", Title: "甲版第二页"}},
		}, nil
	case "BurstBoard":
		return forum.SearchResults{
			Pagination: forum.Pagination{CurrentPage: 1, TotalPages: 1, TotalItems: 5},
			Articles: forum.List[forum.Article]{
				{ID: "31", GroupID: "31", Title: "爆发一"},
				{ID: "32", GroupID: "32", Title: "爆发二"},
				{ID: "33", GroupID: "33", Title: "爆发三"},
				{ID: "34", GroupID: "34", Title: "爆发四"},
				{ID: "35", GroupID: "35", Title: "爆发五"},
			},
		}, nil
	case "HitBoardB":
		return forum.SearchResults{
			Pagination: forum.Pagination{CurrentPage: 1, TotalPages: 1, TotalItems: 1},
			Articles:   forum.List[forum.Article]{{ID: "20", GroupID: "20", Title: "乙版帖子"}},
		}, nil
	default:
		return forum.SearchResults{}, nil
	}
}

func TestSearchUserPostsStepFourBoardParallelAndBurstCap(t *testing.T) {
	store, err := local.Open(context.Background(), nil)
	if err != nil {
		t.Fatal(err)
	}
	mock := &stepScanForum{}
	app, err := New(Options{
		Local:        store,
		ForumFactory: func(TokenSource, func() bool) (ForumClient, error) { return mock, nil },
	})
	if err != nil {
		t.Fatal(err)
	}
	app.mu.Lock()
	app.session = Credential{Username: "reader", Token: "tok"}
	app.generation = 1
	app.mu.Unlock()

	// Step 1 scans the first 4 boards [EmptyOne, EmptyTwo, HitBoardA, EmptyThree] in parallel,
	// returns HitBoardA page 1, and pauses at HitBoardA page 2 without touching BurstBoard yet.
	step1, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: 0, BoardPage: 1, BatchSize: 4, MaxBoardsPerStep: 16,
	})
	if err != nil {
		t.Fatal(err)
	}
	if !step1.Found || len(step1.Batches) != 1 || step1.Board != "HitBoardA" || step1.Articles[0].Title != "甲版第一页" {
		t.Fatalf("unexpected step1: %+v", step1)
	}
	if step1.NextCursor != 2 || step1.NextBoardPage != 2 || !step1.HasMore {
		t.Fatalf("expected step1 to advance to HitBoardA page 2: %+v", step1)
	}

	// Step 2 continues HitBoardA page 2, then advances to index 3 (EmptyThree).
	step2, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: step1.NextCursor, BoardPage: step1.NextBoardPage, BatchSize: 4, MaxBoardsPerStep: 16,
	})
	if err != nil {
		t.Fatal(err)
	}
	if !step2.Found || step2.Board != "HitBoardA" || step2.Articles[0].Title != "甲版第二页" || step2.NextCursor != 3 || step2.NextBoardPage != 1 {
		t.Fatalf("unexpected step2: %+v", step2)
	}

	// Step 3 scans [EmptyThree, BurstBoard, HitBoardB]. BurstBoard yields 5 >= 4 posts,
	// so step 3 stops right after BurstBoard (nextCursor = 5) instead of also dumping HitBoardB!
	step3, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: step2.NextCursor, BoardPage: step2.NextBoardPage, BatchSize: 4, MaxBoardsPerStep: 16,
	})
	if err != nil {
		t.Fatal(err)
	}
	if !step3.Found || len(step3.Batches) != 1 || step3.Board != "BurstBoard" || len(step3.Articles) != 5 {
		t.Fatalf("expected BurstBoard alone due to >=4 cap, got: %+v", step3)
	}
	if step3.NextCursor != 5 || !step3.HasMore {
		t.Fatalf("expected nextCursor=5 hasMore=true, got: %+v", step3)
	}

	// Step 4 fetches remaining HitBoardB and terminates cleanly.
	step4, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: step3.NextCursor, BoardPage: step3.NextBoardPage, BatchSize: 4, MaxBoardsPerStep: 16,
	})
	if err != nil {
		t.Fatal(err)
	}
	if !step4.Found || step4.Board != "HitBoardB" || step4.HasMore {
		t.Fatalf("unexpected step4: %+v", step4)
	}

	// Refresh=true forces structure reload.
	beforeSections := mock.sectionCalls
	if _, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: 0, BoardPage: 1, BatchSize: 4, Refresh: true,
	}); err != nil {
		t.Fatal(err)
	}
	if mock.sectionCalls <= beforeSections {
		t.Fatalf("expected Refresh=true to reload section structure (before=%d after=%d)", beforeSections, mock.sectionCalls)
	}

	if _, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{Author: "IWhisper123"}); err == nil {
		t.Fatal("expected anonymous user to be rejected")
	}
}

func TestFormatQuotedUserMessageSupportsUserProfile(t *testing.T) {
	text := formatQuotedUserMessage("帮我分析这个用户", &AIQuote{
		Kind:    "user",
		UserID:  "alice",
		Author:  "爱丽丝",
		Content: "等级：大牛\n发帖数：120\n积分：5000",
	})
	if !strings.Contains(text, "【引用论坛用户资料】") || !strings.Contains(text, "爱丽丝 (ID: alice)") || !strings.Contains(text, "发帖数：120") {
		t.Fatalf("unexpected formatted user quote: %s", text)
	}
}
