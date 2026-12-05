"""Run BYR Client Android instrumentation cases one at a time.

The runner owns the loopback forum fixture, adb reverse, APK installation,
per-case app-state reset, evidence capture and JUnit output. Every adb command
is bound to an explicit serial. It never touches the production package.

Physical devices are protected: cases that write public storage or change
display settings are skipped unless the device reports itself as an emulator.
The E2E build talks to a fixed device port, so the reverse mapping is always
``tcp:17462`` on the device and the selected host port on this machine.
"""

import argparse
import datetime
import hashlib
import html
import json
import os
import re
import shutil
import subprocess
import sys
import time
import traceback
import urllib.request
import zipfile


ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ANDROID = os.path.join(ROOT, "apps", "android")
GRADLE = os.path.join(ANDROID, "gradlew.bat" if os.name == "nt" else "gradlew")
FIXTURE = os.path.join(ROOT, "tools", "android", "fixture.py")
APP_ID = "cn.byr.bbs.byrclient.e2e"
TEST_ID = APP_ID + ".test"
RUNNER = "androidx.test.runner.AndroidJUnitRunner"
E2E_APK = os.path.join(ROOT, "build", "android", "gradle", "app", "outputs", "apk", "e2e", "debug", "app-e2e-debug.apk")
TEST_APK = os.path.join(ROOT, "build", "android", "gradle", "app", "outputs", "apk", "androidTest", "e2e", "debug", "app-e2e-debug-androidTest.apk")
TEST_SOURCE = os.path.join(ANDROID, "app", "src", "androidTest", "java", "cn", "byr", "bbs", "byrclient", "ForumFlowsTest.kt")

# The app under test hard-codes this port in BuildConfig and the fixture helper.
DEVICE_PORT = 17462
REMOTE_ATTACHMENT = "/sdcard/Download/attachment.txt"
ATTACHMENT_TEST = "attachesAndDeletesAnUpload"
EMULATOR_ONLY_TESTS = {
    ATTACHMENT_TEST: "writes /sdcard/Download/attachment.txt",
    "savesImageThroughTheSystemPicker":
        "deletes and saves /sdcard/Download/fixture.png through the system picker",
    "wideScreenSplitReplacesSiblingThreadAndReturnsToBoard":
        "changes wm size/density and device orientation",
}
# Project-owned tags only. Never dump the whole device buffer.
LOG_TAGS = ("ByrFlow", "ByrRequest", "ByrCredential", "TestRunner", "MonitoringInstr")


def run(command, **kwargs):
    return subprocess.run(command, check=False, text=True, **kwargs)


def require(command, **kwargs):
    result = run(command, **kwargs)
    if result.returncode != 0:
        raise RuntimeError(f"command failed ({result.returncode}): {' '.join(command)}")
    return result


def adb(serial, *args, **kwargs):
    return run(["adb", "-s", serial, *args], **kwargs)


def adb_require(serial, *args, **kwargs):
    return require(["adb", "-s", serial, *args], **kwargs)


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def apk_native_libraries(path):
    with zipfile.ZipFile(path) as archive:
        return sorted({name.split("/")[1] for name in archive.namelist() if name.startswith("lib/") and name.endswith(".so")})


def android_sdk():
    for name in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        value = os.environ.get(name)
        if value and os.path.isdir(value):
            return value
    adb_path = shutil.which("adb")
    if adb_path:
        candidate = os.path.dirname(os.path.dirname(adb_path))
        if os.path.isfile(os.path.join(candidate, "platforms", "android-36", "android.jar")):
            return candidate
    return None


def find_sdk_tool(sdk, *names):
    """Find an SDK tool in build-tools or cmdline-tools without a fixed path."""
    if not sdk:
        return ""
    directories = []
    build_tools = os.path.join(sdk, "build-tools")
    if os.path.isdir(build_tools):
        directories.extend(
            os.path.join(build_tools, version)
            for version in sorted(os.listdir(build_tools), reverse=True)
        )
    cmdline_tools = os.path.join(sdk, "cmdline-tools")
    if os.path.isdir(cmdline_tools):
        for version in sorted(os.listdir(cmdline_tools), reverse=True):
            directories.append(os.path.join(cmdline_tools, version, "bin"))
    suffixes = ("", ".exe", ".bat", ".cmd") if os.name == "nt" else ("",)
    for directory in directories:
        for name in names:
            for suffix in suffixes:
                candidate = os.path.join(directory, name + suffix)
                if os.path.isfile(candidate):
                    return candidate
    return ""


