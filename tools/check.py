"""Run the same Android checks locally and in CI with Python 3."""

import argparse
import os
from pathlib import Path
import subprocess
import sys
import xml.etree.ElementTree as ET

sys.dont_write_bytecode = True
import verify


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true", help="Use cached Gradle dependencies")
    parser.add_argument("--strict", action="store_true", help="Reject skipped tests and require 16 KiB ELF alignment")
    parser.add_argument("--require-16k", action="store_true", help="Require 16 KiB ELF alignment for public release")
    release = parser.add_mutually_exclusive_group()
    release.add_argument("--release", action="store_true", help="Also build and verify a signed release")
    release.add_argument("--unsigned-release", action="store_true", help="Also check an unsigned CI build")
    args = parser.parse_args()
    os.chdir(verify.ROOT)
    verify.check_sources()
    subprocess.run([sys.executable, "-B", "-m", "unittest", "discover", "-s", "tools", "-p", "test_*.py"], check=True)
    command = ["gradlew.bat"] if os.name == "nt" else ["bash", "gradlew"]
    if args.offline:
        command.append("--offline")
    if args.strict:
        # Recompile Kotlin consumers on release checks, including code previously
        # compiled with inlined resource IDs before non-final R was enabled.
        command.append("-Pkotlin.incremental=false")
    command.extend([":app:testDebugUnitTest", ":app:lintDebug", ":app:assembleDebug",
                    ":app:assembleDebugAndroidTest"])
    if args.release or args.unsigned_release:
        command.append(":app:assembleRelease")
    subprocess.run(command, check=True)

    reports = Path("app/build/test-results/testDebugUnitTest").glob("TEST-*.xml")
    suites = [ET.parse(report).getroot() for report in reports]
    tests = sum(int(suite.get("tests", 0)) for suite in suites)
    if args.strict:
        verify.require(not any(int(suite.get("skipped", 0)) for suite in suites), "Skipped debug tests")
    verify.require(tests > 0, "No debug unit test results found")
    print(f"Debug unit tests: {tests}")
    verify.check_lint(args.strict)
    verify.check_apk("debug", True, args.strict or args.require_16k)
    if args.release or args.unsigned_release:
        apk = verify.check_apk("release", args.release, args.strict or args.require_16k)
        if args.unsigned_release and os.environ.get("GITHUB_OUTPUT"):
            with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as output:
                print(f"release_apk={apk.as_posix()}", file=output)


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as error:
        raise SystemExit(error.returncode)
