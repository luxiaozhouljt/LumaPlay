"""Use the installed debug and androidTest APKs on a disposable, named AVD.

In newest-first order, A and B are Orbit (North and South), C is Forest
(East), D is River (West). Keep the run ID printed before seeding.

    python tools/library_fixture.py --serial emulator-5592 --avd LumaAudit30 bulk
    python tools/library_fixture.py --serial emulator-5592 --avd LumaAudit30 seed
    python tools/library_fixture.py --serial emulator-5592 --avd LumaAudit30 verify --run RUN_ID --history CD --collect ABCD
    python tools/library_fixture.py --serial emulator-5592 --avd LumaAudit30 cleanup --run RUN_ID
"""

import argparse
import re
import secrets
import sys

sys.dont_write_bytecode = True
from device_checks import RUNNER
from smoke import Device


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--avd", required=True)
    parser.add_argument("action", choices=("seed", "verify", "cleanup", "bulk"))
    parser.add_argument("--run", help="16 lowercase hexadecimal digits, required for verify and cleanup")
    for table in ("history", "collect"):
        parser.add_argument("--" + table, help="Expected remaining letters in ABCD order, or - for none")
    args = parser.parse_args()
    if args.run is None and args.action in ("verify", "cleanup"):
        parser.error("Use --run with the ID printed by seed")
    if args.run is not None and not re.fullmatch(r"[a-f0-9]{16}", args.run):
        parser.error("Invalid run ID")
    expected = {"history": args.history, "collect": args.collect}
    for target in expected.values():
        if target is not None and (args.action != "verify" or not target or
                                   not re.fullmatch(r"-|A?B?C?D?", target)):
            parser.error("--history and --collect accept ordered IDs or - with verify only")

    device = Device(args)
    device.doctor()
    token = args.run or secrets.token_hex(8)
    suite = "library-" + args.action
    print(f"run={token}", flush=True)
    output = device.read("shell", "am", "instrument", "-w", "-r", "-e", "suite", suite,
                         "-e", "fixture", token, RUNNER).replace("\r", "")
    lines = output.splitlines()
    if "INSTRUMENTATION_CODE: -1" not in lines or f"INSTRUMENTATION_RESULT: passed={suite}" not in lines:
        failure = next((line for line in lines if line.startswith("INSTRUMENTATION_RESULT: failure=")), "")
        raise SystemExit(f"{suite} failed. Check the debug test APK and fixture preconditions. {failure}")
    prefix = "INSTRUMENTATION_RESULT: report="
    report = next((line[len(prefix):] for line in lines if line.startswith(prefix)), "")
    print(report)
    if args.action == "bulk":
        return
    if args.action in ("seed", "cleanup"):
        expected = dict.fromkeys(expected, "ABCD" if args.action == "seed" else "-")
    values = dict(field.split("=", 1) for field in report.split() if "=" in field)
    for table, target in expected.items():
        actual = values.get(table, "")
        if not actual or values.get(table + "Count") != str(len(actual.replace("-", ""))):
            raise SystemExit(f"Invalid {table} report")
        if target is not None and target != actual:
            raise SystemExit(f"Expected {table}={target}, got {actual}")


if __name__ == "__main__":
    main()
