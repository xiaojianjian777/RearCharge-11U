import 'package:flutter_test/flutter_test.dart';
import 'package:rear_charge/charge_panel_config.dart';

void main() {
  test('single page merges chosen fields without duplicates', () {
    for (final layout in ChargePanelConfig.layouts) {
      final metrics = ChargePanelConfig.visibleMetrics(
        layout,
        ChargePanelConfig.defaults(layout),
      );
      expect(metrics.toSet().length, metrics.length);
      expect(
        metrics,
        containsAll([
          'power',
          'level',
          'temperature',
          'current',
          'voltage',
          'peak',
          'average',
          'elapsed',
          'eta',
        ]),
      );
    }
    final p = ChargePanelConfig.defaults('classic')
      ..['slot1'] = 'current'
      ..['slot2'] = 'current'
      ..['showPower'] = false
      ..['showAverage'] = false
      ..['showEta'] = false;
    final metrics = ChargePanelConfig.visibleMetrics('classic', p);
    expect(metrics.where((m) => m == 'current').length, 1);
    expect(metrics, isNot(contains('level')));
    expect(metrics, isNot(contains('power')));
    expect(metrics, isNot(contains('average')));
    expect(metrics, isNot(contains('eta')));
    expect(ChargePanelConfig.fromMap({}).layout, 'trend');
    p['showPower'] = true;
    p['showAverage'] = true;
    p['smoothing'] = '3s';
    expect(
      ChargePanelConfig.visibleMetrics('classic', p),
      isNot(contains('average')),
    );
  });
}
