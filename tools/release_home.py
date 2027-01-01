"""Cold-start the signed release on an explicitly named blank test AVD and check its rendered labels."""

import argparse
import hashlib
import json
import re
import sys
import time
from xml.etree import ElementTree as ET

sys.dont_write_bytecode = True
from smoke import Device, ENGLISH, MAIN, PACKAGE, ROOT
from verify import require

RELEASE = "com.lumaplay.app"
LABELS = ("播放你的视频", "打开本地视频", "添加订阅源", "试看 24 秒无声短片", "使用帮助", "首页", "直播", "离线", "我的")


def verify_install(device):
    folder = ROOT / "app/build/outputs/apk/release"
    meta = json.loads((folder / "output-metadata.json").read_text(encoding="utf-8"))
    require(meta["applicationId"] == RELEASE and meta["variantName"] == "release", "Expected release metadata")
    element, = meta["elements"]
    digest = hashlib.sha256((folder / element["outputFile"]).read_bytes()).hexdigest()
    path = device.read("shell", "pm", "path", RELEASE)
    require(re.fullmatch(r"package:/data/app/[-a-zA-Z0-9_.~/+=]+/base\.apk", path),
            "Install the current single release APK on the dedicated AVD first")
    actual = device.read("shell", "sha256sum", path.split(":", 1)[1]).split()[0]
    require(actual == digest, "Installed release differs from local build")
    return element["versionName"], digest


def check(device, locale):
    version, digest = verify_install(device)
    expected = {ENGLISH[key] if locale == "en" else key for key in LABELS}
    device.output.mkdir(parents=True, exist_ok=False)
    print("Evidence", device.output, flush=True)
    try:
        start = device.read("shell", "am", "start", "-W", "-S", "-n", MAIN.replace(PACKAGE, RELEASE))
        require("Status: ok" in start, "Launch failed")
        deadline = time.monotonic() + 45
        while time.monotonic() < deadline:
            xml = device.read("exec-out", "uiautomator", "dump", "/dev/tty")
            if "</hierarchy>" not in xml:
                continue
            tree = ET.fromstring(xml[:xml.index("</hierarchy>") + len("</hierarchy>")])
            labels = {node.get(field) for node in tree.iter("node") if node.get("package") == RELEASE
                      for field in ("text", "content-desc") if node.get(field)}
            require(not any(re.search(r"%\d+\$[ds]", s) for s in labels), "Unformatted placeholder on release home")
            if expected <= labels:
                (device.output / "home.png").write_bytes(device.run("exec-out", "screencap", "-p"))
                report = f"{version} SHA-256 {digest}\n{start}\nVerified {locale} labels: " + " | ".join(sorted(expected))
                (device.output / "home.txt").write_text(report + "\n", encoding="utf-8")
                print(report)
                return
        raise SystemExit("Expected the blank release home. Check language, labels and foreground window.")
    finally:
        device.run("shell", "am", "force-stop", RELEASE)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--avd", required=True)
    parser.add_argument("--locale", required=True, choices=("zh", "en"))
    args = parser.parse_args()
    check(Device(args), args.locale)
