# 首次启动与导航

未选中订阅、加载结束且没有错误时，首页提供本地视频和订阅入口。没有固定卡片时，还能直接试看《月升》。删除最后一条订阅后也会回到这里。

## Sub-features

- `welcome-help` 打开和关闭使用帮助。
- `library-cancel` 从「我的片库」进入文件选择器，取消后回到原页。

## How to get to it (user POV)

打开应用，点首页右上角问号。关闭后点底部「我的」，再点「打开本地视频」。

## 发布包手动核对「我的」与「离线」

1. 点底部「我的」进入「我的片库」。顶部快捷区应只有「观看历史」和「我的收藏」。分别点开，核对页面与入口对应，返回后「我的」仍然选中。
2. 滚动到页面底部，确认内容区没有重复的历史、收藏入口，也没有离线或缓存列表入口。底部导航中的「离线」应保留。
3. 点底部「离线」，应显示离线列表或空状态，并且只有「离线」选中。切回「我的」再复查顶部。隐藏直播标签后重复切换，确认导航仍指向正确页面。

在中英文和大字号下分别检查。两项快捷操作可并排或上下排列，文字和触控区域不能重叠。核对整页时保留顶部、下方内容与底栏选中状态的截图。用 TalkBack 逐项滑动，确认两项操作各只有一个可点击焦点。将这些观察与调试包的脚本结果分开记录。

## Driving it with ADB

前提是空白调试包已经启动，系统文件应用可用。

- 运行 `python -X utf8 tools/smoke.py --serial $serial --avd $avd welcome`。
- 在未固定视频的专用模拟器上运行 `python -B -X utf8 tools/smoke.py --serial $serial --avd $avd sample`。出画后先用 Tab 进入键盘导航，再按空格暂停，用媒体键快进、后退，按 F 进入横屏。脚本识别并关闭 Android 首次全屏提示。返回后恢复播放，对比画面，再打开文件选择器。取消选择时短片应仍可见，退出后固定记录应保持为空。查看 sample、forward、full、cancelled 及 returned 截图。
- 用原始字号和 1.8 倍字号分别运行 `python -B -X utf8 tools/first_run_ui.py --serial $serial --avd $avd --locale en`。中文应用环境改用 `--locale zh`。脚本只核验当前应用语言，要求空白片库。英文环境会检查可见标签是否混有中文。
  - 对照 `library` 和 `library-end` 的截图与 XML。脚本检查顶部历史、收藏可分别点击，并向下滚动至关于行，检查内容区没有重复入口和离线入口。
  - 从「我的」点底栏「离线」应打开设备存储页。检查 `storage`，再核对 `history`、`favorites`、`subscriptions`、`settings` 及返回首页的 `returned`。
- 复查深色背景上的返回及帮助图标。单独用 TalkBack 检查滑动焦点、双击操作和朗读。UI Automator 运行时会影响其他无障碍服务，两个检查分开执行。临时更改的应用语言、系统字号和辅助功能配置须在结束后还原。
- 检查 home 和 help，首页两个按钮可见，帮助说明本地播放与第三方配置风险。
- 检查 library、picker、cancelled 和 returned。取消选择后应回到「我的片库」，再次返回显示首页。
- 另从首页点「打开本地视频」，取消选择后应该留在首页。
- 额外检查小屏、横屏和大字号，滑动后应能触及两个入口。

## Gotchas

已有订阅时首页会显示站点。换用空白测试实例，不要清理用户订阅。系统文件选择器可能记住上次浏览的目录。

## 发布签名包的首页

验证调试包的关于页时，运行 `python -B -X utf8 tools/smoke.py --serial $serial --avd $avd about`。核对版本标识与实际 metadata，在无网络环境打开项目许可、Commons Lang 3 许可和声明、Brotli 解码器许可，分别检查首行及返回路径。检查 `about.png`、`project.png`、`commons.png`、`notice.png` 和 `brotli.png`。

在专用空白模拟器用同一签名覆盖安装本次发布包。运行 `python -B -X utf8 tools/release_home.py --serial $serial --avd $avd --locale en`，中文环境传 `--locale zh`。脚本会校验已安装发行包摘要，冷启动后检查标题、帮助、三个操作和四个底栏标签，拒绝未替换的格式参数，保留 `home.txt` 和 `home.png`。结束时停止该测试实例里的发布包。

新增或改名资源后尤其要复测发行包。曾有增量编译在旧页面字节码中保留重排前的字符串编号，导致调试版显示正确而发行包把首页操作显示成订阅错误。项目已启用非 final 资源编号，严格构建也会重新编译 Kotlin 页面。
