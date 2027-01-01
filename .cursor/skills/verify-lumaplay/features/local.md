# 本地播放

从系统文件选择器打开一个视频，无需订阅或「管理所有文件」权限。

## Sub-features

- `local-open` 选择有效文件并观察播放进度。
- `local-return` 返回后重新选择同一文件，检查续播。
- `local-error` 文件损坏时出现提示和换片入口。

## How to get to it (user POV)

未添加订阅时点首页「打开本地视频」。已有订阅时进入「我的」选择同名入口。播放页可点「打开其他视频」。

## Driving it with ADB

前提是专用模拟器中有唯一的可播放 MP4 测试片。用 FFmpeg 生成无声测试图，文件仅用于本轮验证。若 Downloads 中已有同名文件，先更换测试文件名并相应指定脚本的 `--video`。

```powershell
ffmpeg -f lavfi -i testsrc2=size=480x270:rate=15:duration=35 -c:v libx264 -pix_fmt yuv420p -an -movflags +faststart "$trial/Luma-test.mp4"
adb -s $serial push "$trial/Luma-test.mp4" /sdcard/Download/Luma-test.mp4
adb -s $serial shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/Luma-test.mp4
adb -s $serial shell content query --uri content://media/external/video/media --projection _id:_display_name:is_pending:duration:_size
```

确认只有这一份测试片，大小非零、时长 35000 毫秒。API 30 镜像若出现 is_pending=1，仅对本次推送的测试文件完成登记，然后重新检查。以下命令先精确检查文件名，不匹配则停止。

```powershell
$media = 'content://media/external/video/media'
$row = @(adb -s $serial shell content query --uri $media --projection _id:_display_name:is_pending | Where-Object { $_ -match '_display_name=Luma-test\.mp4, is_pending=1$' })
if ($row.Count -eq 1 -and $row[0] -match '_id=(\d+),') {
    $uri = "$media/$($Matches[1])"
    adb -s $serial shell content update --uri $uri --bind is_pending:i:0
    adb -s $serial shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/Luma-test.mp4
    adb -s $serial shell content query --uri $uri --projection _display_name:is_pending:duration:_size
}
python -X utf8 tools/smoke.py --serial $serial --avd $avd local
```

- 自动路径从首页进入文件选择器。API 30 核对焦点上的文件名后按回车，API 35 起点击文件名。脚本等待画面实际变化，按空格暂停，核对标题与播放按钮，再点播放并比较两帧画面，最后返回首页。手动查看 picker、player 和 playing，核对时间大于零。换片按钮为「打开其他视频」或「Open another video」。
- 从「我的」入口重复选择该文件，确认从上次进度继续。手动暂停后进入文件选择器并取消，视频应保持暂停。
- API 30 回归。用没有固定项的调试包播放自制长视频，单按空格暂停，再连续两轮按空格恢复、等待画面变化、按空格暂停。每次暂停都应显示「固定到首页」，不能触发换片、固定或取消固定。通过 `adb -s $serial shell dumpsys activity permissions com.lumaplay.app.debug` 核对持续授权仍为零。已有固定项时按空格也不能改变它。使用回车和触屏单独验证当前焦点按钮。
- 额外选择损坏的测试片，确认出现错误与重试入口。点「打开其他视频」换回可播放的片段。

## 固定、续播和错误恢复

使用无订阅、无固定项、无痕关闭的专用模拟器。每次仅放置一份自制测试片。与上方同样推送和登记文件，替换文件名。可将自制的 35 秒动态测试片用 FFmpeg 的 `-stream_loop 4 -i Luma-test.mp4 -an -c:v copy Luma-resume.mp4` 延长到 175 秒。损坏样片为扩展名为 mp4 的短文本。不要使用个人视频。

```powershell
python -X utf8 tools/smoke.py --serial $serial --avd $avd pin --video Luma-resume.mp4
python -X utf8 tools/smoke.py --serial $serial --avd $avd invalid --video Luma-invalid.mp4
```

- pin 在播放后暂停，读出前进和后退 10 秒前后的时间，固定视频，取消换片，检查仍暂停。重启调试包后从卡片恢复，核对文件名和起始时间。暂停拖到零秒，返回首页应显示「从头播放」。取消固定并再次重启。核对 paused、pinned、cancelled、after-restart、resumed、rewound、unpinned。选片、固定、重启、取消后应分别有 0、1、1、0 条持续只读授权。中断后若测试卡仍在，通过界面取消固定。
- invalid 检查「重试」、再次报错、打开其他视频、取消与返回。核对 error、retry 和 cancelled。
- 另测无痕开关、移动或删除文件后的失效提示、替换确认取消、拒绝持续授权及完播后从头播放。无痕期间不能读写本地续播进度。取消固定只释放该项的持续授权，保留源文件和已保存的进度。对不返回文件名但仍可读取的文档，固定卡应显示「本地视频」并能播放。已有订阅时在小窗口或大字号下检查首个分类，固定卡应随列表滚动，空状态的重试按钮应可触及。

## Gotchas

文件选择器可能默认停在最近文件或下载目录。自动路径按英语版 DocumentsUI 的 Show roots 和 Downloads 定位。请使用有动态画面的测试片，单色静态片无法通过画面检测。

Android 16 首次启动后直接推送到 Download 可能被系统拒绝。此时在空白专用模拟器上确认没有同名文件，再通过 MediaStore 登记。查询待写入行时加 `includePending=1`。写入后等待媒体库显示与本机一致的文件大小，然后运行 local。先在设备上暂存二进制文件，避免 Windows 管道截断视频。

```powershell
$media = 'content://media/external/video/media'
$query = "$media" + '?includePending=1'
if (adb -s $serial shell content query --uri $query --projection _display_name | Select-String -SimpleMatch 'Luma-test.mp4') { throw 'Test file already exists' }
adb -s $serial push "$trial/Luma-test.mp4" /data/local/tmp/luma33-fixture.mp4
adb -s $serial shell content insert --uri $media --bind _display_name:s:Luma-test.mp4 --bind mime_type:s:video/mp4 --bind relative_path:s:Movies/ --bind is_pending:i:1
$row = @(adb -s $serial shell content query --uri $query --projection _id:_display_name:is_pending | Where-Object { $_ -match '_display_name=Luma-test\.mp4, is_pending=1$' })
if ($row.Count -ne 1 -or $row[0] -notmatch '_id=(\d+),') { throw 'Check media entry' }
$uri = "$media/$($Matches[1])"
adb -s $serial shell "content write --uri $uri < /data/local/tmp/luma33-fixture.mp4"
adb -s $serial shell content update --uri $uri --bind is_pending:i:0
adb -s $serial shell content query --uri $uri --projection _display_name:_size:is_pending
```

验证结束时再次检查 `$uri` 的文件名和设备名。仅对本次新建的测试条目执行 `adb -s $serial shell content delete --uri $uri`，并用 `adb -s $serial shell rm -f /data/local/tmp/luma33-fixture.mp4` 清理对应的临时文件。
