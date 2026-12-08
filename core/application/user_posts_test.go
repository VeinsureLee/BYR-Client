package application

import (
	"context"
	"strings"
	"sync/atomic"
	"testing"

	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/VeinsureLee/BYR-Client/core/local"
)

type stepScanForum struct {
	ForumClient
	calls         []string
	sectionCalls  int
	inFlight      int32
	maxConcurrent int32
}

func (f *stepScanForum) Sections(context.Context) (forum.SectionList, error) {
	f.sectionCalls++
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
			{Name: "SparseA", Description: "稀疏甲", PostTodayCount: 90},
			{Name: "EmptyTwo", Description: "空版二", PostTodayCount: 80},
			{Name: "SparseB", Description: "稀疏乙", PostTodayCount: 70},
			{Name: "BurstBoard", Description: "爆发版", PostTodayCount: 60},
			{Name: "TailBoard", Description: "末尾版", PostTodayCount: 50},
		},
	}, nil
}

func (f *stepScanForum) SearchArticles(_ context.Context, s forum.Search) (forum.SearchResults, error) {
	cur := atomic.AddInt32(&f.inFlight, 1)
	if cur > atomic.LoadInt32(&f.maxConcurrent) {
		atomic.StoreInt32(&f.maxConcurrent, cur)
	}
	defer atomic.AddInt32(&f.inFlight, -1)

	f.calls = append(f.calls, s.Board)
	switch s.Board {
	case "SparseA":
		return forum.SearchResults{
			Pagination: forum.Pagination{CurrentPage: 1, TotalPages: 1, TotalItems: 2},
			Articles: forum.List[forum.Article]{
				{ID: "10", GroupID: "10", Title: "甲版一"},
				{ID: "11", GroupID: "11", Title: "甲版二"},
			},
		}, nil
	case "SparseB":
		return forum.SearchResults{
			Pagination: forum.Pagination{CurrentPage: 1, TotalPages: 1, TotalItems: 3},
			Articles: forum.List[forum.Article]{
				{ID: "20", GroupID: "20", Title: "乙版一"},
				{ID: "21", GroupID: "21", Title: "乙版二"},
				{ID: "22", GroupID: "22", Title: "乙版三"},
			},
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
	case "TailBoard":
		return forum.SearchResults{
			Pagination: forum.Pagination{CurrentPage: 1, TotalPages: 1, TotalItems: 1},
			Articles:   forum.List[forum.Article]{{ID: "40", GroupID: "40", Title: "末尾帖"}},
		}, nil
	default:
		return forum.SearchResults{}, nil
	}
}

func TestSearchUserPostsStepSequentialStopsAtFourPosts(t *testing.T) {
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

	// Step 1: scans strictly 1-by-1: EmptyOne (0), SparseA (2), EmptyTwo (0), SparseB (3 -> total 5 >= 4).
	// Must stop immediately without touching BurstBoard or TailBoard!
	step1, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: 0, BoardPage: 1, MinPosts: 4, MaxBoardsPerStep: 10,
	})
	if err != nil {
		t.Fatal(err)
	}
	if !step1.Found || !step1.CompleteBatch || step1.TotalPostsFound != 5 || len(step1.Batches) != 2 {
		t.Fatalf("expected 2 batches totaling 5 posts: %+v", step1)
	}
	if step1.Batches[0].Board != "SparseA" || step1.Batches[1].Board != "SparseB" {
		t.Fatalf("unexpected batch order: %+v", step1.Batches)
	}
	if strings.Join(mock.calls, ",") != "EmptyOne,SparseA,EmptyTwo,SparseB" {
		t.Fatalf("must scan sequentially and stop at >=4 posts, calls=%v", mock.calls)
	}
	if mock.maxConcurrent != 1 {
		t.Fatalf("must stay single-request sequential, maxConcurrent=%d", mock.maxConcurrent)
	}

	// Step 2: BurstBoard alone returns 5 >= 4 posts -> stops immediately before TailBoard!
	step2, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: step1.NextCursor, BoardPage: step1.NextBoardPage, MinPosts: 4, MaxBoardsPerStep: 10,
	})
	if err != nil {
		t.Fatal(err)
	}
	if !step2.Found || !step2.CompleteBatch || len(step2.Batches) != 1 || step2.Batches[0].Board != "BurstBoard" || step2.TotalPostsFound != 5 {
		t.Fatalf("expected BurstBoard alone: %+v", step2)
	}
	if !step2.HasMore || step2.NextCursor != 5 {
		t.Fatalf("expected cursor 5 with TailBoard remaining: %+v", step2)
	}

	// Step 3: TailBoard returns 1 post and finishes all boards (HasMore=false).
	step3, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: step2.NextCursor, BoardPage: step2.NextBoardPage, MinPosts: 4, MaxBoardsPerStep: 10,
	})
	if err != nil {
		t.Fatal(err)
	}
	if !step3.Found || step3.HasMore || step3.Batches[0].Board != "TailBoard" {
		t.Fatalf("unexpected step3: %+v", step3)
	}

	// Refresh=true forces structure reload.
	beforeSections := mock.sectionCalls
	if _, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: 0, BoardPage: 1, MinPosts: 4, Refresh: true,
	}); err != nil {
		t.Fatal(err)
	}
	if mock.sectionCalls <= beforeSections {
		t.Fatalf("expected Refresh=true to reload section structure")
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
