# LumaPlay 项目工作流

在有 `gradlew`、`settings.gradle` 的 Git 仓库中工作。外层目录可能还有本机工具链和历史安装包。先看 `git status --short --branch` 和 `git diff`，保留未完成的用户改动。

## 用 pstack 推进一次迭代

1. **接手**。读 [README](README.md) 和 [交接记录](docs/maintenance.md)，运行 `python tools/verify.py`，找到改动涉及的入口、持久化数据、退出与重试路径。
2. **选择一个用户问题**。用 pstack 的体验优先原则，写出用户动作、预期结果和失败时应保留的状态。跨模块改动先追踪调用方，涉及播放器时还要检查在线、直播、离线和本地视频四条路径。
3. **复现并修复**。按 pstack 的行为测试和分段验证原则，先留下能复现问题的单测或设备步骤。把解析、校验放在可单测的边界，UI 负责呈现状态。在每个可以独立验证的阶段运行对应测试。
4. **实测**。日常执行 `python tools/check.py`，有缓存时可加 `--offline`。改界面、权限、播放或生命周期时运行 [verify-lumaplay](.cursor/skills/verify-lumaplay/SKILL.md) 中相应路径。更新功能地图，记录未覆盖的设备、版本或前置条件。
5. **交付**。检查 `git diff --check`、未跟踪文件及产物版本。给出测试结果、设备证据、已知限制与回退办法。签名试用包执行 `python tools/check.py --release --strict`，包含 16 KB 对齐检查。原生库变更时在 4 KB 和 16 KB 系统上运行[设备验证](.cursor/skills/verify-lumaplay/features/native.md)。公开发布前复核升级数据和签名。已知限制见交接记录。

这些步骤在没有安装 pstack 的环境中也可直接执行。使用插件时可按需调用 `/maintain-verification-skill` 更新验证地图。

## 保持用户数据和环境隔离

- 不内置第三方片源，不将订阅、令牌、真实观看记录或本机签名配置放入测试、截图和日志。配置可能加载第三方代码，只用自建的无执行代码测试数据。
- 发布包名为 `com.lumaplay.app`。调试包有 `.debug` 后缀，使用 Android 调试签名。不要通过卸载、清空数据或替换密钥解决升级失败。
- 按 README 设置 JDK 与 Android SDK。工具链、安装包、`local.properties` 和签名文件留在版本控制之外。多设备时明确指定测试模拟器。
- 不以关闭检查、吞掉异常、清空数据库或削弱订阅校验来消除失败。发布前保留旧版本及备份；降级未经过迁移验证时，不承诺可直接覆盖安装。
