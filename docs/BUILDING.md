# 构建、预览与发布

## 环境

| 工具 | 本项目验证版本 |
| --- | --- |
| Flutter / Dart | 3.32.8 / 3.8.1 |
| JDK | 17 |
| Android SDK / Build Tools | 35 / 35.0.0 |
| Android NDK | 27.0.12077973 |
| Gradle / Android Gradle Plugin | 8.13 / 8.12.1 |

安装 Flutter、JDK 和 Android SDK，将 Flutter 的 `bin` 加入 PATH，并设置 `JAVA_HOME` 与 `ANDROID_HOME`。执行 `flutter doctor` 检查环境，接受 Android SDK 许可。NDK 由 Gradle 按项目指定版本安装。

`android/local.properties` 由 Flutter 在本机生成，包含本机工具路径，不提交到仓库。PowerShell 7 用于在 Windows、Linux 与 CI 上运行同一份 Java 逻辑测试。

## 测试与构建

```sh
flutter pub get --enforce-lockfile
flutter analyze --no-pub
flutter test --no-pub
pwsh -File scripts/Test-Core.ps1
flutter build apk --release --split-per-abi --target-platform android-arm64 --no-pub
```

输出：`build/app/outputs/flutter-apk/app-arm64-v8a-release.apk`。

原生 Lint：构建后在 `android` 目录运行 `bash ./gradlew :app:lintRelease`；Windows 使用 `./gradlew.bat :app:lintRelease`。

## 签名

没有 `android/key.properties` 时，release 构建使用开发签名，适合测试。发布前将 `android/key.properties.example` 复制为 `android/key.properties`，填入自己的签名文件路径、别名和密码。

签名文件建议存放在仓库外。真实 `key.properties`、密钥文件和本机路径已加入忽略规则；不要把它们上传到 GitHub。保管好发布密钥，后续覆盖升级需要保持签名一致。

现有 1.3.4 发布 APK 的证书 SHA-256：

```text
9af64183368e618245d9525bbfbf963afed7061ffad4dadb47df8a41f4b3497d
```

这是可公开核对的证书指纹，不是私钥。自行使用其他证书构建的 APK，不能直接覆盖这份发布包。

## README 预览图

图片由 Flutter 测试绘制，内容是演示数据。设置 `CAPTURE_CHARGE_PREVIEWS=1` 后运行：

```sh
flutter test test/charge_panel_preview_test.dart test/dashboard_test.dart --no-pub --concurrency=1
```

在 PowerShell 中先设置 `$env:CAPTURE_CHARGE_PREVIEWS='1'`。可用 `CAPTURE_CHARGE_FONT` 指定本机有使用权的中文字体文件；Windows 默认尝试系统微软雅黑。非 Windows 环境请显式指定中文字体。字体文件不随源码分发。

如连续截图出现字形缺失，可设置 `CHARGE_PREVIEW_CASE` 为文件名（不含 `.png`，例如 `classic`、`trend-temperature` 或 `ring-en-x10`），每个进程只生成这一张。完成后清除此变量恢复全量预览；最终图片须目检文字完整性，测试通过本身不证明截图完整。

PNG 输出到 `build/layout-previews/`，README 使用的固定示例放在 `docs/images/`。只在有意更新示例图时按以下映射复制文件：

| 生成文件 | README 文件 |
| --- | --- |
| `classic.png` | `docs/images/rear-classic.png` |
| `trend-temperature.png` | `docs/images/rear-temperature.png` |
| `ring.png` | `docs/images/rear-ring.png` |
| `dashboard.png` | `docs/images/dashboard.png` |

## CI

`.github/workflows/build.yml` 在推送、Pull Request 或手动触发时执行分析、Flutter 测试、Java 逻辑测试、ARM64 构建与 Android Lint。第三方 Actions 固定到提交 SHA。

CI 不读取发布密钥、不要求 PAT、不自动发布 Release。上传的 `RearCharge-ci-arm64` artifact 是开发签名的 release 变体；正式 APK 按下列步骤单独签名和发布。

## 发布版本

1. 在准备发布的源码提交上完成分析、测试、构建和 Android Lint，检查对应的 GitHub Actions 结果。本地构建成功不代表云端检查已通过。
2. 使用发布密钥构建 APK，核对包名、版本号、证书和 SHA-256。覆盖升级必须保持包名和签名一致；CI 的开发签名包不能直接覆盖原发布签名包。
3. 为对应源码创建版本标签，并编写 Release 说明。附上 APK、对应标签的源码 ZIP、校验记录和使用说明；说明中的文档链接应固定到该标签，避免后续目录调整影响旧版发布页。
4. 准确记录该版本的测试范围和设备验证情况。1.3.4 的历史结果见[验证记录](charging-1.3.4-validation.md)，后续版本应记录各自结果，不能沿用旧版结论。
5. 核对附件、链接及校验值后发布。后续仅整理文档时，不移动已有版本标签或替换对应的 APK、源码归档和校验附件。

公开仓库保留源码、测试、构建配置、Gradle wrapper、许可、项目来源和示例图。APK、源码归档及校验文件通过 Release 分发，不提交到源码仓库；本地交付目录 `dist/` 已被忽略。密钥、真实 `key.properties` / `local.properties`、构建缓存、本机工具链和内部工作笔记不进入仓库或发布附件。

README 的中英文入口分别为根目录的 [README.md](../README.md) 和 [README.en.md](../README.en.md)，图片统一存放在 `docs/images/`。更新功能或限制时，同步两份说明并检查语言切换、文档及图片链接。详细使用、构建和验证文档目前为中文，英文 README 中已标明。

私钥应保存在仓库外；若以后引入云端正式签名，应使用 [GitHub Actions Secrets](https://docs.github.com/en/actions/how-tos/write-workflows/choose-what-workflows-do/use-secrets)，而非提交密码或私钥。
