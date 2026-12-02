# 项目来源与第三方说明

## 代码基础：MRSS

- 项目：[AntiOblivionis / MiRearScreenSwitcher](https://github.com/AntiOblivionis/MiRearScreenSwitcher)
- 作者：AntiOblivionis；上游 README 亦链接其 [GoldenglowSusie](https://github.com/GoldenglowSusie/) 账号。
- 派生基础：MRSS V3.3.2 工作基础，基线提交 [`72022affa6ae609e4ccf402d379ef7f9a893a4a1`](https://github.com/AntiOblivionis/MiRearScreenSwitcher/commit/72022affa6ae609e4ccf402d379ef7f9a893a4a1)。
- 许可：保留 [GPL-3.0](../LICENSE) 及源文件中的作者说明。上游原始 README 可在[对应提交](https://github.com/AntiOblivionis/MiRearScreenSwitcher/blob/72022affa6ae609e4ccf402d379ef7f9a893a4a1/README.md)查看。
- 上游测试与协作署名包括汐木泽，以及原文件记载的协作者；本项目不替换原有署名。

Rear Charge 自 2026-11-30 起派生，2026-12-01 整理 1.3.4 开源资料。主要改造为：独立包名、图标及主屏电池仪表盘；三套背屏单页排版与配色；功率方向处理、会话统计和预计时间；温度提醒；插电启动与锁屏恢复。原有背屏控制和 Shizuku 底层能力仍来自 MRSS，因此不将这些能力表述为从零原创。

## 设计参考：ChargeMeter

- 项目：[123xxss / ChargeMeter](https://github.com/123xxss/ChargeMeter)
- 许可来源：[MIT License](https://github.com/123xxss/ChargeMeter/blob/main/LICENSE)
- 参考内容：功率大字、参数分组、功率趋势、配色与校准入口的展示思路。

这里列为界面和测量展示参考，不将 ChargeMeter 的机型适配、自动电芯判断或测试结论当作 Rear Charge 已实现或已验证的能力。Rear Charge 的电芯数只作备注，校准只调整显示功率；预计时间与背屏生命周期实现以本仓库代码为准。

## 依赖

| 项目 | 作用 | 许可来源 |
| --- | --- | --- |
| [Shizuku](https://github.com/RikkaApps/Shizuku) | 用户安装并授权的系统能力服务 | [项目许可](https://github.com/RikkaApps/Shizuku/blob/master/LICENSE) |
| [Shizuku API](https://github.com/RikkaApps/Shizuku-API) | `api` / `provider` 13.1.5 | [MIT](https://github.com/RikkaApps/Shizuku-API/blob/master/LICENSE) |
| [Flutter](https://github.com/flutter/flutter) | UI、设置、预览与构建工具 | [BSD-3-Clause](https://github.com/flutter/flutter/blob/master/LICENSE) |

Dart 依赖版本见 `pubspec.lock`，Android 依赖见 `android/app/build.gradle.kts`。Shizuku API 的许可声明保留在 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。第三方组件各自保留原许可；本仓库的 GPL-3.0 不替代第三方原有许可条款。

## 图形与品牌

当前应用使用 Rear Charge 的背屏闪电图标，README 展示本项目代码绘制的示例，不采用带小米手机外观的宣传合成图。示例所用字体来自开发机系统，不包含字体文件。

仓库仍保留部分上游历史资源。其中酷安相关图形归其原权利人，上游工具图标曾采用小米 HyperOS 资源；这些资源的原有权属不因本次派生而改变。它们不代表本项目与小米、酷安或其他项目存在官方合作或背书。
