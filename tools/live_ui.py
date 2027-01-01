"""Check the bottom dock and empty Live page on a dedicated, unsubscribed debug AVD."""

import argparse
import re
import sys

sys.dont_write_bytecode = True
from smoke import Device, ENGLISH, MAIN, PACKAGE

ENGLISH.update({
    "添加直播列表": "Add live channels",
    "从文件导入": "Import playlist file",
    "输入列表地址": "Enter playlist URL",
    "添加": "Add", "取消": "Cancel",
    "请输入完整的 HTTP 或 HTTPS 地址": "Enter a full HTTP or HTTPS URL",
})
TABS = ("首页", "直播", "离线", "我的")
PICKERS = {"com.android.documentsui", "com.google.android.documentsui"}


def bounds(node):
    left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
    if right <= left or bottom <= top:
        raise RuntimeError("Control has no visible touch area")
    return left, top, right, bottom


def tap_node(device, node):
    left, top, right, bottom = bounds(node)
    device.run("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))


def labelled(node, label):
    return any(value in (label, ENGLISH.get(label, label)) for value in (node.get("text"), node.get("content-desc")))


def dock_controls(tree, selected):
    dock = tree.find(f".//node[@resource-id='{PACKAGE}:id/bottom_dock']")
    if dock is None:
        raise RuntimeError("Missing bottom dock")
    # Compose can put the label on a child and omit Click on an already selected tab.
    controls = [n for n in dock.iter("node") if n.get("selected") == "true" or n.get("clickable") == "true"]
    if len(controls) != len(TABS):
        raise RuntimeError("Expected all four tabs and no search action. Use a blank AVD with Live enabled.")
    result = {}
    for label in TABS:
        matches = [n for n in controls if any(labelled(child, label) for child in n.iter("node"))]
        if len(matches) != 1 or matches[0] in result.values():
            raise RuntimeError(f"Expected one distinct dock control for {label}")
        node = matches[0]
        if node.get("enabled") != "true" or (node.get("selected") == "true") != (label == selected):
            raise RuntimeError(f"Incorrect dock state for {label} on {selected}")
        bounds(node)
        result[label] = node
    return result


def page_control(device, label, tab="直播"):
    # With large text, a control can be below the fold or covered by the dock.
    for direction in (1, 1, 1, -1, -1, -1, 0):
        dock = device.tree.find(f".//node[@resource-id='{PACKAGE}:id/bottom_dock']")
        left, bottom, right, _ = bounds(dock)
        for node in device.tree.iter("node"):
            if node.get("package") == PACKAGE and labelled(node, label):
                _, top, _, end = map(int, re.findall(r"-?\d+", node.get("bounds")))
                if end > top and 0 < (top + end) // 2 < bottom:
                    return node
        if not direction:
            break
        x = str((left + right) // 2)
        start, end = str(bottom * 3 // 4), str(bottom // 3)
        if direction < 0:
            start, end = end, start
        device.run("shell", "input", "swipe", x, start, x, end, "450")
        device.wait(tab)
    raise RuntimeError(f"Action is unreachable: {label}")


def reject_invalid_address(device):
    tap_node(device, page_control(device, "输入列表地址"))
    device.wait("取消")
    fields = [n for n in device.tree.iter("node")
              if n.get("package") == PACKAGE and n.get("class") == "android.widget.EditText"]
    if len(fields) != 1 or fields[0].get("enabled") != "true":
        raise RuntimeError("Expected one editable playlist URL")
    tap_node(device, fields[0])
    device.run("shell", "input", "text", "invalid")
    device.wait("添加")
    if not any("invalid" in n.get("text", "") for n in device.tree.iter("node") if n.get("package") == PACKAGE):
        raise RuntimeError("The playlist URL field did not receive the test input")
    if "mInputShown=true" in device.read("shell", "dumpsys", "input_method"):
        device.back()
    device.tap("添加")
    error = "请输入完整的 HTTP 或 HTTPS 地址"
    device.wait("取消")
    if not any(labelled(n, error) for n in device.tree.iter("node")):
        # The supporting text is inside the scrollable dialog body.
        body = next((n for n in device.tree.iter("node") if n.get("scrollable") == "true"
                     and n.find(".//node[@class='android.widget.EditText']") is not None), None)
        if body is not None:
            left, top, right, bottom = bounds(body)
            x, inset = str((left + right) // 2), (bottom - top) // 6
            device.run("shell", "input", "swipe", x, str(bottom - inset), x, str(top + inset), "450")
    device.capture("invalid-url", error)
    device.tap("取消")


def exercise(device):
    # Rebuild only the debug task stack. No storage reset, fixtures or system setting changes.
    device.run("shell", "am", "start", "-W", "-f", "0x10008000", "-n", MAIN)
    device.capture("home", "播放你的视频")
    tabs = dock_controls(device.tree, "首页")
    tap_node(device, tabs["直播"])
    device.capture("live", "添加直播列表")
    dock_controls(device.tree, "直播")
    reject_invalid_address(device)
    device.wait("直播")
    dock_controls(device.tree, "直播")
    tap_node(device, page_control(device, "从文件导入"))
    device.wait("android:id/content", lambda n: n.get("package") in PICKERS)
    # Do not record the file listing or select a file.
    device.back()
    device.wait("直播")
    page_control(device, "添加直播列表")
    device.capture("picker-cancelled", "添加直播列表")
    tabs = dock_controls(device.tree, "直播")
    for tab, marker, name in (("离线", "本机存储", "offline"),
                              ("我的", "我的片库", "me"),
                              ("首页", "播放你的视频", "returned")):
        tap_node(device, tabs[tab])
        device.capture(name, marker)
        tabs = dock_controls(device.tree, tab)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--avd", required=True)
    device = Device(parser.parse_args())
    device.doctor()
    device.output.mkdir(parents=True, exist_ok=False)
    print("Evidence", device.output, flush=True)
    try:
        exercise(device)
    except Exception:
        focus = device.read("shell", "dumpsys", "window", "|", "grep", "mCurrentFocus", "||", "true")
        if PACKAGE + "/" in focus:
            (device.output / "failure.png").write_bytes(device.run("exec-out", "screencap", "-p"))
        raise
