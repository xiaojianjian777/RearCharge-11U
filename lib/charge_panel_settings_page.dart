import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'charge_panel_config.dart';
import 'charge_panel_preview.dart';
import 'l10n/app_localizations.dart';

class ChargePanelSettingsPage extends StatefulWidget {
  const ChargePanelSettingsPage({super.key});
  @override
  State<ChargePanelSettingsPage> createState() =>
      _ChargePanelSettingsPageState();
}

class _ChargePanelSettingsPageState extends State<ChargePanelSettingsPage> {
  static const _platform = MethodChannel('com.display.switcher/task');
  final _form = GlobalKey<FormState>();
  final _multiplier = TextEditingController(text: '1.00');
  final _controllers = {
    for (final key in ChargePanelConfig.colors) key: TextEditingController(),
  };
  ChargePanelConfig? _config;
  bool _failed = false;
  bool _saving = false;
  String? _message;
  // 预览用真实电池数据，跟背屏一致；曲线用本页每秒采样到的功率。
  Map<String, Object?>? _live;
  final List<double?> _history = <double?>[];
  Timer? _pollTimer;
  String t(String key) => AppLocalizations.of(context).translate(key);
  Map<String, Object> get p => _config!.active;

  @override
  void initState() {
    super.initState();
    _load();
    _pollDashboard();
    _pollTimer = Timer.periodic(
      const Duration(seconds: 1),
      (_) => _pollDashboard(),
    );
  }

  Future<void> _pollDashboard() async {
    try {
      final data = await _platform.invokeMapMethod<String, Object?>(
        'getBatteryDashboard',
      );
      if (!mounted || data == null) return;
      final watts = data['watts'];
      setState(() {
        _live = data;
        _history.add(watts is num ? watts.toDouble() : null);
        while (_history.length > 120) {
          _history.removeAt(0);
        }
      });
    } catch (_) {}
  }

  @override
  void dispose() {
    _pollTimer?.cancel();
    _multiplier.dispose();
    for (final c in _controllers.values) {
      c.dispose();
    }
    super.dispose();
  }

  void _syncFields() {
    for (final key in ChargePanelConfig.colors) {
      _controllers[key]!.text = p[key]! as String;
    }
  }

  Future<void> _load() async {
    try {
      final data = await _platform.invokeMapMethod<String, Object?>(
        'getChargePanelSettings',
      );
      if (data == null) throw StateError('Missing charge settings');
      if (!mounted) return;
      setState(() {
        _config = ChargePanelConfig.fromMap(data);
        _multiplier.text = _config!.powerMultiplier;
        _failed = false;
        _syncFields();
      });
    } catch (_) {
      if (mounted) setState(() => _failed = true);
    }
  }

  void _edit(VoidCallback update) => setState(() {
    update();
    _message = null;
  });
  void _select(String layout) {
    FocusScope.of(context).unfocus();
    _edit(() {
      _config!.layout = layout;
      _syncFields();
    });
  }

  Future<void> _save() async {
    if (_saving) return;
    FocusScope.of(context).unfocus();
    if (!ChargePanelConfig.validMultiplier(_config!.powerMultiplier)) {
      setState(() => _message = 'panel_multiplier_error');
      _form.currentState?.validate();
      return;
    }
    final invalid = _config!.invalidProfile;
    if (invalid != null) {
      _select(invalid);
      setState(
        () => _message = ChargePanelConfig.hasData(invalid, p)
            ? 'charge_panel_hex_error'
            : 'charge_panel_choose_item',
      );
      _form.currentState?.validate();
      return;
    }
    final values = _config!.toMap();
    setState(() {
      _saving = true;
      _message = null;
    });
    var saved = false;
    try {
      saved =
          await _platform.invokeMethod<bool>(
            'setChargePanelSettings',
            values,
          ) ==
          true;
    } catch (_) {}
    if (!mounted) return;
    setState(() {
      _saving = false;
      _message = saved ? 'charge_panel_saved' : 'charge_panel_save_failed';
      if (saved) {
        _config = ChargePanelConfig.fromMap(values);
        _syncFields();
      }
    });
  }

