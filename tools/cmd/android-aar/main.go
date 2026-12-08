// Command android-aar builds the portable Go package as a pinned Android AAR.
package main

import (
	"archive/zip"
	"bytes"
	"debug/elf"
	"errors"
	"flag"
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
)

const (
	mobileVersion = "v0.0.0-20261202152028-1141fba19917"
	coreModule    = "github.com/VeinsureLee/BYR-Client/core"
	ndkVersion    = "28.2.13676358"
)

func main() {
	output := flag.String("o", "", "destination AAR")
	flag.Parse()
	if err := build(*output); err != nil {
		fmt.Fprintln(os.Stderr, "Android Go bindings:", err)
		os.Exit(1)
	}
}

func build(output string) error {
	if output == "" || filepath.Ext(output) != ".aar" {
		return errors.New("provide -o path/to/portable.aar")
	}
	output, err := filepath.Abs(output)
	if err != nil {
		return err
	}
	root, err := os.Getwd()
	if err != nil {
		return err
	}
	coreDirectory := filepath.Join(root, "core")
	if _, err := os.Stat(filepath.Join(coreDirectory, "portable", "bridge.go")); err != nil {
		return errors.New("run android-aar from the repository root")
	}
	sdk := os.Getenv("ANDROID_HOME")
	if sdk == "" {
		sdk = os.Getenv("ANDROID_SDK_ROOT")
	}
	if sdk == "" {
		return errors.New("set ANDROID_HOME to the Android SDK")
	}
	ndk := filepath.Join(sdk, "ndk", ndkVersion)
	if _, err := os.Stat(filepath.Join(ndk, "source.properties")); err != nil {
		return fmt.Errorf("install Android NDK %s in the configured SDK", ndkVersion)
	}
	buildDirectory := filepath.Join(root, "build")
	if err := os.MkdirAll(buildDirectory, 0755); err != nil {
		return err
	}
	work, err := os.MkdirTemp(buildDirectory, "go-bind-*")
	if err != nil {
		return err
	}
	defer os.RemoveAll(work)
	bin := filepath.Join(work, "bin")
	if err := os.Mkdir(bin, 0755); err != nil {
		return err
	}
	goBin := filepath.Join(runtime.GOROOT(), "bin")
	path := bin + string(os.PathListSeparator) + goBin + string(os.PathListSeparator) + os.Getenv("PATH")
	if jdk := os.Getenv("JAVA_HOME"); jdk != "" {
		path = filepath.Join(jdk, "bin") + string(os.PathListSeparator) + path
	}
	env := append(os.Environ(),
		"GOWORK=off", "GOTOOLCHAIN=local", "GOFLAGS=", "GOBIN="+bin, "PATH="+path,
		"GOOS="+runtime.GOOS, "GOARCH="+runtime.GOARCH, "ANDROID_HOME="+sdk, "ANDROID_NDK_HOME="+ndk,
	)
	suffix := ""
	if runtime.GOOS == "windows" {
		suffix = ".exe"
	}
	goTool := filepath.Join(goBin, "go"+suffix)
	run := func(tool string, args ...string) error {
		cmd := exec.Command(tool, args...)
		cmd.Dir, cmd.Env = work, env
		cmd.Stdout, cmd.Stderr = os.Stdout, os.Stderr
		return cmd.Run()
	}
	if err := run(goTool, "install", "golang.org/x/mobile/cmd/gomobile@"+mobileVersion, "golang.org/x/mobile/cmd/gobind@"+mobileVersion); err != nil {
		return fmt.Errorf("install pinned Go binding tools: %w", err)
	}
	if err := run(goTool, "mod", "init", "byr-build-bindings"); err != nil {
		return err
	}
	if err := run(goTool, "mod", "edit", "-require="+coreModule+"@v0.0.0", "-replace="+coreModule+"="+coreDirectory,
		"-require=golang.org/x/mobile@"+mobileVersion); err != nil {
		return err
	}
	if err := run(goTool, "mod", "download", "all"); err != nil {
		return err
	}
	temporary := filepath.Join(work, "portable.aar")
	if err := run(filepath.Join(bin, "gomobile"+suffix), "bind", "-target=android/arm64,android/amd64", "-androidapi=24",
		"-trimpath", "-o", temporary, coreModule+"/portable"); err != nil {
		return fmt.Errorf("compile Go bindings: %w", err)
	}
	if err := validate(temporary); err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(output), 0755); err != nil {
		return err
	}
	return os.Rename(temporary, output)
}

func validate(path string) error {
	archive, err := zip.OpenReader(path)
	if err != nil {
		return err
	}
	defer archive.Close()
	classes, err := archive.Open("classes.jar")
	if err != nil {
		return fmt.Errorf("AAR is missing classes.jar: %w", err)
	}
	classes.Close()
	for abi, machine := range map[string]elf.Machine{"arm64-v8a": elf.EM_AARCH64, "x86_64": elf.EM_X86_64} {
		name := "jni/" + abi + "/libgojni.so"
		entry, err := archive.Open(name)
		if err != nil {
			return fmt.Errorf("AAR is missing %s: %w", name, err)
		}
		data, readErr := io.ReadAll(entry)
		entry.Close()
		if readErr != nil {
			return readErr
		}
		library, err := elf.NewFile(bytes.NewReader(data))
		if err != nil {
			return fmt.Errorf("AAR contains an invalid %s library: %w", abi, err)
		}
		if library.Machine != machine {
			return fmt.Errorf("AAR contains the wrong architecture for %s: %s", abi, library.Machine)
		}
		loadCount := 0
		for _, segment := range library.Progs {
			if segment.Type == elf.PT_LOAD {
				if segment.Align < 16*1024 {
					return fmt.Errorf("%s library has a load segment aligned to less than 16 KB", abi)
				}
				loadCount++
			}
		}
		if loadCount == 0 {
			return fmt.Errorf("%s library has no load segments", abi)
		}
	}
	return nil
}
