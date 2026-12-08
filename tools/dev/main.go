package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"io"
	"os"
	"os/exec"
	"os/signal"
	"path/filepath"
	"runtime"

	"github.com/VeinsureLee/BYR-Client/tools/internal/buildflow"
)

const usage = `BYR Client development workspace

  go run ./tools/dev check [--scope all|core|desktop|android|tools]
  go run ./tools/dev check android-core
  go run ./tools/dev run desktop
  go run ./tools/dev build desktop [--target windows/amd64] [--installer]
  go run ./tools/dev build android
  go run ./tools/dev e2e android --serial <adb-serial> [--test Class#method] [--skip-build]
  go run ./tools/dev doctor

Desktop output: dist/desktop/<os>-<arch>/{app/,*.zip,manifest.json}
Android packages the Kotlin/Compose application under dist/android/.
e2e android starts the loopback fixture and runs each instrumentation case separately.
check android-core cross-compiles shared library packages; it is not an APK build.
`

func main() {
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt)
	defer stop()
	if err := run(ctx, os.Args[1:]); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}

func run(ctx context.Context, arguments []string) error {
	if len(arguments) == 0 || arguments[0] == "help" || arguments[0] == "--help" || arguments[0] == "-h" {
		fmt.Print(usage)
		return nil
	}
	root, err := buildflow.FindRoot(".")
	if err != nil {
		return err
	}
	engine := buildflow.Engine{Root: root, Run: buildflow.Exec(os.Stdout, os.Stderr), Output: os.Stdout}
	switch arguments[0] {
	case "check":
		if len(arguments) == 2 && arguments[1] == "android-core" {
			path, err := engine.CheckAndroidCore(ctx)
			if err == nil {
				fmt.Printf("Shared Go core compiles for android/arm64. No APK produced.\nReport: %s\n", path)
			}
			return err
		}
		flags := flag.NewFlagSet("check", flag.ContinueOnError)
		scope := flags.String("scope", "all", "all, core, desktop, android or tools")
		if err := flags.Parse(arguments[1:]); err != nil {
			return err
		}
		if flags.NArg() != 0 {
			return errors.New("unexpected check arguments")
		}
		return engine.Check(ctx, *scope)
	case "run":
		if len(arguments) != 2 || arguments[1] != "desktop" {
			return errors.New("usage: run desktop")
		}
		return engine.RunDesktop(ctx)
	case "build":
		if len(arguments) < 2 {
			return errors.New("usage: build desktop|android")
		}
		if arguments[1] == "android" {
			if len(arguments) != 2 {
				return errors.New("unexpected android build arguments")
			}
			path, err := engine.BuildAndroidProduction(ctx)
			if err == nil {
				fmt.Printf("Android application packaged (debug-signed preview): %s\n", path)
			}
			return err
		}
		if arguments[1] != "desktop" {
			return errors.New("unknown build target")
		}
		flags := flag.NewFlagSet("build desktop", flag.ContinueOnError)
		target := flags.String("target", runtime.GOOS+"/"+runtime.GOARCH, "desktop OS/architecture")
		installer := flags.Bool("installer", false, "also build a Windows installer through MyGo")
		if err := flags.Parse(arguments[2:]); err != nil {
			return err
		}
		if flags.NArg() != 0 {
			return errors.New("unexpected desktop build arguments")
		}
		path, err := engine.BuildDesktop(ctx, *target, *installer)
		if err == nil {
			fmt.Printf("Desktop application packaged: %s\n", path)
		}
		return err
	case "doctor":
		if len(arguments) != 1 {
			return errors.New("usage: doctor")
		}
		return doctor(os.Stdout, engine)
	case "e2e":
		if len(arguments) < 2 || arguments[1] != "android" {
			return errors.New("usage: e2e android --serial <adb-serial>")
		}
		return androidE2E(ctx, root, arguments[2:])
	default:
		return fmt.Errorf("unknown command %q\n%s", arguments[0], usage)
	}
}

type repeatedFlag []string

func (r *repeatedFlag) String() string { return fmt.Sprint([]string(*r)) }

