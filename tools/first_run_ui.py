"""Read-only checks on a blank, dedicated debug emulator. Keeps locale and font size unchanged."""
import argparse
import re
import sys

sys.dont_write_bytecode = True
from smoke import Device, ENGLISH, MAIN, PACKAGE
from live_ui import bounds, dock_controls, page_control, tap_node

SHORTCUTS = ("观看历史", "我的收藏")
ENGLISH["片源与播放"] = "Sources and playback"


def capture(device, name, text, locale):
    device.capture(name, text)
    labels = {value for node in device.tree.iter("node") if node.get("package") == PACKAGE
              for value in (node.get("text"), node.get("content-desc")) if value}
    expected = ENGLISH[text] if locale == "en" else text
    if expected not in labels:
        raise RuntimeError(f"Missing {locale} label: {expected}")
    if locale == "en" and any(re.search(r"[\u4e00-\u9fff]", label) for label in labels):
        raise RuntimeError(f"Unexpected untranslated label on {name}")


def library_controls(tree, locale, package=PACKAGE, *, initial=True):
    """Accept paired or stacked buttons, never a second list of the same actions."""
    dock = tree.find(f".//node[@resource-id='{package}:id/bottom_dock']")
    if dock is None:
        raise RuntimeError("Missing bottom dock on Me")
    excluded = set(dock.iter("node"))
    page = [n for n in tree.iter("node") if n.get("package") == package and n not in excluded]

    def matches(node, key):
        return (ENGLISH[key] if locale == "en" else key) in (node.get("text"), node.get("content-desc"))

    forbidden = {"Offline", "Downloads", "离线", "离线缓存", "Viewing activity", "观影记录"}
    if any(n.get(field) in forbidden for n in page for field in ("text", "content-desc")):
        raise RuntimeError("Unexpected offline shortcut or old activity section on Me")
    heading = next((n for n in page if matches(n, "我的片库")), None)
    media = next((n for n in page if matches(n, "片源与播放")), None)
    limit = bounds(media)[1] if media is not None else bounds(dock)[1]
    actions = {}
    for key in SHORTCUTS:
        found = [n for n in page if matches(n, key)]
        if len(found) > 1 or (initial and not found):
            raise RuntimeError(f"Expected one top shortcut for {key}")
        if found and (bounds(found[0])[1] >= limit or (heading is None and media is None)):
            raise RuntimeError(f"Unexpected lower shortcut for {key}")
        if initial:
            buttons = [n for n in page if n.get("clickable") == "true" and found[0] in n.iter("node")]
            if len(buttons) != 1 or buttons[0].get("enabled") != "true":
                raise RuntimeError(f"Missing usable shortcut for {key}")
            actions[key] = buttons[0]
    if initial:
        if heading is None:
            raise RuntimeError("Missing My library heading")
        top = bounds(heading)[3]
        limit = min(limit, bounds(dock)[1])
        buttons = [n for n in page if n.get("clickable") == "true" and top <= bounds(n)[1] < limit]
        if len(buttons) != 2 or set(buttons) != set(actions.values()):
            raise RuntimeError("Expected only Watch history and Favorites above Sources and playback")
    return actions


def check_library_end(d, locale):
    # LazyColumn omits offscreen rows. Inspect overlapping viewports down to the
    # About text row, not the identically described version button at the top.
    about = ENGLISH["关于 LumaPlay"] if locale == "en" else "关于 LumaPlay"
    for _ in range(8):
        library_controls(d.tree, locale, initial=False)
        dock = d.tree.find(f".//node[@resource-id='{PACKAGE}:id/bottom_dock']")
        left, bottom, right, _ = bounds(dock)
        if any(n.get("package") == PACKAGE and n.get("text") == about and bounds(n)[3] <= bottom
               for n in d.tree.iter("node")):
            capture(d, "library-end", "关于 LumaPlay", locale)
            return
        x = str((left + right) // 2)
        d.run("shell", "input", "swipe", x, str(bottom * 3 // 4), x, str(bottom // 3), "550")
        d.wait("我的")
        dock_controls(d.tree, "我的")
    raise RuntimeError("Could not reach the About row on Me")


def exercise(d, locale):
    d.run("shell", "am", "start", "-W", "-f", "0x10008000", "-n", MAIN)
    capture(d, "home", "播放你的视频", locale)
    tabs = dock_controls(d.tree, "首页")
    tap_node(d, tabs["我的"])
    capture(d, "library", "我的片库", locale)
    library_controls(d.tree, locale)
    tap_node(d, dock_controls(d.tree, "我的")["离线"])
    capture(d, "storage", "本机存储", locale)
    tap_node(d, dock_controls(d.tree, "离线")["我的"])
    d.wait("我的片库")
    dock_controls(d.tree, "我的")
    for label, marker, name in (("观看历史", "暂无观看记录", "history"),
                                ("我的收藏", "暂无收藏影片", "favorites"),
                                ("订阅管理", "暂无订阅源", "subscriptions"),
                                ("播放与系统设置", "默认播放内核", "settings")):
        target = (library_controls(d.tree, locale)[label] if label in SHORTCUTS
                  else page_control(d, label, "我的"))
        tap_node(d, target)
        capture(d, name, marker, locale)
        d.back()
        d.wait("我的")
        dock_controls(d.tree, "我的")
        if label == "我的收藏":
            check_library_end(d, locale)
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