def signing_certificate(apk, sdk):
    tool = find_sdk_tool(sdk, "apksigner")
    if not tool:
        return ""
    result = run([tool, "verify", "--print-certs", apk], capture_output=True)
    if result.returncode != 0:
        return ""
    for line in (result.stdout or "").splitlines():
        if "SHA-256 digest" in line:
            match = re.search(r"SHA-256 digest:\s*([0-9a-fA-F]{64})", line)
            if match:
                return match.group(1)
            return line.rsplit(":", 1)[-1].strip()
    return ""


def apk_package(apk, sdk):
    """Return the manifest package name, or raise if no SDK tool can read it."""
    aapt = find_sdk_tool(sdk, "aapt")
    if aapt:
        result = run([aapt, "dump", "badging", apk], capture_output=True)
        match = re.search(r"^package: name='([^']+)'", result.stdout or "", re.M)
        if result.returncode == 0 and match:
            return match.group(1)
    aapt2 = find_sdk_tool(sdk, "aapt2")
    if aapt2:
        result = run([aapt2, "dump", "badging", apk], capture_output=True)
        match = re.search(r"package: name='([^']+)'", result.stdout or "")
        if result.returncode == 0 and match:
            return match.group(1)
        result = run([aapt2, "dump", "packagename", apk], capture_output=True)
        name = (result.stdout or "").strip()
        if result.returncode == 0 and re.fullmatch(r"[A-Za-z][\w.]*", name):
            return name
    analyzer = find_sdk_tool(sdk, "apkanalyzer")
    if analyzer:
        result = run([analyzer, "manifest", "application-id", apk], capture_output=True)
        name = (result.stdout or "").strip()
        if result.returncode == 0 and name:
            return name
    raise RuntimeError(f"cannot read package name from {apk}; install Android build-tools")


def verify_apks(sdk):
    """Refuse to install unless package names and signing certificates match."""
    expected = ((E2E_APK, APP_ID), (TEST_APK, TEST_ID))
    certificates = []
    for apk, package in expected:
        if not os.path.isfile(apk):
            raise SystemExit(f"missing APK: {apk}")
        actual = apk_package(apk, sdk)
        if actual != package:
            raise SystemExit(
                f"{apk} declares package {actual!r}, expected {package!r}; refusing to install"
            )
        certificate = signing_certificate(apk, sdk)
        if not certificate:
            raise SystemExit(f"cannot verify the signing certificate of {apk}; refusing to install")
        certificates.append(certificate.lower())
    if certificates[0] != certificates[1]:
        raise SystemExit("E2E and test APKs use different signing certificates; refusing to install")
    return certificates[0]


def discover_tests(path):
    text = open(path, encoding="utf-8").read()
    package = re.search(r"^package\s+([\w.]+)", text, re.M)
    if not package:
        return []
    classroom = os.path.splitext(os.path.basename(path))[0]
    return [f"{package.group(1)}.{classroom}#{name}" for name in re.findall(r"@Test\s+fun\s+(\w+)", text)]


def wait_health(port, timeout=20):
    deadline = time.time() + timeout
    url = f"http://127.0.0.1:{port}/__fixture/health"
    while time.time() < deadline:
        try:
            with urllib.request.urlopen(url, timeout=1) as response:
                if response.status == 200:
                    return
        except OSError:
            time.sleep(0.2)
    raise RuntimeError("forum fixture did not become healthy")


def fixture_post(port, path):
    request = urllib.request.Request(f"http://127.0.0.1:{port}{path}", method="POST", data=b"")
    with urllib.request.urlopen(request, timeout=5) as response:
        return response.read().decode("utf-8")


def fixture_state(port):
    with urllib.request.urlopen(f"http://127.0.0.1:{port}/__fixture/state", timeout=5) as response:
        return json.loads(response.read().decode("utf-8"))


