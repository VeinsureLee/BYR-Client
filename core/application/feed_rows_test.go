package application

import (
	"testing"

	"github.com/VeinsureLee/BYR-Client/core/forum"
)

func TestSplitTrailingCountStripsTopTenSuffix(t *testing.T) {
	for _, tc := range []struct {
		in, title string
		n         int
	}{
		{"标题(56)", "标题", 56},
		{"标题 （123）", "标题", 123},
		{"Re: 价格(2024)年", "Re: 价格(2024)年", 0},
		{"(5)", "(5)", 0},
		{"没有数字", "没有数字", 0},
	} {
		title, n := splitTrailingCount(tc.in)
		if title != tc.title || n != tc.n {
			t.Errorf("%q -> %q,%d want %q,%d", tc.in, title, n, tc.title, tc.n)
		}
	}
}

func TestFillReplyCountsUsesIDCountOnlyWhenReplyCountMissing(t *testing.T) {
	articles := []forum.Article{
		{IDCount: 5},
		{ReplyCount: 7, IDCount: 9},
		{IDCount: 1},
	}
	fillReplyCounts(articles)
	if articles[0].ReplyCount != 4 || articles[1].ReplyCount != 7 || articles[2].ReplyCount != 0 {
		t.Fatalf("%+v", articles)
	}
}
