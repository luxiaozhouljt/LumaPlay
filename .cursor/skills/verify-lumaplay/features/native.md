# QuickJS、后台下载与 RTMP

## 运行前

按 [SKILL.md](../SKILL.md) 启动专用模拟器，用同一次 `python tools/check.py` 构建的调试包和测试包。先安装调试包，脚本会核对设备和版本，再安装 `com.lumaplay.app.debug.test`。仅用没有任何订阅、自定义直播地址或下载记录的空白实例，不要清空已有数据。每次只运行一个脚本。

## 运行检查

在仓库根目录的 PowerShell 中，按当前已启动的实例选择一条命令。默认运行 QuickJS 和离线下载，样片已随测试包提供。

```powershell
# Android 11，API 30
python -X utf8 tools/device_checks.py --serial emulator-5592 --avd LumaAudit30

# Android 16，API 36，专用 16 KiB 页镜像
python -X utf8 tools/device_checks.py --serial emulator-5598 --avd LumaAudit36K --require-16k
```

要加测 RTMP，准备 MediaMTX v1.23.0 和支持 `libx264` 的 FFmpeg。以下路径按本机安装位置替换。脚本在主机回环地址推送无声测试图。设备端 `tcp:19358` 须空闲，脚本不会覆盖已有反向转发。

```powershell
$mtx = Join-Path $env:TEMP 'lumaplay-media34\official\mediamtx.exe'
# 此工作区使用 imageio-ffmpeg。也可直接填入 ffmpeg.exe 的完整路径。
$ffmpeg = python -c "import imageio_ffmpeg; print(imageio_ffmpeg.get_ffmpeg_exe())"
python -X utf8 tools/device_checks.py --serial emulator-5598 --avd LumaAudit36K --require-16k --mediamtx "$mtx" --ffmpeg "$ffmpeg"
```

## 离线播放与历史

在无痕关闭且历史、下载、订阅都为空的专用模拟器上追加 `--playback`。从下载列表实际打开内置样片，待播放器输出进度后暂停。两条记录共用同一文件，只有点选的第二集应写入历史和进度。另测损坏文件和无 ID 且路径有歧义的旧播放列表，两者都不应新增历史。检查 `playback.txt`。

## 断网、暂停与删除

可选参数 `--network-recovery` 会临时开启指定模拟器的飞行模式，结束前关闭。限 API 30 以上、飞行模式原来关闭的空白测试实例。不要在其他实例上运行。若脚本被强行终止，先核对设备名，用 `adb -s $serial shell cmd connectivity airplane-mode` 检查，必要时执行同一命令并追加 `disable`。

```powershell
python -X utf8 tools/device_checks.py --serial $serial --avd $avd --network-recovery --playback
```

1. 在断网时加入两集，仅手动暂停第二集。第一集显示「等待网络连接」，第二集显示「已暂停」。两集都没有向回环服务器发送请求。
2. 长按第二集，核对删除确认只指向这一集，点「取消」。恢复网络后第一集先写入 4096 字节，再断网。确认第一集仍在等待且保留已有字节。再次联网后核对 Range 和 If-Range、完整样片字节和清理结果。第二集全程保持暂停。对照 `network-wait.png`、`network-delete.png`、`network-cancelled.png`、`network-interrupted.png` 和 `network.txt`，中英文界面均可测试。
3. 手工扩展验证时，先打开整组删除确认框，在确认前从另一入口入队同名新任务。确认后只应删除原来的集数。再开启「离线缓存仅使用 Wi-Fi」并从 Wi-Fi 切到移动网络，确认通知栏和详情页同时等待 Wi-Fi，连回后自动恢复。两项需要额外的测试源或可切换网络环境。

## 观察与排查

查看终端打印的 `build/smoke/<时间戳>`，先核对 `device.txt` 中的 AVD、API、页大小和安装包 SHA-256。每项都应有 `passed=<项目名>`、`INSTRUMENTATION_CODE: -1`，且 `process_page_size` 与设备页大小一致。`--require-16k` 要求两者均为 16384。脚本遇错即停，后续未执行项和未启用的 RTMP 记为未测。

| 证据 | 通过条件 | 失败时先查 |
| --- | --- | --- |
| `native.txt` | 4 KB 上加载 IJK，16 KB 上 IJK 自动改用 Exo 且退出可选列表。QuickJS 中文回调、编译执行、模块导入和 3.3.0 字节码兼容检查通过 | 查看 `failure` 及销毁运行时之前的 `step`，区分播放器初始化、源码执行和旧字节码问题 |
| `offline.txt` | 无订阅时，预存的已解析直链通过启动恢复在 8 秒内连接。暂停排队集不影响活动集。活动集暂停后数据库保存已下载和总长度。续传核对 Range、If-Range、503、换版、异常 206 与完整 200。应用退后台后继续下载，关闭样片服务后字节一致且可解码 | 检查调试包是否空白、IPv6 回环和默认网络是否可用、首页是否收到 `ON_STOP` 和下载服务是否进入前台。无需授予存储权限 |
| `network.txt` | 等待网络的第一集恢复，第二集仍暂停，两个任务都已清理 | 核对系统默认网络实际断开、测试前未开飞行模式、长按确认取消后任务仍在 |
| `stream.txt` | Exo 播放 RTMP 至少输出 3 帧 | 先看 `server.log` 是否开始发布，再看 `publisher.log` 的编码错误和 `adb -s $serial reverse --list`。推流成功仍需核对解码结果 |

## 清理

正常退出时，测试取消自身下载任务并移除样例文件和通知，脚本停止本次推流进程并撤销本次反向转发。测试 APK 会留在专用模拟器上。若强制中断，核对设备、进程和转发归属后，只清理本轮残留的 `Offline check` 样例、进程及映射，保留证据目录。
