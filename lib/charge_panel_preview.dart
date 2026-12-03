import 'dart:math' as math;
import 'package:flutter/material.dart';
import 'charge_panel_config.dart';

/// 与背屏 1.1 寸竖条屏（126x294）实际渲染一致的预览，可接实时数据。
class ChargePanelPreview extends StatelessWidget {
  const ChargePanelPreview({
    super.key,
    required this.layout,
    required this.profile,
    required this.text,
    this.temperatureAlert = false,
    this.live,
    this.history = const [],
  });

  final String layout;
  final Map<String, Object> profile;
  final String Function(String) text;
  final bool temperatureAlert;
  final Map<String, Object?>? live;
  final List<double?> history;

  @override
  Widget build(BuildContext context) => Center(
    // 1.1 寸 126×294 只作对照，铺满整行会把字放到夸张大小；限制最大宽度按真实观感显示。
    child: ConstrainedBox(
      constraints: const BoxConstraints(maxWidth: 170, maxHeight: 397),
      child: AspectRatio(
        aspectRatio: 126 / 294,
        child: ClipRRect(
          borderRadius: BorderRadius.circular(10),
          child: CustomPaint(
            painter: _RearPanelPainter(
              layout,
              Map.of(profile),
              text,
              temperatureAlert,
              live,
              history,
            ),
          ),
        ),
      ),
    ),
  );
}

class _RearPanelPainter extends CustomPainter {
  _RearPanelPainter(
    this.layout,
    this.p,
    this.t,
    this.temperatureAlert,
    this.live,
    this.history,
  );

  final String layout;
  final Map<String, Object> p;
  final String Function(String) t;
  final bool temperatureAlert;
  final Map<String, Object?>? live;
  final List<double?> history;

  static const _logicalW = 126.0;
  static const _logicalH = 294.0;

  double get _textScale =>
      p['textSize'] == 'small' ? .85 : (p['textSize'] == 'large' ? 1.15 : 1);

  bool _on(String key) => p[key] == true;

  Color _color(String key) {
    final value = p[key] as String?;
    final hex = (value != null && ChargePanelConfig.rgb.hasMatch(value.trim()))
        ? value.trim()
        : ChargePanelConfig.defaults(layout)[key]! as String;
    return Color(0xFF000000 | int.parse(hex.substring(1), radix: 16));
  }

  double? _num(String key) {
    final value = live?[key];
    return value is num ? value.toDouble() : null;
  }

  List<String> get _fields {
    final selected = <String>{};
    if (_on('showPower')) selected.add('power');
    final slot1 = (p['slot1'] as String?) ?? 'level';
    final slot2 = (p['slot2'] as String?) ?? 'temperature';
    if (slot1 != 'none') selected.add(slot1);
    if (slot2 != 'none') selected.add(slot2);
    if (layout == 'ring' && _on('showRing')) selected.add('level');
    for (final name in ['Current', 'Voltage', 'Peak', 'Average', 'Elapsed', 'Eta']) {
      if (_on('show$name')) selected.add(name.toLowerCase());
    }
    if (_on('showPower') && p['smoothing'] == '3s') selected.remove('average');
    const order = [
      'power', 'level', 'temperature', 'current', 'voltage', 'peak', 'average', 'elapsed', 'eta',
    ];
    return [for (final name in order) if (selected.contains(name)) name];
  }

  String get _stateText => temperatureAlert
      ? t('panel_temperature_alert')
      : t('panel_state_${live?['state'] ?? 'unknown'}');

  String get _levelText {
    final level = _num('level');
    if (level == null || level < 0) return '-';
    return '${level.round()}%';
  }

  String get _powerValue {
    final watts = _num('watts');
    if (watts == null) return '-';
    return watts.abs() >= 10 ? watts.toStringAsFixed(0) : watts.toStringAsFixed(1);
  }

