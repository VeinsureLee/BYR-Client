package ui

import (
	"testing"

	"gioui.org/io/key"
	"gioui.org/widget"
)

func TestPrivateMessageIMEComposition(t *testing.T) {
	server := newInteractionServer(t)
	a := interactionApp(t, server.server.URL)
	defer a.Close()
	a.stack = []Route{{Page: PageMessages, Sub: "mail", Name: "contacts"}}
	a.openMailCompose("bob", "", "", "send")
	f := newSubmitFixture(t, a)
	f.insets.Bottom = 240

	for _, field := range []struct {
		name   string
		editor *widget.Editor
	}{
		{"title", &a.mailEditor.titleEditor},
		{"body", &a.mailEditor.contentEditor},
		{"recipient", &a.mailEditor.toEditor},
	} {
		t.Run(field.name, func(t *testing.T) {
			editor := field.editor
			editor.SetText("😀尾")
			editor.SetCaret(1, 1)
			f.focus(editor)
			if !f.gtx.Focused(editor) {
				t.Fatal("mail field is not focused")
			}
			// GioView converts the Android UTF-16 positions to rune positions.
			// Each preedit replaces the previous one, not just appending a key.
			assert := func(text string, start, end int, composing bool) {
				t.Helper()
				state := f.router.EditorState()
				if editor.Text() != text || state.Snippet.Text != text || state.Selection.Range != (key.Range{Start: start, End: end}) {
					t.Fatalf("editor %q, IME snippet %q, selection %v; want %q / %d:%d", editor.Text(), state.Snippet.Text, state.Selection.Range, text, start, end)
				}
				if state.Selection.CompositionBounds.Empty() == composing {
					t.Fatalf("composition bounds %v, active=%t", state.Selection.CompositionBounds, composing)
				}
			}
			for _, step := range []struct {
				preedit string
				oldEnd  int
				newEnd  int
			}{
				{"T", 1, 2}, {"Te", 2, 3}, {"Tes", 3, 4}, {"Test", 4, 5},
			} {
				f.queue(
					key.EditEvent{Range: key.Range{Start: 1, End: step.oldEnd}, Text: step.preedit},
					key.SnippetEvent{Start: 0, End: step.newEnd + 1},
					key.CompositionEvent{Start: 1, End: step.newEnd},
					key.SelectionEvent{Start: step.newEnd, End: step.newEnd},
				)
				assert("😀"+step.preedit+"尾", step.newEnd, step.newEnd, true)
			}
			f.queue(
				key.EditEvent{Range: key.Range{Start: 4, End: 5}},
				key.SnippetEvent{Start: 0, End: 5},
				key.CompositionEvent{Start: 1, End: 4},
			)
			assert("😀Tes尾", 4, 4, true)
			f.queue(
				key.EditEvent{Range: key.Range{Start: 1, End: 4}, Text: "Tester "},
				key.SnippetEvent{Start: 0, End: 9},
				key.SelectionEvent{Start: 8, End: 8},
				key.CompositionEvent{Start: -1, End: -1},
			)
			assert("😀Tester 尾", 8, 8, false)
			f.queue(key.SelectionEvent{Start: 7, End: 1})
			assert("😀Tester 尾", 7, 1, false)

			// Mail is sent only by its button. Enter inserts a line break in
			// the body and the native single-line space in title/recipient.
			f.queue(key.SelectionEvent{Start: 9, End: 9}, key.Event{Name: key.NameEnter, State: key.Press})
			separator := " "
			if !editor.SingleLine {
				separator = "\n"
			}
			if got, want := editor.Text(), "😀Tester 尾"+separator; got != want {
				t.Fatalf("Enter in %s = %q, want %q", field.name, got, want)
			}
		})
	}
	if a.busy || len(server.find("POST", "/open/mail/send.json")) != 0 {
		t.Fatal("IME editing or Enter sent the message")
	}
}
