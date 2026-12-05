package buildflow

import (
	"archive/zip"
	"context"
	"encoding/json"
	"os"
	"path/filepath"
	"testing"
)

func TestComposeProductionBuildPackagesStableAPK(t *testing.T) {
	root := fixture(t)
	t.Setenv("BYR_ANDROID_VERSION", "0.6.3")
	t.Setenv("BYR_ANDROID_VERSION_CODE", "60300")
	engine := Engine{Root: root, Run: func(ctx context.Context, directory string, env map[string]string, name string, args ...string) error {
		if directory != filepath.Join(root, "apps", "android") ||
			env["BYR_ANDROID_VERSION_CODE"] != "60300" || args[len(args)-1] != ":app:assembleForumDebug" {
			t.Fatalf("unexpected Android build: %s %s %v", name, directory, args)
		}
		artifact := filepath.Join(root, "build", "android", "gradle", "app", "outputs", "apk", "forum", "debug", "app-forum-debug.apk")
		writeFixture(t, artifact, "")
		file, err := os.Create(artifact)
		if err != nil {
			return err
		}
		archive := zip.NewWriter(file)
		for _, path := range []string{"AndroidManifest.xml", "lib/arm64-v8a/libgojni.so", "classes.dex"} {
			writer, err := archive.Create(path)
			if err != nil {
				t.Fatal(err)
			}
			if _, err := writer.Write([]byte("fixture")); err != nil {
				t.Fatal(err)
			}
		}
		if err := archive.Close(); err != nil {
			return err
		}
		return file.Close()
	}}
	output, err := engine.BuildAndroidProduction(context.Background())
	if err != nil {
		t.Fatal(err)
	}
	if output != filepath.Join(root, "dist", "android") {
		t.Fatal(output)
	}
	data, err := os.ReadFile(filepath.Join(output, "manifest.json"))
	if err != nil {
		t.Fatal(err)
	}
	var manifest map[string]any
	if err := json.Unmarshal(data, &manifest); err != nil {
		t.Fatal(err)
	}
	if manifest["production"] != true || manifest["deviceTested"] != false || manifest["framework"] != "kotlin-compose" {
		t.Fatalf("unexpected manifest: %s", data)
	}
	if manifest["version"] != "0.6.3" || manifest["versionCode"] != float64(60300) {
		t.Fatalf("manifest version drifted from the app: %s", data)
	}
	apk := filepath.Join(output, "BYR-Client-android-arm64.apk")
	if sum, err := fileSHA256(apk); err != nil || sum != manifest["sha256"] {
		t.Fatalf("APK digest mismatch: %s %v", sum, err)
	}
}

func TestAndroidReleaseVersionDefaults(t *testing.T) {
	t.Setenv("BYR_ANDROID_VERSION", "")
	t.Setenv("BYR_ANDROID_VERSION_CODE", "")
	version, code, err := androidReleaseVersion()
	if err != nil {
		t.Fatal(err)
	}
	if version != defaultAndroidVersion || code != defaultAndroidVersionCode {
		t.Fatalf("version = %q code = %d", version, code)
	}
}

func TestAndroidReleaseVersionFromEnvironment(t *testing.T) {
	t.Setenv("BYR_ANDROID_VERSION", "0.5.0")
	t.Setenv("BYR_ANDROID_VERSION_CODE", "500")
	version, code, err := androidReleaseVersion()
	if err != nil {
		t.Fatal(err)
	}
	if version != "0.5.0" || code != 500 {
		t.Fatalf("version = %q code = %d", version, code)
	}
}

func TestAndroidReleaseVersionRejectsInvalidCode(t *testing.T) {
	t.Setenv("BYR_ANDROID_VERSION", "0.5.0")
	t.Setenv("BYR_ANDROID_VERSION_CODE", "release")
	if _, _, err := androidReleaseVersion(); err == nil {
		t.Fatal("invalid version code was accepted")
	}
}
