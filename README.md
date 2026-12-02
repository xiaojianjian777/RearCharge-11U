> **本仓库是面向小米 11 Ultra（M2102K1C，1.1 英寸 126×294 副屏）的非官方适配版，不是上游原版。**
>
> - 上游项目：[NiToot/RearCharge](https://github.com/NiToot/RearCharge)（GPL-3.0），底层基于 **AntiOblivionis** 的 MRSS V3.3.2。
> - 本仓库保留上游全部署名、版权与许可，仅针对 11 Ultra 副屏做适配，整体仍按 **GPL-3.0** 分发。
> - 修改内容与真机验证记录见 [docs/11u/README-11U.md](docs/11u/README-11U.md)，逐项变更见 [CHANGELOG-11U.md](CHANGELOG-11U.md)。
> - 与小米公司无关，非官方作品。
>
> 主要差异：副屏 displayId 动态解析（11 Ultra 是 `displayId=2`）、背屏桌面包名兼容 `com.xiaomi.misubscreenui`、用悬浮窗替代副屏 Activity 常驻、126×294 紧凑排版与指标翻页、充满大字页、设置页预览与副屏同源取真实数据。

<p align="center">
  <img src="assets/rear_charge_icon.png" width="88" alt="背屏充电图标">
</p>

<h1 align="center">背屏充电 · Rear Charge</h1>

<p align="center"><strong>简体中文</strong> | <a href="README.en.md">English</a></p>

<p align="center">让小米 11 Ultra 的 1.1 英寸背屏，成为一块可自定义的充电仪表盘。</p>

<p align="center">Shizuku · 免 Root · 单页大字 · RGB 配色 · 温度提醒</p>

<p align="center">
  <a href="#效果预览">效果预览</a> ·
  <a href="#安装与使用">安装与使用</a> ·
  <a href="docs/BUILDING.md">构建指南</a> ·
  <a href="docs/UPSTREAM.md">项目来源</a>
</p>

**Rear Charge** 是基于 MRSS 背屏控制能力改造的 Android 充电应用，提供独立的主屏电池仪表盘与背屏充电页。插电触发显示、拔线退出；开启常亮后，在正面锁屏时维持或恢复背屏充电页。

当前适配版 **1.3.5（2022）**，加入嵌入式自适应功率曲线并移除背屏功率标题，详见[更新与使用说明](docs/RearCharge-1.3.5-使用说明.md)。目标设备是小米 11 Ultra（M2102K1C）；上游原版面向 17 Pro，本仓库已针对 1.1 英寸副屏重做排版与投放方式。

## 效果预览

以下图片由当前界面绘制代码生成，使用**演示数据**，不是手机实拍或真机测试证明。左侧黑色区域表示背屏布局为镜头预留的空间；实际显示会按屏幕尺寸适配。

### 小米 11 Ultra 实机截图（本适配版）

M2102K1C / HyperOS `OS2.0.7.0.UKACNXM` / Android 14 / 应用版本 1.3.5，截图时电池已充满，所以功率为 0.0 W。图片为 540 px 宽的缩略图。

| 主屏电池仪表盘 | 背屏控制与 Shizuku 授权 |
| --- | --- |
| ![主屏电池仪表盘](docs/11u/screenshots/01-dashboard.png) | ![背屏控制、常亮开关与 Shizuku 已授权](docs/11u/screenshots/02-controls.png) |

| 背屏外观：126×294 紧凑排版预览 | 充满后的单页大字 |
| --- | --- |
| ![按 126×294 竖条排版的实时预览](docs/11u/screenshots/03-preview-compact.png) | ![充满后只显示大字](docs/11u/screenshots/04-preview-full.png) |

| 关于弹窗：上游署名与 GPL-3.0 |
| --- |
| ![关于弹窗](docs/11u/screenshots/05-about.png) |

副屏带 `FLAG_SECURE`，`screencap -d 2` 只能取到 0 字节，无法截屏，因此副屏效果改用同一套排版代码离线渲染（126×294，演示数据 68% / 12.5 W）：

<p align="center"><img src="docs/11u/screenshots/06-rear-panel-render.png" width="126" alt="副屏充电页示意（离线渲染）"></p>

### 大字速读

![大字速读：标签在上，数值在下，底部三列信息](docs/images/rear-classic.png)

| 功率趋势与高温提醒 | 环形电量 |
| --- | --- |
| ![温度偏高时，状态和温度变为橙色](docs/images/rear-temperature.png) | ![环形电量与单页充电参数](docs/images/rear-ring.png) |

### 主屏电池仪表盘

<p align="center"><img src="docs/images/dashboard.png" width="340" alt="主屏电池仪表盘演示界面"></p>

## 功能

| 功能 | 说明 |
| --- | --- |
| 插电自动显示 | 通过 Shizuku 控制背屏；拔线后关闭充电页，重置本次统计 |
| 充电期间常亮 | 正面锁屏后维持或进行有限次数的背屏恢复；关闭时为约 8 秒短暂显示 |
| 单页参数 | 功率、电量、温度、电流、电压、峰值、3 秒均值、已充时长、预计充满 |
| 三套默认方案 | 大字速读、功率趋势、环形电量；均采用标签在上、数值在下的排版 |
| 自定义 | 显示项、字号、即时 / 3 秒 / 5 秒功率、RGB / HEX 配色；各方案独立保存 |
| 功率曲线 | 嵌入瓦数下层的两分钟曲线，自动缩放、淡色填充与末端标记；无边界数字和网格线，数据缺失时断线 |
| 预计充满 | 有效系统值优先；缺失时按本次电量增长估算，明确标注来源 |
| 温度联动 | 背屏、主屏提示与系统通知联动；可调整阈值及测试通知 |

主屏只保留电池相关功能；上游的应用投放、DPI 调整、录屏和通知转发入口不在本应用的使用流程中。已有的部分底层代码仍保留在仓库中，便于追溯来源。

## 安装与使用

### 使用前提（本适配版）

- **机型**：小米 11 Ultra（M2102K1C）。只在 HyperOS `OS2.0.7.0.UKACNXM` / Android 14 上验证过，其他版本未测。
- **Shizuku 可用**：本应用免 Root，但必须能启动 Shizuku 服务（USB 调试或无线调试启动）并在应用内授权。投送副屏、读写系统设置都依赖它。
- **悬浮窗权限**：充电页是 display 2 上的 `TYPE_APPLICATION_OVERLAY` 悬浮窗，需要 `SYSTEM_ALERT_WINDOW`。应用内允许，或执行
  `adb shell cmd appops set com.tgwgroup.MiRearScreenSwitcher.rearcharge SYSTEM_ALERT_WINDOW allow`。
- **装过才需要卸载**：绝大多数 11 Ultra 用户没装过这个应用，直接安装即可。只有之前装过官方版或上游 17 Pro 版时才要先卸载——因为签名不同，Android 不允许覆盖安装；卸载会清掉旧设置，不卸载则报“应用未安装”。
- **副屏旋转保持 0°**：紧凑排版按 126×294 竖屏计算，转 90° 会进降级布局。
- **常亮依赖 Shizuku**：11 Ultra 副屏默认 15 秒熄屏，充电页期间会临时改写 `subscreen_display_time`；Shizuku 掉线时恢复可能失败（原值已备份在偏好里，可手动恢复）。

上游原版的说明：GitLab 同步仓库 [yodo.nitoot/RearCharge](https://gitlab.com/yodo.nitoot/RearCharge) 提供上游[版本及 APK](https://gitlab.com/yodo.nitoot/RearCharge/-/releases)；上游 APK 可从 [1.3.5 预览版发布页](https://github.com/NiToot/RearCharge/releases/tag/v1.3.5) 下载。上游包与本适配包的签名不同，不能互相覆盖安装。也可按[构建指南](docs/BUILDING.md)自行构建。

1. 安装 APK，启动 [Shizuku](https://github.com/RikkaApps/Shizuku)，然后打开「背屏充电」授权。
2. 开启「插电自动显示」；需要正面锁屏后持续显示时，再开启「充电期间常亮」。
3. 打开「背屏外观」，选择方案、字号、显示项和配色，保存后生效。
4. 插电检查读数，再按电源键锁住正面屏幕，确认背屏继续更新；拔线确认退出。
5. 手机重启后重新启动 Shizuku，并打开本应用。若同时使用原版 MRSS，请关闭其中的充电动画，避免争用背屏。

更新内容及安装检查见 [1.3.5 使用说明](docs/RearCharge-1.3.5-使用说明.md)，其中链接了基础设置和预计时间说明。发布 APK 与 1.3.4 签名一致，可覆盖升级并保留设置；自行构建的开发签名包不能直接覆盖原发布签名包。

曲线的纵轴会自动变化；比较绝对功率时应以瓦数读数为准。稳定功率不会被画成虚假的大幅波动。

## 读数说明

- **功率来自电池端**：由系统电流、电压计算，显示大小，不等同充电器输入功率。充电状态使用系统状态，避免把厂商返回的负电流误判为放电。
- **校准只影响显示**：倍率默认 1.00；电芯数仅作手动备注，不自动倍乘或按机型猜测。
- **预计时间有来源**：有效值显示「系统预计充满」；备用计算显示「预计充满（估算）」。样本不足显示「估算中」，不会刚插电就编造分钟数。估算需完整百分比边界后的至少 2 个百分点增长，以及不少于 60 秒的观察跨度。
- **温度是电池温度**：默认 45°C 持续 10 秒触发提醒，可设为 35–60°C；降至阈值以下至少 2°C 持续 30 秒解除。提醒不会修改系统温控或自动断电。
- 读数可能因系统接口缺失而不可用。关闭通知权限或系统结束监测服务，会影响通知和后台功能。

## 开发与测试

构建环境：Flutter **3.32.8**、Dart **3.8.1**、JDK **17**、Android SDK **35**、NDK **27.0.12077973**。完整配置、签名和预览生成步骤见[构建指南](docs/BUILDING.md)。

```sh
flutter pub get --enforce-lockfile
flutter analyze --no-pub
flutter test --no-pub
pwsh -File scripts/Test-Core.ps1
flutter build apk --release --split-per-abi --target-platform android-arm64 --no-pub
```

Windows PowerShell 可直接运行 `./scripts/Test-Core.ps1`。APK 输出到 `build/app/outputs/flutter-apk/app-arm64-v8a-release.apk`。

已完成的 1.3.5 本地检查：232 项 Java 逻辑断言（含 29 项曲线断言）、12 项 Flutter 测试、静态分析、24 个预览组合，以及发布 APK 的签名、ARM64 架构和 16 KB ZIP 对齐检查。Android Lint 为 0 个错误、61 条警告。

[1.3.5 GitHub Actions](https://github.com/NiToot/RearCharge/actions/runs/46803846524)已通过分析、Flutter / Java 测试、ARM64 构建与 Android Lint。本版验证范围见[使用与验证说明](docs/RearCharge-1.3.5-使用说明.md)，签名与 SHA-256 随 Release 的校验记录提供。自动化不替代小米真机验收；1.3.4 的历史结果保留在[验证记录](docs/charging-1.3.4-validation.md)。

```text
lib/                        主屏仪表盘、外观设置及预览
android/app/src/main/        原生背屏显示、Shizuku 服务、电池会话
assets/                     应用图标
scripts/                    本地构建与 Java 测试
test/                       Flutter 测试
tests/                      Java 逻辑测试及 Android 桩
docs/                       使用、构建、来源、许可及验证说明
docs/images/                中英文 README 共用的示例效果图
.github/                    GitHub Actions 与贡献指南
README.md / README.en.md    中文 / English 项目入口
```

## 借鉴项目与致谢

| 项目 | 在本项目中的作用 |
| --- | --- |
| [MiRearScreenSwitcher（MRSS）](https://github.com/AntiOblivionis/MiRearScreenSwitcher) | **代码基础**。继承其背屏控制、Shizuku 服务及部分生命周期处理；本项目基于 V3.3.2 对应工作基础继续改造 |
| [ChargeMeter](https://github.com/123xxss/ChargeMeter) | **设计与展示思路参考**。参考充电功率大字、电流 / 电压 / 温度 / 峰值和曲线的组织方式；本项目的数据处理规则以本文说明为准 |
| [Shizuku](https://github.com/RikkaApps/Shizuku) / [Shizuku API](https://github.com/RikkaApps/Shizuku-API) | **运行依赖与 API**。在用户授权后提供背屏控制需要的系统能力 |
| [Flutter](https://github.com/flutter/flutter) | 主屏界面、设置与预览框架 |

感谢 MRSS 作者 **AntiOblivionis**、原项目测试与协作者，以及上述项目的维护者。详细来源、基线提交和许可链接见 [UPSTREAM.md](docs/UPSTREAM.md)。本项目是独立的派生项目，与小米及上述项目均无官方合作或背书关系。

## 许可与参与

沿用 **GPL-3.0**，详见 [LICENSE](LICENSE)。保留上游版权说明；第三方依赖与历史资源的权属见[来源说明](docs/UPSTREAM.md)及[第三方许可声明](docs/THIRD_PARTY_NOTICES.md)。

欢迎提交 Issue 和 Pull Request。反馈时请附设备型号、HyperOS / Android 版本、应用版本、Shizuku 状态和复现步骤；请先移除日志中的个人信息。参见[贡献指南](.github/CONTRIBUTING.md)与[版本发布步骤](docs/BUILDING.md#发布版本)。更新功能或限制时，请同步中英文 README。
