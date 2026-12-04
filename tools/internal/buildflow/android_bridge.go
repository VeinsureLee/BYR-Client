package buildflow

import (
	"context"
	"errors"
	"fmt"
	"os"
	"path/filepath"
)

// gogio adds JARs from imported Go package directories to the APK. Compile
// our source bridge into such a JAR for this build; don't check in binaries.
func (e Engine) buildAndroidBridge(ctx context.Context, module, temporary, sdk string, env map[string]string) (func(), error) {
	if sdk == "" {
		return nil, errors.New("set ANDROID_HOME to the Android SDK path")
	}
	platforms, err := filepath.Glob(filepath.Join(sdk, "platforms", "android-*", "android.jar"))
	if err != nil || len(platforms) == 0 {
		return nil, errors.New("no Android SDK platform JAR found")
	}
	source := filepath.Join(module, "internal", "platform")
	classes := filepath.Join(temporary, "bridge-classes")
	if err := os.Mkdir(classes, 0755); err != nil {
		return nil, err
	}
	defer removeGenerated(temporary, classes)
	if err := e.Run(ctx, module, env, jdkTool("javac"), "--release", "8",
		"-classpath", platforms[len(platforms)-1], "-d", classes, filepath.Join(source, "MediaBridge.java")); err != nil {
		return nil, err
	}
	jar := filepath.Join(source, ".byr-media.jar")
	lock, err := os.OpenFile(jar, os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0600)
	if err != nil {
		return nil, fmt.Errorf("reserve Android bridge JAR (another build may be running): %w", err)
	}
	cleanup := func() { _ = os.Remove(jar) }
	if err := lock.Close(); err != nil {
		cleanup()
		return nil, err
	}
	if err := e.Run(ctx, module, env, jdkTool("jar"), "cf", jar, "-C", classes, "."); err != nil {
		cleanup()
		return nil, err
	}
	return cleanup, nil
}

func jdkTool(name string) string {
	if home := os.Getenv("JAVA_HOME"); home != "" {
		return filepath.Join(home, "bin", name)
	}
	return name
}
