import 'dart:ui' as ui;
import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:rear_charge/charge_panel_config.dart';
import 'package:rear_charge/charge_panel_preview.dart';

void main() {
  testWidgets('preview calibration respects the native minimum power span', (
    tester,
  ) async {
    await tester.binding.setSurfaceSize(const Size(900, 600));
    addTearDown(() => tester.binding.setSurfaceSize(null));
    Future<int> curveHeight(String multiplier) async {
      final key = GlobalKey();
      final profile = ChargePanelConfig.defaults('classic')
        ..['powerMultiplier'] = multiplier
        ..['showPower'] = false
        ..['showStatus'] = false;
      await tester.pumpWidget(
        Directionality(
          textDirection: TextDirection.ltr,
          child: RepaintBoundary(
            key: key,
            child: ChargePanelPreview(
              layout: 'classic',
              profile: profile,
              text: (key) => key,
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      return tester
          .runAsync(() async {
            final boundary =
                key.currentContext!.findRenderObject()!
                    as RenderRepaintBoundary;
            final image = await boundary.toImage();
            final pixels = (await image.toByteData(
              format: ui.ImageByteFormat.rawRgba,
            ))!;
            var minY = 600, maxY = -1;
            // The curve is the only bright cyan content in this region; ignore its faint fill.
            for (var y = 180; y < 300; y++) {
              for (var x = 300; x < 880; x++) {
                final index = (y * image.width + x) * 4;
                if (pixels.getUint8(index) < 150 &&
                    pixels.getUint8(index + 1) > 140 &&
                    pixels.getUint8(index + 2) > 140) {
                  if (y < minY) minY = y;
                  if (y > maxY) maxY = y;
                }
              }
            }
            image.dispose();
            expect(
              maxY,
              greaterThanOrEqualTo(minY),
              reason: 'curve must be rendered',
            );
            return maxY - minY + 1;
          })
          .then((height) => height!);
    }

    final normal = await curveHeight('1.00');
    final half = await curveHeight('0.50');
    expect(
      normal,
      greaterThan(40),
      reason: 'small real changes need usable chart height',
    );
    expect(
      half / normal,
      inExclusiveRange(.4, .65),
      reason:
          'half calibration halves the swing while minimum span remains 4 W',
    );
  });
}
