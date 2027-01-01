# 重建 QuickJS 的 ARM64 原生库

当前应用只发布 `arm64-v8a`。Gradle 直接打包 [libquickjs-android-wrapper.so](../src/main/jniLibs/arm64-v8a/libquickjs-android-wrapper.so)。日常构建无需安装 NDK。历史 `armeabi-v7a` 文件未参与本次重建，不在当前 APK 中。

## 来源与兼容性

这是按现有 Java 接口重建的兼容实现。原始定制库没有附带完整源码。两份上游源码均固定到提交，下载和读取缓存时都校验 ZIP 的 SHA-256。

| 源码 | ZIP 的 SHA-256 |
| --- | --- |
| [HarlonWang/quickjs-wrapper 0.22.2-beta](https://github.com/HarlonWang/quickjs-wrapper/tree/7a204cfa5b366770b4fe7d083b31161aba6073fd) | `e1b283118ac4ceac14eaf69b5adea4348e5384429279cc598e2a4382c512a9e7` |
| [OpenWebF/quickjs 2021-03-27](https://github.com/openwebf/quickjs/tree/52893a16038ea55964e0bf59ba65afad830c3509) | `46ea3bff2a8d260a5f34c42681eee99f571fcc2d9601edd56ecf8ecd26ad97c6` |

3.3.0 的模块字节码使用 WebF/Kraken KBC1 格式。嵌套函数的调试信息可能包含 `FF COL` 列号表和 `FF IC` 内联缓存表。上游 wrapper 默认引擎会把这些字节误读为常量标签。这里选用 [OpenWebF 的读写实现](https://github.com/openwebf/quickjs/blob/52893a16038ea55964e0bf59ba65afad830c3509/src/core/bytecode.c)，保留版本字节 1，编译时关闭 `CONFIG_BIGNUM`。只用可信的自制脚本和测试样本验证，旧版 QuickJS 的字节码接口不提供安全沙箱。

[wrapper.patch](wrapper.patch) 适配定制的 Java 签名和模块加载器的字符串所有权。[engine.c](engine.c) 在引擎内部访问模块命名空间，并保留对象转储接口。[lumaplay.inc](lumaplay.inc) 在确认值类型是模块后才设置字节码模块名、读取指定导出或调用工厂函数，结果写入 `__JS_SPIDER__`。普通脚本不访问模块。还保留 `contains`、`getKeys` 和 `arrayAdd`。许可证与变更说明在 [APK 的 third_party/quickjs](../src/main/assets/third_party/quickjs/)。

## 复建与验证

在仓库根目录使用 Python 3.10 或更高版本、Git、curl 和 Android NDK r28c。将 `ANDROID_HOME` 指向包含 `ndk/28.2.13676358` 的 SDK。本地 PowerShell 可先执行 `. ..\build-env.ps1`。

```powershell
python quickjs/native/rebuild.py
```

脚本先在系统临时目录的 `quickjs34` 下缓存源码并独立构建，再比较输出和已收录的库。可用 `--cache` 指定缓存目录。只有显式加 `--write` 才会覆盖 ARM64 文件。已在 Windows x64 验证。上游现有的两处整数转浮点数精度警告和一处 C99 初始化器警告仍然可见。

脚本使用 NDK Clang 编译所有对象，再由链接器将 `max-page-size` 和 `common-page-size` 设为 16384。检查 ELF 的每个 `PT_LOAD` 段的对齐和偏移、库名、动态依赖及 Java 声明对应的 28 个 JNI 导出。ARM64 输出的 SHA-256 为 `e2267e610f293d2d08ca0a3b0bdbacc8238c02c622f1b17490fbe546db3a707b`。

更换原生库后，还应在专用测试设备运行 [DeviceChecks 的 native 用例](../../app/src/androidTest/java/com/github/tvbox/osc/verification/DeviceChecks.java)。安装同一版本的 debug APK 和测试 APK 后，显式指定专用模拟器序列号。

```powershell
adb -s $serial shell am instrument -w -r -e suite native com.lumaplay.app.debug.test/com.github.tvbox.osc.verification.DeviceChecks
```

检查 `passed=native` 和 `process_page_size`，确认 Java 回调、中文、普通编译脚本、源码模块导入、3.3.0 模块改名导入和销毁流程成功。16 KiB 运行验证要求目标进程报告 `16384`。打包后的对齐检查使用 `python tools/check.py --release --strict --require-16k`。
