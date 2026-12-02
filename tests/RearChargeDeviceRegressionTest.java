package com.tgwgroup.MiRearScreenSwitcher;

public final class RearChargeDeviceRegressionTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        java.util.Map<String,Object> profile = RearChargeSettings.profile(RearChargeSettings.fromStored(java.util.Map.of()));
        java.util.List<String> fields = RearChargeSettings.visibleMetrics(profile);
        check(fields.equals(java.util.List.of("power", "level", "temperature", "current", "voltage", "peak", "average", "elapsed", "eta")), "all default metrics fit on one page");
        profile.put("slot1","current"); profile.put("slot2","current");
        fields = RearChargeSettings.visibleMetrics(profile);
        check(fields.size() == new java.util.HashSet<>(fields).size(), "duplicate slots must not duplicate metrics");
        profile.put("smoothing","3s");
        check(!RearChargeSettings.visibleMetrics(profile).contains("average"), "smoothed hero must not repeat the same 3s value");
        check(Boolean.FALSE.equals(RearChargeSettings.fromStored(java.util.Map.of("detailsEnabled",true)).get("detailsEnabled")), "legacy settings cannot resurrect a second page");
        check(RearChargeReadings.magnitude(-45.6) == 45.6,
                "user-facing battery power is a magnitude, including genuine discharging samples");
        check(Double.isNaN(RearChargeReadings.magnitude(Double.NaN)),
                "the magnitude display does not invent an unavailable reading");
        RearChargeSession session = new RearChargeSession();
        session.start(0);
        session.add(0, 2.2, 50, 33.6, .55, 4, 2);
        session.add(1000, -30.7086, 52, 34.7, -7.62, 4.03, 2);
        check(session.snapshot(1000).state.equals("charging"),
                "charging status must not become discharging solely because vendor current is negative");
        check(session.snapshot(1000).watts == 30.7086 && session.snapshot(1000).amps == 7.62,
                "the reported screenshot current and power use a consistent charging direction");
        check(session.snapshot(1000).peak == 30.7086,
                "inverted charging samples must count toward the session peak");
        session.add(2000, -45.6, 52, 34.7, -11.4, 4, 2);
        check(session.snapshot(2000).peak == 45.6 && session.snapshot(2000).displayWatts(3) > 0,
                "the screenshot 45.6 W sample must update both peak and the smoothed display");
        session.add(3000, 24, 53, 34.7, 6, 4, 2);
        check(session.snapshot(3000).watts == 24, "standard positive charging reports stay positive");
        session.add(4000, 8, 53, 34.7, 2, 4, 3);
        check(session.snapshot(4000).state.equals("discharging")
                && session.snapshot(4000).displayWatts(3) == -8,
                "actual discharging remains negative even when a vendor returns positive current");
        check(session.snapshot(4000).peak == 45.6, "discharge must not change the charging peak");
        session.add(5000, -60, 53, 34.7, -15, 4, 4);
        check(session.snapshot(5000).state.equals("paused") && session.snapshot(5000).peak == 45.6,
                "plugged but not charging is not inferred from current sign and does not raise peak");
        session.add(6000, Double.NaN, 53, 34.7, Double.NaN, 4, 2);
        check(Double.isNaN(session.snapshot(6000).watts), "unavailable current must not become zero");

        session.add(7000, -30.7086, 52, 34.7, -7.62, 4.03, 2);
        session.updateEstimate(0, 7000);
        check(session.snapshot(7000).etaMs == -1, "zero ETA at 52 percent is unavailable, not one minute");
        session.updateEstimate(60000, 7000);
        check(session.snapshot(7000).etaMs == -1, "a sub-minute estimate at 52 percent must not be presented as reliable");
        session.updateEstimate(600000, 7000);
        check(session.snapshot(8000).etaMs == 599000, "a usable system estimate retains its own timestamp");
        session.add(8000, -4, 52, 34.7, -1, 4, 3);
        check(session.snapshot(8000).etaMs == -1, "no remaining-charge countdown during discharging");
        session.add(9000, 4, 52, 34.7, 1, 4, 2);
        check(session.snapshot(9000).etaMs == -1, "resuming charging cannot resurrect a pre-discharge estimate");
        session.updateEstimate(600000, 9000);
        session.add(10000, 0, 52, 34.7, 0, 4, 4);
        check(session.snapshot(10000).etaMs == -1, "paused charging cannot show a remaining-charge countdown");
        session.add(11000, 4, 99, 34.7, 1, 4, 2);
        session.updateEstimate(3000, 11000);
        check(session.snapshot(12000).etaMs == 2000, "short estimates near full remain possible");
        check(session.snapshot(14000).etaMs == -1, "an expired countdown must not be clamped into a false one minute");
        session.add(15000, 0, 100, 34.7, 0, 4, 5);
        check(session.snapshot(15000).etaMs == 0, "only an explicit full state may show completion");
        System.out.println("PASS: " + assertions + " device-report regression assertions");
    }
}
