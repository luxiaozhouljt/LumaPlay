"""Exercise the installed debug build on an explicitly named, disposable Android emulator."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import time
import uuid
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
PACKAGE = "com.lumaplay.app.debug"
MAIN = PACKAGE + "/com.github.tvbox.osc.ui.activity.MainActivity"
ENGLISH = {
    "首页": "Home", "直播": "Live", "离线": "Offline", "我的": "Me", "搜索": "Search",
    "播放你的视频": "Play your videos", "打开本地视频": "Open local video", "添加订阅源": "Add subscription",
    "使用帮助": "Help", "如何开始观看？": "How do I start watching?", "知道了": "Got it",
    "已固定": "Pinned", "固定到首页": "Pin to home", "取消固定": "Unpin", "继续观看": "Continue watching",
    "从头播放": "Play from start",
    "打开其他视频": "Open another video", "重试": "Retry",
    "试看 24 秒无声短片": "Play a silent 24-second sample", "月升 · 无声短片": "Moonrise · Silent sample",
    "我的片库": "My library", "播放与系统设置": "Playback & settings", "默认播放内核": "Default player",
    "暂无观看记录": "No watch history", "暂无收藏影片": "No favorites yet",
    "观看历史": "Watch history", "我的收藏": "Favorites", "本机存储": "Device storage",
    "订阅管理": "Subscriptions", "暂无订阅源": "No subscriptions yet", "添加订阅": "Add subscription",
    "本地导入": "Import file", "本地配置副本": "Local copy", "当前使用": "In use", "复制": "Copy",
    "启用此订阅？": "Use this subscription?", "信任并启用": "Trust and use", "取消": "Cancel",
    "关于 LumaPlay": "About LumaPlay", "项目许可": "Project license", "候选版": "Release candidate",
    "Commons Lang 3 许可": "Commons Lang 3 license", "Commons Lang 3 声明": "Commons Lang 3 notice",
    "Brotli 解码器许可": "Brotli decoder license",
    "删除": "Delete", "确定删除「订阅 1」吗？": "Delete “Subscription 1”?", "确定": "Confirm",
    "请输入完整的 http:// 或 https:// 地址，或选择本地导入":
        "Enter a full http:// or https:// URL, or choose Import file.",
    "无法播放。请检查文件是否可读，或换个视频试试。":
        "Cannot play this file. Check that it is readable or try another video.",
}


class Device:
    ui_package = PACKAGE

    def __init__(self, args):
        sdk = os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"]
        adb = "adb.exe" if os.name == "nt" else "adb"
        if not re.fullmatch(r"emulator-\d+", args.serial):
            raise SystemExit("Use a dedicated emulator, not a phone.")
        self.command = [str(Path(sdk) / "platform-tools" / adb), "-s", args.serial]
        if self.read("emu", "avd", "name").splitlines()[0] != args.avd:
            raise SystemExit("Serial does not belong to the requested AVD.")
        self.output = ROOT / "build" / "smoke" / time.strftime("%Y%m%d-%H%M%S")

    def run(self, *args):
        return subprocess.check_output([*self.command, *args], timeout=75)

    def read(self, *args):
        return self.run(*args).decode("utf-8").strip()

    def doctor(self):
        metadata = ROOT / "app/build/outputs/apk/debug/output-metadata.json"
        build = json.loads(metadata.read_text(encoding="utf-8"))
        version = build["elements"][0]
        info = self.read("shell", "dumpsys", "package", PACKAGE)
        if (build["applicationId"] != PACKAGE or
                f"versionCode={version['versionCode']} " not in info or
                f"versionName={version['versionName']}" not in info):
            raise SystemExit("Install the current debug APK on this test AVD first.")
        # Version numbers can be identical between successive local builds.
        path = self.read("shell", "pm", "path", PACKAGE)
        if not re.fullmatch(r"package:/data/app/[-a-zA-Z0-9_.~/+=]+/base\.apk", path):
            raise SystemExit("Expected a single installed debug APK.")
        installed = self.read("shell", "sha256sum", path.split(":", 1)[1]).split()[0]
        apk = metadata.parent / version["outputFile"]
        self.digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        if installed != self.digest:
            raise SystemExit("Installed APK has different contents. Reinstall the current debug build.")
        self.api = int(self.read("shell", "getprop", "ro.build.version.sdk"))
        if "targetSdk=36" not in info or any(p in info for p in
                ("MANAGE_EXTERNAL_STORAGE", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_VIDEO")):
            raise RuntimeError("Check installed target SDK and storage permissions")
        print(PACKAGE, version["versionName"], self.api, self.digest)
        for line in self.read("shell", "dumpsys", "activity", "activities").splitlines():
            if "ResumedActivity" in line:
                print(line.strip())

    def wait(self, label, predicate=None):
        deadline = time.monotonic() + 55
        while time.monotonic() < deadline:
            xml = self.read("exec-out", "uiautomator", "dump", "/dev/tty")
            if "</hierarchy>" not in xml:
                time.sleep(.4)
                continue
            tree = ET.fromstring(xml[:xml.index("</hierarchy>") + len("</hierarchy>")])
            for node in tree.iter("node"):
                if node.get("package") not in {self.ui_package, "com.google.android.documentsui", "com.android.documentsui"}:
                    continue
                if (any(value in (label, ENGLISH.get(label, label)) for value in
                        (node.get("text"), node.get("content-desc"), node.get("resource-id")))
                        and (predicate is None or predicate(node))):
                    self.tree = tree
                    return node
        raise RuntimeError(f"Control did not appear: {label}")

    def tap(self, label, predicate=None):
        node = self.wait(label, predicate)
        self.tap_node(node, label)

    def tap_node(self, node, label):
        x0, y0, x1, y1 = map(int, re.findall(r"\d+", node.get("bounds")))
        print("Tap", label, flush=True)
        self.run("shell", "input", "tap", str((x0+x1)//2), str((y0+y1)//2))

    def dismiss_fullscreen_hint(self):
        # Android can intercept Back until its first immersive-mode tutorial is closed.
        xml = self.read("exec-out", "uiautomator", "dump", "/dev/tty")
        if "</hierarchy>" not in xml:
            return
        tree = ET.fromstring(xml[:xml.index("</hierarchy>") + len("</hierarchy>")])
        system = [n for n in tree.iter("node") if n.get("package") in {"android", "com.android.systemui"}]
        if not any(n.get("text") in {"Viewing full screen", "全屏查看", "全屏显示"} for n in system):
            return
        for node in system:
            if node.get("text") in {"Got it", "知道了"} and node.get("clickable") == "true":
                self.tap_node(node, "Android fullscreen hint")
                time.sleep(1)
                return

    def capture(self, name, label):
        self.wait(label)
        ET.ElementTree(self.tree).write(self.output / (name + ".xml"), encoding="utf-8")
        (self.output / (name + ".png")).write_bytes(self.run("exec-out", "screencap", "-p"))
        print("Observed", label, flush=True)

    def back(self):
        self.run("shell", "input", "keyevent", "BACK")

    def frame(self, bounds=None):
        # Sample the middle of the video, away from the system clock and controls.
        raw = self.run("exec-out", "screencap")
        width, height, fmt = struct.unpack_from("<3I", raw)
        header = len(raw) - 4 * width * height
        if fmt not in (1, 2) or header not in (12, 16):
            raise RuntimeError("Expected RGBA or RGBX screencap on the test emulator")
        left, top, right, bottom = bounds or (0, 0, width, height // 2)
        return [raw[p:p+3] for y in range(top+(bottom-top)//3, bottom-(bottom-top)//3, 6)
                for x in range(left+30, right-30, 6) for p in [header + 4 * (y*width + x)]]

    def choose_document(self, filename):
        self.wait("Show roots")
        if not any(n.get("text") == filename for n in self.tree.iter("node")):
            self.tap("Show roots")
            self.tap("Downloads")
        self.capture("picker", filename)
        if self.api >= 35:
            self.tap(filename)
            return
        # DocumentsUI on API 30 ignores some injected taps on the grid. Use keyboard
        # focus and check the actual item before opening a document.
        self.run("shell", "input", "keyevent", "20", "20", "20", "20", "20")
        self.wait(filename)
        for row in self.tree.iter("node"):
            if row.get("focused") == "true" and any(n.get("text") == filename for n in row.iter("node")):
                print("Open", filename, flush=True)
                self.run("shell", "input", "keyevent", "ENTER")
                return
        raise RuntimeError("Expected a single matching fixture in the test picker")

    def import_document(self):
        self.tap("添加订阅源")
        self.wait("暂无订阅源")
        fixture = self.output / ("Luma-" + uuid.uuid4().hex[:8] + ".json")
        fixture.write_text('{"sites":[{"key":"test","name":"Luma-test","type":1,"api":"http://127.0.0.1:1/site"}]}',
                           encoding="utf-8")
        path = "/sdcard/Download/" + fixture.name
        self.run("push", str(fixture), path)
        try:
            self.tap("添加订阅")
            self.tap("本地导入")
            self.choose_document(fixture.name)
            self.capture("trust", "启用此订阅？")
            self.tap("android:id/button2")
            self.wait(PACKAGE + ":id/et_url")
            self.tap(PACKAGE + ":id/btn_cancel")
            self.capture("declined", "暂无订阅源")
            self.tap("添加订阅")
            self.tap("本地导入")
            self.choose_document(fixture.name)
            self.tap("信任并启用")
            self.capture("imported", "本地配置副本")
            if any(n.get("text") in ("复制", ENGLISH["复制"]) for n in self.tree.iter("node")):
                raise RuntimeError("Local file location must stay private")
            self.wait("当前使用")
        finally:
            self.run("shell", "rm", "-f", path)
        self.run("shell", "am", "force-stop", PACKAGE)
        self.run("shell", "am", "start", "-W", "-f", "0x10008000", "-n", MAIN)
        self.tap("我的")
        self.tap("订阅管理")
        self.capture("persisted", "本地配置副本")
        self.wait("当前使用")
        self.tap("删除")
        self.wait("确定删除「订阅 1」吗？")
        self.tap("确定")
        self.capture("removed", "暂无订阅源")
        self.back()
        self.capture("returned", "添加订阅源")

    def about(self):
        self.tap("我的")
        self.tap("关于 LumaPlay")
        self.capture("about", "项目许可")
        version = json.loads((ROOT / "app/build/outputs/apk/debug/output-metadata.json")
                             .read_text(encoding="utf-8"))["elements"][0]["versionName"]
        self.wait("v" + version)
        if "-rc" in version:
            self.wait("候选版")
        for title, marker, name in (("项目许可", "GNU AFFERO GENERAL PUBLIC LICENSE", "project"),
                                    ("Commons Lang 3 许可", "Apache License", "commons"),
                                    ("Commons Lang 3 声明", "Apache Commons Lang", "notice"),
                                    ("Brotli 解码器许可", "Copyright (c) 2009, 2010, 2013-2016 by the Brotli Authors.", "brotli")):
            self.wait("项目许可" if name == "project" else "关于 LumaPlay")
            if not any(node.get("text") in {title, ENGLISH[title]} for node in self.tree.iter("node")):
                self.run("shell", "input", "swipe", "420", "1220", "420", "600", "420")
            self.tap(title)
            self.capture(name, marker)
            self.back()
        self.wait("关于 LumaPlay")
        self.back()
        self.capture("returned", "我的片库")

    def exit_player(self):
        self.back()
        resumed = self.read("shell", "dumpsys", "activity", "activities")
        if any("ResumedActivity" in line and PACKAGE + "/" in line and "LocalPlayActivity" in line
               for line in resumed.splitlines()):
            self.back()

    def pin_record(self):
        return self.read("shell", "run-as", PACKAGE, "sh", "-c",
                         "'if [ -s no_backup/local-video-pin ]; then cat no_backup/local-video-pin; fi'")

    def pause_document(self):
        # A running timer can keep UI Automator from observing an idle hierarchy.
        # Wait for actual video motion before sending the shortcut. The app can
        # gain focus several seconds before decoding starts on a cold emulator.
        def moving():
            first = self.frame()
            time.sleep(.7)
            second = self.frame()
            return len(set(second)) > 16 and sum(a != b for a, b in zip(first, second)) > len(second) * .01

        original = self.pin_record()
        deadline = time.monotonic() + 50
        while time.monotonic() < deadline:
            focus = self.read("shell", "dumpsys", "window", "|", "grep", "mCurrentFocus", "||", "true")
            if PACKAGE + "/" not in focus or "LocalPlayActivity" not in focus:
                time.sleep(.5)
                continue
            # Do not mistake the transition from the picker for playback.
            if not moving() or not moving():
                continue
            for attempt in range(2):
                self.run("shell", "input", "keyevent", "KEYCODE_SPACE")
                time.sleep(1)
                if self.pin_record() != original:
                    raise RuntimeError("Space changed the pinned video")
                if not moving():
                    break
                if attempt == 0:
                    print("Still playing after initial key, checking player focus before retry", flush=True)
                    focus = self.read("shell", "dumpsys", "window", "|", "grep", "mCurrentFocus")
                    if PACKAGE + "/" not in focus or "LocalPlayActivity" not in focus:
                        raise RuntimeError("Player lost focus")
            else:
                raise RuntimeError("Video still playing after Space")
            self.wait(PACKAGE + ":id/local_toggle", lambda n: n.get("content-desc") in {"播放", "Play"})
            print("Playback paused via keyboard, pin unchanged", flush=True)
            return
        raise RuntimeError("No moving test video in the focused player")

    def check_read_grants(self, expected):
        permissions = self.read("shell", "dumpsys", "activity", "permissions", PACKAGE)
        if "URI PERMISSIONS" not in permissions:
            raise RuntimeError("Cannot inspect app grants on this emulator")
        persisted = [int(mode, 16) for mode in re.findall(r"\bpersisted=0x([0-9a-fA-F]+)", permissions)]
        grants = [mode for mode in persisted if mode]
        print(f"Persistent URI grants: {len(grants)}", flush=True)
        if grants != [1] * expected:
            raise RuntimeError("Unexpected persisted URI permissions on the test application")

    def pin_video(self, video):
        # Only exercise a new pin on the dedicated AVD. Never replace an existing selection.
        def elapsed():
            value = self.wait(PACKAGE + ":id/local_elapsed").get("text")
            result = 0
            for field in value.split(":"):
                result = result * 60 + int(field)
            return result

        def restart():
            self.run("shell", "am", "force-stop", PACKAGE)
            self.run("shell", "am", "start", "-W", "-f", "0x10008000", "-n", MAIN)

        if self.pin_record():
            raise RuntimeError("This test requires an empty pin slot")
        self.tap("打开本地视频")
        self.choose_document(video)
        self.pause_document()
        self.capture("paused", "固定到首页")
        self.check_read_grants(0)
        if self.wait(PACKAGE + ":id/tv_local_title").get("text") != video:
            raise RuntimeError("Wrong document opened")
        before = elapsed()
        self.tap(PACKAGE + ":id/local_forward")
        forward = elapsed()
        self.tap(PACKAGE + ":id/local_rewind")
        back = elapsed()
        print(f"Paused, forward, back (seconds): {before}, {forward}, {back}", flush=True)
        if abs(forward - before - 10) > 1 or abs(back - before) > 1:
            raise RuntimeError("Ten-second seek failed")
        self.tap(PACKAGE + ":id/local_forward")
        self.tap("固定到首页")
        self.capture("pinned", "取消固定")
        self.check_read_grants(1)
        self.tap(PACKAGE + ":id/open_another")
        self.wait("Show roots")
        self.back()
        self.capture("cancelled", "取消固定")
        if self.wait(PACKAGE + ":id/local_toggle").get("content-desc") not in {"播放", "Play"}:
            raise RuntimeError("Cancelling selection resumed a paused video")
        last = elapsed()
        self.exit_player()
        self.wait("继续观看")
        restart()
        self.capture("after-restart", "继续观看")
        self.check_read_grants(1)
        self.wait(video)
        self.tap("继续观看")
        self.pause_document()
        resumed = elapsed()
        self.capture("resumed", "取消固定")
        print(f"Before restart and after resume (seconds): {last}, {resumed}", flush=True)
        if last < 8 or resumed < last - 2 or self.wait(PACKAGE + ":id/tv_local_title").get("text") != video:
            raise RuntimeError("Playback did not resume the expected document")
        bar = self.wait(PACKAGE + ":id/local_seek")
        x0, y0, x1, y1 = map(int, re.findall(r"\d+", bar.get("bounds")))
        y = str((y0 + y1) // 2)
        self.run("shell", "input", "swipe", str((x0 + x1) // 2), y, str(x0 + 1), y, "600")
        if elapsed() != 0:
            raise RuntimeError("Failed to seek to the beginning")
        self.exit_player()
        self.capture("rewound", "从头播放")
        self.tap("取消固定")
        self.wait("播放你的视频")
        restart()
        self.capture("unpinned", "播放你的视频")
        self.check_read_grants(0)
        if self.pin_record():
            raise RuntimeError("Pin not removed")

    def sample(self):
        original = self.pin_record()
        if original:
            raise RuntimeError("Use a test emulator without a pinned video")
        self.tap("试看 24 秒无声短片")
        # The sample ends after 24 s. Multiple raw screencaps before the first
        # pause can consume the whole clip on an emulator under load.
        for _ in range(20):
            focus = self.read("shell", "dumpsys", "window", "|", "grep", "mCurrentFocus", "||", "true")
            if PACKAGE + "/" in focus and "LocalPlayActivity" in focus:
                break
            time.sleep(.4)
        else:
            raise RuntimeError("Sample player did not open")
        # Wait for a decoded frame. A focused activity can still be preparing Exo.
        for _ in range(7):
            if len(set(self.frame())) > 24:
                break
            time.sleep(.4)
        else:
            raise RuntimeError("No sample frame")
        # Establish keyboard focus after the touch gesture that launched playback.
        self.run("shell", "input", "keyevent", "KEYCODE_TAB")
        time.sleep(2)
        self.run("shell", "input", "keyevent", "KEYCODE_SPACE")
        time.sleep(.8)
        (self.output / "keyboard.png").write_bytes(self.run("exec-out", "screencap", "-p"))
        toggle = PACKAGE + ":id/local_toggle"
        self.wait(toggle, lambda n: n.get("content-desc") in {"播放", "Play"} and n.get("enabled") == "true")
        self.capture("sample", "月升 · 无声短片")
        if self.tree.find(f".//node[@resource-id='{PACKAGE}:id/local_pin']") is not None:
            raise RuntimeError("The sample must not offer a persistent grant")
        elapsed = PACKAGE + ":id/local_elapsed"
        def position():
            parts = self.tree.find(f".//node[@resource-id='{elapsed}']").get("text").split(":")
            return int(parts[-2]) * 60 + int(parts[-1])
        paused = position()
        if not 0 < paused < 24:
            raise RuntimeError("Sample timeline did not advance")
        self.run("shell", "input", "keyevent", "KEYCODE_MEDIA_FAST_FORWARD")
        self.capture("forward", elapsed)
        if abs(position() - min(paused + 10, 24)) > 1:
            raise RuntimeError("Fast forward failed")
        self.run("shell", "input", "keyevent", "KEYCODE_MEDIA_REWIND")
        self.wait(elapsed)
        if abs(position() - min(paused, 14)) > 1:
            raise RuntimeError("Rewind failed")
        self.run("shell", "input", "keyevent", "KEYCODE_F")
        time.sleep(2)
        self.dismiss_fullscreen_hint()
        full = self.run("exec-out", "screencap", "-p")
        width, height = struct.unpack_from(">II", full, 16)
        if width <= height:
            raise RuntimeError("Expected the landscape player")
        (self.output / "full.png").write_bytes(full)
        self.back()
        self.wait(PACKAGE + ":id/local_toggle")
        self.run("shell", "input", "keyevent", "KEYCODE_MEDIA_PLAY")
        time.sleep(1)
        first = self.frame()
        time.sleep(.8)
        second = self.frame()
        self.run("shell", "input", "keyevent", "KEYCODE_MEDIA_PAUSE")
        changed = sum(a != b for a, b in zip(first, second))
        if changed <= len(first) * .01 or len(set(second)) < 16:
            raise RuntimeError("No video motion after resuming")
        print(f"Sample resumed, {changed}/{len(first)} points changed", flush=True)
        self.tap("打开本地视频")
        self.wait("Show roots")
        self.back()
        self.capture("cancelled", "月升 · 无声短片")
        self.exit_player()
        self.capture("returned", "试看 24 秒无声短片")
        if self.pin_record() != original:
            raise RuntimeError("Sample modified the pinned video")
        print("Sample, seek, landscape, picker cancellation and return passed", flush=True)

    def drive(self, feature, video):
        self.output.mkdir(parents=True, exist_ok=False)
        print("Evidence", self.output, flush=True)
        self.run("shell", "am", "force-stop", PACKAGE)
        try:
            self.run("shell", "am", "start", "-W", "-f", "0x10008000", "-n", MAIN)
            self.capture("home", "添加订阅源")
            if feature == "sample":
                self.sample()
            elif feature == "about":
                self.about()
            elif feature == "welcome":
                self.tap("使用帮助")
                self.capture("help", "如何开始观看？")
                self.tap("知道了")
                self.tap("我的")
                self.capture("library", "打开本地视频")
                self.tap("打开本地视频")
                self.capture("picker", "Show roots")
                self.back()
                self.capture("cancelled", "我的片库")
                self.back()
                self.capture("returned", "添加订阅源")
            elif feature == "subscription":
                self.tap("添加订阅源")
                self.tap("添加订阅")
                self.capture("form", PACKAGE + ":id/et_url")
                self.tap(PACKAGE + ":id/btn_confirm")
                self.capture("rejected", "请输入完整的 http:// 或 https:// 地址，或选择本地导入")
                self.tap(PACKAGE + ":id/btn_cancel")
                self.capture("unchanged", "暂无订阅源")
            elif feature == "import":
                self.import_document()
            elif feature == "pin":
                self.pin_video(video)
            elif feature == "invalid":
                self.tap("打开本地视频")
                self.choose_document(video)
                self.capture("error", "重试")
                self.tap("重试")
                self.capture("retry", "无法播放。请检查文件是否可读，或换个视频试试。")
                self.tap("打开其他视频")
                self.wait("Show roots")
                self.back()
                self.capture("cancelled", "重试")
                self.exit_player()
                self.capture("returned", "添加订阅源")
            else:
                original = self.pin_record()
                self.tap("打开本地视频")
                self.choose_document(video)
                self.pause_document()
                self.capture("player", PACKAGE + ":id/open_another")
                if self.tree.find(f".//node[@resource-id='{PACKAGE}:id/tv_local_title']").get("text") != video:
                    raise RuntimeError("Wrong document opened")
                player = self.tree.find(f".//node[@resource-id='{PACKAGE}:id/player_container']")
                if player is None:
                    player = self.tree.find(f".//node[@resource-id='{PACKAGE}:id/player']")
                if player is None:
                    raise RuntimeError("No player bounds")
                bounds = list(map(int, re.findall(r"\d+", player.get("bounds"))))
                x0, y0, x1, y1 = bounds
                self.tap(PACKAGE + ":id/local_toggle")
                time.sleep(2)
                first = self.frame(bounds)
                time.sleep(1)
                second = self.frame(bounds)
                changed = sum(a != b for a, b in zip(first, second))
                print(f"Video samples changed: {changed}/{len(first)}", flush=True)
                if changed <= len(first) * .01 or len(set(second)) < 16:
                    raise RuntimeError("Expected moving test pattern in the player")
                self.run("shell", "input", "tap", str((x0+x1)//2), str((y0+y1)//2))
                time.sleep(.4)
                shot = self.run("exec-out", "screencap", "-p")
                if not shot.startswith(b"\x89PNG"):
                    raise RuntimeError("Could not capture the playing video")
                (self.output / "playing.png").write_bytes(shot)
                self.exit_player()
                self.capture("returned", "添加订阅源")
                if self.pin_record() != original:
                    raise RuntimeError("Playback controls changed the pinned video")
        except Exception:
            (self.output / "failure.png").write_bytes(self.run("exec-out", "screencap", "-p"))
            raise
        finally:
            self.run("shell", "am", "force-stop", PACKAGE)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--avd", required=True)
    parser.add_argument("--video", default="Luma-test.mp4", help="Unique name visible in the system picker")
    parser.add_argument("feature", choices=["doctor", "welcome", "sample", "subscription", "import", "about", "local", "pin", "invalid"])
    args = parser.parse_args()
    device = Device(args)
    device.doctor()
    if args.feature != "doctor":
        device.drive(args.feature, args.video)
