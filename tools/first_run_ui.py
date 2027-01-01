"""Read-only checks on a blank, dedicated debug emulator. Keeps locale and font size unchanged."""
import argparse
import re
import sys

sys.dont_write_bytecode = True
from smoke import Device, ENGLISH, MAIN, PACKAGE
from live_ui import dock_controls, page_control, tap_node


def capture(device, name, text, locale):
    device.capture(name, text)
    labels = {value for node in device.tree.iter("node") if node.get("package") == PACKAGE
              for value in (node.get("text"), node.get("content-desc")) if value}
    expected = ENGLISH[text] if locale == "en" else text
    if expected not in labels:
        raise RuntimeError(f"Missing {locale} label: {expected}")
    if locale == "en" and any(re.search(r"[\u4e00-\u9fff]", label) for label in labels):
        raise RuntimeError(f"Unexpected untranslated label on {name}")


def exercise(d, locale):
    d.run("shell", "am", "start", "-W", "-f", "0x10008000", "-n", MAIN)
    capture(d, "home", "播放你的视频", locale)
    tabs = dock_controls(d.tree, "首页")
    tap_node(d, tabs["离线"])
    capture(d, "storage", "本机存储", locale)
    tap_node(d, dock_controls(d.tree, "离线")["我的"])
    capture(d, "library", "我的片库", locale)
    dock_controls(d.tree, "我的")
    for label, marker, name in (("观看历史", "暂无观看记录", "history"),
                                ("我的收藏", "暂无收藏影片", "favorites"),
                                ("订阅管理", "暂无订阅源", "subscriptions"),
                                ("播放与系统设置", "默认播放内核", "settings")):
        tap_node(d, page_control(d, label, "我的"))
        capture(d, name, marker, locale)
        d.back()
        d.wait("我的")
        dock_controls(d.tree, "我的")
    d.back()
    capture(d, "returned", "播放你的视频", locale)
    dock_controls(d.tree, "首页")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--avd", required=True)
    parser.add_argument("--locale", required=True, choices=("zh", "en"))
    args = parser.parse_args()
    device = Device(args)
    device.doctor()
    device.output.mkdir(parents=True, exist_ok=False)
    print("Evidence", device.output, flush=True)
    try:
        exercise(device, args.locale)
    except Exception:
        focus = device.read("shell", "dumpsys", "window", "|", "grep", "mCurrentFocus", "||", "true")
        if PACKAGE + "/" in focus:
            (device.output / "failure.png").write_bytes(device.run("exec-out", "screencap", "-p"))
        raise
    finally:
        device.run("shell", "am", "force-stop", PACKAGE)
