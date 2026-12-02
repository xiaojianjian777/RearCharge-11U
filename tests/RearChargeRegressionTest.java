package com.tgwgroup.MiRearScreenSwitcher;

import java.util.LinkedHashMap;
import java.util.Map;

public final class RearChargeRegressionTest {
    private static int assertions;

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private static void rejects(Map<String, Object> settings, String message) {
        try {
            RearChargeSettings.validate(settings);
            throw new AssertionError(message);
        } catch (IllegalArgumentException expected) {
            assertions++;
        }
    }

    public static void main(String[] args) {
        check(Math.abs(RearChargeReadings.watts(4200, 3_000_000) - 12.6) < 0.0001,
                "millivolts and microamps must convert to watts");
        check(RearChargeReadings.watts(4000, -1_000_000) == -4.0,
                "net discharge must keep its sign");
        check(RearChargeReadings.watts(4200, 0) == 0, "zero current is a valid reading");
        check(Double.isNaN(RearChargeReadings.watts(4200, Long.MIN_VALUE)),
                "unsupported current must be unavailable");
        check(Double.isNaN(RearChargeReadings.watts(0, 3_000_000)),
                "missing voltage must be unavailable");
        check(RearChargeReadings.percent(3, 4) == 75, "level must respect the reported scale");
        check(RearChargeReadings.percent(4, 3) == -1, "corrupt level must be unavailable");
        check(RearChargeReadings.percent(0, 0) == -1, "missing scale must be unavailable");
        check(RearChargeReadings.celsius(374) == 37.4, "temperature is in tenths of a degree");
        check(RearChargeReadings.celsius(-31) == -3.1, "negative temperatures are valid");
        check(Double.isNaN(RearChargeReadings.celsius(Integer.MIN_VALUE)),
                "missing temperature must be unavailable");

        Map<String, Object> defaults = RearChargeSettings.fromStored(Map.of());
        check("trend".equals(defaults.get("layout")), "new installations default to the compact trend layout");
        Map<String, Object> migrated = RearChargeSettings.fromStored(Map.of(
                "showPower", false, "showLevel", true, "showTemperature", false,
                "background", "#112233", "powerColor", "#abcdef"));
        check(Boolean.FALSE.equals(migrated.get("classic.showPower"))
                && "level".equals(migrated.get("classic.slot1"))
                && "none".equals(migrated.get("classic.slot2")), "legacy visibility migrates");
        check("#112233".equals(migrated.get("classic.background"))
                && "#ABCDEF".equals(migrated.get("classic.powerColor")), "legacy palette migrates without reset");

        Map<String, Object> custom = new LinkedHashMap<>(defaults);
        custom.put("layout", "ring");
        custom.put("classic.background", "#102030");
        custom.put("trend.background", "#203040");
        custom.put("ring.background", "#ac80de");
        custom.put("ring.slot1", "elapsed");
        custom.put("ring.slot2", "current");
        Map<String, Object> saved = RearChargeSettings.validate(custom);
        Map<String, Object> roundtrip = RearChargeSettings.fromStored(saved);
        check("#102030".equals(roundtrip.get("classic.background"))
                && "#203040".equals(roundtrip.get("trend.background"))
                && "#AC80DE".equals(roundtrip.get("ring.background")), "profile colors remain independent on roundtrip");
        check("ring".equals(roundtrip.get("layout"))
                && "elapsed".equals(roundtrip.get("ring.slot1"))
                && "current".equals(roundtrip.get("ring.slot2")), "layout and custom slots persist");
        custom.put("ring.background", "#bad");
        rejects(custom, "invalid color input must not be committed");
        custom.put("ring.background", "#AC80DE");
        custom.put("ring.slot1", "made-up-metric");
        rejects(custom, "unknown metrics must not be committed");
        custom.put("ring.slot1", "none");
        custom.put("ring.slot2", "none");
        custom.put("ring.showPower", false);
        custom.put("ring.showRing", false);
        custom.put("ring.showChart", false);
        for (String field : new String[]{"Current", "Voltage", "Peak", "Average", "Elapsed", "Eta"}) custom.put("ring.show" + field, false);
        rejects(custom, "a settings write must leave one metric visible");
        check(Boolean.TRUE.equals(RearChargeSettings.fromStored(custom).get("ring.showPower")),
                "an all-hidden stored configuration falls back to showing power");
        check("#0A0B10".equals(RearChargeSettings.fromStored(Map.of("ring.background", "???"))
                .get("ring.background")), "corrupt persisted colors use the default");
        custom = new LinkedHashMap<>(defaults);
        custom.put("trend.textSize", "huge");
        rejects(custom, "invalid text scale must be rejected in inactive profiles too");
        custom = new LinkedHashMap<>(defaults);
        custom.remove("trend.slot2");
        rejects(custom, "partial writes must not silently reset an unrelated profile");
        custom = new LinkedHashMap<>(defaults);
        custom.put("powerMultiplier", "NaN");
        rejects(custom, "nonfinite calibration must not corrupt every reading");
        custom.put("powerMultiplier", "0");
        rejects(custom, "zero calibration must not hide current");
        custom.put("powerMultiplier", "1.25");
        custom.put("cellCount", "2");
        custom.put("detailsEnabled", false);
        saved = RearChargeSettings.validate(custom);
        check("1.25".equals(saved.get("powerMultiplier")) && "2".equals(saved.get("cellCount"))
                && Boolean.FALSE.equals(saved.get("detailsEnabled")), "manual calibration and details preference roundtrip");

        System.out.println("PASS: " + assertions + " rear charge regression assertions");
    }
}