def device_facts(serial):
    def prop(name):
        return adb(serial, "shell", "getprop", name, capture_output=True, timeout=20).stdout.strip()

    hardware = prop("ro.hardware")
    emulator = (
        prop("ro.kernel.qemu") == "1"
        or prop("ro.boot.qemu") == "1"
        or hardware.startswith(("goldfish", "ranchu"))
    )
    return {
        "serial": serial,
        "model": prop("ro.product.model"),
        "device": prop("ro.product.device"),
        "hardware": hardware,
        "release": prop("ro.build.version.release"),
        "sdk": prop("ro.build.version.sdk"),
        "abi": prop("ro.product.cpu.abi"),
        "fingerprint": prop("ro.build.fingerprint"),
        "emulator": emulator,
    }


def emulator_only_reason(test):
    return EMULATOR_ONLY_TESTS.get(test.split("#", 1)[-1])


def reverse_mapping(serial, device_port):
    """Return the host port currently forwarded to device_port, else None."""
    result = adb_require(serial, "reverse", "--list", capture_output=True, timeout=20)
    for line in (result.stdout or "").splitlines():
        match = re.search(r"tcp:(\d+)\s+tcp:(\d+)", line)
        if match and int(match.group(1)) == device_port:
            return int(match.group(2))
    return None


def ensure_reverse(serial, host_port):
    """Create tcp:17462 -> host_port, or reuse an identical existing mapping."""
    existing = reverse_mapping(serial, DEVICE_PORT)
    if existing == host_port:
        print(f"Reverse: reusing device tcp:{DEVICE_PORT} -> host tcp:{host_port}")
        return False
    if existing is not None:
        raise SystemExit(
            f"device tcp:{DEVICE_PORT} is already forwarded to host tcp:{existing}; "
            "refusing to overwrite another mapping (remove it or reuse that host port)"
        )
    adb_require(serial, "reverse", f"tcp:{DEVICE_PORT}", f"tcp:{host_port}", timeout=20)
    actual = reverse_mapping(serial, DEVICE_PORT)
    if actual != host_port:
        adb(serial, "reverse", "--remove", f"tcp:{DEVICE_PORT}", timeout=20)
        raise SystemExit("failed to establish the device-to-host reverse mapping")
    print(f"Reverse: device tcp:{DEVICE_PORT} -> host tcp:{host_port} (owned by this run)")
    return True


def remove_reverse(serial):
    try:
        adb(serial, "reverse", "--remove", f"tcp:{DEVICE_PORT}", timeout=20)
    except Exception:
        pass


def local_digest(path, algorithm):
    digest = hashlib.new(algorithm)
    with open(path, "rb") as handle:
        for chunk in iter(lambda: handle.read(1 << 20), b""):
            digest.update(chunk)
    return digest.hexdigest()


def remote_digest(serial, path):
    """Return (algorithm, digest) for a device file, or (None, None)."""
    for algorithm in ("sha256", "md5"):
        result = adb(serial, "shell", f"{algorithm}sum", path, capture_output=True, timeout=20)
        if result.returncode == 0:
            match = re.search(r"\b[0-9a-fA-F]{32,64}\b", result.stdout or "")
            if match:
                return algorithm, match.group(0).lower()
    return None, None


def remote_exists(serial, path):
    return adb(serial, "shell", "test", "-e", path, timeout=20).returncode == 0


def prepare_attachment(serial):
    """Push the synthetic attachment only when the selected case needs it.

    Returns (status, message, created) where status is ok, skipped or error.
    An existing file is reused only when its bytes match the synthetic fixture;
    any other file is left untouched.
    """
    local = os.path.join(ROOT, "tools", "android", "attachment.txt")
    if not os.path.isfile(local):
        raise RuntimeError(f"missing synthetic attachment: {local}")
    if remote_exists(serial, REMOTE_ATTACHMENT):
        algorithm, digest = remote_digest(serial, REMOTE_ATTACHMENT)
        if not algorithm:
            return (
                "skipped",
                f"{REMOTE_ATTACHMENT} already exists but its content cannot be verified; "
                "refusing to overwrite a non-synthetic file",
                False,
            )
        if digest != local_digest(local, algorithm):
            return (
                "skipped",
                f"{REMOTE_ATTACHMENT} already exists with non-synthetic content; "
                "refusing to overwrite it",
                False,
            )
        return "ok", f"reused verified synthetic {REMOTE_ATTACHMENT}", False

    adb_require(serial, "shell", "mkdir", "-p", "/sdcard/Download", timeout=20)
    adb_require(serial, "push", local, REMOTE_ATTACHMENT, timeout=30)
    algorithm, digest = remote_digest(serial, REMOTE_ATTACHMENT)
    if not algorithm or digest != local_digest(local, algorithm):
        adb(serial, "shell", "rm", "-f", REMOTE_ATTACHMENT, timeout=20)
        raise RuntimeError("pushed attachment failed content verification and was removed")
    return "ok", f"pushed synthetic {REMOTE_ATTACHMENT}", True