  String _metric(String name) {
    if (live == null) return '-';
    switch (name) {
      case 'temperature':
        final value = _num('temperature');
        return value == null ? '-' : '${value.toStringAsFixed(1)} °C';
      case 'current':
        final value = _num('amps');
        return value == null ? '-' : '${value.toStringAsFixed(2)} A';
      case 'voltage':
        final value = _num('volts');
        return value == null ? '-' : '${value.toStringAsFixed(2)} V';
      case 'peak':
        final value = _num('peak');
        return value == null ? '-' : '${value.toStringAsFixed(1)} W';
      case 'average':
        final value = _num('watts');
        return value == null ? '-' : '${value.toStringAsFixed(1)} W';
      case 'elapsed':
        final ms = _num('elapsedMs');
        if (ms == null) return '-';
        final seconds = ms ~/ 1000;
        if (seconds < 3600) {
          final m = (seconds ~/ 60).toString().padLeft(2, '0');
          final s = (seconds % 60).toString().padLeft(2, '0');
          return '$m:$s';
        }
        final h = seconds ~/ 3600;
        final m = (seconds ~/ 60 % 60).toString().padLeft(2, '0');
        final s = (seconds % 60).toString().padLeft(2, '0');
        return '$h:$m:$s';
      case 'eta':
        if (live?['state'] == 'full') return t('panel_state_full');
        final eta = _num('etaMs');
        if (eta == null || eta < 0) {
          return live?['state'] == 'charging' ? t('panel_eta_learning') : '-';
        }
        final minutes = math.max(1, (eta + 59999) ~/ 60000);
        return '$minutes ${t('panel_minutes')}';
      default:
        return '-';
    }
  }

  String _label(String name) => t('panel_compact_$name');

