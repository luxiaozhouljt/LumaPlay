# 4.0.0-rc2 发布组件核对表

[应用构建配置](../app/build.gradle) 标记为 4.0.0-rc2（58），发布 ABI 为 `arm64-v8a`。核对对象为本次签名发布包。路径相对于 Android 仓库根目录。

安装包由 `app/build/outputs/apk/release/output-metadata.json` 定位。版本依据为模块构建文件及本机生成的 `app/build/intermediates/metadata_library_dependencies_report/release/collectReleaseDependencies/dependencies.pb`。报告中有 195 个不同的 Maven 坐标，含传递依赖和版本平台。下文摘录主要组件，APK 内的文件另行核对。

## 原生库与随附材料

发布 APK 的 `lib/arm64-v8a/` 共 9 个库，逐字节匹配 [player 的 8 个库](../player/src/main/jniLibs/arm64-v8a/) 和 [quickjs 的 1 个库](../quickjs/src/main/jniLibs/arm64-v8a/)。仓库中的 ARMv7 库未进包。以下两个 `assets/third_party/` 目录共 7 个文件，均与 APK 一致。

| 组件及文件 | 版本与来源证据 | 随包材料或待确认项 |
| --- | --- | --- |
| RTMP · `librtmp-jni.so` | [player/build.gradle](../player/build.gradle) 排除上游 AAR，使用提取的 `player/libs/rtmp-client-3.2.0.jar`。Ant Media 3.2.0，原生源码 `3af67842`，NDK r28c。[复建步骤与哈希](../player/rtmp/README.md) | [rtmp](../player/src/main/assets/third_party/rtmp/) 内有 Apache-2.0、LGPL-2.1、NOTICE 和含 Java、C、头文件及 CMake 清单的 `source.zip`。 |
| QuickJS · `libquickjs-android-wrapper.so` | OpenWebF/quickjs 2021-03-27（`52893a16`）及 HarlonWang/quickjs-wrapper 0.22.2-beta（`7a204cfa`），NDK r28c。[补丁、复建步骤与哈希](../quickjs/native/README.md) | [quickjs](../quickjs/src/main/assets/third_party/quickjs/) 内有 MIT、Apache-2.0、NOTICE，说明本地改动。完整上游源码需按复建记录另取。 |
| FFmpeg 扩展 · `libavcodec.so`、`libavutil.so`、`libswresample.so`、`libffmpeg_jni.so` | 前三个库内含 `LGPL version 2.1 or later`，其中 libavutil 标识 `n4.2.4-7-gc9f3835`。[Java 扩展](../player/src/main/java/com/google/android/exoplayer2/ext/ffmpeg/) 文件头标明 Apache-2.0。 | 待匹配四个库各自的源码、构建参数和声明。Java 扩展版本不能据此推定 JNI 版本。 |
| IJK · `libijkffmpeg.so`、`libijksdl.so`、`libplayer.so` | [IjkMediaPlayer.java](../player/src/main/java/tv/danmaku/ijk/media/player/IjkMediaPlayer.java) 加载这三个库。libijkffmpeg 内含 `TVBoxOSC Ffmpeg4.0 20230802`、LGPL 2.1 or later、OpenSSL 1.0.2q 和 `--enable-libxml2`。 | 待确认三个库和内嵌依赖的准确版本、源码、补丁及声明。二进制字符串只能提供线索。 |

[16 KiB 兼容处理](../player/src/main/java/xyz/doikki/videoplayer/player/LegacyNativeCodecs.java) 会限制旧解码器的使用，发布包仍含上述七个旧库。未找到与这些预编译文件逐一对应的完整复建材料。

## 本地源码、JAR 与资源

