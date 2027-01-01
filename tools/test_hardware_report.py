"""Offline tests. All subprocesses, including adb, are replaced with fixed replies."""

import hashlib
from pathlib import Path
import subprocess
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))
import hardware_report as hardware

SERIAL = "PRIVATE12345"
APK = Path("private-folder/private-name.apk")
BASE = "/data/app/~~private-token==/com.lumaplay.app-private-path==/base.apk"
DIGEST = hashlib.sha256(b"sample").hexdigest()
VERSION = "dumpsys package com.lumaplay.app | grep -E '^[[:space:]]*(versionCode|versionName)='"
HASH = "sha256sum " + BASE


class HardwareReportTest(unittest.TestCase):
    def setUp(self):
        self.commands = []
        self.badging = "package: name='com.lumaplay.app' versionCode='57' versionName='4.0.0-rc1'"
        self.replies = {
            "get-state": "device",
            "get-serialno": SERIAL,
            "getprop ro.product.cpu.abilist": "arm64-v8a,armeabi-v7a,armeabi",
            "getprop ro.kernel.qemu": "",
            "getprop ro.boot.qemu": "0",
            "getprop ro.hardware": "chip",
            "getprop ro.build.version.sdk": "36",
            "getprop ro.product.model": "Phone 7",
            "getprop ro.soc.model": "Chip 8+",
            "getprop ro.build.version.release": "16",
            "getconf PAGE_SIZE": "16384",
            "pm path com.lumaplay.app": "package:" + BASE,
            HASH: DIGEST + "  " + BASE,
            VERSION: " versionCode=57 minSdk=24 targetSdk=36\n versionName=4.0.0-rc1",
        }
        for replacement in (patch.dict("os.environ", ANDROID_HOME="mock-sdk"),
                            patch.object(Path, "is_file", return_value=True),
                            patch.object(Path, "read_bytes", return_value=b"sample"),
                            patch.object(subprocess, "check_output", side_effect=self.fake)):
            replacement.start()
            self.addCleanup(replacement.stop)

    def fake(self, cmd, **options):
        self.assertEqual(options["stderr"], subprocess.DEVNULL)
        if Path(cmd[0]).stem == "aapt":
            return self.badging
        if "-jar" in cmd:
            self.assertEqual(cmd[3:5], ("verify", "--print-certs"))
            return "Signer #1 certificate DN: PRIVATE OWNER\nSigner #1 certificate SHA-256 digest: " + "b" * 64
        self.assertEqual(Path(cmd[0]).stem, "adb")
        self.assertEqual(cmd[1:3], ("-s", SERIAL))
        if cmd[3] not in ("get-state", "get-serialno"):
            self.assertEqual(cmd[3], "shell")
        key = " ".join(cmd[4:] if cmd[3] == "shell" else cmd[3:])
        self.commands.append(key)
        reply = self.replies[key]  # Any unlisted operation fails the test.
        if reply is None:
            raise subprocess.CalledProcessError(1, cmd, stderr=b"PRIVATE ERROR")
        return reply

    def test_report_checks_exact_installed_apk_and_leaves_manual_work_open(self):
        report = hardware.report(SERIAL, APK)
        for expected in ("Phone 7", "Chip 8+", "SDK 36", "16384 字节", "4.0.0-rc1", "versionCode 57",
                         DIGEST, "b" * 64, "待人工检查", "真实电视"):
            self.assertIn(expected, report)
        self.assertEqual(set(self.commands), set(self.replies))
        self.assertNotIn("private", report.lower())
        self.assertNotIn("[x]", report.lower())

    def test_redacts_device_fields_and_unknown_page_size(self):
        self.replies.update({"getprop ro.product.model": "Model " + SERIAL,
                             "getprop ro.soc.model": "Chip\n| PRIVATE |",
                             "getconf PAGE_SIZE": None})
        report = hardware.report(SERIAL, APK)
        self.assertNotIn("private", report.lower())
        self.assertIn("未确认，需人工核对", report)

    def test_rejects_emulator_network_serial_or_implicit_target(self):
        for serial in ("", "-d", "emulator-5592", "192.0.2.1:5555", "a b"):
            with self.subTest(serial=serial), self.assertRaises(SystemExit):
                hardware.report(serial, APK)
        self.assertFalse(self.commands)

    def test_wrong_device_stops_before_package_reads(self):
        for key, value in (("get-state", "unauthorized"), ("get-serialno", "OTHER"),
                           ("getprop ro.kernel.qemu", "1"), ("getprop ro.hardware", "ranchu"),
                           ("getprop ro.product.cpu.abilist", "x86_64,arm64-v8a")):
            with self.subTest(key=key), patch.dict(self.replies, {key: value}), self.assertRaises(SystemExit):
                hardware.report(SERIAL, APK)
        self.assertNotIn("pm path com.lumaplay.app", self.commands)

    def test_rejects_wrong_local_package_and_debuggable_builds_before_adb(self):
        for badging in (self.badging.replace(".app", ".app.debug"), self.badging + "\napplication-debuggable"):
            self.badging = badging
            with self.assertRaises(SystemExit):
                hardware.report(SERIAL, APK)
        self.assertFalse(self.commands)

    def test_rejects_ambiguous_or_unsafe_paths_before_hashing(self):
        for path in (BASE + "\npackage:" + BASE, BASE.replace("private-token", "bad;id"),
                     BASE.replace("lumaplay", "wrong"), ""):
            self.replies["pm path com.lumaplay.app"] = "package:" + path
            with self.assertRaises(SystemExit):
                hardware.report(SERIAL, APK)
        self.assertNotIn(HASH, self.commands)

    def test_version_hash_and_tool_failures_do_not_expose_private_values(self):
        for key, value in ((HASH, "0" * 64 + "  " + BASE), (HASH, None),
                           (VERSION, self.replies[VERSION] + "0"),
                           (VERSION, self.replies[VERSION].replace("57", "570"))):
            with self.subTest(key=key), patch.dict(self.replies, {key: value}), self.assertRaises(SystemExit) as error:
                hardware.report(SERIAL, APK)
            self.assertNotIn("private", str(error.exception).lower())


if __name__ == "__main__":
    unittest.main()