  @override
  void paint(Canvas canvas, Size size) {
    final k = size.width / _logicalW;
    canvas.save();
    canvas.scale(k);

    const w = _logicalW;
    const h = _logicalH;
    // 环形电量：描边贴四周，内容往里让一截。
    final ringLevel = layout == 'ring';
    var pad = _clamp(w * 0.045, 3, 9);
    if (ringLevel) pad = math.max(pad, _clamp(math.min(w, h) * 0.085, 8, 14));
    final gap = _clamp(h * 0.012, 2, 6);
    final innerW = w - pad * 2;
    var cursor = pad;
    final bottom = h - pad;
    final scale = _textScale;

    canvas.drawRect(Rect.fromLTWH(0, 0, w, h), Paint()..color = _color('background'));

    final bgLum = _color('background').computeLuminance();
    final ink = bgLum > .18 ? const Color(0xFF191A21) : const Color(0xFFF8F8F2);
    final inkSoft = ink.withValues(alpha: .667);
    final inkFaint = ink.withValues(alpha: .157);
    final powerColor = _color('powerColor');
    final levelColor = _color('levelColor');
    final detailColor = _color('detailColor');
    final chartColor = _color('chartColor');
    final temperatureColor = _color('temperatureColor');
    final warning = bgLum > .18 ? const Color(0xFF9C4E00) : const Color(0xFFFFB86C);
    final metricNames = [for (final name in _fields) if (name != 'power' && name != 'level') name];

    // 充满页：竖排大字“已充满”+ 电量，其余内容全部隐藏（与背屏同一分支）。
    // 部分充电器到 100% 仍报 charging，补一层“满电未报 full”的兜底。
    final isFull = live?['state'] == 'full' ||
        ((_num('level') ?? -1) >= 100 && live?['state'] == 'charging');
    if (_on('showFull') && isFull) {
      final text = t('panel_state_full');
      final charH0 = _clamp(h * 0.200, 30, 90) * scale;
      final valueH0 = _clamp(h * 0.280, 50, 120) * scale;
      // 字号档位调大、或英文 “Full” 是 4 个字母时，按剩余高度整体等比缩回，避免出界。
      var need = charH0 * text.runes.length + gap * 3 + valueH0;
      final available = h - pad * 2;
      var factor = need > available ? (available - gap * 3) / (charH0 * text.runes.length + valueH0) : 1.0;
      final charH = charH0 * factor;
      final valueH = valueH0 * factor;
      final charsTotal = charH * text.runes.length;
      final block = charsTotal + gap * 3 + valueH;
      final top = math.max(pad, (h - block) / 2);
      for (var i = 0; i < text.runes.length; i++) {
        _text(canvas, String.fromCharCode(text.runes.elementAt(i)), pad,
            top + i * charH, innerW, charH, charH * 0.94, ink, bold: true, center: true);
      }
      _text(canvas, _levelText, pad, top + charsTotal + gap * 3, innerW, valueH,
          valueH * 0.94, levelColor, bold: true, center: true);
      canvas.restore();
      return;
    }

    // 大字速读：状态小字 + 电量百分比 + 功率，其余全部不画（与背屏同一分支）。
    if (layout == 'classic') {
      final levelH = _clamp(h * 0.285, 46, 130) * scale;
      final powerH = _clamp(h * 0.215, 34, 96) * scale;
      final stateH = _clamp(h * 0.062, 11, 20) * scale;
      final block = stateH + gap * 2 + levelH + gap * 3 + powerH;
      final top = math.max(pad + gap, (h - block) / 2);
      _text(canvas, _stateText, pad, top, innerW, stateH, stateH * 0.90, ink,
          bold: false, center: true);
      final levelTop = top + stateH + gap * 2;
      _text(canvas, _levelText, pad, levelTop, innerW, levelH, levelH * 0.92,
          levelColor, bold: true, center: true);
      _text(canvas, '$_powerValue W', pad, levelTop + levelH + gap * 3, innerW, powerH,
          powerH * 0.92, powerColor, bold: true, center: true);
      canvas.restore();
      return;
    }

    // 环形电量：进度绕屏幕一圈，百分比下面不再画条。
    if (ringLevel) {
      final min = math.min(w, h);
      final stroke = math.max(3.0, min * 0.036);
      final inset = stroke * 0.5 + math.max(1.5, min * 0.012);
      final frame = Rect.fromLTWH(inset, inset, w - inset * 2, h - inset * 2);
      final radius = math.max(stroke, min * 0.14);
      final path = Path()
        ..addRRect(RRect.fromRectAndRadius(frame, Radius.circular(radius)));
      canvas.drawPath(
        path,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = stroke
          ..strokeCap = StrokeCap.round
          ..color = inkFaint,
      );
      final level = _num('level');
      if (level != null && level > 0) {
        final metric = path.computeMetrics().first;
        final lit = metric.extractPath(0, metric.length * (level / 100).clamp(0, 1));
        canvas.drawPath(
          lit,
          Paint()
            ..style = PaintingStyle.stroke
            ..strokeWidth = stroke
            ..strokeCap = StrokeCap.round
            ..color = levelColor,
        );
      }
    }

    if (_on('showStatus') || temperatureAlert) {
      final rowH = _clamp(h * 0.070, 12, 24) * scale;
      if (cursor + rowH <= bottom) {
        final dot = rowH * 0.42;
        final statusColor = temperatureAlert ? warning : levelColor;
        canvas.drawCircle(Offset(pad + dot / 2, cursor + rowH / 2), dot / 2, Paint()..color = statusColor);
        // 指标不止一屏时右上角会画翻页点，状态文字要让出位置。
        final hintW = metricNames.length > 3 ? math.max(2.2, rowH * 0.26) * 6 : 0.0;
        _text(canvas, _stateText, pad + dot + gap, cursor,
            math.max(10, innerW - dot - gap - hintW), rowH,
            rowH * 0.92, temperatureAlert ? warning : ink);
        cursor += rowH + gap;
      }
    }

    if (_fields.contains('level')) {
      final rowH = _clamp(h * 0.144, 28, 52) * scale;
      if (cursor + rowH <= bottom) {
        final barH = _clamp(rowH * 0.13, 3, 5);
        _text(canvas, _levelText, pad, cursor, innerW,
            ringLevel ? rowH : rowH - barH - 2,
            (rowH - barH) * 0.92, levelColor, bold: true);
        // 环形电量时进度已经在屏幕外圈画好，这里不再画条。
        if (!ringLevel) {
          final barY = cursor + rowH - barH;
          canvas.drawRRect(
            RRect.fromRectAndRadius(Rect.fromLTWH(pad, barY, innerW, barH), Radius.circular(barH / 2)),
            Paint()..color = inkFaint,
          );
          final level = _num('level');
          if (level != null && level >= 0) {
            final fill = math.max(barH, innerW * (level / 100).clamp(0, 1).toDouble());
            canvas.drawRRect(
              RRect.fromRectAndRadius(Rect.fromLTWH(pad, barY, fill, barH), Radius.circular(barH / 2)),
              Paint()..color = levelColor,
            );
          }
        }
        cursor += rowH + gap;
      }
    }

    if (_fields.contains('power')) {
      final rowH = _clamp(h * 0.300, 48, 112) * scale;
      if (cursor + rowH <= bottom) {
        final valueW = innerW * 0.84;
        final size = rowH * 0.96;
        _text(canvas, _powerValue, pad, cursor, valueW, rowH, size, powerColor, bold: true);
        final used = math.min(valueW, _estimateWidth(_powerValue, size));
        _text(canvas, 'W', pad + used, cursor + rowH * 0.54, math.max(4, innerW - used),
            rowH * 0.46, rowH * 0.30, powerColor);
        cursor += rowH + gap;
      }
    }

    if (metricNames.isNotEmpty) {
      final rowH = _clamp(h * 0.086, 17, 30) * scale;
      final chartReserve = _on('showChart') ? _clamp(h * 0.10, 18, 46) + gap : 0.0;
      final labelW = innerW * 0.58;
      final rows = math.max(1, ((bottom - chartReserve - cursor) / rowH).floor());
      final pages = (metricNames.length + rows - 1) ~/ rows;
      for (final name in metricNames.take(rows)) {
        if (cursor + rowH > bottom - chartReserve) break;
        _text(canvas, _label(name), pad, cursor, labelW - 2, rowH, rowH * 0.62, inkSoft);
        _text(canvas, _metric(name), pad + labelW, cursor, innerW - labelW, rowH, rowH * 0.80,
            name == 'temperature' ? (temperatureAlert ? warning : temperatureColor) : detailColor,
            bold: true, right: true);
        cursor += rowH;
      }
      cursor += gap;
      // 与背屏一致：剩余指标分页，右上角圆点标当前页（预览固定显示第一页）。
      if (pages > 1) {
        final dotRow = _clamp(h * 0.070, 12, 24) * scale;
        final d = math.max(2.2, dotRow * 0.26);
        final dotGap = d * 1.5;
        final width0 = pages * d + (pages - 1) * dotGap;
        var x = pad + innerW - width0;
        final cy = pad + dotRow / 2;
        for (var i = 0; i < pages; i++) {
          canvas.drawCircle(Offset(x + d / 2, cy), d / 2,
              Paint()..color = i == 0 ? levelColor : inkSoft);
          x += d + dotGap;
        }
      }
    }

    if (_on('showChart') && bottom - cursor > 14) {
      final rect = Rect.fromLTWH(pad, cursor, innerW, bottom - cursor - gap);
      final native = live?['chart'];
      if (native is List && native.length >= 2) {
        // 背屏原生的归一化点直接复用：横轴 120s 窗口、纵轴原生范围与平滑都在原生侧算好，
        // 预览只是按同一坐标比例落笔，曲线与副屏逐点一致。
        final path = Path();
        var started = false;
        Offset? last;
        for (final raw in native) {
          if (raw is! List || raw.length < 2) continue;
          final nx = (raw[0] as num).toDouble().clamp(0, 1).toDouble();
          final ny = (raw[1] as num).toDouble().clamp(0, 1).toDouble();
          final connect = raw.length > 2 && (raw[2] as num) != 0;
          final point = Offset(rect.left + rect.width * nx,
              rect.bottom - rect.height * ny);
          if (!started || !connect) {
            path.moveTo(point.dx, point.dy);
          } else {
            path.lineTo(point.dx, point.dy);
          }
          started = true;
          last = point;
        }
        canvas.drawPath(
          path,
          Paint()
            ..color = chartColor
            ..style = PaintingStyle.stroke
            ..strokeWidth = 1.4,
        );
        if (last != null) {
          canvas.drawCircle(last, 1.6, Paint()..color = chartColor);
        }
      } else {
        final values = [for (final value in history) value == null ? null : value.abs()];
        final samples = [for (final value in values) if (value != null) value];
        if (samples.length >= 2) {
          // 没有原生曲线时的兜底：与原生 RearChargeChart 同口径（中值 ± max(4W, 12%, 极差×1.3)，
          // 固定 120s 窗口），保证刚开页面时只画在最右侧一小段，不会拉满成锯齿。
          var min = samples.first;
          var max = samples.first;
          for (final value in samples) {
            min = math.min(min, value);
            max = math.max(max, value);
          }
          final center = min / 2 + max / 2;
          final span = math.max(math.max(4, center * .12), (max - min) * 1.3);
          final lower = math.max(0, center - span / 2);
          final path = Path();
          var started = false;
          for (var i = 0; i < values.length; i++) {
            final value = values[i];
            if (value == null) {
              started = false;
              continue;
            }
            final secondsAgo = (values.length - 1 - i).toDouble();
            final x = rect.right - rect.width * (secondsAgo / 120).clamp(0, 1).toDouble();
            final y = rect.bottom -
                rect.height * ((value - lower) / span).clamp(0, 1).toDouble();
            if (!started) {
              path.moveTo(x, y);
              started = true;
            } else {
              path.lineTo(x, y);
            }
          }
          canvas.drawPath(
            path,
            Paint()
              ..color = chartColor
              ..style = PaintingStyle.stroke
              ..strokeWidth = 1.4,
          );
          if (values.last != null) {
            final y = rect.bottom -
                rect.height * ((values.last! - lower) / span).clamp(0, 1).toDouble();
            canvas.drawCircle(Offset(rect.right, y), 1.6, Paint()..color = chartColor);
          }
        }
      }
    }

    canvas.restore();
  }