def cleanup_attachment(serial, created):
    """Remove only the file this run pushed and only while it still matches."""
    if not created:
        return
    algorithm, digest = remote_digest(serial, REMOTE_ATTACHMENT)
    local = os.path.join(ROOT, "tools", "android", "attachment.txt")
    if algorithm and digest == local_digest(local, algorithm):
        adb(serial, "shell", "rm", "-f", REMOTE_ATTACHMENT, timeout=20)
        print(f"Cleanup: removed synthetic {REMOTE_ATTACHMENT}")
    else:
        print(f"Cleanup: left {REMOTE_ATTACHMENT} because its content changed during the run")


def failure_logcat(serial):
    """Read a bounded tail filtered to project tags, never the whole buffer."""
    filters = [f"{tag}:V" for tag in LOG_TAGS]
    result = adb(
        serial, "logcat", "-d", "-t", "400", "-v", "threadtime", "-s", *filters,
        capture_output=True, timeout=20,
    )
    output = result.stdout or ""
    if result.returncode != 0:
        output += f"\ninfrastructure: filtered logcat exited {result.returncode}\n"
    return output


def capture_screenshot(serial, path, emulator):
    """Screenshots are emulator-only evidence; physical devices keep their UI private."""
    if not emulator:
        return False
    try:
        with open(path, "wb") as handle:
            result = adb(serial, "exec-out", "screencap", "-p", stdout=handle, timeout=20)
        return result.returncode == 0 and os.path.getsize(path) > 0
    except (OSError, subprocess.SubprocessError):
        return False


