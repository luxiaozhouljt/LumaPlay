# 系统权限和备份恢复

## Sub-features

- `notifications-denied` 按需请求通知，拒绝后保留设置和本地播放能力。
- `backup-settings` 导出 ZIP，修改设置，从刚刚导出的备份恢复并核对重启结果。

## How to get to it (user POV)

从「我的」进入「播放与系统设置」。上半部分有「后台播放 / 画中画」，向下滑到底部可见「配置备份与恢复」。

## Driving it with ADB

仅用没有真实数据的专用 AVD，先运行 doctor。通知路径需要 Android 13 以上的首次使用环境。备份路径要求下载队列已经停止。

1. 选「后台播放 / 画中画」中的「开启」。Android 16 英语镜像首次请求通知时点 Don’t allow。回到设置页核对仍显示「开启」，返回「我的片库」并运行 local。
2. 打开「配置备份与恢复」，选「导出备份文件」和「选择保存位置」，在 Downloads 点 SAVE。用 `adb -s $serial shell ls /sdcard/Download` 确认刚生成的 LumaPlay 时间戳 ZIP。归档应包含非空的 hawk 和 sqlite，两项 CRC 校验均应通过。
3. 将「后台播放 / 画中画」改为「关闭」，核对界面。打开「配置备份与恢复」，选「从文件恢复」，选中本轮刚导出的 ZIP。对照备份和本机历史、收藏数量，核对订阅数及缺失本地文件的提示。先取消，确认设置仍为关闭。重新选择后点「恢复」。损坏文件应在显示确认框之前失败。
4. 重启后进入同一设置页，确认后台播放显示「开启」。保留修改前后、确认框与恢复结果截图。只移除本轮创建的测试 ZIP。

## Gotchas

已有通知选择记录时系统弹窗可能不再出现，请换用新的空白测试实例。备份含敏感内容，不上传、不放入截图证据目录。手动跨设备验证用相同的合成片库，在另一台专用空白模拟器选取刚导出的旧版文件，对照历史、收藏、订阅，再清理本轮合成记录及临时文件。

## 从旧版覆盖升级并验证恢复

在两台专用模拟器上分别执行。升级前目标实例应安装旧调试包与同版本测试包，片库、订阅、下载和缓存须为空。将 `$baseline` 设为与设备当前版本完全一致的旧调试 APK 路径。只在主机构建新版，保留旧版安装，交给第一条命令执行覆盖升级。

```powershell
python -B -X utf8 tools/upgrade_check.py --serial $serial --avd $avd --baseline $baseline
python -B -X utf8 tools/device_checks.py --serial $serial --avd $avd --backup --playback --network-recovery
```

1. 核对 `upgrade.txt` 的旧版与新版摘要、首次安装时间和 `PASS`。新版 `library-verify.txt` 应有 `fields=verified`，包括同名两条记录的来源顺序、片名、集数和时间。设置往返检查中文、整数、布尔值和订阅对象列表，最后只删除此次样例。若失败，记录运行标识并按脚本给出的精确命令核对，不要清空数据或强制降级。
2. 第二条命令在当前空白调试版创建独立样例。检查 `backup.txt` 中的预览统计、取消、截断 ZIP、无效历史、设置类型冲突、保留本机密钥、暂停中的下载任务和缓存。中断检查模拟 Room 事务有无完成标记的两种状态，两次调用恢复应得到一致的结果。16 KB 环境额外传入 `--require-16k`。

## 升级兼容性

在专用 4 KB AVD 的旧版调试包上放置合成数据。必须确认 AVD 属于本轮验证，包名为 `com.lumaplay.app.debug`，没有真实订阅、下载和观看记录。旧包与新版必须使用同一调试签名。构建新版测试 APK 后，在升级应用前运行以下命令。

```powershell
if ((adb -s $serial emu avd name | Select-Object -First 1) -ne $avd) { throw 'Wrong AVD' }
$runner = 'com.lumaplay.app.debug.test/com.github.tvbox.osc.verification.DeviceChecks'
adb -s $serial install -r --no-streaming app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s $serial shell am instrument -w -r -e suite settings-seed $runner
```

确认输出 `passed=settings-seed` 和 `INSTRUMENTATION_CODE: -1`。用上文操作导出测试 ZIP，保留到验证结束。用 `adb -s $serial install -r` 覆盖为本轮主 APK，执行 doctor 核对哈希，再执行下列检查。不要卸载应用、清除数据或再次写入种子。

```powershell
adb -s $serial shell am instrument -w -r -e suite settings-verify $runner
```

确认输出 `passed=settings-verify` 和 `INSTRUMENTATION_CODE: -1`。此项先读回旧中文字符串、布尔值、整数和两条订阅对象，再改写、重读并删除四个专用键。任何一项失败都要先查清原因。跨设备时在另一台空白 16 KB 测试 AVD 安装新版和测试包，通过系统选择器恢复刚才的测试 ZIP，重启后仅运行 settings-verify。同名测试键在成功后已经移除，不能原地重复 verify。
