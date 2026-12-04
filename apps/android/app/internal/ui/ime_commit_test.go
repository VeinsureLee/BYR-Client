package ui

import (
	"testing"
	"unicode/utf8"

	"gioui.org/io/key"
	"gioui.org/widget"
)

func TestAndroidIMECommitSelectionRoundTrip(t *testing.T) {
	for _, field := range []string{"search", "password", "mail-title"} {
		t.Run(field, func(t *testing.T) {
			server := newInteractionServer(t)
			a := interactionApp(t, server.server.URL)
			defer a.Close()

			var editor *widget.Editor
			switch field {
			case "search":
				a.stack = []Route{{Page: PageSearch, Number: 1}}
				a.setSearchMode("all")
				editor = &a.searchEdit
			case "password":
				a.stack = []Route{{Page: PageLogin}}
				editor = &a.password
			case "mail-title":
				a.stack = []Route{{Page: PageMessages, Sub: "mail", Name: "contacts"}}
				a.openMailCompose("", "", "", "send")
				editor = &a.mailEditor.titleEditor
			}
			f := newSubmitFixture(t, a)
			f.focus(editor)
			for _, runeValue := range "Test" {
				lastRange := f.router.EditorState().Selection.Range
				previousLen := utf8.RuneCountInString(editor.Text())
				cursor := lastRange.Start + 1
				f.queue(
					key.EditEvent{Range: lastRange, Text: string(runeValue)},
					key.SnippetEvent{Start: 0, End: previousLen + 1},
					key.CompositionEvent{Start: lastRange.Start, End: cursor},
					key.SelectionEvent{Start: cursor, End: cursor},
					key.CompositionEvent{Start: -1, End: -1},
				)
				editorStart, editorEnd := editor.Selection()
				t.Logf("edit=%c range=%v editorSelection=%d..%d routerSelection=%v value=%q",
					runeValue, lastRange, editorStart, editorEnd, f.router.EditorState().Selection.Range, editor.Text())
			}
			if got := editor.Text(); got != "Test" {
				t.Errorf("commit round-trip = %q, want %q", got, "Test")
			}
		})
	}
}

func TestAndroidSearchIMEComposition(t *testing.T) {
	server := newInteractionServer(t)
	a := interactionApp(t, server.server.URL)
	defer a.Close()
	a.stack = []Route{{Page: PageSearch, Number: 1}}
	a.setSearchMode("all")
	f := newSubmitFixture(t, a)
	f.focus(&a.searchEdit)
	for _, text := range []string{"T", "Te", "Tes", "Test"} {
		if text == "Te" {
			f.insets.Bottom = 280
		}
		if text == "Test" {
			f.insets.Bottom = 0
		}
		end := utf8.RuneCountInString(text)
		oldEnd := end - 1
		f.queue(
			key.EditEvent{Range: key.Range{Start: 0, End: oldEnd}, Text: text},
			key.SnippetEvent{Start: 0, End: end},
			key.CompositionEvent{Start: 0, End: end},
			key.SelectionEvent{Start: end, End: end},
		)
		state := f.router.EditorState()
		if got := a.searchEdit.Text(); got != text || state.Selection.Range != (key.Range{Start: end, End: end}) || state.Snippet.Text != text || !f.gtx.Focused(&a.searchEdit) {
			t.Fatalf("composition %q: editor=%q selection=%v snippet=%q", text, got, state.Selection.Range, state.Snippet.Text)
		}
	}
	f.queue(key.CompositionEvent{Start: -1, End: -1})
	if a.busy || len(server.find("GET", "/open/search/article.json")) != 0 {
		t.Fatal("composition submitted a search")
	}
}
