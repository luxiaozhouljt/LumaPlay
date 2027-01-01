# LumaPlay

LumaPlay 是一款 Android 手机影视播放器，支持本地视频、点播、直播、离线缓存和 DLNA 投屏。项目基于 [kertou/TVBox-mobile](https://github.com/kertou/TVBox-mobile) 的 v3.1.1（`423144c`）开发。

**[下载 4.0.0-rc2 预发布版](https://github.com/luxiaozhouljt/LumaPlay/releases/tag/v4.0.0-rc2)** · [升级与测试记录](docs/maintenance.md) · [第三方组件](docs/components.md)

支持 Android 7.0 及以上的 ARM64 手机。下载 Release 中的签名 APK 即可安装，同页提供 SHA-256 校验文件。首次打开可以播放本机视频或内置无声短片。应用不附带在线片源，请仅使用有权访问的内容和可信配置。

**升级时**，建议先导出备份，再用同一签名的新版 APK 覆盖安装。请勿卸载旧版或清空应用数据，以免丢失观看记录、收藏和离线视频。

## 第一次使用

- **先试一下播放器**，未添加订阅且首页没有固定卡片时，点「试看 24 秒无声短片」。内置的《月升》无需联网或文件权限，退出后不会保存进度，也不会写入观看历史。想换成自己的视频时，点「打开本地视频」。
- **手机里有视频**，点首页的「打开本地视频」，在系统文件选择器中选一个视频即可。无需添加订阅，也无需授予管理所有文件的权限。已有订阅时，可从「我的」进入。
- **下次接着看**，在播放页点「固定到首页」。应用只为这个文件保留读取授权，下次打开首页点「继续观看」即可。取消固定会释放持续授权并保留源文件。文件被移动或删除后，请重新选片。
- **从头再看**，先暂停，把进度条拖到最左边。回到首页后，固定的视频会显示「从头播放」。播放本地视频或短片时，键盘空格键暂停或继续，F 键切换横屏全屏，返回键先退出全屏。
- **不想留下新进度**，在「我的」→「播放与系统设置」开启「无痕浏览」。固定卡会暂时隐藏，本地文件从头播放。关闭无痕后可继续使用原来的固定项和进度。
- **有自己的 TVBox 配置**，点「添加订阅源」。添加网址会先请求配置以检查格式。启用时请核对来源，配置可能连接其他网站并运行第三方扩展。取消启用可保留原选择。删除当前订阅后，其他订阅需要手动启用。
- **只有直播的订阅**，在首页点「前往直播」，再选频道开始播放。如果隐藏了直播入口，可在设置里关闭「隐藏直播界面」或从首页进入订阅管理。
- **查看版本和许可**，在「我的」点版本号或「关于 LumaPlay」。无需联网即可阅读项目许可、Commons Lang 3 许可与声明、Brotli 解码器许可。
- **找回看过的影片**，到「我的」打开「观看历史」或「我的收藏」。输入片名、来源或历史记录中的集数即可筛选，多个词用空格分开。片库内筛选不会把关键词发送到在线片源。
- **整理片库**，点「管理」或长按影片，再勾选要移除的条目。「全选」只选当前结果。确认前可以取消。删除历史不影响收藏和离线文件。
- **搜索在线影片**，先添加并选中一条订阅，再从首页打开搜索。如果部分片源请求失败，仍可查看其他结果，或重新搜索。
- **观看直播**，在「直播」页直接导入自己的 M3U、M3U8、TXT 或 JSON 频道列表，也可以输入 HTTP 或 HTTPS 列表地址。列表不超过 8 MB。点选频道后开始播放，连接失败会尝试同一频道的其他线路。修改已有列表请到「我的」→「播放与系统设置」→「自定义直播源地址」。
- **投到电视**，让手机和支持 DLNA 的电视接入同一网络，点播放器的投屏按钮并选择信任的设备。电视需要能独立访问播放地址。应用会过滤常见登录凭据和仅手机本地可用的地址。电视接受指令后，关闭窗口不会停止电视播放。
- **管理离线视频**，在「离线」中点开影片，可以逐集暂停、继续或重试。断网后任务会等待联网，开启「离线缓存仅使用 Wi-Fi」时会等到连上 Wi-Fi。手动暂停的剧集需要点「继续」。
- **清理缓存**，长按某一集可单独删除。删除整组或清空前会显示本次涉及的集数，确认窗口打开后加入的新任务会保留。

- **升级或换机前**，进入「我的」→「播放与系统设置」→「配置备份与恢复」，先暂停下载，再导出备份文件。备份含订阅、历史、收藏和设置，也可能含私人地址和凭据，请保存在私人位置。
- **从备份恢复**，选取 ZIP 或旧版包含 `hawk` 和 `sqlite` 的日期文件夹。核对备份和本机的记录数量，再决定是否覆盖。取消会保留现有数据。恢复成功后应用会重启。离线文件、下载任务、精确续播秒数、首页固定的视频及本地导入的配置文件不会转移到新设备，缺失的文件需要重新导入。

## 兼容性

目标系统为 Android 16。主要入口支持简体中文与英语。Android 13 及以上可在系统的应用语言设置中单独选择语言。部分旧页面与第三方内容仍可能显示中文。

在使用 16 KB 内存页的设备上，原来选用 IJK 的视频会自动改用 Exo 播放，旧偏好保留。此时应用只使用系统提供的音视频解码器，个别需要 FFmpeg 扩展的音轨可能无法播放。

## 开发和验证

克隆仓库后，在含有 `gradlew` 的目录中执行。需要 Python 3、Git 和下文所列的 Android 开发环境。

| 命令 | 用途 |
| --- | --- |
| `python tools/check.py` | 检查源文件，运行单测、Lint，构建和校验调试包 |
| `python tools/check.py --offline --release` | 使用已缓存依赖，额外构建并校验本地签名的正式包 |
| `python tools/check.py --unsigned-release` | 在没有发布密钥的 CI 中校验无签名正式包 |
| `python tools/check.py --release --strict` | 重新编译 Kotlin 页面并校验签名试用包，拒绝跳过的单测和不符合 16 KB 对齐要求的库 |
| `python tools/verify.py --require-16k debug release` | 复查现有的两个签名包，包含 16 KB 对齐检查 |

参阅 [pstack 工作流](AGENTS.md) 和 [Android 模拟器验证技能](.cursor/skills/verify-lumaplay/SKILL.md)。默认检查拦截所有 Lint 错误及 WrongThread，核对最终 APK 的目标 SDK、存储权限、前台服务权限和 ZIP 对齐，并报告原生库的 ELF 对齐情况。CI 使用严格模式。构建会生成独立的设备测试 APK，运行方法见 [QuickJS、后台下载和 RTMP 验证](.cursor/skills/verify-lumaplay/features/native.md)。

试用前在专用空白模拟器上[核对签名包首页](.cursor/skills/verify-lumaplay/features/welcome.md)，再按[升级与备份验证](.cursor/skills/verify-lumaplay/features/settings.md)和[真机验收表](.cursor/skills/verify-lumaplay/features/hardware.md)记录结果。

普通构建使用仓库内已编译的原生库。重新编译时，按 [QuickJS](quickjs/native/README.md) 和 [RTMP](player/rtmp/README.md) 的说明核对源码、许可证、工具链和校验值。

原创无声短片 [《月升》](app/src/main/res/raw/moonrise.mp4) 由[动画脚本](tools/render_moonrise.py)绘制并编码，普通构建直接打包成片。需要重新生成时，准备 NumPy、Pillow 和 imageio-ffmpeg，运行 `python tools/render_moonrise.py`。检查脚本会核对 APK 内的视频内容与未压缩状态。

构建自己的签名包时，按 [app/build.gradle](app/build.gradle) 在本机 `local.properties` 配置 `signing.storeFile`、`signing.keyAlias`、`signing.keyPassword` 和 `signing.storePassword`。不要提交密钥或此文件。使用其他证书构建的 APK 无法覆盖安装本项目的发布包。

## 构建安装包

以下步骤适用于 Windows PowerShell。安装 JDK 17、Android SDK Platform 36、Build Tools 35.0.0 和 36.0.0，以及 Platform Tools。将 `JAVA_HOME` 和 `ANDROID_HOME` 分别设为 JDK 和 Android SDK 的安装目录。

1. 在项目根目录打开 PowerShell。
2. 运行以下命令。首次构建需要联网下载 Gradle 和依赖。

```powershell
.\gradlew.bat :app:assembleDebug
```

看到 `BUILD SUCCESSFUL` 后，安装包位于 `app\build\outputs\apk\debug`。Gradle 会使用调试签名，无需发布密钥。

## 连接设备并安装

设备须支持 `arm64-v8a`。3.2.0 起调试包使用 `com.lumaplay.app.debug` 和独立的调试签名，可以和正式版并存。两者不共享数据。连接真机时，先开启 USB 调试并在设备上允许本机调试。

1. 在同一个 PowerShell 窗口中查看设备列表。

```powershell
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
& $adb devices
```

2. 确认只有一台设备，状态为 `device`。
3. 读取本次构建的文件名并安装。安装成功后会显示 `Success`。

```powershell
$dir = 'app\build\outputs\apk\debug'
$metadata = Get-Content "$dir\output-metadata.json" -Raw | ConvertFrom-Json
$apk = Join-Path $dir $metadata.elements[0].outputFile
& $adb install -r $apk
```

## 启动应用

```powershell
& $adb shell am start -W -n com.lumaplay.app.debug/com.github.tvbox.osc.ui.activity.MainActivity
```

首次启动后，首页会显示「打开本地视频」和「添加订阅源」。

## 添加和切换订阅

1. 点击首页的 **添加订阅源**。
2. 在 **订阅管理** 中点击 **添加订阅**。
3. 先填写订阅名称，勾选 **使用此订阅**。
4. 输入你信任的 TVBox 配置地址并点击 **添加**，或点 **本地导入** 并选择一个配置文件。
5. 核对来源后点 **信任并启用**。等到订阅旁显示 **当前使用**，再返回首页查看站点。

要添加第二条订阅，打开 **我的** 中的 **订阅管理**，点击右上角的 **添加**。要切换站点配置，点击另一条订阅，确认 **当前使用** 标记已移到该条目，再返回首页。

导入多线路配置后请手动选择一条。新增导入上限为 8 MiB。列表会隐藏地址中的凭据、查询参数和本地密钥，「复制」仍包含完整网络地址。

本地导入只读取选中的文件。单份配置验证通过后保存在应用内，修改原文件后请重新导入。引用同目录文件、相对路径或旧存储路径的配置需要改用完整的网络地址。旧版本地配置读取失败时，请重新选择文件。

## 备份与恢复

在「我的」进入「播放与系统设置」，向下滑到「配置备份与恢复」。导出时选择保存位置。备份包含订阅信息、设置、观看记录和收藏，可能含访问凭据，请妥善保管。恢复会替换这些数据并重启应用，保留本机离线缓存与下载任务。新设备需要重新选择本地订阅和直播文件。旧版备份请选含 `hawk` 和 `sqlite` 的日期文件夹。

播放本地视频、选择字幕或导入配置均无需开放整个存储空间。启用后台播放或开始缓存时，Android 13 及以上系统可能询问是否允许通知。拒绝后仍可从「离线」查看进度。

## 卸载调试版

卸载会删除应用内的订阅、观看记录和离线缓存。确认设备上的数据可以删除后，运行以下命令。

```powershell
& $adb uninstall com.lumaplay.app.debug
```

显示 `Success` 表示卸载完成。

## 开源协议与版权声明

项目代码采用 [GNU Affero General Public License v3.0](LICENSE)。第三方组件各有其许可和声明，详见[组件核对表](docs/components.md)。部分预编译库和脚本的准确来源、对应源码及声明仍在核查中。

### 上游项目与第三方组件致谢
- [kertou/TVBox-mobile](https://github.com/kertou/TVBox-mobile)（AGPL-3.0）
- [XiaoRanLiu3119/TVBoxOS-Mobile](https://github.com/XiaoRanLiu3119/TVBoxOS-Mobile)
- [CatVodTVOfficial/TVBoxOSC](https://github.com/CatVodTVOfficial/TVBoxOSC)
- [q215613905/TVBoxOS](https://github.com/q215613905/TVBoxOS)
- [ExoPlayer](https://github.com/google/ExoPlayer)（Apache-2.0）
- [IJKPlayer](https://github.com/bilibili/ijkplayer)（LGPL-2.1+）