def junit_xml(cases):
    stamp = datetime.datetime.now(datetime.timezone.utc).isoformat()
    failures = sum(1 for case in cases if case["status"] == "failed")
    errors = sum(1 for case in cases if case["status"] == "error")
    skipped = sum(1 for case in cases if case["status"] == "skipped")
    body = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        f'<testsuite name="BYR-Client-Android-E2E" tests="{len(cases)}" '
        f'failures="{failures}" errors="{errors}" skipped="{skipped}" timestamp="{stamp}">',
    ]
    for case in cases:
        class_name, _, method = case["test"].partition("#")
        body.append(
            f'  <testcase classname="{html.escape(class_name)}" name="{html.escape(method or case["test"])}" '
            f'time="{case["seconds"]:.3f}">'
        )
        if case["status"] == "failed":
            body.append(f'    <failure message="{html.escape(case["message"])}">{html.escape(case["detail"])}</failure>')
        elif case["status"] == "error":
            body.append(f'    <error message="{html.escape(case["message"])}">{html.escape(case["detail"])}</error>')
        elif case["status"] == "skipped":
            body.append(f'    <skipped message="{html.escape(case["message"])}"/>')
        body.append("  </testcase>")
    body.append("</testsuite>")
    return "\n".join(body) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="adb device serial; commands never fall back to another device")
    parser.add_argument("--test", action="append", default=[], help="Class#method from the discovered tests; repeatable")
    parser.add_argument("--port", type=int, default=17462, help="host fixture port; device side stays tcp:17462")
    parser.add_argument("--skip-build", action="store_true")
    parser.add_argument("--output", default="")
    parser.add_argument("--keep-fixture", action="store_true", help="use an explicitly managed external fixture")
    args = parser.parse_args()

    devices = require(["adb", "devices"], capture_output=True).stdout
    if not re.search(rf"^{re.escape(args.serial)}\s+device$", devices, re.M):
        raise SystemExit(f"device {args.serial} is not connected and authorized")

    discovered = discover_tests(TEST_SOURCE)
    if not discovered:
        raise SystemExit("no instrumentation tests discovered")
    if args.test:
        unknown = [test for test in args.test if test not in discovered]
        if unknown:
            raise SystemExit(
                "refusing --test values that are not discovered instrumentation methods: "
                + ", ".join(unknown)
            )
        tests = args.test
    else:
        tests = discovered

    stamp = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    output = args.output or os.path.join(ROOT, "build", "e2e", stamp)
    os.makedirs(output, exist_ok=True)
    facts = device_facts(args.serial)
    print(
        f"Device: {facts['model']} ({facts['serial']}) Android {facts['release']} {facts['abi']} "
        f"[{'emulator' if facts['emulator'] else 'physical'}]"
    )

    fixture = None
    if args.keep_fixture:
        print("Fixture: using the explicitly requested external process")
    else:
        fixture = subprocess.Popen(
            [sys.executable, "-I", FIXTURE, "--port", str(args.port)],
            cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
        )

    reverse_created = False
    attachment_created = False
    attachment_prepared = False
    attachment_status = "ok"
    attachment_message = ""
    cases = []
    infrastructure_error = None

    try:
        wait_health(args.port)
        if fixture is not None and fixture.poll() is not None:
            raise RuntimeError("the forum fixture exited before becoming healthy; the host port may be in use")

        reverse_created = ensure_reverse(args.serial, args.port)

        if not args.skip_build:
            env = dict(os.environ)
            sdk = android_sdk()
            if sdk:
                env.setdefault("ANDROID_HOME", sdk)
            # Use JAVA_HOME/PATH. Do not embed machine-specific JDK locations.
            if os.name == "nt":
                command = ["cmd.exe", "/d", "/c", os.path.join(ANDROID, "gradlew.bat")]
            else:
                command = ["sh", os.path.join(ANDROID, "gradlew")]
            require(
                command + ["--console=plain", ":app:assembleE2eDebug", ":app:assembleE2eDebugAndroidTest"],
                cwd=ANDROID, env=env,
            )

        sdk = android_sdk()
        common_certificate = verify_apks(sdk)
        manifest = {
            "serial": args.serial,
            "device": facts,
            "fixturePort": args.port,
            "devicePort": DEVICE_PORT,
            "reverseCreatedByRunner": reverse_created,
            "emulatorOnlyTests": EMULATOR_ONLY_TESTS,
            "apks": [
                {"path": E2E_APK, "package": APP_ID, "sha256": sha256(E2E_APK),
                 "abis": apk_native_libraries(E2E_APK), "signingCertificate": common_certificate},
                {"path": TEST_APK, "package": TEST_ID, "sha256": sha256(TEST_APK),
                 "abis": apk_native_libraries(TEST_APK), "signingCertificate": common_certificate},
            ],
            "tests": tests,
        }
        with open(os.path.join(output, "manifest.json"), "w", encoding="utf-8") as handle:
            json.dump(manifest, handle, ensure_ascii=False, indent=2)

        adb_require(args.serial, "install", "-r", "-t", E2E_APK)
        adb_require(args.serial, "install", "-r", "-t", TEST_APK)
        # Let package-manager/ART finish the install before the first case. A
        # first launch also warms dex/oat so instrumentation does not race the
        # optimizer on slower emulators.
        time.sleep(2)
        warm = adb(
            args.serial, "shell", "am", "start", "-W", "-n",
            f"{APP_ID}/cn.byr.bbs.byrclient.MainActivity", capture_output=True, timeout=60,
        )
        if warm.returncode != 0:
            print("Warm-up: initial launch failed; continuing with instrumentation")
        adb(args.serial, "shell", "am", "force-stop", APP_ID, timeout=20)
        time.sleep(1)

        for test in tests:
            short = test.split("#", 1)[-1]
            reason = emulator_only_reason(test)
            if reason and not facts["emulator"]:
                message = (
                    f"skipped on physical device: {reason}. "
                    "This runner does not touch public storage or display settings on hardware."
                )
                cases.append({"test": test, "seconds": 0.0, "status": "skipped",
                              "message": message, "detail": ""})
                print(f"SKIP {short} ({message})")
                continue

            if short == ATTACHMENT_TEST:
                if not attachment_prepared:
                    try:
                        attachment_status, attachment_message, attachment_created = prepare_attachment(args.serial)
                    except Exception as error:
                        attachment_status, attachment_message = "error", f"infrastructure: {error}"
                    attachment_prepared = True
                if attachment_status != "ok":
                    case = {"test": test, "seconds": 0.0, "status": attachment_status,
                            "message": attachment_message, "detail": ""}
                    cases.append(case)
                    print(f"{'SKIP' if attachment_status == 'skipped' else 'ERROR'} {short} ({attachment_message})")
                    continue

            started = time.time()
            status = "error"
            message = ""
            detail = ""
            log = ""
            try:
                adb_require(args.serial, "shell", "pm", "clear", APP_ID)
                fixture_post(args.port, "/__fixture/reset")
                result = run(
                    ["adb", "-s", args.serial, "shell", "am", "instrument", "-w", "-r", "-e", "class", test,
                     f"{TEST_ID}/{RUNNER}"],
                    capture_output=True, timeout=240,
                )
                log = (result.stdout or "") + (result.stderr or "")
                if "OK (1 test)" in log:
                    status = "passed"
                else:
                    status = "failed"
                    message = "instrumentation failure"
                    detail = log[-4000:]
            except subprocess.TimeoutExpired as timeout:
                def text(value):
                    if isinstance(value, bytes):
                        return value.decode("utf-8", errors="replace")
                    return value or ""
                log = text(timeout.stdout) + text(timeout.stderr)
                log += "\ninfrastructure: instrumentation exceeded 240 seconds\n"
                status = "error"
                message = "infrastructure timeout: instrumentation exceeded 240 seconds"
                detail = log[-4000:]
            except Exception as error:
                status = "error"
                message = f"infrastructure: {error}"
                detail = traceback.format_exc()
                log = detail
            elapsed = time.time() - started
            with open(os.path.join(output, f"{short}.log"), "w", encoding="utf-8") as handle:
                handle.write(log)

            if status != "passed":
                capture_screenshot(args.serial, os.path.join(output, f"{short}.png"), facts["emulator"])
                logcat = failure_logcat(args.serial)
                with open(os.path.join(output, f"{short}-logcat.txt"), "w", encoding="utf-8") as handle:
                    handle.write(logcat)
                try:
                    state = fixture_state(args.port)
                except Exception as error:
                    state = {"unavailable": str(error)}
                with open(os.path.join(output, f"{short}-fixture.json"), "w", encoding="utf-8") as handle:
                    json.dump(state, handle, ensure_ascii=False, indent=2)

            cases.append({"test": test, "seconds": elapsed, "status": status,
                          "message": message, "detail": detail})
            print(f"{'PASS' if status == 'passed' else ('ERROR' if status == 'error' else 'FAIL')} {short} ({elapsed:.1f}s)")
    except (Exception, SystemExit) as error:
        infrastructure_error = error
        if isinstance(error, SystemExit):
            message = f"infrastructure: {error.code if error.code not in (None, 0) else 'runner stopped'}"
            detail = message
        else:
            message = f"infrastructure: {error}"
            detail = traceback.format_exc()
        for test in tests[len(cases):]:
            cases.append({"test": test, "seconds": 0.0, "status": "error",
                          "message": message, "detail": detail})
    finally:
        try:
            cleanup_attachment(args.serial, attachment_created)
        except Exception as error:
            print(f"Cleanup warning: attachment cleanup failed: {error}")
        if reverse_created:
            remove_reverse(args.serial)
        if fixture is not None:
            fixture.terminate()
            try:
                fixture.wait(timeout=5)
            except subprocess.TimeoutExpired:
                fixture.kill()

    with open(os.path.join(output, "junit.xml"), "w", encoding="utf-8") as handle:
        handle.write(junit_xml(cases))

    failed = [case for case in cases if case["status"] in ("failed", "error")]
    skipped = [case for case in cases if case["status"] == "skipped"]
    print(f"Evidence: {output}")
    print(f"{len(cases) - len(failed) - len(skipped)}/{len(cases)} passed, {len(skipped)} skipped")
    if infrastructure_error is not None:
        raise infrastructure_error
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
