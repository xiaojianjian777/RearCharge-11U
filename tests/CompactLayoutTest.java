package com.tgwgroup.MiRearScreenSwitcher;

import java.util.List;

/** 竖条副屏排版的边界与优先级回归测试（纯 Java，无 Android 依赖）。 */
public final class CompactLayoutTest {

    public static void main(String[] args) {
        portrait(126, 294);
        portrait(120, 300);
        portrait(160, 320);
        landscape(294, 126);
        landscape(320, 160);
        degraded(110, 200);

        RearChargeCompactLayout.Spec spec = spec();
        List<RearChargeCompactLayout.Item> items = RearChargeCompactLayout.build(126, 294, spec);
        RearChargeCompactLayout.Item power = find(items, "12.5");
        assertTrue(power != null, "power value must be drawn");
        assertTrue(power.size >= 40f, "power value must stay large: " + power.size);
        RearChargeCompactLayout.Item chart = firstOfType(items, RearChargeCompactLayout.CURVE);
        assertTrue(chart != null && chart.h >= 18f, "chart must keep usable height");
        assertTrue(chart.y > power.y, "chart goes below the power value");

        List<RearChargeCompactLayout.Item> narrow = RearChargeCompactLayout.build(126, 294, specWithoutChart());
        assertTrue(firstOfType(narrow, RearChargeCompactLayout.CURVE) == null, "chart hidden when disabled");
        for (String label : new String[]{"温度", "已充", "预计充满"}) {
            assertTrue(find(narrow, label) != null, "metric label kept: " + label);
        }

        System.out.println("CompactLayoutTest OK (" + items.size() + " items at 126x294)");
    }

    private static void portrait(int w, int h) {
        List<RearChargeCompactLayout.Item> items = RearChargeCompactLayout.build(w, h, spec());
        within(items, w, h, "portrait " + w + "x" + h);
        assertTrue(firstOfType(items, RearChargeCompactLayout.CURVE) != null, "portrait keeps chart");
    }

    private static void landscape(int w, int h) {
        List<RearChargeCompactLayout.Item> items = RearChargeCompactLayout.build(w, h, spec());
        within(items, w, h, "landscape " + w + "x" + h);
        assertTrue(find(items, "12.5") != null, "landscape keeps the power value");
    }

    private static void degraded(int w, int h) {
        List<RearChargeCompactLayout.Item> items = RearChargeCompactLayout.build(w, h, spec());
        within(items, w, h, "degraded " + w + "x" + h);
    }

    private static void within(List<RearChargeCompactLayout.Item> items, int w, int h, String label) {
        assertTrue(!items.isEmpty(), label + ": layout must not be empty");
        for (RearChargeCompactLayout.Item item : items) {
            assertTrue(item.x >= -0.01f && item.y >= -0.01f
                    && item.x + item.w <= w + 0.01f && item.y + item.h <= h + 0.01f,
                    label + ": item out of bounds " + item.type + " " + item.x + "," + item.y
                            + " " + item.w + "x" + item.h);
            if (item.type == RearChargeCompactLayout.TEXT) {
                assertTrue(item.size > 0f && item.h > 0f && item.w > 0f, label + ": text item without area");
            }
        }
    }

    private static RearChargeCompactLayout.Item find(List<RearChargeCompactLayout.Item> items, String text) {
        for (RearChargeCompactLayout.Item item : items) {
            if (item.type == RearChargeCompactLayout.TEXT && text.equals(item.text)) return item;
        }
        return null;
    }

    private static RearChargeCompactLayout.Item firstOfType(List<RearChargeCompactLayout.Item> items, int type) {
        for (RearChargeCompactLayout.Item item : items) if (item.type == type) return item;
        return null;
    }

    private static RearChargeCompactLayout.Spec spec() {
        RearChargeCompactLayout.Spec spec = new RearChargeCompactLayout.Spec();
        spec.showStatus = true;
        spec.stateText = "充电中";
        spec.showPower = true;
        spec.powerValue = "12.5";
        spec.powerUnit = " W";
        spec.showLevel = true;
        spec.levelText = "68%";
        spec.levelRatio = 0.68f;
        spec.showChart = true;
        spec.metrics.add(new RearChargeCompactLayout.Metric("温度", "41.2 °C", 0xFF8BE9FD));
        spec.metrics.add(new RearChargeCompactLayout.Metric("已充", "00:42", 0xFFF8F8F2));
        spec.metrics.add(new RearChargeCompactLayout.Metric("预计充满", "38 分钟", 0xFFF8F8F2));
        for (int i = 0; i < 12; i++) {
            spec.curve.add(new float[]{i / 11f, 0.2f + 0.5f * (i % 5) / 4f, i == 0 ? 0f : 1f});
        }
        return spec;
    }

    private static RearChargeCompactLayout.Spec specWithoutChart() {
        RearChargeCompactLayout.Spec spec = spec();
        spec.showChart = false;
        spec.curve.clear();
        return spec;
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private CompactLayoutTest() {}
}
