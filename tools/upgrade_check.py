"""Upgrade an empty, dedicated AVD with the baseline debug and matching test APKs installed.

Build the new debug and androidTest APKs locally first. Do not install either one yet.
The baseline must match the installed APK. Never downgrade an AVD to run this check.

    python tools/upgrade_check.py --serial emulator-5592 --avd LumaAudit30 --baseline PATH_TO_OLD_DEBUG_APK
"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys

sys.dont_write_bytecode = True
from device_checks import RUNNER, TEST_ID, verify_suite
from smoke import Device, PACKAGE, ROOT
from verify import require


def version_key(name):
    """Order numeric release candidates before the final release of the same version."""
    part = r"(0|[1-9][0-9]*)"
    match = re.fullmatch(rf"{part}\.{part}\.{part}(?:-rc([1-9][0-9]*))?", name)
    require(match, f"Invalid versionName {name!r}. Expected X.Y.Z or X.Y.Z-rcN with N starting at 1.")
    major, minor, patch, rc = match.groups()
    return int(major), int(minor), int(patch), rc is None, int(rc or 0)


def require_upgrade(before, after):
    old, new = version_key(before[0]), version_key(after[0])
    require(new > old and 0 < before[1] < after[1],
            f"Refusing {before[0]} ({before[1]}) -> {after[0]} ({after[1]}). "
            "Both versionName and versionCode must increase. Never downgrade the installed app.")


def apk_info(path, package):
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
    aapt = sdk / "build-tools/36.0.0" / ("aapt.exe" if os.name == "nt" else "aapt")
    lines = subprocess.check_output([aapt, "dump", "badging", path], encoding="utf-8").splitlines()
    info = dict(re.findall(r"(\w+)='([^']*)'", lines[0]))
    require(info.get("name") == package and "application-debuggable" in lines,
            f"Expected a debuggable {package} APK at {path}")
    return info["versionName"], int(info["versionCode"] or 0), hashlib.sha256(path.read_bytes()).hexdigest()


def build_apk(directory, variant, package):
    folder = ROOT / "app/build/outputs/apk" / directory
    meta = json.loads((folder / "output-metadata.json").read_text(encoding="utf-8"))
    element, = meta["elements"]
    require(meta["variantName"] == variant and meta["applicationId"] == package
            and re.fullmatch(r"[\w.-]+\.apk", element["outputFile"]), f"Unexpected build in {folder}")
    apk = folder / element["outputFile"]
    info = apk_info(apk, package)
    require(info[:2] == (element["versionName"], element["versionCode"]), f"Stale metadata for {apk}")
    return apk, info


def installed_digest(device, package):
    path = device.read("shell", "pm", "path", package)
    require(re.fullmatch(r"package:/data/app/[-a-zA-Z0-9_.~/+=]+/base\.apk", path),
            f"Expected one installed APK for {package}")
    return device.read("shell", "sha256sum", path.split(":", 1)[1]).split()[0]


def first_install(device, info):
    dump = device.read("shell", "dumpsys", "package", PACKAGE)
    name, code, digest = info
    require(f"versionCode={code} " in dump and f"versionName={name}" in dump.split()
            and installed_digest(device, PACKAGE) == digest, f"Expected installed {PACKAGE} {name} ({code}) {digest}")
    stamps = re.findall(r"^\s*firstInstallTime=(.+)$", dump, re.MULTILINE)
    require(len(stamps) == 1, "Expected one firstInstallTime on a dedicated single-user AVD")
    return stamps[0].strip()


def library(device, action, token):
    suite = "library-" + action
    output = device.read("shell", "am", "instrument", "-w", "-r", "-e", "suite", suite,
                         "-e", "fixture", token, RUNNER).replace("\r", "")
    (device.output / f"{suite}.txt").write_text(output + "\n", encoding="utf-8")
    print(output, flush=True)
    expected = {"INSTRUMENTATION_CODE: -1", f"INSTRUMENTATION_RESULT: passed={suite}"}
    require(expected.issubset(output.splitlines()), f"Failed {suite}")
    report = next((line for line in output.splitlines() if line.startswith("INSTRUMENTATION_RESULT: report=")), "")
    fields = dict(re.findall(r"(\w+)=([^\s=]+)", report.partition("report=")[2]))
    keys, count = ("-", "0") if action == "cleanup" else ("ABCD", "4")
    for table in ("history", "collect"):
        require(fields.get(table) == keys and fields.get(table + "Count") == count, f"Unexpected {table} in {suite}")
    if action == "verify":
        require(fields.get("fields") == "verified", "Missing library order and field checks in the new test APK")


def install(device, apk):
    output = device.read("install", "-r", "--no-streaming", str(apk))
    require("Success" in output.splitlines(), f"Could not update {apk.name}: {output}")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--avd", required=True)
    parser.add_argument("--baseline", type=Path, required=True, help="Trusted debug APK already installed on this AVD")
    args = parser.parse_args()
    before = apk_info(args.baseline, PACKAGE)
    checksum = args.baseline.with_suffix(".apk.sha256")
    if checksum.is_file():
        require(checksum.read_text(encoding="utf-8-sig").split()[0].lower() == before[2],
                f"Baseline APK does not match {checksum}")
    apk, after = build_apk("debug", "debug", PACKAGE)
    require_upgrade(before, after)
    tests, test_info = build_apk("androidTest/debug", "debugAndroidTest", TEST_ID)
    device = Device(args)
    stamp = first_install(device, before)
    old_test = installed_digest(device, TEST_ID)
    page_size = int(device.read("shell", "getconf", "PAGE_SIZE"))
    token = secrets.token_hex(8)
    device.output.mkdir(parents=True, exist_ok=False)
    evidence = device.output / "upgrade.txt"
    header = (f"{args.serial} {args.avd} PAGE_SIZE={page_size} run={token}\n"
              f"before {before[0]} ({before[1]}) SHA-256 {before[2]} firstInstallTime={stamp}\n"
              f"target {after[0]} ({after[1]}) SHA-256 {after[2]}\n"
              f"androidTest SHA-256 {old_test} -> {test_info[2]}\n")
    evidence.write_text(header, encoding="utf-8")
    print(f"Evidence {device.output}\n{header}", flush=True)
    library_pending = settings_pending = False
    try:
        # The installed runner belongs to the baseline. Keep it until both seeds have committed.
        library(device, "seed", token)
        library_pending = True
        verify_suite(device, "settings-seed", page_size)
        settings_pending = True
        install(device, apk)
        current = first_install(device, after)
        require(current == stamp, f"firstInstallTime changed from {stamp} to {current}")
        install(device, tests)
        require(installed_digest(device, TEST_ID) == test_info[2], "New test APK digest mismatch")
        library(device, "verify", token)
        verify_suite(device, "settings-verify", page_size)
        settings_pending = False
        library(device, "cleanup", token)
    except (Exception, SystemExit, KeyboardInterrupt):
        print(f"Inspect {device.output}. Keep app data and use the test APK matching the installed app.\n"
              f"Confirm {args.serial} still belongs to {args.avd} before recovering this run.", file=sys.stderr)
        command = f"adb -s {args.serial} shell am instrument -w -r -e suite"
        if settings_pending:
            print(f"To verify and remove the four seeded settings: {command} settings-verify {RUNNER}", file=sys.stderr)
        if library_pending:
            print(f"To remove only this fixture: {command} library-cleanup -e fixture {token} {RUNNER}", file=sys.stderr)
        else:
            print(f"Seed was not confirmed. Check run {token} before any cleanup.", file=sys.stderr)
        raise
    result = f"PASS {after[0]} firstInstallTime={current} library fields and settings verified, fixtures removed\n"
    evidence.write_text(header + result, encoding="utf-8")
    print(result, end="")


if __name__ == "__main__":
    main()
