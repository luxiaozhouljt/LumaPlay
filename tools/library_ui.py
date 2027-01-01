"""Exercise a seeded library on a dedicated debug emulator, never on a personal device."""

import argparse
import re
import subprocess
import sys
from pathlib import Path

sys.dont_write_bytecode = True
from smoke import Device, ENGLISH, MAIN, PACKAGE

ENGLISH.update({
    "共 4 条": "4 total", "共 2 条": "2 total", "搜索片名或来源": "Search titles or sources",
    "管理": "Manage", "全选": "Select all", "已选 2 项": "2 selected",
    "删除所选": "Delete selected", "删除 2 条观看记录？": "Delete 2 history entries?",
    "清除搜索": "Clear search", "片库中没有匹配的影片": "No matches in your library",
    "原片源不可用": "Source unavailable", "片名": "Title", "最近": "Recent",
    "清空全部": "Clear all", "清空全部收藏？": "Clear all favorites?",
})


def verify(args, history):
    subprocess.run([sys.executable, "-B", "-X", "utf8", str(Path(__file__).with_name("library_fixture.py")),
                    "--avd", args.avd, "--serial", args.serial, "verify", "--run", args.run,
                    "--history", history, "--collect", "ABCD"], check=True)


def expect_rows(tree, expected):
    # Check both labels so the two Orbit sources cannot silently trade places.
    labels = [n.get("text", "") for n in tree.iter("node") if n.get("package") == PACKAGE]
    titles = [text for text in labels if text in {"Orbit", "Forest", "River"}]
    sites = [text.split(" · ", 1)[0] for text in labels]
    sites = [site for site in sites if site in {"North", "South", "East", "West"}]
    fixture = {"A": ("Orbit", "North"), "B": ("Orbit", "South"),
               "C": ("Forest", "East"), "D": ("River", "West")}
    if titles != [fixture[key][0] for key in expected] or sites != [fixture[key][1] for key in expected]:
        raise RuntimeError(f"Unexpected test library order or selection ({len(titles)} entries)")


def exercise(device):
    def search(word):
        device.tap("搜索片名或来源")
        device.run("shell", "input", "text", word)
        device.run("shell", "input", "keyevent", "ENTER")

    device.run("shell", "am", "start", "-W", "-f", "0x10008000", "-n", MAIN)
    device.wait("添加订阅源")
    device.tap("我的")
    device.tap("观看历史")
    device.capture("history", "共 4 条")
    expect_rows(device.tree, "ABCD")
    device.tap("片名")
    device.wait("Forest")
    expect_rows(device.tree, "CABD")
    device.tap("最近")
    device.wait("Orbit")
    expect_rows(device.tree, "ABCD")
    search("orbit")
    device.capture("filtered", "2 / 4")
    expect_rows(device.tree, "AB")
    device.tap("管理")
    device.tap("全选")
    device.capture("selection", "已选 2 项")
    expect_rows(device.tree, "AB")
    if any(n.get("text") in {"清空全部", "Clear all"} for n in device.tree.iter("node")):
        raise RuntimeError("Clear all must not be available while filtered")
    device.tap("删除所选")
    device.capture("confirm", "删除 2 条观看记录？")
    device.back()
    device.wait("已选 2 项")
    expect_rows(device.tree, "AB")
    device.tap("删除所选")
    device.wait("删除 2 条观看记录？")
    device.tap("删除")
    device.capture("no-match", "片库中没有匹配的影片")
    device.tap("清除搜索")
    device.capture("remaining", "共 2 条")
    expect_rows(device.tree, "CD")
    device.tap("Forest")
    # The row also has an icon labelled "Source unavailable". Wait for the dialog title.
    device.wait("原片源不可用", lambda node: node.get("text") in {"原片源不可用", ENGLISH["原片源不可用"]})
    device.capture("unavailable", "原片源不可用")
    device.back()
    device.wait("共 2 条")
    device.back()
    device.tap("我的收藏")
    device.capture("favorites", "共 4 条")
    expect_rows(device.tree, "ABCD")
    search("north")
    device.capture("by-source", "1 / 4")
    expect_rows(device.tree, "A")
    device.tap("清除搜索")
    device.wait("共 4 条")
    expect_rows(device.tree, "ABCD")
    device.tap("管理")
    device.tap("清空全部")
    device.capture("cancel-clear", "清空全部收藏？")
    device.back()
    device.wait("全选")
    expect_rows(device.tree, "ABCD")
    device.back()
    device.wait("管理")
    device.back()
    device.wait("我的片库")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--avd", required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--run", required=True)
    args = parser.parse_args()
    if not re.fullmatch(r"[a-f0-9]{16}", args.run):
        parser.error("Specify the fixture ID printed by seed.")
    verify(args, "ABCD")
    device = Device(args)
    device.output.mkdir(parents=True, exist_ok=False)
    print("Evidence", device.output, flush=True)
    try:
        exercise(device)
    except Exception:
        focus = device.read("shell", "dumpsys", "window", "|", "grep", "mCurrentFocus", "||", "true")
        if PACKAGE + "/" in focus:
            (device.output / "failure.png").write_bytes(device.run("exec-out", "screencap", "-p"))
        raise
    finally:
        device.run("shell", "am", "force-stop", PACKAGE)
    verify(args, "CD")
