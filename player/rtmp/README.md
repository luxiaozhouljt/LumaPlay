# RTMP 播放库

ExoPlayer 2.18.7 的 `extension-rtmp` 使用 [Ant Media 3.2.0](https://repo.maven.apache.org/maven2/io/antmedia/rtmp-client/3.2.0/)。该版 AAR 的 ARM64 库按 4 KiB 对齐。[上游已合入 16 KiB 链接参数](https://github.com/ant-media/LibRtmp-Client-for-Android/pull/110)，在这次迁移时，[Maven Central](https://repo.maven.apache.org/maven2/io/antmedia/rtmp-client/maven-metadata.xml) 仍只发布了 3.2.0。

`player/build.gradle` 排除了该 AAR，直接使用其中原样提取的 `classes.jar` 和重新编译的 `librtmp-jni.so`。日常 Gradle 构建使用仓库内的文件。播放器保留 ARM64 和 ARMv7，应用发布包仅包含 ARM64。

## 复建与校验

在 Android 仓库根目录使用 Python 3 和 Android NDK r28c。在 PowerShell 中运行

```powershell
python player/rtmp/rebuild.py --ndk "$env:ANDROID_HOME/ndk/28.2.13676358"
```

首次运行从官方地址下载 AAR 和固定提交源码，按脚本内的 SHA-256 校验。默认下载目录为 `player/build/rtmp-downloads`，可通过 `--cache` 指向已有 `original.aar` 和 `src.zip` 的目录离线复建。脚本默认将复建结果与仓库文件逐字节比较。仅在确认需要更新时追加 `--write`。

脚本使用[上游的 CMake 源文件清单](https://github.com/ant-media/LibRtmp-Client-for-Android/blob/3af67842f517f9c6bbd22b961878624d0c44b713/rtmp-client/CMakeLists.txt)，保留 `NO_CRYPTO`，通过 `-include string.h` 给 `xiecc_rtmp.c` 补齐 `memcpy` 声明。它在链接时设置 `-z max-page-size=16384`，检查每个 `LOAD` 的对齐值与文件偏移，并对照原 AAR 核验 17 个 JNI 导出符号、库名及动态依赖。上游 C 代码仍有指针符号、限定符和推流接口返回值等编译警告。

| 随库文件 | SHA-256 |
| --- | --- |
| `libs/rtmp-client-3.2.0.jar` | `36011dad17ee8ca7acf66c9f81ce88532d7f10a9ad92e5f08209a7807442547c` |
| `arm64-v8a/librtmp-jni.so` | `315b772ce744c646f5332fecee0abac737569a464598b7ff305fdd6effe22d7a` |
| `armeabi-v7a/librtmp-jni.so` | `e75a9069269608dbd4f37df009f3c03f9fea9c738212d24d8f68605c38bbd59b` |

## 来源与许可

[固定提交](https://github.com/ant-media/LibRtmp-Client-for-Android/tree/3af67842f517f9c6bbd22b961878624d0c44b713) 和 [3.2.0 发布时的提交](https://github.com/ant-media/LibRtmp-Client-for-Android/tree/b853f185640ab75b840871ed088e117cf397dfa2) 的 C、头文件和 Java 源码一致。上游项目使用 Apache-2.0，内含的 [librtmp](https://github.com/ant-media/LibRtmp-Client-for-Android/blob/3af67842f517f9c6bbd22b961878624d0c44b713/rtmp-client/src/main/cpp/librtmp/rtmp.c) 使用 LGPL-2.1-or-later。

[随包目录](../src/main/assets/third_party/rtmp/) 包含许可原文、`source.zip` 和 `NOTICE.txt`。按其中的 CMake 步骤可离线编译替换库。验证播放时，选择 Exo 播放器，打开受控的 `rtmp://` 测试流，确认连续出画并退出重进。原库未启用 TLS，此路径仅处理小写 `rtmp` 协议。
