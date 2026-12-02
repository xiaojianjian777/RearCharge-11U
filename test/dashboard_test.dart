import 'dart:async';
import 'dart:io';
import 'dart:ui' as ui;
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:rear_charge/main.dart';

void main() {
  const channel = MethodChannel('com.display.switcher/task');
  final calls = <MethodCall>[];
  const reading = <String, Object?>{
    'watts': -45.6,
    'amps': -11.4,
    'volts': 4.0,
    'level': 52,
    'temperature': 34.7,
    'peak': 45.6,
    'elapsedMs': 83000,
    'etaMs': null,
    'state': 'charging',
    'connected': true,
  };
  Future<Object?> reply(MethodCall call) async {
    calls.add(call);
    switch (call.method) {
      case 'getChargingControls':
        return {'enabled': true, 'alwaysOn': true};
      case 'getBatteryDashboard':
        return reading;
      case 'getChargePanelSettings':
        return <String, Object?>{};
      default:
        return true;
    }
  }

  setUp(() {
    calls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, reply);
  });
  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });
  Future<void> close(WidgetTester tester) async {
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(seconds: 2));
  }

  testWidgets(
    'battery dashboard displays magnitudes and preserves a narrow accessible layout',
    (tester) async {
      await tester.binding.setSurfaceSize(const Size(390, 844));
      addTearDown(() => tester.binding.setSurfaceSize(null));
      final capture = Platform.environment['CAPTURE_CHARGE_PREVIEWS'] == '1';
      if (capture) {
        await tester.runAsync(() async {
          final loader = FontLoader('sans-serif');
          loader.addFont(
            Future.value(
              ByteData.sublistView(
                await File(
                  Platform.environment['CAPTURE_CHARGE_FONT'] ??
                      '${Platform.environment['WINDIR'] ?? 'C:/Windows'}/Fonts/msyh.ttc',
                ).readAsBytes(),
              ),
            ),
          );
          await loader.load();
          final icons = FontLoader('MaterialIcons');
          icons.addFont(rootBundle.load('fonts/MaterialIcons-Regular.otf'));
          await icons.load();
        });
      }
      final key = GlobalKey();
      await tester.pumpWidget(
        RepaintBoundary(
          key: key,
          child: const RearChargeApp(locale: Locale('zh', 'CN')),
        ),
      );
      await tester.pumpAndSettle();
      if (capture) {
        await tester.runAsync(
          () => precacheImage(
            const AssetImage('assets/rear_charge_icon.png'),
            tester.element(find.byType(Scaffold).first),
          ),
        );
        await tester.pumpAndSettle();
      }
      expect(find.text('45.6'), findsOneWidget);
      expect(find.text('-45.6'), findsNothing);
      expect(find.text('电池净放电'), findsNothing);
      expect(find.text('充电中'), findsOneWidget);
      expect(find.text('52%'), findsOneWidget);
      expect(
        calls.where(
          (c) => [
            'getInstalledApps',
            'getCurrentRearDpi',
            'startNotificationService',
          ].contains(c.method),
        ),
        isEmpty,
      );
      expect(tester.takeException(), isNull);
      if (capture) {
        final boundary =
            key.currentContext!.findRenderObject()! as RenderRepaintBoundary;
        await tester.runAsync(() async {
          final image = await boundary.toImage(pixelRatio: 2);
          final bytes = await image.toByteData(format: ui.ImageByteFormat.png);
          await Directory('build/layout-previews').create(recursive: true);
          await File(
            'build/layout-previews/dashboard.png',
          ).writeAsBytes(bytes!.buffer.asUint8List());
          image.dispose();
        });
      }
      tester.platformDispatcher.textScaleFactorTestValue = 1.5;
      addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
      await tester.binding.setSurfaceSize(const Size(320, 740));
      await tester.pumpAndSettle();
      await tester.scrollUntilVisible(
        find.byKey(const ValueKey('rear-style')),
        250,
      );
      expect(tester.takeException(), isNull);
      await tester.pumpAndSettle();
      await tester.tap(find.byKey(const ValueKey('rear-style')));
      await tester.pumpAndSettle();
      expect(find.byKey(const ValueKey('layout-classic')), findsOneWidget);
      expect(tester.takeException(), isNull);
      await close(tester);
    },
  );
  testWidgets(
    'failed rear service change preserves the switch and reports failure',
    (tester) async {
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, (call) async {
            if (call.method == 'toggleChargingService' &&
                (call.arguments as Map)['enabled'] == false) {
              throw PlatformException(code: 'REJECTED');
            }
            return reply(call);
          });
      await tester.pumpWidget(const RearChargeApp(locale: Locale('zh', 'CN')));
      await tester.pumpAndSettle();
      final toggle = find.byKey(const ValueKey('rear-enabled'));
      await tester.scrollUntilVisible(toggle, 250);
      await tester.pumpAndSettle();
      await tester.tap(toggle);
      await tester.pumpAndSettle();
      expect(tester.widget<SwitchListTile>(toggle).value, isTrue);
      expect(find.text('设置失败，请重试'), findsOneWidget);
      await close(tester);
    },
  );
  testWidgets(
    'dashboard stops polling when hidden and ignores a late reading after disposal',
    (tester) async {
      await tester.pumpWidget(const RearChargeApp());
      await tester.pumpAndSettle();
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.paused);
      final before = calls
          .where((c) => c.method == 'getBatteryDashboard')
          .length;
      await tester.pump(const Duration(seconds: 5));
      expect(
        calls.where((c) => c.method == 'getBatteryDashboard').length,
        before,
      );
      final pending = Completer<Object?>();
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, (call) async {
            if (call.method == 'getBatteryDashboard') return pending.future;
            return reply(call);
          });
      tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
      await tester.pump();
      await close(tester);
      pending.complete(reading);
      await tester.pump();
      expect(tester.takeException(), isNull);
    },
  );
  testWidgets(
    'a failed telemetry poll clears old values and a later retry recovers',
    (tester) async {
      var fail = false;
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(channel, (call) async {
            if (call.method == 'getBatteryDashboard' && fail) {
              throw PlatformException(code: 'UNAVAILABLE');
            }
            return reply(call);
          });
      await tester.pumpWidget(const RearChargeApp(locale: Locale('zh', 'CN')));
      await tester.pumpAndSettle();
      expect(find.text('45.6'), findsOneWidget);
      fail = true;
      await tester.pump(const Duration(seconds: 1));
      await tester.pumpAndSettle();
      expect(find.text('45.6'), findsNothing);
      expect(find.text('暂时无法读取，点击重试'), findsOneWidget);
      fail = false;
      await tester.pump(const Duration(seconds: 1));
      await tester.pumpAndSettle();
      expect(find.text('45.6'), findsOneWidget);
      await close(tester);
    },
  );
  testWidgets('the dashboard retains Traditional Chinese locale support', (
    tester,
  ) async {
    await tester.pumpWidget(const RearChargeApp(locale: Locale('zh', 'TW')));
    await tester.pumpAndSettle();
    expect(find.text('背屏充電'), findsOneWidget);
    expect(find.text('充電中'), findsOneWidget);
    expect(find.text('背屏充电'), findsNothing);
    await close(tester);
  });
  testWidgets('ETA distinguishes warm-up, app estimate and system estimate', (
    tester,
  ) async {
    var source = 'unavailable';
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
          if (call.method == 'getBatteryDashboard') {
            return {
              ...reading,
              'etaSource': source,
              'etaMs': source == 'unavailable' ? null : 1440000,
            };
          }
          return reply(call);
        });
    await tester.pumpWidget(const RearChargeApp(locale: Locale('zh', 'CN')));
    await tester.pumpAndSettle();
    expect(find.text('估算中'), findsOneWidget);
    expect(find.text('预计充满（估算）'), findsOneWidget);
    source = 'trend';
    await tester.pump(const Duration(seconds: 1));
    await tester.pumpAndSettle();
    expect(find.text('预计充满（估算）'), findsOneWidget);
    expect(find.text('24 分钟'), findsOneWidget);
    source = 'system';
    await tester.pump(const Duration(seconds: 1));
    await tester.pumpAndSettle();
    expect(find.text('系统预计充满'), findsOneWidget);
    expect(find.text('预计充满（估算）'), findsNothing);
    await close(tester);
  });
}
