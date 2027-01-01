"""Offline tests for the forward-only APK upgrade check."""

from pathlib import Path
import sys
import unittest
from unittest.mock import Mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
from upgrade_check import first_install, require_upgrade


class UpgradeVersionTest(unittest.TestCase):
    def test_release_order_is_numeric_and_forward_only(self):
        versions = ("3.9.0", "3.10.0", "4.0.0-rc1", "4.0.0-rc2", "4.0.0-rc10",
                    "4.0.0", "4.0.1-rc1", "4.0.1", "4.1.0-rc1")
        for older, newer in zip(versions, versions[1:]):
            with self.subTest(older=older, newer=newer):
                require_upgrade((older, 56), (newer, 57))
                with self.assertRaises(SystemExit):
                    require_upgrade((newer, 56), (older, 57))

    def test_both_version_name_and_code_must_increase(self):
        for target in (("4.0.0-rc1", 58), ("4.0.0-rc2", 57), ("4.0.0", 56)):
            with self.subTest(target=target), self.assertRaises(SystemExit):
                require_upgrade(("4.0.0-rc1", 57), target)

    def test_noncanonical_versions_are_rejected_on_either_side(self):
        invalid = ("", "4", "4.0", "4.0.0.1", "v4.0.0", "04.0.0", "4.01.0", "4.0.00",
                   "4.0.0-rc", "4.0.0-rc0", "4.0.0-rc01", "4.0.0-RC1", "4.0.0-rc.1",
                   "4.0.0-rc-1", "4.0.0-rc１", "4.0.0-beta", "4.0.0+build", " 4.0.0", "4.0.0\n")
        for name in invalid:
            with self.subTest(name=name):
                with self.assertRaisesRegex(SystemExit, "Invalid versionName"):
                    require_upgrade((name, 56), ("5.0.0", 57))
                with self.assertRaisesRegex(SystemExit, "Invalid versionName"):
                    require_upgrade(("3.10.0", 56), (name, 57))

    def test_installed_candidate_must_match_exact_name_code_and_digest(self):
        device = Mock()
        stamp = "2027-01-01 09:40:21"
        dump = f"versionCode=60 minSdk=24\nversionName=4.0.0-rc10\nfirstInstallTime={stamp}"
        installed = ("4.0.0-rc10", 60, "a" * 64)
        for expected in (installed, ("4.0.0-rc1", 60, installed[2]),
                         (installed[0], 59, installed[2]), (installed[0], 60, "b" * 64)):
            with self.subTest(expected=expected):
                device.read.side_effect = [dump, "package:/data/app/example/base.apk", installed[2]]
                if expected == installed:
                    self.assertEqual(first_install(device, expected), stamp)
                else:
                    with self.assertRaises(SystemExit):
                        first_install(device, expected)


if __name__ == "__main__":
    unittest.main()
