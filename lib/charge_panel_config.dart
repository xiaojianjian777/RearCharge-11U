class ChargePanelConfig {
  static List<String> visibleMetrics(String layout, Map<String, Object> p) {
    final selected = <Object?>{
      if (p['showPower'] == true) 'power',
      p['slot1'],
      p['slot2'],
      if (layout == 'ring' && p['showRing'] == true) 'level',
      for (final m in [
        'Current',
        'Voltage',
        'Peak',
        'Average',
        'Elapsed',
        'Eta',
      ])
        if (p['show$m'] == true) m.toLowerCase(),
    };
    if (p['showPower'] == true && p['smoothing'] == '3s') {
      selected.remove('average');
    }
    return [
      'power',
      'level',
      'temperature',
      'current',
      'voltage',
      'peak',
      'average',
      'elapsed',
      'eta',
    ].where(selected.contains).toList();
  }

  static const layouts = ['classic', 'trend', 'ring'];
  static const metrics = [
    'none',
    'level',
    'temperature',
    'elapsed',
    'peak',
    'current',
    'voltage',
  ];
  static const colors = [
    'background',
    'powerColor',
    'levelColor',
    'temperatureColor',
    'detailColor',
    'chartColor',
  ];
  static final rgb = RegExp(r'^#[0-9A-Fa-f]{6}$');

  String layout = 'classic';
  String powerMultiplier = '1.00';
  String cellCount = 'unknown';
  final Map<String, Map<String, Object>> profiles = {};

  static Map<String, Object> defaults(String layout) => {
    'showPower': true,
    'showStatus': true,
    'showChart': true,
    'showFull': true,
    'showRing': true,
    'showCurrent': true,
    'showVoltage': true,
    'showPeak': true,
    'showAverage': true,
    'showElapsed': true,
    'showEta': true,
    'slot1': layout == 'ring' ? 'temperature' : 'level',
    'slot2': layout == 'ring' ? 'elapsed' : 'temperature',
    'textSize': 'normal',
    'smoothing': 'instant',
    'background': '#0A0B10',
    'powerColor': '#BD93F9',
    'levelColor': '#50FA7B',
    'temperatureColor': '#8BE9FD',
    'detailColor': '#F8F8F2',
    'chartColor': '#8BE9FD',
  };

  ChargePanelConfig.fromMap(Map<String, Object?> stored) {
    if (stored.isEmpty) layout = 'trend';
    final multiplier = stored['powerMultiplier'];
    if (multiplier is String && validMultiplier(multiplier)) {
      powerMultiplier = multiplier;
    }
    if (['unknown', '1', '2', '3', '4'].contains(stored['cellCount'])) {
      cellCount = stored['cellCount']! as String;
    }
    if (layouts.contains(stored['layout'])) {
      layout = stored['layout']! as String;
    }
    for (final name in layouts) {
      final profile = defaults(name);
      for (final key in profile.keys.toList()) {
        Object? value = stored['$name.$key'];
        value ??= switch (key) {
          'slot1' when stored.containsKey('showLevel') =>
            stored['showLevel'] == false ? 'none' : 'level',
          'slot2' when stored.containsKey('showTemperature') =>
            stored['showTemperature'] == false ? 'none' : 'temperature',
          'showRing' => stored['showLevel'],
          _ => stored[key],
        };
        if (validValue(key, value)) profile[key] = value!;
      }
      if (!hasData(name, profile)) profile['showPower'] = true;
      profiles[name] = profile;
    }
  }

  Map<String, Object> get active => profiles[layout]!;

  static bool validValue(String key, Object? value) {
    if (key.startsWith('show')) return value is bool;
    if (key.startsWith('slot')) return metrics.contains(value);
    if (key == 'textSize') return ['small', 'normal', 'large'].contains(value);
    if (key == 'smoothing') return ['instant', '3s', '5s'].contains(value);
    return value is String && rgb.hasMatch(value.trim());
  }

  static bool hasData(String name, Map<String, Object> p) =>
      visibleMetrics(name, p).isNotEmpty || p['showChart'] == true;

  String? get invalidProfile {
    for (final name in layouts) {
      final p = profiles[name]!;
      if (!hasData(name, p) ||
          p.entries.any((e) => !validValue(e.key, e.value))) {
        return name;
      }
    }
    return null;
  }

  Map<String, Object> toMap() => {
    'layout': layout,
    'detailsEnabled': false,
    'powerMultiplier': powerMultiplier.trim(),
    'cellCount': cellCount,
    for (final name in layouts)
      for (final e in profiles[name]!.entries)
        '$name.${e.key}': colors.contains(e.key)
            ? (e.value as String).trim().toUpperCase()
            : e.value,
  };

  static bool validMultiplier(String value) {
    final number = double.tryParse(value);
    return number != null && number.isFinite && number >= .1 && number <= 10;
  }
}