  double _clamp(double value, double min, double max) => math.max(min, math.min(max, value));

  double _estimateWidth(String text, double size) {
    var em = 0.0;
    for (final rune in text.runes) {
      em += (rune == 0x2E || rune == 0x2C || rune == 0x20) ? 0.28 : 0.56;
    }
    return em * size;
  }

  void _text(Canvas canvas, String value, double x, double y, double w, double h, double size,
      Color color, {bool bold = false, bool right = false, bool center = false}) {
    if (value.isEmpty) return;
    final painter = TextPainter(textDirection: TextDirection.ltr, maxLines: 1);
    TextStyle styleOf(double fontSize) => TextStyle(
      fontSize: fontSize,
      color: color,
      fontWeight: bold ? FontWeight.w700 : FontWeight.w400,
      height: 1.0,
    );
    var font = size;
    painter.text = TextSpan(text: value, style: styleOf(font));
    painter.layout();
    // 先按宽度、再按高度各收敛一次即可；逐 0.5px 重排会在每秒重绘时明显掉帧。
    if (painter.width > w && painter.width > 0) {
      font = math.max(6, font * (w / painter.width) * .99);
      painter.text = TextSpan(text: value, style: styleOf(font));
      painter.layout();
    }
    if (painter.height > h && painter.height > 0) {
      font = math.max(6, font * (h / painter.height) * .99);
      painter.text = TextSpan(text: value, style: styleOf(font));
      painter.layout();
    }
    final dx = right ? x + w - painter.width
        : center ? x + (w - painter.width) / 2
        : x;
    painter.paint(canvas, Offset(dx, y + (h - painter.height) / 2));
  }

  @override
  bool shouldRepaint(covariant _RearPanelPainter old) => true;
}
