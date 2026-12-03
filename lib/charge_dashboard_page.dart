import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'charge_panel_settings_page.dart';
import 'temperature_settings_page.dart';
import 'l10n/app_localizations.dart';

class ChargeDashboardPage extends StatefulWidget {
  const ChargeDashboardPage({super.key});
  @override
  State<ChargeDashboardPage> createState() => _ChargeDashboardPageState();
}

class _ChargeDashboardPageState extends State<ChargeDashboardPage>
    with WidgetsBindingObserver {
  static const _channel = MethodChannel('com.display.switcher/task');
  static const _purple = Color(0xFFBD93F9),
      _green = Color(0xFF50FA7B),
      _cyan = Color(0xFF8BE9FD),
      _muted = Color(0xFFA4A9BD);
  Timer? _timer;
  Map<String, Object?> _data = {};
  bool _enabled = true, _alwaysOn = true, _shizuku = false;
  bool _lyricEnabled = false, _lyricAccess = true;
  int _lyricFlip = 180;
  /// 歌词已唱部分的自定义色（#RRGGBB）；空表示跟随进度条颜色。
  String _lyricLitColor = '';
  bool _busy = true, _reading = false, _active = true, _readError = false;
  int _generation = 0;
  /// 关于弹窗里的仓库地址：交给原生用 ACTION_VIEW 打开，避免额外引入 url_launcher。
  Future<void> _openRepo() async {
    try {
      await _channel.invokeMethod<bool>('openExternalUrl', {
        'url': 'https://github.com/NiToot/RearCharge',
      });
    } catch (_) {}
  }
  String tr(String zh, String en) {
    final locale = AppLocalizations.of(context);
    if (locale.languageCode != 'zh') return en;
    if (locale.countryCode != 'TW' && locale.countryCode != 'HK') return zh;
    return const <String, String>{
          '背屏充电': '背屏充電',
          '温度提醒': '溫度提醒',
          '温度偏高，请留意散热': '溫度偏高，請留意散熱',
          '自定义阈值 · 通知与振动': '自訂門檻 · 通知與震動',
          '实时电池功率': '即時電池功率',
          '充电中': '充電中',
          '已充满': '已充滿',
          '未在充电': '未在充電',
          '等待电池数据': '正在讀取電池資料',
          '电池电量': '電池電量',
          '电池温度': '電池溫度',
          '电池电流': '電池電流',
          '电池电压': '電池電壓',
          '已充时长': '已充時間',
          '系统预计充满': '系統預計充滿',
          '预计充满（估算）': '預計充滿（估算）',
          '分钟': '分鐘',
          '背屏控制': '背屏控制',
          '插电自动显示': '插電自動顯示',
          '拔线后退出充电页': '拔線後退出充電頁',
          '充电期间常亮': '充電期間常亮',
          '背屏歌词': '背屏歌詞',
          '歌词页方向': '歌詞頁方向',
          '0° / 180° 自由切换，左滑上一首、右滑下一首、双击暂停或播放':
              '0° / 180° 自由切換，左滑上一首、右滑下一首、雙擊暫停或播放',
          '放歌时在副屏显示当前歌词（需通知使用权）': '播放音樂時在副屏顯示當前歌詞（需通知使用權）',
          '请在系统设置里允许本应用的通知使用权': '請在系統設定中允許此應用程式的通知使用權',
          '背屏外观': '背屏外觀',
          '三套布局 · RGB 自定义': '三套版面 · RGB 自訂',
          'Shizuku 已授权': 'Shizuku 已授權',
          '授权 / 重新检查': '授權 / 重新檢查',
          '背屏控制需要 Shizuku': '背屏控制需要 Shizuku',
          '授权有效，背屏自动显示由上方开关控制。': '授權有效，背屏自動顯示由上方開關控制。',
          '先启动 Shizuku，再授权本应用。前屏电池数据可直接查看。':
              '先啟動 Shizuku，再授權此應用程式。前屏電池資料可直接查看。',
          '请先在 Shizuku 中启动服务，再回来授权': '請先在 Shizuku 中啟動服務，再回來授權',
          '充电服务未启动，请重试': '充電服務未啟動，請重試',
          '设置失败，请重试': '設定失敗，請重試',
          '暂时无法读取，点击重试': '暫時無法讀取，點擊重試',
          '关于': '關於',
          '功率、电流按大小显示，充电状态由系统提供。\n电池侧读数不等于充电器输入功率。':
              '功率、電流按大小顯示，充電狀態由系統提供。\n電池端讀數不等於充電器輸入功率。',
          '背屏充电与电池监测。基于 MRSS V3.3.2 的背屏控制能力改造；上游作者 AntiOblivionis，保留 GPL-3.0 许可。':
              '背屏充電與電池監測。基於 MRSS V3.3.2 的背屏控制能力改造；上游作者 AntiOblivionis，保留 GPL-3.0 授權。',
        }[zh] ??
        zh;
  }

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _channel.setMethodCallHandler((call) async {
      if (call.method == 'onShizukuPermissionChanged' && _active) {
        await _refresh();
      }
    });
    _initialize();
  }

  Future<void> _initialize() async {
    try {
      final settings = await _channel.invokeMapMethod<String, Object?>(
        'getChargingControls',
      );
      if (!mounted) return;
      _enabled = settings?['enabled'] != false;
      _alwaysOn = settings?['alwaysOn'] != false;
      final lyric = await _channel.invokeMapMethod<String, Object?>('getLyricRear');
      if (!mounted) return;
      _lyricEnabled = lyric?['enabled'] == true;
      _lyricAccess = lyric?['notificationAccess'] == true;
      _lyricFlip = lyric?['flip'] == 0 ? 0 : 180;
      _lyricLitColor = (lyric?['litColor'] as String?) ?? '';
      final started = await _channel.invokeMethod<bool>(
        'toggleChargingService',
        {'enabled': _enabled},
      );
      if (started != true) throw StateError('Service unavailable');
      if (!mounted) return;
      await _channel.invokeMethod<void>('requestNotificationPermission');
    } catch (_) {
      if (mounted) {
        _message(tr('充电服务未启动，请重试', 'Charging service could not start. Retry.'));
      }
    } finally {
      if (mounted) {
        setState(() => _busy = false);
        _startPolling();
      }
    }
  }

  void _startPolling() {
    _timer?.cancel();
    if (!_active || !mounted) return;
    _refresh();
    _timer = Timer.periodic(const Duration(seconds: 1), (_) => _refresh());
  }

  Future<void> _refresh() async {
    if (_reading || !_active || !mounted) return;
    _reading = true;
    final generation = _generation;
    try {
      final data = await _channel
          .invokeMapMethod<String, Object?>('getBatteryDashboard')
          .timeout(const Duration(seconds: 4));
      var granted = false;
      try {
        granted =
            await _channel
                .invokeMethod<bool>('checkShizuku')
                .timeout(const Duration(seconds: 2)) ==
            true;
      } catch (_) {}
      if (!mounted || !_active || generation != _generation) return;
      setState(() {
        _data = data ?? {};
        _shizuku = granted;
        _readError = data == null;
      });
    } catch (_) {
      if (mounted && _active && generation == _generation) {
        setState(() {
          _data = {};
          _readError = true;
        });
      }
    } finally {
      _reading = false;
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    _active = state == AppLifecycleState.resumed;
    _generation++;
    _timer?.cancel();
    if (_active) _startPolling();
  }

  @override
  void dispose() {
    _generation++;
    _timer?.cancel();
    _channel.setMethodCallHandler(null);
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  void _message(String text) =>
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(text)));
  Future<void> _change(bool enabled, {bool alwaysOn = false}) async {
    setState(() => _busy = true);
    try {
      final ok = await _channel.invokeMethod<bool>(
        alwaysOn ? 'setChargingAlwaysOnEnabled' : 'toggleChargingService',
        {'enabled': enabled},
      );
      if (ok != true) throw StateError('Rejected');
      if (!mounted) return;
      setState(() {
        if (alwaysOn) {
          _alwaysOn = enabled;
        } else {
          _enabled = enabled;
        }
      });
    } catch (_) {
      if (mounted) _message(tr('设置失败，请重试', 'Could not save. Please retry.'));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  /// 歌词页朝向：0° / 180°，改完立刻重绘，不用等重启服务。
  Future<void> _setLyricFlip(int degrees) async {
    final previous = _lyricFlip;
    setState(() => _lyricFlip = degrees);
    try {
      final ok = await _channel.invokeMethod<bool>('setLyricFlip', {
        'degrees': degrees,
      });
      if (ok != true) throw StateError('Rejected');
    } catch (_) {
      if (mounted) {
        setState(() => _lyricFlip = previous);
        _message(tr('设置失败，请重试', 'Could not save. Please retry.'));
      }
    }
  }

  /// 歌词高亮色：默认跟进度条一个色（#50FA7B），也能自己调 RGB。
  Future<void> _setLyricLitColor(String hex) async {
    final previous = _lyricLitColor;
    setState(() => _lyricLitColor = hex);
    try {
      final ok = await _channel.invokeMethod<bool>('setLyricLitColor', {
        'color': hex,
      });
      if (ok != true) throw StateError('Rejected');
    } catch (_) {
      if (mounted) {
        setState(() => _lyricLitColor = previous);
        _message(tr('设置失败，请重试', 'Could not save. Please retry.'));
      }
    }
  }

  Future<void> _pickLitColor() async {
    final raw = _lyricLitColor.isEmpty ? '#50FA7B' : _lyricLitColor;
    final number = int.parse(raw.substring(1), radix: 16);
    final channels = [(number >> 16) & 255, (number >> 8) & 255, number & 255];
    String selected() =>
        '#${channels.map((v) => v.toRadixString(16).padLeft(2, '0')).join().toUpperCase()}';
    final choice = await showDialog<String>(
      context: context,
      builder: (context) => StatefulBuilder(
        builder: (context, update) => AlertDialog(
          title: Text(tr('歌词高亮色', 'Lyric highlight color')),
          content: SizedBox(
            width: 300,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Container(
                  height: 56,
                  width: double.infinity,
                  color: Color(
                    0xFF000000 | int.parse(selected().substring(1), radix: 16),
                  ),
                ),
                const SizedBox(height: 8),
                Text(selected()),
                for (var i = 0; i < 3; i++)
                  Row(
                    children: [
                      Text(['R', 'G', 'B'][i]),
                      Expanded(
                        child: Slider(
                          value: channels[i].toDouble(),
                          min: 0,
                          max: 255,
                          divisions: 255,
                          label: channels[i].toString(),
                          onChanged: (v) =>
                              update(() => channels[i] = v.round()),
                        ),
                      ),
                      SizedBox(width: 30, child: Text(channels[i].toString())),
                    ],
                  ),
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context, ''),
              child: Text(tr('跟随进度条', 'Follow progress color')),
            ),
            TextButton(
              onPressed: () => Navigator.pop(context),
              child: Text(tr('取消', 'Cancel')),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(context, selected()),
              child: Text(tr('应用', 'Apply')),
            ),
          ],
        ),
      ),
    );
    if (!mounted || choice == null) return;
    if (choice.toUpperCase() == _lyricLitColor.toUpperCase()) return;
    await _setLyricLitColor(choice);
  }

  /// 背屏歌词：开启时先确保拿到通知使用权（读媒体会话要用），再拉起歌词服务。
  Future<void> _changeLyric(bool enabled) async {
    setState(() => _busy = true);
    try {
      if (enabled && !_lyricAccess) {
        final granted = await _channel.invokeMethod<bool>(
          'grantLyricNotificationAccess',
        );
        _lyricAccess = granted == true;
      }
      final ok = await _channel.invokeMethod<bool>('setLyricRearEnabled', {
        'enabled': enabled,
      });
      if (ok != true) throw StateError('Rejected');
      if (!mounted) return;
      setState(() => _lyricEnabled = enabled);
      if (enabled && !_lyricAccess) {
        _message(
          tr(
            '请在系统设置里允许本应用的通知使用权',
            'Allow notification access for this app in system settings.',
          ),
        );
      }
    } catch (_) {
      if (mounted) _message(tr('设置失败，请重试', 'Could not save. Please retry.'));
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _authorize() async {
    try {
      await _channel.invokeMethod<void>('requestShizukuPermission');
      await _refresh();
    } catch (_) {
      if (mounted) {
        _message(
          tr(
            '请先在 Shizuku 中启动服务，再回来授权',
            'Start Shizuku, then return to authorize.',
          ),
        );
      }
    }
  }

  String number(String key, [int decimals = 1]) {
    final value = _data[key];
    return value is num && value.isFinite
        ? (['watts', 'amps', 'peak'].contains(key) ? value.abs() : value)
              .toStringAsFixed(decimals)
        : '—';
  }

  String get status => switch (_data['state']) {
    'charging' => tr('充电中', 'Charging'),
    'full' => tr('已充满', 'Fully charged'),
    'paused' || 'discharging' => tr('未在充电', 'Not charging'),
    _ => tr('等待电池数据', 'Reading battery'),
  };
  String get elapsed {
    final ms = _data['elapsedMs'];
    if (ms is! num || ms < 0) return '—';
    final seconds = ms ~/ 1000, hours = ms ~/ 3600000;
    return '${hours > 0 ? '$hours:' : ''}${(seconds ~/ 60 % 60).toString().padLeft(2, '0')}:${(seconds % 60).toString().padLeft(2, '0')}';
  }

  String get eta {
    if (_data['state'] == 'full') return tr('已充满', 'Full');
    final ms = _data['etaMs'];
    return ms is num && ms > 0
        ? '${(ms / 60000).ceil()} ${tr('分钟', 'min')}'
        : _data['state'] == 'charging'
        ? tr('估算中', 'Learning…')
        : '—';
  }

  Widget _card(Widget child, {bool hero = false}) => Container(
    padding: const EdgeInsets.all(22),
    decoration: BoxDecoration(
      color: hero ? null : const Color(0xFF151824),
      gradient: hero
          ? const LinearGradient(
              begin: Alignment.topLeft,
              end: Alignment.bottomRight,
              colors: [Color(0xFF29223D), Color(0xFF171A29)],
            )
          : null,
      borderRadius: BorderRadius.circular(26),
      border: Border.all(
        color: hero ? const Color(0xFF534068) : const Color(0xFF272C3D),
      ),
    ),
    child: child,
  );
  Widget _metric(String label, String value, Color color, IconData icon) =>
      Container(
        padding: const EdgeInsets.all(18),
        decoration: BoxDecoration(
          color: const Color(0xFF151824),
          borderRadius: BorderRadius.circular(22),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Icon(icon, size: 21, color: color),
            const SizedBox(height: 10),
            Text(label, style: const TextStyle(color: _muted, fontSize: 13)),
            const SizedBox(height: 7),
            Text(
              value,
              style: TextStyle(
                color: color,
                fontSize: 24,
                fontWeight: FontWeight.w600,
              ),
            ),
          ],
        ),
      );
  @override
  Widget build(BuildContext context) {
    final level = _data['level'];
    final validLevel = level is num && level >= 0 && level <= 100;
    return Scaffold(
      body: SafeArea(
        child: Align(
          alignment: Alignment.topCenter,
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 680),
            child: ListView(
              padding: const EdgeInsets.fromLTRB(22, 18, 22, 30),
              children: [
                Row(
                  children: [
                    ClipRRect(
                      borderRadius: BorderRadius.circular(17),
                      child: Image.asset(
                        'assets/rear_charge_icon.png',
                        width: 58,
                        height: 58,
                      ),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            tr('背屏充电', 'Rear Charge'),
                            style: const TextStyle(
                              fontSize: 25,
                              fontWeight: FontWeight.w700,
                            ),
                          ),
                          const Text(
                            'REAR CHARGE',
                            style: TextStyle(
                              fontSize: 10,
                              color: _muted,
                              letterSpacing: 2,
                            ),
                          ),
                        ],
                      ),
                    ),
                    IconButton(
                      tooltip: tr('关于', 'About'),
                      onPressed: () => showAboutDialog(
                        context: context,
                        applicationName: tr('背屏充电', 'Rear Charge'),
                        applicationVersion: '1.4.2',
                        applicationIcon: Image.asset(
                          'assets/rear_charge_icon.png',
                          width: 64,
                          height: 64,
                        ),
                        children: [
                          Text(
                            tr(
                              '本版本基于 AntiOblivionis 的 MRSS V3.3.2 / NiToot 的 RearCharge 修改，适配小米 11 Ultra（M2102K1C）1.1 英寸背屏，按 GPL-3.0 许可分发。',
                              'This build is modified from MRSS V3.3.2 by AntiOblivionis and NiToot/RearCharge, '
                              'adapted for the 1.1" rear display of Xiaomi 11 Ultra (M2102K1C), under GPL-3.0.',
                            ),
                          ),
                          const SizedBox(height: 10),
                          InkWell(
                            key: const ValueKey('repo-link'),
                            onTap: _openRepo,
                            child: Text(
                              'https://github.com/NiToot/RearCharge',
                              style: TextStyle(
                                color: Theme.of(context).colorScheme.primary,
                                decoration: TextDecoration.underline,
                              ),
                            ),
                          ),
                        ],
                      ),
                      icon: const Icon(Icons.info_outline, color: _muted),
                    ),
                  ],
                ),
                const SizedBox(height: 26),
                if (_data['temperatureAlert'] == true)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 16),
                    child: Container(
                      key: const ValueKey('temperature-warning'),
                      padding: const EdgeInsets.all(16),
                      decoration: BoxDecoration(
                        color: const Color(0xFFFFB86C).withValues(alpha: .12),
                        borderRadius: BorderRadius.circular(18),
                      ),
                      child: Text(
                        tr('温度偏高，请留意散热', 'Temperature high. Check cooling.'),
                        style: const TextStyle(color: Color(0xFFFFB86C)),
                      ),
                    ),
                  ),
                _card(
                  Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Wrap(
                        spacing: 12,
                        runSpacing: 10,
                        crossAxisAlignment: WrapCrossAlignment.center,
                        children: [
                          Text(
                            tr('实时电池功率', 'LIVE BATTERY POWER'),
                            style: const TextStyle(color: _muted, fontSize: 13),
                          ),
                          Container(
                            padding: const EdgeInsets.symmetric(
                              horizontal: 10,
                              vertical: 5,
                            ),
                            decoration: BoxDecoration(
                              color: _green.withValues(alpha: .09),
                              borderRadius: BorderRadius.circular(20),
                            ),
                            child: Text(
                              status,
                              style: const TextStyle(
                                color: _green,
                                fontSize: 12,
                              ),
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 22),
                      SizedBox(
                        width: double.infinity,
                        child: FittedBox(
                          fit: BoxFit.scaleDown,
                          alignment: Alignment.centerLeft,
                          child: Row(
                            crossAxisAlignment: CrossAxisAlignment.baseline,
                            textBaseline: TextBaseline.alphabetic,
                            children: [
                              Text(
                                number('watts'),
                                style: const TextStyle(
                                  fontSize: 78,
                                  height: 1.1,
                                  fontWeight: FontWeight.w600,
                                  color: _purple,
                                  letterSpacing: -3,
                                ),
                              ),
                              const Text(
                                '  W',
                                style: TextStyle(fontSize: 28, color: _purple),
                              ),
                            ],
                          ),
                        ),
                      ),
                      const SizedBox(height: 27),
                      Row(
                        children: [
                          Expanded(
                            child: Text(
                              tr('电池电量', 'Battery level'),
                              style: const TextStyle(color: _muted),
                            ),
                          ),
                          Text(
                            validLevel ? '${level.toInt()}%' : '—',
                            style: const TextStyle(
                              fontSize: 22,
                              color: _green,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 12),
                      ClipRRect(
                        borderRadius: BorderRadius.circular(8),
                        child: LinearProgressIndicator(
                          value: validLevel ? level.toDouble() / 100 : 0,
                          minHeight: 7,
                          color: _green,
                          backgroundColor: Colors.white10,
                        ),
                      ),
                    ],
                  ),
                  hero: true,
                ),
                const SizedBox(height: 16),
                if (_readError)
                  TextButton.icon(
                    onPressed: _refresh,
                    icon: const Icon(Icons.refresh),
                    label: Text(
                      tr('暂时无法读取，点击重试', 'Reading unavailable. Retry'),
                    ),
                  ),
                LayoutBuilder(
                  builder: (context, constraints) {
                    final width = (constraints.maxWidth - 12) / 2;
                    final cells = [
                      _metric(
                        tr('电池温度', 'Temperature'),
                        '${number('temperature')} °C',
                        _data['temperatureAlert'] == true
                            ? const Color(0xFFFFB86C)
                            : _cyan,
                        Icons.thermostat,
                      ),
                      _metric(
                        tr('本次峰值', 'Session peak'),
                        '${number('peak')} W',
                        _purple,
                        Icons.trending_up,
                      ),
                      _metric(
                        tr('电池电流', 'Current'),
                        '${number('amps', 2)} A',
                        const Color(0xFFF8F8F2),
                        Icons.bolt,
                      ),
                      _metric(
                        tr('电池电压', 'Voltage'),
                        '${number('volts', 2)} V',
                        const Color(0xFFF8F8F2),
                        Icons.electric_meter_outlined,
                      ),
                      _metric(
                        tr('已充时长', 'Elapsed'),
                        elapsed,
                        _muted,
                        Icons.schedule,
                      ),
                      _metric(
                        _data['etaSource'] == 'system'
                            ? tr('系统预计充满', 'System ETA')
                            : tr('预计充满（估算）', 'ETA (estimate)'),
                        eta,
                        _muted,
                        Icons.timelapse,
                      ),
                    ];
                    return Wrap(
                      spacing: 12,
                      runSpacing: 12,
                      children: [
                        for (final cell in cells)
                          SizedBox(width: width, child: cell),
                      ],
                    );
                  },
                ),
                const SizedBox(height: 24),
                Text(
                  tr('背屏控制', 'REAR DISPLAY'),
                  style: const TextStyle(
                    fontSize: 13,
                    color: _muted,
                    letterSpacing: 1,
                  ),
                ),
                const SizedBox(height: 12),
                _card(
                  Column(
                    children: [
                      SwitchListTile(
                        key: const ValueKey('rear-enabled'),
                        contentPadding: EdgeInsets.zero,
                        title: Text(tr('插电自动显示', 'Show when connected')),
                        subtitle: Text(
                          tr(
                            '拔线后退出充电页',
                            'Close the charging page when unplugged',
                          ),
                        ),
                        value: _enabled,
                        onChanged: _busy ? null : (v) => _change(v),
                      ),
                      const Divider(height: 24),
                      SwitchListTile(
                        key: const ValueKey('rear-always-on'),
                        contentPadding: EdgeInsets.zero,
                        title: Text(tr('充电期间常亮', 'Keep on while charging')),
                        value: _alwaysOn,
                        onChanged: _busy
                            ? null
                            : (v) => _change(v, alwaysOn: true),
                      ),
                      const Divider(height: 24),
                      SwitchListTile(
                        key: const ValueKey('rear-lyrics'),
                        contentPadding: EdgeInsets.zero,
                        title: Text(tr('背屏歌词', 'Rear lyrics')),
                        subtitle: Text(
                          tr(
                            '放歌时在副屏显示当前歌词（需通知使用权）',
                            'Show current lyric line while music plays (needs notification access)',
                          ),
                        ),
                        value: _lyricEnabled,
                        onChanged: _busy ? null : _changeLyric,
                      ),
                      const Divider(height: 24),
                      ListTile(
                        key: const ValueKey('lyric-flip'),
                        contentPadding: EdgeInsets.zero,
                        title: Text(tr('歌词页方向', 'Lyric page orientation')),
                        subtitle: Text(
                          tr(
                            '0° / 180° 自由切换，左滑上一首、右滑下一首、双击暂停或播放',
                            '0° or 180°, swipe left/right to change track, double tap to play/pause',
                          ),
                        ),
                        trailing: SegmentedButton<int>(
                          segments: const [
                            ButtonSegment<int>(value: 0, label: Text('0°')),
                            ButtonSegment<int>(value: 180, label: Text('180°')),
                          ],
                          selected: {_lyricFlip},
                          showSelectedIcon: false,
                          style: const ButtonStyle(
                            visualDensity: VisualDensity.compact,
                            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                          ),
                          onSelectionChanged: _busy
                              ? null
                              : (values) => _setLyricFlip(values.first),
                        ),
                      ),
                      const Divider(height: 24),
                      ListTile(
                        key: const ValueKey('lyric-lit-color'),
                        contentPadding: EdgeInsets.zero,
                        title: Text(tr('歌词高亮色', 'Lyric highlight color')),
                        subtitle: Text(
                          _lyricLitColor.isEmpty
                              ? tr(
                                  '已唱过的字：跟随进度条颜色',
                                  'Sung characters follow the progress color',
                                )
                              : _lyricLitColor,
                        ),
                        trailing: Container(
                          width: 26,
                          height: 26,
                          decoration: BoxDecoration(
                            color: _lyricLitColor.isEmpty
                                ? _green
                                : Color(
                                    0xFF000000 |
                                        int.parse(
                                          _lyricLitColor.substring(1),
                                          radix: 16,
                                        ),
                                  ),
                            shape: BoxShape.circle,
                            border: Border.all(color: _muted),
                          ),
                        ),
                        onTap: _busy ? null : _pickLitColor,
                      ),
                      const Divider(height: 24),
                      ListTile(
                        key: const ValueKey('rear-style'),
                        contentPadding: EdgeInsets.zero,
                        leading: const Icon(
                          Icons.palette_outlined,
                          color: _purple,
                        ),
                        title: Text(tr('背屏外观', 'Rear display style')),
                        subtitle: Text(
                          tr('三套布局 · RGB 自定义', 'Three layouts · Custom RGB'),
                        ),
                        trailing: const Icon(Icons.chevron_right),
                        onTap: () async {
                          await Navigator.of(context).push<void>(
                            MaterialPageRoute(
                              builder: (_) => const ChargePanelSettingsPage(),
                            ),
                          );
                          if (mounted) _refresh();
                        },
                      ),
                      const Divider(height: 24),
                      ListTile(
                        key: const ValueKey('temperature-settings'),
                        contentPadding: EdgeInsets.zero,
                        leading: const Icon(
                          Icons.thermostat,
                          color: Color(0xFFFFB86C),
                        ),
                        title: Text(tr('温度提醒', 'Temperature reminders')),
                        subtitle: Text(
                          tr(
                            '自定义阈值 · 通知与振动',
                            'Custom threshold · Notifications',
                          ),
                        ),
                        trailing: const Icon(Icons.chevron_right),
                        onTap: () async {
                          await Navigator.of(context).push<void>(
                            MaterialPageRoute(
                              builder: (_) => const TemperatureSettingsPage(),
                            ),
                          );
                          if (mounted) _refresh();
                        },
                      ),
                    ],
                  ),
                ),
                const SizedBox(height: 14),
                _card(
                  Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(
                        children: [
                          Icon(
                            _shizuku ? Icons.verified_outlined : Icons.link_off,
                            color: _shizuku ? _green : _purple,
                          ),
                          const SizedBox(width: 10),
                          Expanded(
                            child: Text(
                              _shizuku
                                  ? tr('Shizuku 已授权', 'Shizuku authorized')
                                  : tr(
                                      '背屏控制需要 Shizuku',
                                      'Shizuku is needed for rear control',
                                    ),
                              style: const TextStyle(
                                fontWeight: FontWeight.w600,
                              ),
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 8),
                      Text(
                        _shizuku
                            ? tr(
                                '授权有效，背屏自动显示由上方开关控制。',
                                'Authorized. Use the switch above to enable rear display.',
                              )
                            : tr(
                                '先启动 Shizuku，再授权本应用。前屏电池数据可直接查看。',
                                'Start Shizuku and authorize this app. Battery readings work without it.',
                              ),
                        style: const TextStyle(color: _muted, height: 1.5),
                      ),
                      if (!_shizuku)
                        Padding(
                          padding: const EdgeInsets.only(top: 12),
                          child: FilledButton(
                            onPressed: _authorize,
                            child: Text(tr('授权 / 重新检查', 'Authorize / retry')),
                          ),
                        ),
                    ],
                  ),
                ),
                const SizedBox(height: 20),
                Text(
                  tr(
                    '功率、电流按大小显示，充电状态由系统提供。\n电池侧读数不等于充电器输入功率。',
                    'Power and current show magnitude; charging state comes from Android.\nBattery readings are not charger input power.',
                  ),
                  style: const TextStyle(
                    fontSize: 12,
                    color: _muted,
                    height: 1.6,
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
