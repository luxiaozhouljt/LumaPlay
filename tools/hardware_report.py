"""Check one authorized ARM64 phone against a trusted release APK and print Markdown.

    python -B -X utf8 tools/hardware_report.py --serial SERIAL --apk RELEASE.apk

Read-only. No install, launch, instrumentation, settings changes or device enumeration.
"""

import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys

sys.dont_write_bytecode = True
from verify import APP_IDS, require

PACKAGE = APP_IDS["release"]
EXE = ".exe" if os.name == "nt" else ""


def read(*command, optional=False):
    # Never echo a command, raw device output or tool diagnostics into a report.
    try:
        return subprocess.check_output(command, stderr=subprocess.DEVNULL, encoding="utf-8",
                                       timeout=45).strip()
    except (OSError, subprocess.SubprocessError, UnicodeError):
        if optional:
            return ""
        raise SystemExit("读取失败。请检查 SDK、JDK、发布包、设备连接和 USB 调试授权。") from None


def local_info(sdk, apk):
    require(not str(apk).startswith(("//", "\\\\")) and apk.suffix.lower() == ".apk" and apk.is_file(),
            "请指定本地发布 APK。")
    tools = sdk / "build-tools/36.0.0"
    apk = apk.absolute()
    badging = read(tools / ("aapt" + EXE), "dump", "badging", apk)
    fields = dict(re.findall(r"(\w+)='([^']*)'", badging.partition("\n")[0]))
    name, code = fields.get("versionName", ""), fields.get("versionCode", "")
    require(fields.get("name") == PACKAGE and "application-debuggable" not in badging
            and re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+(?:-rc[1-9][0-9]*)?", name)
            and re.fullmatch(r"[1-9][0-9]*", code), "请选择 LumaPlay 非调试发布包。")
    java = Path(os.environ["JAVA_HOME"]) / "bin/java" if os.environ.get("JAVA_HOME") else "java"
    signed = read(java, "-jar", tools / "lib/apksigner.jar", "verify", "--print-certs", apk)
    certs = re.findall(r"^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-fA-F]{64})$", signed, re.M)
    require(len(certs) == 1, "未能确认唯一发布签名，请核对 APK 来源。")
    return name, code, hashlib.sha256(apk.read_bytes()).hexdigest(), certs[0].lower()


def report(serial, apk):
    require(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_-]{0,127}", serial)
            and not serial.lower().startswith("emulator-"), "请明确指定已授权的真机 USB 序列号。")
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    require(home, "请设置 ANDROID_HOME。")
    sdk = Path(home)
    name, code, digest, certificate = local_info(sdk, apk)
    adb = (sdk / "platform-tools" / ("adb" + EXE), "-s", serial)

    def shell(*args, optional=False):
        return read(*adb, "shell", *args, optional=optional)

    def prop(key):
        return shell("getprop", "ro." + key)

    def label(value):
        if serial.casefold() in value.casefold() or not re.fullmatch(r"[\w .()+-]{1,64}", value):
            return "未确认"
        return value

    require(read(*adb, "get-state") == "device" and read(*adb, "get-serialno") == serial,
            "设备未授权或与指定序列号不符。")
    abi = prop("product.cpu.abilist")
    require(re.fullmatch(r"arm64-v8a(?:,armeabi(?:-v7a)?)*", abi)
            and prop("kernel.qemu") in ("", "0") and prop("boot.qemu") in ("", "0")
            and prop("hardware").lower() not in ("goldfish", "ranchu", "cuttlefish"),
            "仅接受 ARM64 真机。")
    sdk_level = prop("build.version.sdk")
    require(re.fullmatch(r"[0-9]{2,3}", sdk_level), "无法读取 Android SDK 版本。")
    model = label(prop("product.model"))
    soc = label(prop("soc.model") or prop("board.platform"))
    android = label(prop("build.version.release"))
    page = shell("getconf", "PAGE_SIZE", optional=True)
    page = page + " 字节" if page in ("4096", "16384") else "未确认，需人工核对"

    # ADB passes shell arguments through the device shell. Accept only a single package-owned path.
    path = shell("pm", "path", PACKAGE)
    require(re.fullmatch(rf"package:/data/app/(?:~~[-\w+=]+/)?{re.escape(PACKAGE)}-[-\w+=]+/base\.apk",
                         path, re.ASCII), "未找到唯一的 LumaPlay 发布 APK。")
    base = path.partition(":")[2]
    installed = shell("sha256sum", base)
    require(re.fullmatch(digest + r"[ \t]+" + re.escape(base), installed), "实装 APK 的 SHA-256 与本地不符或无法读取。")
    versions = shell(f"dumpsys package {PACKAGE} | grep -E '^[[:space:]]*(versionCode|versionName)='")
    require(re.findall(r"^\s*versionName=(\S+)", versions, re.M) == [name]
            and re.findall(r"^\s*versionCode=(\S+)", versions, re.M) == [code],
            "实装版本与本地发布包不符或无法确认。")
    return f"""# LumaPlay 真机验收记录

本工具仅核对安装包，未启动应用。以下人工验收项均待检查。

| 项目 | 只读核对结果 |
| --- | --- |
| 机型 / 芯片 | `{model}` / `{soc}` |
| 系统 | Android `{android}`（SDK {sdk_level}） |
| ABI | `{abi}` |
| 内存页 | {page} |
| 已安装 | `{PACKAGE}` {name}（versionCode {code}） |
| 实装 SHA-256（与本地一致） | `{digest}` |
| 本地 APK 签名证书 SHA-256 | `{certificate}` |

## 待人工检查

按仓库 `.cursor/skills/verify-lumaplay/features/hardware.md` 逐项记录操作、结果和复现条件。
请分别覆盖 4096 和 16384 字节设备，只保留脱敏信息。

- [ ] 对照可信发布记录核对证书指纹和 APK 摘要
- [ ] 有数据升级，核对首次安装时间、偏好、片库、下载与固定视频
- [ ] 订阅确认、取消、切换与移除
- [ ] 断网核对关于页版本与声明
- [ ] 换机恢复与缺失文件提示
- [ ] 冷启动、播放和解码、后台恢复及 16 KB 回退
- [ ] 无障碍，检查 TalkBack 和大字操作
- [ ] 播放与下载通知互不干扰
- [ ] 弱网与切网，核对续传、暂停和流量限制
- [ ] 真实电视 DLNA 播放、断开与重连"""


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter,
                                     allow_abbrev=False)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk", type=Path, required=True)
    args = parser.parse_args()
    try:
        print(report(args.serial, args.apk))
    except OSError:
        raise SystemExit("无法读取本地 APK 或写入验收记录。") from None


if __name__ == "__main__":
    main()
