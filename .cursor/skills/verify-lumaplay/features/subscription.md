# 订阅管理

用户可以添加自己的 TVBox 配置，遇到错误时可原地修改。

## Sub-features

- `subscription-invalid` 空地址提示和取消。
- `subscription-switch` 导入有效配置、切换后重新进入。
- `subscription-recover` 拒绝错误页和重复地址，保留上一次选择。

## How to get to it (user POV)

首页点「添加订阅源」，或从「我的」打开「订阅管理」。第一次点「添加订阅」，后续可点右上角「添加」。

## Driving it with ADB

前提是空白调试包已安装。自动路径不需要远程订阅。

- 运行 `python -X utf8 tools/smoke.py --serial $serial --avd $avd subscription`。
- 检查 form、rejected 和 unchanged。提交空地址，名称仍可编辑，地址下方有提示。点取消后仍显示「暂无订阅源」。
- 运行 `python -X utf8 tools/smoke.py --serial $serial --avd $avd import`。仅在没有订阅的专用模拟器上执行。脚本临时写入只含回环测试地址的配置。首次从系统选择器返回后取消启用并关闭表单，列表保持为空。再次选择同一份配置并确认信任后，移除原文件，重启后检查「本地配置副本」和「当前使用」，删除测试条目后回到首页。
- 另用两个独立的测试订阅，确认取消切换后原选择不变。删除当前条目，检查另一个条目没有自动选中。重启后不应加载任何订阅。选择远程订阅时，确认框只显示协议、主机及必要的端口，不能包含账号、密码、路径、查询参数或本地解析密钥。
- 已有一条测试订阅时，再提交已有网络地址、HTML 和无效配置，确认表单保留输入，原订阅仍选中。重复导入同一本地文件应更新原副本，保留名称和置顶状态。用 `adb -s $serial exec-out uiautomator dump /dev/tty` 查看界面树，仅保留脱敏的测试数据。

## 签名包的网络回归

用已安装本次发布 APK 的专用英语模拟器，开启直播入口。以下命令校验设备名称和 APK 摘要，使用回环 HTTP 服务和临时 ADB 端口映射。测试配置不加载扩展。只在空白测试环境运行。

```powershell
python -B -X utf8 tools/release_subscriptions.py --serial $serial --avd $avd --case vod
python -B -X utf8 tools/release_subscriptions.py --serial $serial --avd $avd --case live
```

- `vod` 的两个地址使用同一个站点 key。检查首页 Site-A 和 Cat-A。第二份仅保存，取消切换并重启仍显示 A。确认切换后应只显示 Site-B 和 Cat-B。删除当前项后重启，A 仍保留但未启用。检查 `subscriptions.txt` 中先确认、后访问对应站点的顺序。删除剩余测试条目后列表为空。
- `live` 的配置只有一个频道。应能回到首页、进入直播列表，用户点选 Trial 后才请求自建的《月升》样片。重启后仍可管理订阅，删除后返回欢迎页。仅限已留存 `http://127.0.0.1:19872/trial` 测试配置并完成覆盖升级的专用模拟器，可用 `--case live-upgrade` 代替新建配置。检查 `live-home.png`、`live-list.png`、`live-tab.png` 和 `live-restart.png`。
- 失败时先核对当前测试实例和合成条目的完整地址。只通过管理页移除本轮创建的条目，不清空应用数据。脚本退出时移除本次端口映射并停止本机服务。

## Gotchas

新增单份配置的导入上限为 8 MiB。多线路需要主动选中，仓库需要先选来源。相对路径和关联本地文件应触发明确提示并保留原订阅。未配置自建服务时，网络切换场景另记未测。
