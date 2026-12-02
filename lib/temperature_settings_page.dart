import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'l10n/app_localizations.dart';

class TemperatureSettingsPage extends StatefulWidget {
  const TemperatureSettingsPage({super.key});
  @override
  State<TemperatureSettingsPage> createState() =>
      _TemperatureSettingsPageState();
}

class _TemperatureSettingsPageState extends State<TemperatureSettingsPage>
    with WidgetsBindingObserver {
  static const _channel = MethodChannel('com.display.switcher/task');
  bool _loading = true, _failed = false, _busy = false;
  bool _enabled = true, _allowed = false;
  double _threshold = 45;
  String tr(String cn, String en, String tw) {
    final l = AppLocalizations.of(context);
    return l.languageCode != 'zh'
        ? en
        : l.countryCode == 'TW' || l.countryCode == 'HK'
        ? tw
        : cn;
  }

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _load();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) _load(permissionsOnly: true);
  }

  Future<void> _load({bool permissionsOnly = false}) async {
    try {
      final data = await _channel
          .invokeMapMethod<String, Object?>('getTemperatureSettings')
          .timeout(const Duration(seconds: 4));
      if (data == null) throw StateError('No settings');
      if (!mounted) return;
      setState(() {
        _allowed = data['notificationsAllowed'] == true;
        if (!permissionsOnly) {
          _enabled = data['enabled'] != false;
          final threshold = data['threshold'];
          _threshold = threshold is num && threshold.isFinite
              ? threshold.toDouble().clamp(35, 60)
              : 45;
          _loading = _failed = false;
        }
      });
    } catch (_) {
      if (mounted && !permissionsOnly) {
        setState(() {
          _loading = false;
          _failed = true;
        });
      }
    }
  }

  void _message(String value) {
    ScaffoldMessenger.of(context)
      ..clearSnackBars()
      ..showSnackBar(SnackBar(content: Text(value)));
  }
  Future<void> _action(String method) async {
    setState(() => _busy = true);
    try {
      if (method == 'setTemperatureSettings') {
        final ok = await _channel
            .invokeMethod<bool>(method, {
              'enabled': _enabled,
              'threshold': _threshold,
            })
            .timeout(const Duration(seconds: 4));
        if (ok != true) throw StateError('Not saved');
        if (mounted) {
          _message(tr('温度提醒设置已保存', 'Temperature settings saved', '溫度提醒設定已儲存'));
        }
      } else if (method == 'testTemperatureNotification') {
        await _channel.invokeMethod<void>('requestNotificationPermission');
        final ok = await _channel
            .invokeMethod<bool>(method)
            .timeout(const Duration(seconds: 4));
        if (mounted) {
          _message(
            ok == true
                ? tr(
                    '已发送测试通知；声音与振动由系统通知设置决定',
                    'Test sent. Sound and vibration follow system settings.',
                    '已傳送測試通知；聲音與震動依系統通知設定',
                  )
                : tr(
                    '测试通知未发出，请允许通知后再试',
                    'Not sent. Allow notifications, then retry.',
                    '測試通知未傳送，請允許通知後再試',
                  ),
          );
        }
        await _load(permissionsOnly: true);
      } else {
        await _channel
            .invokeMethod<void>(method)
            .timeout(const Duration(seconds: 4));
      }
    } catch (_) {
      if (mounted) {
        _message(tr('操作失败，请重试', 'Could not complete. Retry.', '操作失敗，請重試'));
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: Text(tr('温度提醒', 'Temperature reminders', '溫度提醒'))),
    body: _loading
        ? const Center(child: CircularProgressIndicator())
        : _failed
        ? Center(
            child: TextButton(
              onPressed: _load,
              child: Text(
                tr('读取失败，点击重试', 'Could not load. Retry', '讀取失敗，點擊重試'),
              ),
            ),
          )
        : ListView(
            padding: const EdgeInsets.all(22),
            children: [
              SwitchListTile(
                contentPadding: EdgeInsets.zero,
                key: const ValueKey('temperature-enabled'),
                title: Text(tr('充电时温度提醒', 'Remind while connected', '充電時溫度提醒')),
                subtitle: Text(
                  tr(
                    '背屏、App 与系统通知联动',
                    'Rear screen, app and notification',
                    '背屏、App 與系統通知連動',
                  ),
                ),
                value: _enabled,
                onChanged: _busy ? null : (v) => setState(() => _enabled = v),
              ),
              const SizedBox(height: 24),
              Text(
                tr('提醒温度', 'Reminder threshold', '提醒溫度'),
                style: Theme.of(context).textTheme.titleMedium,
              ),
              Text(
                '${_threshold.toStringAsFixed(0)} °C',
                style: const TextStyle(
                  fontSize: 42,
                  color: Color(0xFFFFB86C),
                  fontWeight: FontWeight.w600,
                ),
              ),
              Slider(
                key: const ValueKey('temperature-threshold'),
                value: _threshold,
                min: 35,
                max: 60,
                divisions: 25,
                label: '${_threshold.round()} °C',
                onChanged: _busy ? null : (v) => setState(() => _threshold = v),
              ),
              Text(
                tr(
                  '持续 10 秒达到阈值后提醒；降至阈值以下 2°C 并保持 30 秒后解除。每次高温只提醒一次，拔线后清除。',
                  'Alert after 10 seconds at or above the threshold. Clear after 30 seconds at least 2°C below it. One notification per episode; unplugging clears it.',
                  '持續 10 秒達到門檻後提醒；降至門檻以下 2°C 並保持 30 秒後解除。每次高溫只提醒一次，拔線後清除。',
                ),
              ),
              const SizedBox(height: 12),
              Text(
                tr(
                  '读取的是电池温度。默认 45°C 仅为软件提醒值，可自行调整；不代表小米硬件保护阈值，也不会自动停止充电。',
                  'Uses battery temperature. 45°C is an adjustable reminder default, not a Xiaomi protection limit. This does not stop charging.',
                  '讀取的是電池溫度。預設 45°C 僅為軟體提醒值，可自行調整；不代表小米硬體保護門檻，也不會自動停止充電。',
                ),
                style: const TextStyle(color: Color(0xFFA4A9BD)),
              ),
              const SizedBox(height: 24),
              FilledButton(
                key: const ValueKey('save-temperature'),
                onPressed: _busy
                    ? null
                    : () => _action('setTemperatureSettings'),
                child: Text(tr('保存设置', 'Save settings', '儲存設定')),
              ),
              const Divider(height: 40),
              Text(
                _allowed
                    ? tr('系统通知已允许', 'Notifications allowed', '已允許系統通知')
                    : tr(
                        '系统通知未开启，背屏与 App 内仍会提示',
                        'Notifications disabled; in-app and rear alerts still work',
                        '系統通知未開啟，背屏與 App 內仍會提示',
                      ),
              ),
              const SizedBox(height: 12),
              OutlinedButton.icon(
                key: const ValueKey('test-temperature'),
                onPressed: _busy
                    ? null
                    : () => _action('testTemperatureNotification'),
                icon: const Icon(Icons.notifications_active_outlined),
                label: Text(tr('测试提醒', 'Test reminder', '測試提醒')),
              ),
              TextButton(
                onPressed: _busy
                    ? null
                    : () => _action('openTemperatureNotificationSettings'),
                child: Text(
                  tr(
                    '系统通知、声音与振动设置',
                    'System notification, sound and vibration settings',
                    '系統通知、聲音與震動設定',
                  ),
                ),
              ),
            ],
          ),
  );
}
