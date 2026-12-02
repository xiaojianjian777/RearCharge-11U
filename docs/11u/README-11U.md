# 小米 11 Ultra 适配说明

> 非官方适配版。上游项目：[NiToot/RearCharge](https://github.com/NiToot/RearCharge)（GPL-3.0），底层基于 AntiOblivionis 的 MRSS V3.3.2。本仓库保留上游署名与许可，仅针对小米 11 Ultra 的 1.1 英寸副屏做适配，与小米公司无关。

## 目标设备

| 项 | 值 |
|---|---|
| 机型 | Xiaomi 11 Ultra / M2102K1C |
| 系统 | HyperOS `OS2.0.7.0.UKACNXM` / Android 14 / SDK 34 |
| 副屏 | `displayId = 2`，126×294 px，uniqueId `local:4630946457913958275`，60Hz，`FLAG_PRESENTATION` + `FLAG_SECURE` |
| 主屏 | `displayId = 0`，1440×3200 @560dpi |
| 官方背屏桌面 | `com.xiaomi.misubscreenui` / `.SubScreenMainActivity` |

上游界面是按小米 17 Pro 的 904×572 横向背屏、固定 600×500 虚拟画布绘制的。直接装到 11 Ultra 上，600×500 画布被缩到屏宽的约 0.21 倍，字只有十几像素，能点亮但看不清。

## 改了什么

### 1. 动态解析副屏 displayId

上游把 `--display 1`、`wakeDisplay(1)` 写死。11 Ultra 的副屏实际是 **display 2**，写死会把充电页开到主屏。
新增 `RearDisplay.java`：按 `DisplayManager` 的 `FLAG_PRESENTATION` + 尺寸特征挑选副屏，找不到才回退 1；`TaskService`、`ChargingService`、`RearScreenChargingActivity` 等调用点全部改为动态取 id。

### 2. 官方背屏桌面包名差异

11 Ultra 的背屏桌面是 `com.xiaomi.misubscreenui`/`.SubScreenMainActivity`，上游源码里写的是旧机型 `com.xiaomi.subscreencenter`/`.SubScreenLauncher`，导致“判断是否被官方桌面覆盖”全部失效。
新增 `RearLauncher.java`（`packages()` / `matches()`），把包名判断收口；`ChargingService.reconcileChargingDisplay()` 在检测到官方桌面覆盖时，先停用背屏桌面拉起、再重开充电页（`HEAL_LIMIT = 30`，防死循环）。

### 3. 用悬浮窗替代副屏 Activity（关键）

实测在 display 2 上 `startActivity` 后，Activity 会在 10–40ms 内被 `onPause`→`onStop` 循环（息屏/Dozing 时更明显）；亮屏解锁时能短暂可见，但 1 秒内会被 MIUI 自动拉起的官方背屏桌面覆盖。这是 HyperOS 对副屏 Activity 的策略，不占 Activity 栈的窗口才稳定。

新增 `RearChargeOverlay.java`：用 display 2 的 display context 取 `WindowManager`，添加 `TYPE_APPLICATION_OVERLAY` 窗口（`FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN | FLAG_KEEP_SCREEN_ON`，MATCH_PARENT，title `RearChargePanel`），复用同一个 `RearChargePanelView`，每秒用 `ChargingService.chargeSnapshot()` 刷新。

- `ChargingService` 增加 `rearOverlay` / `overlayFallback` / `rearOverlayMode()`：需要 `Settings.canDrawOverlays` 且偏好项 `charging_rear_overlay_enabled`（默认 true），失败自动回退 Activity 方案。
- Manifest 增加 `SYSTEM_ALERT_WINDOW`。真机授权：`adb shell cmd appops set com.tgwgroup.MiRearScreenSwitcher.rearcharge SYSTEM_ALERT_WINDOW allow`（旧式 `appops set ... allow` 在 HyperOS 上返回 `ignore`，必须带 `cmd`）。

真机 `dumpsys window windows` 验收结果：`Window{... RearChargePanel}`、`mDisplayId=2`、`ty=APPLICATION_OVERLAY`、`parent=[0,0][126,294]`、`mHasSurface=true`、`mObscured=false`、`isOnScreen=true`，无官方 `misubscreenui` 窗口覆盖。

### 4. 126×294 紧凑排版

新增 `RearChargeCompactLayout.java`（纯几何，不依赖 Android，可离线单测），`isCompact(w,h)` 用“短边 < 260px”判定，11 Ultra、MIX Flip 这类小外屏走紧凑路径，14/15/17 Pro 大背屏仍走上游原路径。

自顶向下：状态点+状态文字 → 电量百分比+进度条 → 功率大字（单位贴右下）→ 逐行指标 → 底部两分钟功率曲线。

字号经过三轮放大（相对屏高）：

| 元素 | 比例 |
|---|---|
| 状态行 | 0.070 |
| 电量 | 0.144 |
| 功率 | 0.300（值 0.96 / 单位 0.84） |
| 指标行 | 0.086（标签 0.62 / 数值 0.80） |
| 曲线区预留 | 0.10 |

指标标签原本是中文长串（“系统预计充满”“已充时长”），在 114px 可用宽内会被宽度自适应压回小字号，所以改用短标签资源 `panel_compact_*`（温度/已充/峰值/电流/电压/均功/预计，含 en / zh-rCN / zh-rTW 三套）。

### 5. 指标分页

指标超过一页时按可用行数（典型 3 行）切片，`Math.floorMod` 循环翻页，右上角画翻页圆点（当前页用 `levelColor`）。`RearChargePanelView.onTouchEvent` 接管副屏触摸：上滑 +1 页、下滑 −1 页，阈值 `height*0.10`，带 `CLOCK_TICK` 震动；只有一页时手势被吞掉不震动。悬浮窗因此去掉了 `FLAG_NOT_TOUCHABLE`。

### 6. 充满大字页

设置里新增开关 `showFull`（默认开）：当 `state == full`，或 `level >= 100` 且仍在充电时，整屏只纵向排列“已 充 满”三个大字与 100%，其余内容全部隐藏，100% 用 `levelColor`。大字号档（1.15）或英文 “Full” 时按可用高度等比缩回，避免越界（离线校验 12 组用例 `maxY ≤ 288`）。

### 7. 副屏常亮

11 Ultra 副屏由 `settings put system subscreen_display_time` 控制（默认 15000ms），充电页会在 15 秒后熄屏。
`ChargingService.applyRearAlwaysOn()`：通过 Shizuku 读取并备份原值到偏好 `rear_timeout_backup`，写入 `2147483647` 并 `wakeDisplay(rearId())`；关闭充电页时恢复原值。日志锚点 `Rear display kept awake while charging` / `Rear display timeout restored to …`。

### 8. 主屏设置页预览与背屏一致

`lib/charge_panel_preview.dart` 重写：`_RearPanelPainter` 按逻辑画布 126×294 复刻原生紧凑排版（`canvas.scale(size.width / 126)`），字号档位、配色、短标签、翻页圆点、充满页分支与原生同源；外层 `ConstrainedBox(maxWidth: 170, maxHeight: 397)` 保持比例居中。

`charge_panel_settings_page.dart` 每秒轮询 `getBatteryDashboard` 取真实数据：`MainActivity` 的返回值新增 `chart` 字段（`RearChargeChart.update()` 产出的归一化点 `[x,y,connect]`），预览曲线直接复用，不再本地重算；非充电时本地兜底。曲线口径与副屏一致：横轴固定 120 秒窗口（数据不足只画最右侧一小段）、纵轴 `中值 ± max(4W, 中值12%, 极差×1.3)`、`null` 断线、末点画圆点。

原生面板监听 `OnSharedPreferenceChangeListener`，设置页改动即时生效（日志 `panel settings applied layout=… textSize=…`）。

### 9. 关于弹窗

首页右上角“关于”保留上游署名（AntiOblivionis / MRSS V3.3.2、NiToot/RearCharge、GPL-3.0），并新增可点击的上游仓库链接（`openExternalUrl` MethodChannel，只接受 `https://`，走 `ACTION_VIEW` 调系统浏览器）。

## 构建

Windows 实测可用的环境（上游 `gradle-wrapper` 与 `dl.google.com` 在部分网络下不可达，做了替换）：

| 项 | 值 |
|---|---|
| Flutter | 3.50.1 |
| JDK | Android Studio JBR（OpenJDK 25） |
| Gradle | 9.5.0（本机安装版，不用 wrapper） |
| AGP / Kotlin | 9.3.1 / 2.4.20 |
| Android SDK | build-tools 36.0.0 |

```powershell
# 纯英文路径 + ASCII 的 GRADLE_USER_HOME，避免中文路径导致的增量编译崩溃
$env:GRADLE_USER_HOME='C:\gh'
$env:TEMP='C:\rcwork\tmp'; $env:TMP='C:\rcwork\tmp'
$env:PUB_CACHE='C:\rcwork\pubcache'
$env:PUB_HOSTED_URL='https://pub.flutter-io.cn'
$env:FLUTTER_STORAGE_BASE_URL='https://storage.flutter-io.cn'
$env:ANDROID_HOME='D:\Android\Sdk'; $env:ANDROID_SDK_ROOT='D:\Android\Sdk'

cd android
gradle.bat --console=plain assembleRelease
# 产物：build\app\outputs\flutter-apk\app-release.apk
```

工程里的构建适配：AGP 9 不再支持 `kotlinOptions`（改 `build.gradle.kts` + Java 17）；`dl.google.com` 不通时走阿里云 maven 镜像；AIDL 文件去掉非 ASCII 字符 + 生成物 ASCII 清理 task。

离线版式校验（不需要真机）：

```powershell
javac -encoding UTF-8 -cp android\app\src\main\java tools\FullCheck.java -d prev
java -cp prev FullCheck
```

## 安装与使用

1. 自行编译的包是开发签名，覆盖不了官方发布包，需要先卸载原版（会丢设置）。
2. 启动 Shizuku → 应用内授权 → 打开“插电自动显示”。
3. 授予悬浮窗权限：应用内允许，或用上面的 `cmd appops` 命令。
4. 背屏旋转保持 0°（竖屏），紧凑排版是按 126×294 竖屏算的。
5. 手机重启后需重开 Shizuku 再启动本应用。

## 已知限制

- 副屏带 `FLAG_SECURE`，`adb shell screencap -d 2` 只能拿到 0 字节，验收只能靠 `dumpsys window` + 肉眼。
- 悬浮窗目前整屏可触摸，会吞掉原本落到官方背屏 UI 上的点击。
- 常亮依赖 Shizuku 写 `settings`，Shizuku 掉线后恢复原值可能失败（原值已备份在偏好里，可人工恢复）。
- 1.1 英寸的物理上限摆在那：一眼能读清的是功率和电量，三行指标属于辅助信息，靠翻页看全。
- 只在 M2102K1C + HyperOS 2.0.7 上验证过，其它 11 Ultra 版本未测。

## 回滚

卸载当前包，重装上游 Release 即可；源码层直接切回上游 tag。