  Future<void> _pickRgb(String key) async {
    final raw = _controllers[key]!.text.trim();
    final hex = ChargePanelConfig.rgb.hasMatch(raw)
        ? raw
        : ChargePanelConfig.defaults(_config!.layout)[key]! as String;
    final number = int.parse(hex.substring(1), radix: 16);
    final channels = [(number >> 16) & 255, (number >> 8) & 255, number & 255];
    String selected() =>
        '#${channels.map((v) => v.toRadixString(16).padLeft(2, '0')).join().toUpperCase()}';
    final choice = await showDialog<String>(
      context: context,
      builder: (context) => StatefulBuilder(
        builder: (context, update) => AlertDialog(
          title: Text(t('panel_color_$key')),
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
                          key: ValueKey('rgb-${['R', 'G', 'B'][i]}'),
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
              onPressed: () => Navigator.pop(context),
              child: Text(t('cancel')),
            ),
            FilledButton(
              key: const ValueKey('apply-rgb'),
              onPressed: () => Navigator.pop(context, selected()),
              child: Text(t('apply')),
            ),
          ],
        ),
      ),
    );
    if (!mounted || choice == null) return;
    _edit(() {
      p[key] = choice;
      _controllers[key]!.text = choice;
    });
  }

  Widget _choice(String key, List<String> values, String labelPrefix) =>
      DropdownButtonFormField<String>(
        key: ValueKey('${_config!.layout}-$key'),
        value: p[key] as String,
        isExpanded: true,
        decoration: InputDecoration(
          labelText: t('panel_$key'),
          border: const OutlineInputBorder(),
        ),
        items: [
          for (final v in values)
            DropdownMenuItem(value: v, child: Text(t('$labelPrefix$v'))),
        ],
        onChanged: _saving
            ? null
            : (v) {
                if (v != null) _edit(() => p[key] = v);
              },
      );
  Widget _toggle(String key) => SwitchListTile(
    key: ValueKey('toggle-$key'),
    contentPadding: EdgeInsets.zero,
    title: Text(t('panel_$key')),
    value: p[key] == true,
    onChanged: _saving ? null : (v) => _edit(() => p[key] = v),
  );
  Widget _color(String key) => TextFormField(
    key: ValueKey('color-$key'),
    controller: _controllers[key],
    enabled: !_saving,
    autocorrect: false,
    enableSuggestions: false,
    textCapitalization: TextCapitalization.characters,
    decoration: InputDecoration(
      labelText: t('panel_color_$key'),
      hintText: '#RRGGBB',
      border: const OutlineInputBorder(),
      suffixIcon: IconButton(
        key: ValueKey('rgb-$key'),
        tooltip: 'RGB',
        icon: const Icon(Icons.palette_outlined),
        onPressed: _saving ? null : () => _pickRgb(key),
      ),
      prefixIcon: Padding(
        padding: const EdgeInsets.all(14),
        child: DecoratedBox(
          decoration: BoxDecoration(
            color:
                ChargePanelConfig.rgb.hasMatch(_controllers[key]!.text.trim())
                ? Color(
                    0xFF000000 |
                        int.parse(
                          _controllers[key]!.text.trim().substring(1),
                          radix: 16,
                        ),
                  )
                : Colors.grey,
            shape: BoxShape.circle,
          ),
        ),
      ),
    ),
    validator: (v) => ChargePanelConfig.rgb.hasMatch(v?.trim() ?? '')
        ? null
        : t('charge_panel_hex_error'),
    onChanged: (v) => _edit(() => p[key] = v),
  );

  void _palette(String name) {
    final values = switch (name) {
      'light' => [
        '#F4F4F7',
        '#663399',
        '#197438',
        '#00687B',
        '#20212B',
        '#00687B',
      ],
      'amber' => [
        '#000000',
        '#FFB86C',
        '#F1FA8C',
        '#FFB86C',
        '#F8F8F2',
        '#FFB86C',
      ],
      _ => ['#0A0B10', '#BD93F9', '#50FA7B', '#8BE9FD', '#F8F8F2', '#8BE9FD'],
    };
    _edit(() {
      for (var i = 0; i < values.length; i++) {
        p[ChargePanelConfig.colors[i]] = values[i];
      }
      _syncFields();
    });
  }

  Widget _body() {
    if (_failed) {
      return Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(t('charge_panel_load_failed')),
            TextButton(
              onPressed: () {
                setState(() => _failed = false);
                _load();
              },
              child: Text(t('charge_panel_retry')),
            ),
          ],
        ),
      );
    }
    if (_config == null) {
      return const Center(child: CircularProgressIndicator());
    }
    return SingleChildScrollView(
      keyboardDismissBehavior: ScrollViewKeyboardDismissBehavior.onDrag,
      padding: const EdgeInsets.all(16),
      child: Center(
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 560),
          child: Form(
            key: _form,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: [
                    for (final name in ChargePanelConfig.layouts)
                      ChoiceChip(
                        key: ValueKey('layout-$name'),
                        label: Text(t('panel_layout_$name')),
                        selected: _config!.layout == name,
                        onSelected: _saving ? null : (_) => _select(name),
                      ),
                  ],
                ),
                const SizedBox(height: 12),
                RepaintBoundary(
                  key: const ValueKey('panel-preview'),
                  child: ChargePanelPreview(
                    layout: _config!.layout,
                    profile: {
                      ...p,
                      'powerMultiplier': _config!.powerMultiplier,
                      'cellCount': _config!.cellCount,
                    },
                    text: t,
                    temperatureAlert: _live?['temperatureAlert'] == true,
                    live: _live,
                    history: _history,
                  ),
                ),
                const SizedBox(height: 8),
                Text(
                  t('panel_preview_note'),
                  style: Theme.of(context).textTheme.bodySmall,
                ),
                const SizedBox(height: 12),
                _toggle('showPower'),
                _toggle('showStatus'),
                _toggle('showChart'),
                _toggle('showFull'),
                for (final field in [
                  'Current',
                  'Voltage',
                  'Peak',
                  'Average',
                  'Elapsed',
                  'Eta',
                ])
                  _toggle('show$field'),
                if (_config!.layout == 'ring') _toggle('showRing'),
                const SizedBox(height: 12),
                _choice('slot1', ChargePanelConfig.metrics, 'panel_metric_'),
                const SizedBox(height: 12),
                _choice('slot2', ChargePanelConfig.metrics, 'panel_metric_'),
                const SizedBox(height: 12),
                _choice('textSize', [
                  'small',
                  'normal',
                  'large',
                ], 'panel_size_'),
                const SizedBox(height: 12),
                _choice('smoothing', [
                  'instant',
                  '3s',
                  '5s',
                ], 'panel_smoothing_'),
                const SizedBox(height: 18),
                Text(
                  t('panel_palette'),
                  style: Theme.of(context).textTheme.titleMedium,
                ),
                Wrap(
                  spacing: 8,
                  children: [
                    for (final name in ['dracula', 'light', 'amber'])
                      ActionChip(
                        label: Text(t('panel_palette_$name')),
                        onPressed: _saving ? null : () => _palette(name),
                      ),
                  ],
                ),
                const SizedBox(height: 12),
                for (final key in ChargePanelConfig.colors)
                  Padding(
                    padding: const EdgeInsets.only(bottom: 12),
                    child: _color(key),
                  ),
                ExpansionTile(
                  title: Text(t('panel_advanced')),
                  maintainState: true,
                  childrenPadding: const EdgeInsets.only(bottom: 16),
                  children: [
                    Text(
                      t('panel_calibration_note'),
                      style: Theme.of(context).textTheme.bodySmall,
                    ),
                    const SizedBox(height: 12),
                    TextFormField(
                      key: const ValueKey('calibration-multiplier'),
                      controller: _multiplier,
                      enabled: !_saving,
                      keyboardType: const TextInputType.numberWithOptions(
                        decimal: true,
                      ),
                      decoration: InputDecoration(
                        labelText: t('panel_multiplier'),
                        border: const OutlineInputBorder(),
                      ),
                      validator: (v) =>
                          ChargePanelConfig.validMultiplier(v ?? '')
                          ? null
                          : t('panel_multiplier_error'),
                      onChanged: (v) =>
                          _edit(() => _config!.powerMultiplier = v),
                    ),
                    const SizedBox(height: 12),
                    DropdownButtonFormField<String>(
                      value: _config!.cellCount,
                      isExpanded: true,
                      decoration: InputDecoration(
                        labelText: t('panel_cells'),
                        border: const OutlineInputBorder(),
                      ),
                      items: [
                        for (final cells in ['unknown', '1', '2', '3', '4'])
                          DropdownMenuItem(
                            value: cells,
                            child: Text(
                              cells == 'unknown' ? t('panel_unknown') : cells,
                            ),
                          ),
                      ],
                      onChanged: _saving
                          ? null
                          : (v) {
                              if (v != null) {
                                _edit(() => _config!.cellCount = v);
                              }
                            },
                    ),
                  ],
                ),
                if (_message != null)
                  Semantics(
                    liveRegion: true,
                    child: Padding(
                      padding: const EdgeInsets.only(bottom: 12),
                      child: Text(
                        t(_message!),
                        style: TextStyle(
                          color: _message == 'charge_panel_saved'
                              ? Theme.of(context).colorScheme.onSurface
                              : Theme.of(context).colorScheme.error,
                        ),
                      ),
                    ),
                  ),
                Wrap(
                  alignment: WrapAlignment.end,
                  spacing: 8,
                  children: [
                    TextButton(
                      onPressed: _saving
                          ? null
                          : () => _edit(() {
                              _config!.profiles[_config!.layout] =
                                  ChargePanelConfig.defaults(_config!.layout);
                              _syncFields();
                            }),
                      child: Text(t('panel_reset_current')),
                    ),
                    FilledButton(
                      key: const ValueKey('save-profile'),
                      onPressed: _saving ? null : _save,
                      child: Text(
                        t(
                          _saving ? 'charge_panel_saving' : 'charge_panel_save',
                        ),
                      ),
                    ),
                  ],
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: Text(t('charge_panel_settings'))),
    body: SafeArea(top: false, child: _body()),
  );
}
