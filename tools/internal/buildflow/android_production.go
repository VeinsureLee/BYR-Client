package buildflow

import (
	"archive/zip"
	"context"
	"errors"
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strconv"
	"strings"
	"time"
)

func (e Engine) runAndroidGradle(ctx context.Context, env map[string]string, tasks ...string) error {
	if env == nil {
		env = make(map[string]string)
	}
	if os.Getenv("ANDROID_HOME") == "" {
		sdk := os.Getenv("ANDROID_SDK_ROOT")
		if sdk == "" {
			if adb, err := exec.LookPath("adb"); err == nil {
				candidate := filepath.Dir(filepath.Dir(adb))
				if fileExists(filepath.Join(candidate, "platforms", "android-36", "android.jar")) {
					sdk = candidate
				}
			}
		}
		if sdk != "" {
			env["ANDROID_HOME"] = sdk
		}
	}
	directory := filepath.Join(e.Root, "apps", "android")
	if runtime.GOOS == "windows" {
		return e.Run(ctx, directory, env, "cmd.exe",
			append([]string{"/d", "/c", filepath.Join(directory, "gradlew.bat")}, tasks...)...)
	}
	return e.Run(ctx, directory, env, "sh", append([]string{filepath.Join(directory, "gradlew")}, tasks...)...)
}

func (e Engine) BuildAndroidProduction(ctx context.Context) (string, error) {
	version, code, err := androidReleaseVersion()
	if err != nil {
		return "", err
	}
	env := map[string]string{"BYR_ANDROID_VERSION": version, "BYR_ANDROID_VERSION_CODE": strconv.Itoa(code)}
	if err := e.runAndroidGradle(ctx, env, ":app:assembleForumDebug"); err != nil {
		return "", err
	}
	build, err := outputDirectory(e.Root, "build")
	if err != nil {
		return "", err
	}
	apk := filepath.Join(build, "android", "gradle", "app", "outputs", "apk", "forum", "debug", "app-forum-debug.apk")
	if err := requireInside(build, apk); err != nil {
		return "", err
	}
	if err := verifyAndroidAPK(apk); err != nil {
		return "", err
	}
	dist, err := outputDirectory(e.Root, "dist")
	if err != nil {
		return "", err
	}
	prepared, err := os.MkdirTemp(dist, ".android-")
	if err != nil {
		return "", err
	}
	defer removeGenerated(dist, prepared)

	const artifact = "BYR-Client-android-arm64.apk"
	copied := filepath.Join(prepared, artifact)
	if err := copyAndroidAPK(apk, copied); err != nil {
		return "", err
	}
	digest, err := fileSHA256(copied)
	if err != nil {
		return "", err
	}
	license, err := os.ReadFile(filepath.Join(e.Root, "core", "resources", "fonts", "LICENSE"))
	if err != nil {
		return "", err
	}
	if err := os.WriteFile(filepath.Join(prepared, "FONT-LICENSE.txt"), license, 0644); err != nil {
		return "", err
	}
	if err := writeJSON(filepath.Join(prepared, "manifest.json"), map[string]any{
		"name": "BYR Client", "version": version, "versionCode": code,
		"target": "android/arm64", "framework": "kotlin-compose", "stage": "android-preview",
		"production": true, "deviceTested": false, "signing": "debug",
		"minSdk": 24, "targetSdk": 36, "applicationId": "cn.byr.bbs.byrclient",
		"artifact": artifact, "sha256": digest, "packagedAt": time.Now().UTC().Format(time.RFC3339),
	}); err != nil {
		return "", err
	}
	destination := filepath.Join(dist, "android")
	if err := publish(dist, prepared, destination); err != nil {
		return "", err
	}
	return destination, nil
}

func verifyAndroidAPK(path string) error {
	archive, err := zip.OpenReader(path)
	if err != nil {
		return fmt.Errorf("read Gradle APK: %w", err)
	}
	defer archive.Close()
	for _, required := range []string{"AndroidManifest.xml", "classes.dex", "lib/arm64-v8a/libgojni.so"} {
		file, err := archive.Open(required)
		if err != nil {
			return fmt.Errorf("APK is missing %s: %w", required, err)
		}
		info, statErr := file.Stat()
		closeErr := file.Close()
		if err := errors.Join(statErr, closeErr); err != nil {
			return err
		}
		if info.Size() == 0 {
			return fmt.Errorf("APK entry %s is empty", required)
		}
	}
	return nil
}

func copyAndroidAPK(source, destination string) error {
	input, err := os.Open(source)
	if err != nil {
		return err
	}
	defer input.Close()
	output, err := os.OpenFile(destination, os.O_CREATE|os.O_WRONLY|os.O_EXCL, 0644)
	if err != nil {
		return err
	}
	_, copyErr := io.Copy(output, input)
	return errors.Join(copyErr, output.Close())
}

const (
	defaultAndroidVersion     = "0.6.3"
	defaultAndroidVersionCode = 60300
)

func androidReleaseVersion() (string, int, error) {
	version := strings.TrimSpace(os.Getenv("BYR_ANDROID_VERSION"))
	if version == "" {
		version = defaultAndroidVersion
	}
	versionCode := defaultAndroidVersionCode
	if raw := strings.TrimSpace(os.Getenv("BYR_ANDROID_VERSION_CODE")); raw != "" {
		parsed, err := strconv.Atoi(raw)
		if err != nil || parsed <= 0 {
			return "", 0, fmt.Errorf("invalid BYR_ANDROID_VERSION_CODE %q", raw)
		}
		versionCode = parsed
	}
	return version, versionCode, nil
}
