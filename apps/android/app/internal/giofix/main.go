// Command giofix runs a Go command against the patched, pinned Gio module.
// It leaves go.mod, go.sum and the Go module cache untouched.
package main

import (
	"encoding/json"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
)

const gioVersion = "v0.10.3"

func main() {
	if err := run(os.Args[1:]); err != nil {
		fmt.Fprintln(os.Stderr, "Android Gio IME patch:", err)
		os.Exit(1)
	}
}

func run(args []string) error {
	if len(args) == 0 {
		return fmt.Errorf("usage: go run ./internal/giofix <go command> [args...]")
	}
	out, err := exec.Command("go", "mod", "download", "-json", "gioui.org").Output()
	if err != nil {
		return fmt.Errorf("download Gio: %w\n%s", err, out)
	}
	var gio struct{ Dir, Version string }
	if err := json.Unmarshal(out, &gio); err != nil {
		return err
	}
	if gio.Version != gioVersion || gio.Dir == "" {
		return fmt.Errorf("patch requires gioui.org %s, got %s; review the upstream IME implementation", gioVersion, gio.Version)
	}

	tmp, err := os.MkdirTemp("", "byr-gio-ime-")
	if err != nil {
		return err
	}
	defer os.RemoveAll(tmp)
	patched := filepath.Join(tmp, "gio")
	if err := os.CopyFS(patched, os.DirFS(gio.Dir)); err != nil {
		return err
	}
	patch, err := filepath.Abs("internal/giofix/ime.patch")
	if err != nil {
		return err
	}
	apply := exec.Command("git", "apply", "--no-index", patch)
	apply.Dir = patched
	if out, err := apply.CombinedOutput(); err != nil {
		return fmt.Errorf("apply %s: %w\n%s", patch, err, out)
	}

	mod := filepath.Join(tmp, "android.mod")
	for src, dst := range map[string]string{"go.mod": mod, "go.sum": filepath.Join(tmp, "android.sum")} {
		data, err := os.ReadFile(src)
		if err != nil {
			return err
		}
		if err := os.WriteFile(dst, data, 0600); err != nil {
			return err
		}
	}
	edit := exec.Command("go", "mod", "edit", "-modfile="+mod, "-replace=gioui.org="+filepath.ToSlash(patched))
	if out, err := edit.CombinedOutput(); err != nil {
		return fmt.Errorf("replace Gio: %w\n%s", err, out)
	}
	if args[0] == "tool" {
		appDir := filepath.Join(tmp, "app")
		if err := os.CopyFS(appDir, os.DirFS(".")); err != nil {
			return err
		}
		coreDir, err := filepath.Abs("../../../core")
		if err != nil {
			return err
		}
		edit := exec.Command("go", "mod", "edit", "-replace=gioui.org="+filepath.ToSlash(patched), "-replace=github.com/VeinsureLee/BYR-Client/core="+filepath.ToSlash(coreDir))
		edit.Dir = appDir
		if out, err := edit.CombinedOutput(); err != nil {
			return fmt.Errorf("prepare Android module: %w\n%s", err, out)
		}
		cmd := exec.Command("go", args...)
		cmd.Dir = appDir
		cmd.Stdout, cmd.Stderr, cmd.Stdin = os.Stdout, os.Stderr, os.Stdin
		cmd.Env = append(os.Environ(), "GO111MODULE=on", "GOWORK=off")
		return cmd.Run()
	}
	cmd := exec.Command("go", args...)
	cmd.Stdout, cmd.Stderr, cmd.Stdin = os.Stdout, os.Stderr, os.Stdin
	// gogio invokes Go itself; those commands also need the patched module.
	// Quote the whole flag (cmd/go's GOFLAGS parser does not unescape quotes).
	modFlag := "-modfile=" + filepath.ToSlash(mod)
	if strings.ContainsAny(modFlag, " \t") {
		modFlag = `"` + modFlag + `"`
	}
	cmd.Env = append(os.Environ(), "GO111MODULE=on", "GOFLAGS="+strings.TrimSpace(os.Getenv("GOFLAGS")+" "+modFlag))
	return cmd.Run()
}
