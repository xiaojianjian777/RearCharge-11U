# CHANGELOG（小米 11 Ultra 适配）

本文件只记录本仓库相对上游 [NiToot/RearCharge](https://github.com/NiToot/RearCharge) 的修改。
上游代码与署名版权归其作者，整体仍按 GPL-3.0 分发。

## 2026-12-03 ～ 2026-12-04（1.4.0 → 1.4.2）

### 新增：背屏歌词（1.4.0）

- `RearLyricListener.java`：以通知监听读取媒体会话（MediaSession）元数据；顺带记录媒体通知的标题与正文，用于小米音乐开启桌面歌词后「通知标题被歌词行顶掉」的取名校正。
- `RearLyricStore.java`：取词顺序为本地 `.lrc` → 网易云（含逐字 `yrc`）→ 酷狗 → lrclib；网络失败逐级回退，全部失败只显示歌名。
- `RearLyricTimeline.java`：解析 LRC 与网易云 yrc，`Line.charTimes` 存绝对毫秒，跳过 CREDIT 行；无逐字数据时按句内匀速推进。
- `RearLyricPanelView.java`：126×294 逻辑画布横排，默认 180°，只显示当前一句（不保留上一句），封面模糊背景，逐字点亮，允许跨行继续。
- `RearLyricService.java` + `RearLyricOverlay.java`：前台服务（1001）每 100 ms 推进时间轴，`LIT_LEAD_MS = 180` 提前点亮，display 2 悬浮窗承载。
- 交互：左滑上一首、右滑下一首、双击暂停/再次双击继续；充电页在最后一页继续下滑进入歌词页，歌词页上滑返回；切歌后 2500 ms 空窗避免误触发。
- 设置项：歌词开关、0°/180° 方向、歌词高亮色（RGB/HEX）。

### 修复：歌名错乱与整首不高亮（1.4.0）

- 通知正文按「歌名 - 歌手 - 专辑」三段式取，歌手须与媒体元数据匹配；通知标题仅在正文拆不出歌名时使用；专辑名兜底废弃，只记日志。
- 网易云缺 yrc 时退回其整句 LRC；新增酷狗歌词源（按曲名 + 时长挑选最接近的候选）。
- 新增 `RearLyricStore.identifyByLine()` 反查歌名：歌名被歌词行顶掉时，用酷狗按曲库匹配还原 `fixedTitle / fixedArtist`。

### 修复：拔线仍显示「充电中」

- `sanitizeRearTimeout()` / `healRearTimeoutIfStuck()` 收紧副屏常亮值的判定与恢复条件；`!connected` 时强制落到放电状态。
- `RearChargeOverlay.hide()` 增加退避重试，避免系统拒绝移除窗口后页面残留。

### 修复：切歌手势误触发

- 横滑阈值加严：位移 ≥ 40 px 且大于纵向位移 1.6 倍才判定为切歌；上滑需超过屏高 22% 才翻页或切换页面，避免滑一下就跳回充电页。

### 版式分家（1.4.1 / 1.4.2）

- `RearChargeCompactLayout.Spec` 新增 `bigRead` 与 `ringLevel`，由「背屏外观」里的版式 chip 直接映射，不再三套版式画同一套内容。
- **大字速读**：只画状态、电量百分比、功率，垂直居中；指标行、翻页点、曲线全部不画。1.4.2 在百分比上方补一行状态小字（充电中 / 未充电 / 已充满）。
- **环形电量**：取消百分比下方的横向进度条，改为贴屏幕四周的圆角描边环，按电量比例点亮（`Path` + `PathMeasure.getSegment`），内容整体内缩避让。
- `charge_panel_preview.dart` 同步两套新排版，主屏预览与副屏参数一致。
- 版本：1.4.0 = 2023，1.4.1 = 2024，1.4.2 = 2025；三者同一签名，可直接覆盖安装。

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
