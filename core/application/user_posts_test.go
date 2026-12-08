package application

import (
	"context"
	"strings"
	"testing"

	"github.com/VeinsureLee/BYR-Client/core/forum"
	"github.com/VeinsureLee/BYR-Client/core/local"
)

type stepScanForum struct {
	ForumClient
	calls []string
}

func (f *stepScanForum) Sections(context.Context) (forum.SectionList, error) {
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
			{Name: "HitBoardB", Description: "命中版乙", PostTodayCount: 60},
		},
	}, nil
}

func (f *stepScanForum) SearchArticles(_ context.Context, s forum.Search) (forum.SearchResults, error) {
	f.calls = append(f.calls, s.Board)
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
	case "HitBoardB":
		return forum.SearchResults{
			Pagination: forum.Pagination{CurrentPage: 1, TotalPages: 1, TotalItems: 1},
			Articles:   forum.List[forum.Article]{{ID: "20", GroupID: "20", Title: "乙版帖子"}},
		}, nil
	default:
		return forum.SearchResults{}, nil
	}
}

func TestSearchUserPostsStepSkipsEmptyBoardsAndStopsAtFirstHit(t *testing.T) {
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

	// Step 1: skips EmptyOne & EmptyTwo, stops immediately at HitBoardA page 1 (never touches EmptyThree or HitBoardB!).
	step1, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: 0, BoardPage: 1, MaxBoardsPerStep: 10,
	})
	if err != nil {
		t.Fatal(err)
	}
	if !step1.Found || step1.Board != "HitBoardA" || len(step1.Articles) != 1 || step1.Articles[0].Title != "甲版第一页" {
		t.Fatalf("unexpected step1: %+v", step1)
	}
	if step1.NextCursor != 2 || step1.NextBoardPage != 2 || !step1.HasMore {
		t.Fatalf("expected step1 to advance to HitBoardA page 2: %+v", step1)
	}
	if strings.Join(mock.calls, ",") != "EmptyOne,EmptyTwo,HitBoardA" {
		t.Fatalf("should stop immediately upon hitting HitBoardA, calls=%v", mock.calls)
	}

	// Step 2: fetches HitBoardA page 2, then advances cursor to EmptyThree (index 3).
	step2, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: step1.NextCursor, BoardPage: step1.NextBoardPage, MaxBoardsPerStep: 10,
	})
	if err != nil {
		t.Fatal(err)
	}
	if !step2.Found || step2.Board != "HitBoardA" || step2.Articles[0].Title != "甲版第二页" || step2.NextCursor != 3 || step2.NextBoardPage != 1 {
		t.Fatalf("unexpected step2: %+v", step2)
	}

	// Step 3: skips EmptyThree, hits HitBoardB, marks HasMore=false.
	step3, err := app.SearchUserPostsStep(context.Background(), UserPostsStepRequest{
		Author: "alice", Cursor: step2.NextCursor, BoardPage: step2.NextBoardPage, MaxBoardsPerStep: 10,
	})
	if err != nil {
		t.Fatal(err)
	}
	if !step3.Found || step3.Board != "HitBoardB" || step3.Articles[0].Title != "乙版帖子" || step3.HasMore {
		t.Fatalf("unexpected step3: %+v", step3)
	}

	// Anonymous user rejected cleanly.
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
