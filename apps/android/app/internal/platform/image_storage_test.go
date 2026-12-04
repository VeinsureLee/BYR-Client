package platform

import (
	"bytes"
	"context"
	"errors"
	"io"
	"os"
	"path/filepath"
	"testing"
)

func TestStageMediaPreservesOriginalBytesInPrivateCache(t *testing.T) {
	dir := t.TempDir()
	original := []byte("GIF89a\x00unmodified\xff")
	path, err := stageMedia(context.Background(), dir, func(w io.Writer) error {
		_, err := io.Copy(w, bytes.NewReader(original))
		return err
	})
	if err != nil {
		t.Fatal(err)
	}
	if filepath.Dir(path) != dir {
		t.Fatalf("staged outside cache: %s", path)
	}
	if got, err := os.ReadFile(path); err != nil || !bytes.Equal(got, original) {
		t.Fatalf("staged = %q, %v", got, err)
	}
	// Removal also checks that the staging file was closed on Windows.
	if err := os.Remove(path); err != nil {
		t.Fatal(err)
	}
}

func TestStageMediaRemovesFailedOrCancelledPartialFile(t *testing.T) {
	for _, name := range []string{"empty", "size", "cancel", "write failure"} {
		t.Run(name, func(t *testing.T) {
			dir := t.TempDir()
			ctx, cancel := context.WithCancel(context.Background())
			defer cancel()
			writeFailure := errors.New("injected write failure")
			want := map[string]error{"empty": errEmptyMedia, "size": ErrMediaTooLarge, "cancel": context.Canceled, "write failure": writeFailure}[name]
			path, err := stageMedia(ctx, dir, func(w io.Writer) error {
				if name == "empty" {
					return nil
				}
				if _, err := io.WriteString(w, "partial"); err != nil {
					return err
				}
				switch name {
				case "size":
					_, err := w.Write(make([]byte, maxMediaBytes))
					return err
				case "cancel":
					cancel()
					return nil
				default:
					return writeFailure
				}
			})
			if path != "" || !errors.Is(err, want) {
				t.Fatalf("stage = %q, %v; want %v", path, err, want)
			}
			if entries, err := os.ReadDir(dir); err != nil || len(entries) != 0 {
				t.Fatalf("unremoved staging files: %v, %v", entries, err)
			}
		})
	}
}