| 范围 | 本机证据与随包情况 | 待确认项 |
| --- | --- | --- |
| 应用及上游 | [README](../README.md) 记录基线 kertou/TVBox-mobile v3.1.1（`423144c`），根目录 [LICENSE](../LICENSE) 为 GNU AGPL v3。 | APK 随附 AGPL 文本，见下方复核步骤。 |
| [app/libs](../app/libs/) | JAR 内 `pom.properties` 标明 Commons Lang 3.12.0 与 org.brotli:dec 0.1.2。发布包 DEX 可见两者的类描述符。Lang JAR 有 `META-INF/LICENSE.txt` 和 `NOTICE.txt`，应用将许可和声明放在 assets/licenses。 | RC2 补充了 [Brotli 来源记录](provenance/brotli/README.md)及上游许可文本。15 份源码与该提交一致，无法据此证明唯一的原始构建提交。 |
| 本地模块 | [settings.gradle](../settings.gradle) 记录投屏模块从原坐标 V1.0.0 改为内置。dlna-core 的 `Utils.java`、crash 的 `CustomActivityOnCrash.java` 有 Apache-2.0 文件头。[crash](../crash/build.gradle) 标记 2.4.0-SNAPSHOT。[ViewPager1Delegate](../ViewPager1Delegate/build.gradle) 引用 angcyo/DslTabLayout，TabLayout 的 `DslBadgeDrawable.kt` 有版权行。 | 核对这些源码副本的上游提交和各自声明。历史坐标、发布字段及单个文件头只作定位。 |
| 应用内源码 | `app/src/main/java/` 下有 `com/github/catvod`、`okhttp3/dnsoverhttps`（DnsOverHttps.java 标注 Square、Apache-2.0）及本地 Hawk 适配器 `com/orhanobut/hawk/AndroidSettingsEncryption.java`。构建排除 Conceal。播放器另有 `player/src/main/java/xyz/doikki/videoplayer`。 | 逐项确认来源和修改记录，尤其区分本地播放器代码与远端 dkplayer-ui。 |
| 脚本与资源 | [应用 assets](../app/src/main/assets/) 的 10 个 JS 文件（含 crypto-js.js、cheerio.min.js）、ua.db 与 3 个 JSON 均与 APK 内容一致。《月升》与 [本地成片](../app/src/main/res/raw/moonrise.mp4) 一致，有[生成脚本](../tools/render_moonrise.py)。 | JS、数据库与 JSON 的来源、版本和适用声明待核对。 |

## 发布依赖版本摘录

以解析结果为准。例如 [app/build.gradle](../app/build.gradle) 声明 core-ktx 1.13.1、ConstraintLayout 2.1.4，本次报告分别为 1.16.0、2.2.1。APK 有 `META-INF/androidx/constraintlayout/constraintlayout-core/LICENSE.txt`。其余 Maven 组件需逐项对应上游许可和声明。

| 入口 | 主要解析版本 |
| --- | --- |
| [player](../player/build.gradle) | ExoPlayer core、DASH、HLS、RTSP、extension-rtmp 2.18.7，dkplayer-ui 3.3.5 |
| [dlna-core](../dlna-core/build.gradle)、[dlna-dmc](../dlna-dmc/build.gradle) | Cling core/support 2.1.1，Seamless 1.1.1，Jetty server/servlet/client 8.1.21.v20160908，Logger 2.2.0 |
| 应用框架 | Kotlin 1.9.24，协程 1.7.3，AppCompat 1.7.0，Activity Compose 1.9.0，Lifecycle runtime 2.8.3，Room 2.6.1，Compose BOM 2024.06.00，UI/Foundation 1.6.8，Material3 1.2.1，Material Components 1.14.0 |
| 网络和数据 | OkHttp 3.12.11，Okio 2.8.0，OkGo 3.0.4，NanoHTTPD 2.3.1，jsoup 1.14.1，Gson 2.8.7，XStream 1.4.15，Hawk 2.0.1，EventBus 3.2.0，Commons IO 2.11.0，ZXing 3.4.1，Guava 31.0.1-android |
| 界面及图片 | RecyclerView 1.3.2，BaseRecyclerViewAdapterHelper 2.9.45-androidx，tv-recyclerview 3.0.0，Glide 4.12.0，Picasso 2.71828，Lottie 5.2.0，XPopup 2.10.0，ImmersionBar 3.2.2，AndroidAutoSize v1.2.1 |

## 候选包复核

4.0.0-rc2（58）的发布签名 APK SHA-256 为 `8a3546678ac84255bcbfa3be7e0cec454d4a189c9b3989ff5122ecaa2074a783`。相对 RC1，本轮对照 [Brotli 许可原文](provenance/brotli/LICENSE)增加了第 4 份离线许可与声明检查。两份 APK 的 9 个 ARM64 库、7 个已有第三方文件和 4 份许可与声明均已逐字节复核。Gradle 的发布依赖报告仍有 195 个 Maven 坐标，旧 FFmpeg、IJK 和内嵌资源的待查项仍保留。

后续构建可按以下步骤复查。

1. 从新生成的 release 元数据确认版本号和实际 APK，记录 SHA-256，并归档同次构建的依赖报告。对照 `releaseRuntimeClasspath` 确认版本变化。
2. 按 ZIP 条目核对全部 `.so` 和 `assets/third_party/` 文件名、数量及解压后内容。检查 RTMP 源码包和两份 NOTICE 可读。
3. 按 `app/build.gradle` 的 `prepareLicenseAssets` 核对 `assets/licenses/AGPL-3.0.txt` 与根 LICENSE 一致，`commons-lang3-LICENSE.txt` 和 `commons-lang3-NOTICE.txt` 分别与 Lang JAR 中的对应原文一致。
4. 核对 `assets/licenses/brotli-LICENSE.txt` 与 `docs/provenance/brotli/LICENSE` 一致。若更新解码器，重新比对 Maven 文件、源码、许可与摘要。
