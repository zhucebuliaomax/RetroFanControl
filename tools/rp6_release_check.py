#!/usr/bin/env python3
"""Install a matching signed Release over RetroControl and verify kernel fan handback on a rooted RP6."""

import argparse
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET

PKG = "io.github.zhucebuliaomax.retrocontrol"
SERVICE = PKG + "/.service.SystemControlService"
JOURNAL = "/data/user/0/" + PKG + "/shared_prefs/fan_kernel_ownership.xml"
PROJECT = Path(__file__).resolve().parents[1]
DEFAULT_APK = PROJECT / "app/build/outputs/apk/release/app-release.apk"


def run(*args):
    result = subprocess.run(args, text=True, capture_output=True, timeout=90)
    if result.returncode:
        raise RuntimeError(result.stderr.strip() or result.stdout.strip() or f"{args[0]} failed")
    return result.stdout.strip()


def sdk_tool(name):
    binary = shutil.which(name)
    if binary:
        return binary
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or
               Path.home() / "Library/Android/sdk")
    if name == "adb":
        return str(sdk / "platform-tools/adb")
    versions = [p for p in (sdk / "build-tools").iterdir() if re.fullmatch(r"\d+\.\d+\.\d+", p.name)]
    return str(max(versions, key=lambda p: tuple(map(int, p.name.split(".")))) / name)


def certificates(apk):
    output = run(sdk_tool("apksigner"), "verify", "--print-certs", str(apk))
    digests = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]+)$", output, re.M)
    if not digests:
        raise RuntimeError("Unable to identify APK signer")
    return sorted(digests)


def wait_for(label, read):
    end = time.monotonic() + 40
    while time.monotonic() < end:
        value = read()
        if value:
            return value
        time.sleep(0.5)
    raise RuntimeError(f"Timed out waiting for {label}")


def check(apk, serial):
    adb = [sdk_tool("adb")]
    if serial:
        adb.extend(["-s", serial])

    def shell(*args):
        return run(*adb, "shell", *args)

    if shell("getprop", "ro.product.device").lower() != "rp6" or shell("id", "-u") != "0":
        raise RuntimeError("Connect an RP6 with rooted ADB")
    metadata = run(sdk_tool("aapt"), "dump", "badging", str(apk))
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)'", metadata, re.M)
    if not package or package[1] != PKG or "application-debuggable" in metadata:
        raise RuntimeError("Expected a non-debuggable RetroControl Release APK")
    paths = shell("pm", "path", PKG).splitlines()
    installed = next((p.removeprefix("package:") for p in paths if p.endswith("/base.apk")), None)
    if not installed:
        raise RuntimeError("An existing signed installation is required for an upgrade check")
    with tempfile.TemporaryDirectory() as temp:
        base = Path(temp) / "base.apk"
        run(*adb, "pull", installed, str(base))
        if certificates(apk) != certificates(base):
            raise RuntimeError("Installed and candidate APK signers differ")
    print(f"{shell('getprop', 'ro.lineage.version')} · Release {package[2]} · matching signer", flush=True)

    def start():
        shell("am", "start-foreground-service", "--user", "0", "-n", SERVICE, "-a", PKG + ".UPDATE")

    def journal():
        xml = shell(f"if [ -f {JOURNAL} ]; then cat {JOURNAL}; fi")
        if not xml:
            return {}
        return {node.attrib["name"]: node.get("value", node.text) for node in ET.fromstring(xml)
                if node.attrib["name"] != "boot"}

    def read_nodes(paths):
        # Only allow the bounded set of thermal sysfs fields that the service journals.
        for path in paths:
            if not re.fullmatch(r"/sys/class/thermal/thermal_zone\d+/(type|mode|policy|trip_point_\d+_temp)", path):
                raise RuntimeError(f"Unexpected journal field {path}")
        rows = shell("cat " + " ".join(paths)).splitlines()
        if len(rows) != len(paths):
            raise RuntimeError("Incomplete thermal sysfs readback")
        return dict(zip(paths, rows))

    def owned():
        log = shell("logcat", "-b", "main", "-d", "-v", "epoch", "-s", "KernelFanThermal:I")
        if not any("Acquired " in line and float(line.split()[0]) >= started for line in log.splitlines()
                   if re.match(r"^\s*\d+\.\d+ ", line)):
            return None
        original = journal()
        trips = [p for p in original if p.endswith("_temp")]
        if trips and all(v == "125000" for v in read_nodes(trips).values()):
            return original
        return None

    started = float(shell("date", "+%s.%N"))
    run(*adb, "install", "-r", str(apk))
    if not re.search(rf"\bversionCode={package[2]}\b", shell("dumpsys", "package", PKG)):
        raise RuntimeError("Installed version differs from the candidate")
    start()
    original = wait_for("acquisition", owned)
    try:
        # ActivityManager returns the stopService result (1 for a service it stopped).
        stop = subprocess.run([*adb, "shell", "am", "stopservice", "--user", "0", "-n", SERVICE],
                              text=True, capture_output=True, timeout=30)
        if stop.returncode and "Service stopped" not in stop.stdout + stop.stderr:
            raise RuntimeError(stop.stderr.strip() or stop.stdout.strip())
        wait_for("completed handback", lambda: not journal())
        actual = read_nodes(original)
        mismatches = [p for p in original if actual[p] != original[p]]
        if mismatches:
            raise RuntimeError("Handback readback differs at " + ", ".join(mismatches))
    finally:
        started = float(shell("date", "+%s.%N"))
        start()
    reacquired = wait_for("reacquisition", owned)
    if reacquired != original:
        raise RuntimeError("Native baseline changed across stop/start")
    print(f"Verified {sum(p.endswith('_temp') for p in original)} trips and "
          f"{sum(p.endswith('/mode') for p in original)} zone modes and governors. Service restarted.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", help="ADB serial, required when multiple devices are connected")
    package = parser.add_mutually_exclusive_group()
    package.add_argument("--apk", type=Path, default=DEFAULT_APK)
    package.add_argument("--build", action="store_true", help="Run JVM tests and build Release before installing")
    args = parser.parse_args()
    try:
        studio_jdk = Path("/Applications/Android Studio.app/Contents/jbr/Contents/Home")
        if studio_jdk.is_dir():
            os.environ.setdefault("JAVA_HOME", str(studio_jdk))
        if args.build:
            subprocess.run([str(PROJECT / "gradlew"), ":app:testDebugUnitTest", ":app:assembleRelease"],
                           cwd=PROJECT, check=True)
        check(args.apk, args.serial)
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        sys.exit(str(error))
