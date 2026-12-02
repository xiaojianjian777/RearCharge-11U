import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:rear_charge/temperature_settings_page.dart';
import 'package:rear_charge/l10n/app_localizations.dart';
import 'package:rear_charge/main.dart';

void main() {
  const channel = MethodChannel('com.display.switcher/task');
  testWidgets(
    'threshold saves explicitly, failed save retains draft and denied notification is reported',
    (tester) async {
      final calls = <MethodCall>[];
      var failSave = true;
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(channel, (
        call,
      ) async {
        calls.add(call);
        switch (call.method) {
          case 'getTemperatureSettings':
            return {
              'enabled': true,
              'threshold': 45.0,
              'notificationsAllowed': false,
            };
          case 'setTemperatureSettings':
            if (failSave) throw PlatformException(code: 'FAILED');
            return true;
          case 'testTemperatureNotification':
            return false;
          default:
            return null;
        }
      });
      addTearDown(
        () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
          channel,
          null,
        ),
      );
      await tester.binding.setSurfaceSize(const Size(390, 844));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      await tester.pumpWidget(
        const MaterialApp(
          localizationsDelegates: [AppLocalizations.delegate],
          home: TemperatureSettingsPage(),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('45 °C'), findsOneWidget);
      final slider = find.byKey(const ValueKey('temperature-threshold'));
      await tester.drag(slider, const Offset(300, 0));
      await tester.pumpAndSettle();
      expect(find.text('60 °C'), findsOneWidget);
      expect(calls.where((c) => c.method == 'setTemperatureSettings'), isEmpty);
      Future<void> tap(String key) async {
        final finder = find.byKey(ValueKey(key));
        await tester.ensureVisible(finder);
        await tester.pumpAndSettle();
        await tester.tap(finder);
        await tester.pumpAndSettle();
      }

      await tap('save-temperature');
      expect(find.text('Could not complete. Retry.'), findsOneWidget);
      expect(find.text('60 °C'), findsOneWidget);
      failSave = false;
      await tap('save-temperature');
      expect(calls.last.arguments, {'enabled': true, 'threshold': 60.0});
      await tap('test-temperature');
      expect(
        find.text('Not sent. Allow notifications, then retry.'),
        findsOneWidget,
      );
      expect(calls.where((c) => c.method == 'toggleChargingService'), isEmpty);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    'dashboard follows service alert state without changing charging status',
    (tester) async {
      var hot = true;
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(channel, (
        call,
      ) async {
        if (call.method == 'getChargingControls') {
          return {'enabled': true, 'alwaysOn': true};
        }
        if (call.method == 'getBatteryDashboard') {
          return {
            'watts': 38.6,
            'state': 'charging',
            'temperature': 46.2,
            'temperatureAlert': hot,
          };
        }
        return true;
      });
      addTearDown(
        () => tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
          channel,
          null,
        ),
      );
      await tester.pumpWidget(const RearChargeApp(locale: Locale('zh', 'CN')));
      await tester.pumpAndSettle();
      expect(find.byKey(const ValueKey('temperature-warning')), findsOneWidget);
      expect(find.text('充电中'), findsOneWidget);
      hot = false;
      await tester.pump(const Duration(seconds: 1));
      await tester.pump();
      expect(find.byKey(const ValueKey('temperature-warning')), findsNothing);
      await tester.pumpWidget(const SizedBox());
      expect(tester.takeException(), isNull);
    },
  );
}