func (r *repeatedFlag) Set(value string) error {
	*r = append(*r, value)
	return nil
}

// androidE2E delegates to the fixture, adb and evidence runner. Each test case
// runs in its own instrumentation process and app state.
func androidE2E(ctx context.Context, root string, arguments []string) error {
	flags := flag.NewFlagSet("e2e android", flag.ContinueOnError)
	serial := flags.String("serial", "", "adb serial; never inferred from other devices")
	port := flags.Int("port", 17462, "fixture port")
	skipBuild := flags.Bool("skip-build", false, "reuse existing E2E APKs")
	output := flags.String("output", "", "evidence directory")
	var tests repeatedFlag
	flags.Var(&tests, "test", "Class#method; repeatable")
	if err := flags.Parse(arguments); err != nil {
		return err
	}
	if flags.NArg() != 0 || *serial == "" {
		return errors.New("usage: e2e android --serial <adb-serial> [--test Class#method] [--skip-build]")
	}
	python, err := findPython()
	if err != nil {
		return errors.New("python is required to run the forum fixture")
	}
	command := []string{python, "-I", filepath.Join(root, "tools", "android", "run_e2e.py"), "--serial", *serial,
		"--port", fmt.Sprint(*port)}
	if *skipBuild {
		command = append(command, "--skip-build")
	}
	if *output != "" {
		command = append(command, "--output", *output)
	}
	for _, test := range tests {
		command = append(command, "--test", test)
	}
	process := exec.CommandContext(ctx, command[0], command[1:]...)
	process.Dir, process.Stdout, process.Stderr = root, os.Stdout, os.Stderr
	return process.Run()
}

// findPython skips the Microsoft Store alias, which exists on PATH but exits
// with an error instead of running Python.
func findPython() (string, error) {
	if value := os.Getenv("BYR_PYTHON"); value != "" {
		return value, nil
	}
	for _, name := range []string{"python3", "python", "py"} {
		path, err := exec.LookPath(name)
		if err != nil {
			continue
		}
		probe := exec.Command(path, "--version")
		probe.Stdout, probe.Stderr = io.Discard, io.Discard
		if probe.Run() == nil {
			return path, nil
		}
	}
	return "", errors.New("no working Python interpreter")
}

func doctor(output io.Writer, engine buildflow.Engine) error {
	fmt.Fprintf(output, "Workspace: %s\nGo toolchain: %s\nDesktop: MyGo (apps/desktop/go.mod pins its version)\n", engine.Root, runtime.Version())
	fmt.Fprintln(output, "Android: Kotlin/Compose and Gradle Wrapper (apps/android)")
	sdk := os.Getenv("ANDROID_HOME")
	if sdk == "" {
		sdk = os.Getenv("ANDROID_SDK_ROOT")
	}
	if sdk == "" {
		if adb, err := exec.LookPath("adb"); err == nil {
			candidate := filepath.Dir(filepath.Dir(adb))
			if _, err := os.Stat(filepath.Join(candidate, "platforms", "android-36", "android.jar")); err == nil {
				sdk = candidate
			}
		}
	}
	if sdk == "" {
		fmt.Fprintln(output, "Android SDK: set ANDROID_HOME when evaluating Android UI")
	} else {
		fmt.Fprintf(output, "Android SDK: %s\n", sdk)
		ndks, err := filepath.Glob(filepath.Join(sdk, "ndk", "*"))
		if err != nil {
			fmt.Fprintf(output, "Android NDK scan failed: %v\n", err)
		} else {
			fmt.Fprintf(output, "Android NDK installations found: %d\n", len(ndks))
		}
	}
	for _, tool := range []string{"java", "adb"} {
		path, err := exec.LookPath(tool)
		if err != nil {
			fmt.Fprintf(output, "%s: not on PATH\n", tool)
		} else {
			fmt.Fprintf(output, "%s: %s\n", tool, path)
		}
	}
	fmt.Fprintln(output, "SDK/NDK detection is informational; it does not certify either framework's Android toolchain.")
	return nil
}
