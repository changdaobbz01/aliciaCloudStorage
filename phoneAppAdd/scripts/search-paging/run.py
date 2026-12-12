"""Run the frozen Android paging scenarios against a temporary CloudStorageApi and H2."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import threading
import time

sys.dont_write_bytecode = True
from fixture_server import FixtureServer

HERE = Path(__file__).resolve().parent
ANDROID = HERE.parents[1]
ROOT = ANDROID.parent
PACKAGE = "com.alicia.cloudstorage.phone.searchpagecheck"
CLASS = "com.alicia.cloudstorage.phone.ui.SearchPagingDeviceTest"
MANIFEST_HASH = "e3e498fc2ede08ea91f863706529254e247e6e99fc7c4541390e24980fa40d12"


def wrapper(directory, name, suffix):
    return str(directory / (name + suffix if os.name == "nt" else name))


def run(serial, report):
    def adb(*args, **kwargs):
        return subprocess.run(["adb", "-s", serial, *args], check=True, **kwargs)

    if hashlib.sha256((HERE / "fixture.json").read_bytes()).hexdigest() != MANIFEST_HASH:
        raise ValueError("Frozen paging manifest has changed")
    base = "http://127.0.0.1:18787"
    gradle = [wrapper(ANDROID, "gradlew", ".bat"), "-I", str(HERE / "isolated.gradle"),
              "-PALICIA_API_BASE_URL=" + base, "-PALICIA_RAG_BASE_URL=" + base + "/rag",
              "-PALICIA_RAG_EXECUTION_BASE_URL=" + base + "/rag-execution",
              "-PALICIA_RAG_CLOUD_EXECUTION_ENABLED=false", ":app:testDebugUnitTest",
              ":app:assembleDebug", ":app:assembleDebugAndroidTest"]
    maven = [wrapper(ROOT, "mvnw", ".cmd"), "-f", "CloudStorageApi/pom.xml",
             "-Dtest=SearchPagingDeviceFixture", "-Dpaging.fixture.dir=" + str(report), "test"]
    adb("get-state")
    with FixtureServer(report) as proxy, (report / "cloud.log").open("wb") as cloud_log:
        cloud = subprocess.Popen(maven, cwd=ROOT, stdout=cloud_log, stderr=subprocess.STDOUT)
        threading.Thread(target=proxy.serve_forever, daemon=True).start()
        reverse_added = False
        installed = []
        try:
            with (report / "build.log").open("wb") as build_log:
                subprocess.run(gradle, cwd=ANDROID, stdout=build_log, stderr=subprocess.STDOUT, check=True)
            deadline = time.monotonic() + 120
            while not (report / "ready").exists():
                if cloud.poll() is not None or time.monotonic() >= deadline:
                    raise RuntimeError(f"Storage fixture failed to start; see {cloud_log.name}")
                time.sleep(0.25)
            adb("reverse", "--no-rebind", "tcp:18787", "tcp:18787")
            reverse_added = True
            apk = ANDROID / "app/build/outputs/apk"
            for package, path in [(PACKAGE, apk / "debug/app-debug.apk"),
                                  (PACKAGE + ".test", apk / "androidTest/debug/app-debug-androidTest.apk")]:
                adb("install", "-r", "-t", str(path), timeout=150)
                installed.append(package)
            with (report / "device.log").open("wb") as device_log:
                adb("shell", "am", "instrument", "-w", "-r", "-e", "class", CLASS,
                    PACKAGE + ".test/androidx.test.runner.AndroidJUnitRunner",
                    stdout=device_log, stderr=subprocess.STDOUT, timeout=300)
            if "OK (8 tests)" not in (report / "device.log").read_text(encoding="utf-8"):
                raise RuntimeError(f"Paging acceptance failed; see {report / 'device.log'}")
        finally:
            (report / "stop").touch()
            proxy.shutdown()
            for package in reversed(installed):
                subprocess.run(["adb", "-s", serial, "uninstall", package], check=False)
            if reverse_added:
                subprocess.run(["adb", "-s", serial, "reverse", "--remove", "tcp:18787"], check=False)
            cloud_status = cloud.wait(timeout=45)
        if cloud_status != 0:
            raise RuntimeError(f"Storage fixture exited with {cloud_status}; see {cloud_log.name}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="ADB serial of the test device")
    parser.add_argument("--report-dir", type=Path, help="New directory for build, device and API traces")
    args = parser.parse_args()
    if args.report_dir:
        report_dir = args.report_dir.resolve()
        report_dir.mkdir(parents=True, exist_ok=False)
    else:
        report_dir = Path(tempfile.mkdtemp(prefix="alicia-search-paging-"))
    print(f"Paging acceptance report: {report_dir}", flush=True)
    run(args.serial, report_dir)
    print("Eight device scenarios passed.")
