import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:rear_charge/charge_panel_settings_page.dart';
import 'package:rear_charge/l10n/app_localizations.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  testWidgets(
    'presets keep independent drafts and only commit valid settings',
    (tester) async {
      const channel = MethodChannel('com.display.switcher/task');
      final messenger = tester.binding.defaultBinaryMessenger;
      final writes = <Map<String, Object?>>[];
      SharedPreferences.setMockInitialValues({
        'charging_animation_enabled': false,
      });
      messenger.setMockMethodCallHandler(channel, (call) async {
        switch (call.method) {
          case 'getChargePanelSettings':
            return {
              'showPower': true,
              'showLevel': true,
              'showTemperature': false,
              'background': '#112233',
              'powerColor': '#ABCDEF',
              'levelColor': '#50FA7B',
              'temperatureColor': '#8BE9FD',
            };
          case 'setChargePanelSettings':
            writes.add(Map<String, Object?>.from(call.arguments as Map));
            if (writes.length == 1) {
              throw PlatformException(code: 'SAVE_FAILED');
            }
            return true;
          case 'getShizukuInfo':
            return 'ready';
          case 'getCurrentRearDpi':
            return 450;
          case 'getDisplayRotation':
            return 0;
          default:
            return true;
        }
      });
      addTearDown(() => messenger.setMockMethodCallHandler(channel, null));
      await tester.binding.setSurfaceSize(const Size(390, 844));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      Future<void> tap(Finder finder) async {
        await tester.ensureVisible(finder);
        await tester.pumpAndSettle();
        await tester.tap(finder);
        await tester.pumpAndSettle();
      }

      Future<void> background(String value) async {
        final finder = find.byKey(const ValueKey('color-background'));
        await tester.ensureVisible(finder);
        await tester.enterText(finder, value);
        await tester.pumpAndSettle();
      }

      await tester.pumpWidget(
        const MaterialApp(
          localizationsDelegates: [AppLocalizations.delegate],
          home: ChargePanelSettingsPage(),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.byKey(const ValueKey('layout-classic')), findsOneWidget);
      final bg = find.byKey(const ValueKey('color-background'));
      expect(tester.widget<TextFormField>(bg).controller!.text, '#112233');
      await background('#102030');
      await tap(find.byKey(const ValueKey('layout-trend')));
      await background('#203040');
      await tap(find.byKey(const ValueKey('layout-ring')));
      await background('#304050');
      await tap(find.byKey(const ValueKey('rgb-powerColor')));
      await tester.drag(
        find.byKey(const ValueKey('rgb-R')),
        const Offset(1000, 0),
      );
      await tester.pumpAndSettle();
      await tester.drag(
        find.byKey(const ValueKey('rgb-G')),
        const Offset(-1000, 0),
      );
      await tester.pumpAndSettle();
      await tap(find.byKey(const ValueKey('apply-rgb')));
      expect(writes, isEmpty, reason: 'The RGB picker only changes the draft');
      await tap(find.byKey(const ValueKey('layout-classic')));
      expect(tester.widget<TextFormField>(bg).controller!.text, '#102030');
      expect(writes, isEmpty);
      await tap(find.byKey(const ValueKey('layout-ring')));
      await background('#bad');
      await tap(find.byKey(const ValueKey('save-profile')));
      expect(writes, isEmpty, reason: 'Invalid colors cannot be persisted');
      await background('#abcdef');
      await tap(find.byKey(const ValueKey('save-profile')));
      expect(writes.length, 1);
      expect(
        find.text('Could not save charging page settings.'),
        findsOneWidget,
      );
      expect(writes.single['layout'], 'ring');
      expect(writes.single['classic.background'], '#102030');
      expect(writes.single['trend.background'], '#203040');
      expect(writes.single['ring.background'], '#ABCDEF');
      expect(writes.single['ring.powerColor'], '#FF00EF');
      expect(
        writes.single['classic.slot2'],
        'none',
        reason: 'Legacy hidden temperature migrates',
      );
      await tap(find.byKey(const ValueKey('save-profile')));
      expect(writes.length, 2);
      expect(
        writes[1],
        writes[0],
        reason: 'A failed write retains every draft',
      );
      expect(find.text('Charging page settings saved.'), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );
}
