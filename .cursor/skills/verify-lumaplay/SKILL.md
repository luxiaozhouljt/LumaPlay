---
name: verify-lumaplay
description: 在专用 Android 模拟器上验证 LumaPlay 的首次启动、历史与收藏、搜索、本地视频、订阅、16 KB 兼容性、脚本引擎、后台下载和 RTMP 播放，保留可复查的证据。
---

# 验证 LumaPlay

## Launch

使用仓库根目录的 PowerShell。需要 Git、Python 3、JDK 17、Android SDK 36。此工作区保留 Android 11 的 LumaAudit30、Android 16 的 LumaAudit36 和 LumaAudit36K 三个独立测试 AVD。它们使用 Google APIs x86_64 英语镜像，支持 ARM64 转译。其他工作区使用自己新建的同类 AVD，替换名称、路径和空闲偶数端口。使用空白测试环境，不接触个人设备和真实订阅。

```powershell
if (-not $env:ANDROID_HOME) { throw '请先将 ANDROID_HOME 指向 Android SDK' }
$trial = Join-Path $env:TEMP 'lumaplay-avd-validation'
$env:ANDROID_AVD_HOME = Join-Path $trial 'avd'
$env:ANDROID_EMULATOR_HOME = $trial
$avd = 'LumaAudit30'
$port = 5592
$serial = "emulator-$port"
$emulator = Join-Path $env:ANDROID_HOME 'emulator\emulator.exe'
& $emulator -list-avds
adb devices
```

Android 16 的 4 KB 环境用 LumaAudit36 和 5596，16 KB 环境用 LumaAudit36K 和 5598（镜像 `system-images;android-36;google_apis_ps16k;x86_64`），修改后再计算 `$serial`。若名称不在列表或端口已占用，先解决环境问题。已有实例仅可复用本次验证自行启动的设备。首次启动、安装和检查如下。

```powershell
Start-Process $emulator -WindowStyle Hidden -ArgumentList "-avd $avd -port $port -no-window -no-audio -no-snapshot -no-boot-anim -no-metrics -gpu swiftshader -network-user-mode-options restrict=on"
adb -s $serial wait-for-device
adb -s $serial emu avd name
adb -s $serial shell getprop sys.boot_completed
adb -s $serial shell getprop ro.product.cpu.abilist
adb -s $serial shell getconf PAGE_SIZE
```

名称必须匹配，等待启动值为 1，确认 ABI 中有 arm64-v8a。构建和安装以下调试包。首次下载依赖时需联网，本机缓存齐全时可加 `--offline`。

```powershell
python tools/check.py
if ($LASTEXITCODE) { throw 'Build failed' }
$dir = 'app/build/outputs/apk/debug'
$meta = Get-Content "$dir/output-metadata.json" -Raw | ConvertFrom-Json
if ($meta.applicationId -ne 'com.lumaplay.app.debug') { throw 'Unexpected package' }
adb -s $serial install -r --no-streaming "$dir/$($meta.elements[0].outputFile)"
adb -s $serial shell am start -W -n com.lumaplay.app.debug/com.github.tvbox.osc.ui.activity.MainActivity
```

无订阅时看到「打开本地视频」「添加订阅源」即就绪。没有账号、网络、订阅或服务器端口前置要求。一次只允许一个脚本控制同一个 AVD。

## Doctor

```powershell
python -X utf8 tools/smoke.py --serial $serial --avd $avd doctor
```

先核对模拟器名、调试包版本、API 和前台页面。脚本比较设备和本机构建的 APK SHA-256，同时核对版本号、目标 SDK 和存储权限。设备断连时先查 `adb devices`。不要重启共享 ADB 服务。系统桌面或 UI Automator 超时，先检查 failure.png 和前台窗口，等首次启动和重型构建结束，再重跑 doctor 和失败场景。PAGE_SIZE 为 4096 时需另测 16 KB 设备。

## Drive

按[功能地图](features/README.md)选择场景。脚本通过 UI Automator 找到实际控件，再用 ADB 点按。每个场景从未配置订阅的首页启动，重建调试版任务栈，保留应用数据。

```powershell
python -X utf8 tools/smoke.py --serial $serial --avd $avd welcome
python -X utf8 tools/smoke.py --serial $serial --avd $avd about
python -X utf8 tools/smoke.py --serial $serial --avd $avd sample
python -B -X utf8 tools/first_run_ui.py --serial $serial --avd $avd --locale en
python -X utf8 tools/smoke.py --serial $serial --avd $avd subscription
python -X utf8 tools/smoke.py --serial $serial --avd $avd import
python -X utf8 tools/smoke.py --serial $serial --avd $avd local
python -X utf8 tools/smoke.py --serial $serial --avd $avd pin --video Luma-resume.mp4
python -X utf8 tools/smoke.py --serial $serial --avd $avd invalid --video Luma-invalid.mp4
```

运行 local 前按[本地播放](features/local.md)放置测试片。测试失败时先看 failure.png，再用 doctor 检查实例。按[原生模块、离线与直播验证](features/native.md)运行设备测试，记录系统和应用进程页大小。未满足前置条件的路径标明未测和原因。

## Evidence

发布签名包额外执行[首页可见文案检查](features/welcome.md)。覆盖升级、备份预览、跨设备恢复和失败保留按[系统权限和备份恢复](features/settings.md)验证。模拟器完成后按[真机验收表](features/hardware.md)记录设备差异。

保留终端动作、退出码和脚本打印的 `build/smoke/时间戳`。检查成对的 PNG 和 XML，核对包名、动作前后的页面和数据变化。播放要有非零时间与实际画面，订阅校验失败后要确认列表未变。真实设备或自有配置的截图不入库。

## Cleanup

脚本在成功和失败后都会停止调试包。完成整轮验证或启动失败时，只退出由本轮自行启动、且名称和序列号均匹配的临时模拟器。若为本轮创建了专用测试片，退出前仅移除该文件。不要删除 `build/smoke`，再次核对证据仍在。

```powershell
adb -s $serial emu avd name
# 确认设备归属与测试片后执行
adb -s $serial shell rm -f /sdcard/Download/Luma-test.mp4
adb -s $serial emu kill
Get-ChildItem build/smoke -Recurse -Filter *.png
```

## Helpers

`tools/check.py` 负责构建与 APK 复查。`tools/smoke.py` 仅用 Python 标准库和 SDK 的 adb，支持 `--help`。Linux 需自行设置 SDK 环境并启动专用 AVD，可直接使用相同 Python 命令。
