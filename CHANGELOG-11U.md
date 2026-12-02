# CHANGELOG（小米 11 Ultra 适配）

本文件只记录本仓库相对上游 [NiToot/RearCharge](https://github.com/NiToot/RearCharge) 的修改。
上游代码与署名版权归其作者，整体仍按 GPL-3.0 分发。

## 2026-12-02 ～ 2026-12-03

### 修复：副屏定位

- 写死的 `--display 1` / `wakeDisplay(1)` 全部改为动态解析（新增 `RearDisplay.java`）。
  实测 11 Ultra 副屏为 `displayId = 2`，写死会开到主屏。
- 背屏桌面包名判断改为兼容两代机型（新增 `RearLauncher.java`）：
  11 Ultra 是 `com.xiaomi.misubscreenui`，旧机型是 `com.xiaomi.subscreencenter`。

### 修复：副屏充电页无法常驻

- 副屏 Activity 在 `resume` 后 10–40ms 内被系统 `onPause`/`onStop`，亮屏后 1 秒内被官方背屏桌面覆盖。
- 新增 `RearChargeOverlay.java`，改用 display 2 上的 `TYPE_APPLICATION_OVERLAY` 悬浮窗承载充电页，
  不占 Activity 栈；Activity 方案作为回退保留（`charging_rear_overlay_enabled` 可切）。
- `ChargingService.reconcileChargingDisplay()` 增加自愈：检测到官方桌面覆盖时停用其拉起并重开充电页（上限 30 次）。

### 新增：126×294 紧凑排版

- `RearChargeCompactLayout.java`：短边 < 260px 走紧凑布局，大背屏机型不受影响。
- 版面：状态 → 电量+进度条 → 功率大字 → 指标行 → 底部两分钟曲线。
- 三轮字号放大（功率 0.245→0.278→0.300，电量 0.118→0.134→0.144，指标 0.072→0.080→0.086）。
- 指标标签改用短文案资源 `panel_compact_*`（温度/已充/峰值/电流/电压/均功/预计，中英繁三套），
  避免中文长标签在 114px 宽度内被自适应压回小字号。

### 新增：指标分页

- 指标按可用行数切片（典型 3 行/页），`Math.floorMod` 循环。
- 副屏上滑/下滑翻页（阈值 `height*0.10`，`CLOCK_TICK` 震动），右上角翻页圆点；
  只有一页时手势被吞掉、不震动。

### 新增：充满大字页

- 新增设置项 `showFull`（默认开）：`state == full` 或（`level >= 100` 且仍在充电）时，
  整屏只纵向显示“已充满”三个大字 + 100%，其余内容隐藏。
- 大字档（1.15）与英文 “Full” 场景按可用高度等比缩回，离线校验 12 组用例 `maxY ≤ 288` 无越界。

### 新增：副屏常亮

- `applyRearAlwaysOn()` 通过 Shizuku 备份并改写 `system subscreen_display_time`（默认 15s → 2147483647），
  退出充电页时恢复原值。

### 新增 / 修复：设置页预览

- 预览按 126×294 逻辑画布复刻原生排版，字号档位、配色、短标签、翻页圆点、充满页分支与原生同源。
- 预览每秒轮询 `getBatteryDashboard` 取真实数据；`MainActivity` 返回值新增 `chart` 字段，
  曲线直接复用原生 `RearChargeChart` 的归一化点，避免预览与副屏口径不一致。
- 修掉预览尺寸过大（`maxWidth 170 / maxHeight 397` 居中）与 `panel_compact_voltage` 文案误写成
  Current/电流/電流的错误。
- 曲线修正：横轴固定 120 秒窗口（数据不足只画右侧一小段）、纵轴 `中值 ± max(4W, 中值12%, 极差×1.3)`、
  `null` 断线、末点圆点；此前“全部采样点铺满整宽 + 仅按 min..max 归一”导致稳定充电时锯齿顶满。
- 原生面板监听 `OnSharedPreferenceChangeListener`，设置改动即时生效。

### 新增：关于弹窗

- 保留上游署名（AntiOblivionis / MRSS V3.3.2、NiToot/RearCharge、GPL-3.0），
  新增可点击的上游仓库链接（`openExternalUrl` 通道，仅接受 `https://`，`ACTION_VIEW` 调系统浏览器）。

### 构建适配（Windows）

- Gradle 9.5.0 + AGP 9.3.1 + Kotlin 2.4.20 + Java 17（AGP 9 移除 `kotlinOptions`）。
- `dl.google.com` 不可达时走阿里云 maven 镜像；Flutter 走 `storage.flutter-io.cn`。
- AIDL 文件去掉非 ASCII 字符，新增 AIDL 生成物 ASCII 清理 task。
- 必须在纯英文路径 + ASCII 的 `GRADLE_USER_HOME` 下构建，中文路径会导致增量 `.d` 编译崩溃。
