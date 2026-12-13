"""Run the Android query paging scenarios against a temporary CloudStorageApi and H2."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import re
import xml.etree.ElementTree as ET
import threading
import time

sys.dont_write_bytecode = True
from fixture_server import FixtureServer

HERE = Path(__file__).resolve().parent
ANDROID = HERE.parents[1]
ROOT = ANDROID.parent
PACKAGE = "com.alicia.cloudstorage.phone.querypagecheck"
CLASS = "com.alicia.cloudstorage.phone.ui.QueryPagingDeviceTest"
MANIFEST_HASH = "4b4a56b2568df7e53648032e13d501ec16c50335da9ddddcce73daa290cd6687"


def wrapper(directory, name, suffix):
    return str(directory / (name + suffix if os.name == "nt" else name))


def run(serial, report, methods=None):
    def adb(*args, **kwargs):
        return subprocess.run(["adb", "-s", serial, *args], check=True, **kwargs)

    def install(path):
        command = ["adb", "-s", serial, "install", "-r", "-t", str(path)]
        process = subprocess.Popen(command)
        deadline = time.monotonic() + 150
        try:
            while process.poll() is None:
                if time.monotonic() > deadline:
                    raise TimeoutError("Temporary APK installation timed out")
                focus = subprocess.check_output(["adb", "-s", serial, "shell", "dumpsys", "window"]).decode("utf-8", errors="replace")
                if "AdbInstallActivity" in focus:
                    name = "/data/local/tmp/alicia-query-install.xml"
                    adb("shell", "uiautomator", "dump", name, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                    xml = subprocess.check_output(["adb", "-s", serial, "shell", "cat", name])
                    for node in ET.fromstring(xml).iter("node"):
                        if node.get("text") == "继续安装":
                            x, y, xx, yy = map(int, re.findall(r"\d+", node.get("bounds")))
                            adb("shell", "input", "tap", str((x+xx)//2), str((y+yy)//2))
                            break
                time.sleep(.4)
            if process.returncode:
                raise RuntimeError("Temporary APK installation failed")
        finally:
            if process.poll() is None:
                process.terminate()
            subprocess.run(["adb", "-s", serial, "shell", "rm", "-f", "/data/local/tmp/alicia-query-install.xml"],check=False)

    if hashlib.sha256((HERE / "fixture.json").read_bytes()).hexdigest() != MANIFEST_HASH:
        raise ValueError("Frozen paging manifest has changed")
    base = "http://127.0.0.1:18789"
    gradle = [wrapper(ANDROID, "gradlew", ".bat"), "-I", str(HERE / "isolated.gradle"),
              "-PALICIA_API_BASE_URL=" + base, "-PALICIA_RAG_BASE_URL=" + base + "/rag",
              "-PALICIA_RAG_EXECUTION_BASE_URL=" + base + "/rag-execution",
              "-PALICIA_RAG_CLOUD_EXECUTION_ENABLED=false", ":app:testDebugUnitTest",
              ":app:assembleDebug", ":app:assembleDebugAndroidTest"]
    maven = [wrapper(ROOT, "mvnw", ".cmd"), "-f", "CloudStorageApi/pom.xml",
             "-Dtest=QueryPagingDeviceFixture", "-Dquery.fixture.dir=" + str(report), "test"]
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
            adb("reverse", "--no-rebind", "tcp:18789", "tcp:18789")
            reverse_added = True
            apk = ANDROID / "app/build/outputs/apk"
            for package, path in [(PACKAGE, apk / "debug/app-debug.apk"),
                                  (PACKAGE + ".test", apk / "androidTest/debug/app-debug-androidTest.apk")]:
                install(path)
                installed.append(package)
            with (report / "device.log").open("wb") as device_log:
                adb("shell", "am", "instrument", "-w", "-r", "-e", "class", (",".join(CLASS + "#" + m for m in methods) if methods else CLASS),
                    PACKAGE + ".test/androidx.test.runner.AndroidJUnitRunner",
                    stdout=device_log, stderr=subprocess.STDOUT, timeout=300)
            passed = re.search(r"OK \((\d+) tests?\)", (report / "device.log").read_text(encoding="utf-8"))
            if passed is None or int(passed.group(1)) != (len(methods) if methods else 13):
                raise RuntimeError(f"Paging acceptance failed; see {report / 'device.log'}")
        finally:
            (report / "stop").touch()
            proxy.shutdown()
            for package in reversed(installed):
                subprocess.run(["adb", "-s", serial, "uninstall", package], check=False)
            if reverse_added:
                subprocess.run(["adb", "-s", serial, "reverse", "--remove", "tcp:18789"], check=False)
            cloud_status = cloud.wait(timeout=45)
        if cloud_status != 0:
            raise RuntimeError(f"Storage fixture exited with {cloud_status}; see {cloud_log.name}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--methods", help="Comma-separated device methods for a staged commit")
    parser.add_argument("--serial", required=True, help="ADB serial of the test device")
    parser.add_argument("--report-dir", type=Path, help="New directory for build, device and API traces")
    args = parser.parse_args()
    if args.report_dir:
        report_dir = args.report_dir.resolve()
        report_dir.mkdir(parents=True, exist_ok=False)
    else:
        report_dir = Path(tempfile.mkdtemp(prefix="alicia-search-paging-"))
    print(f"Paging acceptance report: {report_dir}", flush=True)
    run(args.serial, report_dir, args.methods.split(",") if args.methods else None)
    print("Query device scenarios passed.")
