package com.tgwgroup.MiRearScreenSwitcher;

public final class RearChargeSessionTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        RearChargeSession session = new RearChargeSession();
        session.start(1000);
        session.add(1000, 10, 60, 36.4, 2.5, 4, 2);
        session.add(2000, 20, 60, 36.4, 5, 4, 2);
        session.add(3000, 30, 61, 36.4, 7.5, 4, 2);
        check(session.snapshot(3000).displayWatts(3) == 20, "three second average uses only the current window");
        check(session.snapshot(3000).watts == 30, "instant power is not replaced by the smoothed value");
        check(Double.isNaN(session.snapshot(6000).displayWatts(3)), "stale samples are not kept in the average");
        check(session.snapshot(3000).elapsedMs == 2000, "elapsed time comes from the plug session");
        session.updateEstimate(600000, 3000);
        check(session.snapshot(5000).etaMs == 598000, "system estimate uses its own sample time");
        check(session.snapshot(19000).etaMs == -1, "stale system estimates become unavailable");
        session.add(4000, -4, 61, 36.4, -1, 4, 3);
        check(session.snapshot(4000).displayWatts(3) == -4, "smoothing cannot hide a change to net discharge");
        check(session.snapshot(4000).state.equals("discharging"), "negative battery power is not full");
        check(session.snapshot(4000).peak == 30, "discharging does not raise the charging peak");
        session.add(5000, Double.NaN, 61, 36.4, Double.NaN, 4, 2);
        check(Double.isNaN(session.snapshot(5000).displayWatts(3)), "a missing sample is not a stale positive value");
        session.add(6000, 0, 61, 36.4, 0, 4, 2);
        check(session.snapshot(6000).state.equals("charging"), "zero current at 61 percent does not mean full");
        session.add(7000, 0, 100, 36.4, 0, 4, 5);
        check(session.snapshot(7000).state.equals("full"), "explicit full state is respected");
        for (long t = 8000; t <= 135000; t += 1000) session.add(t, 12, 70, 36, 3, 4, 2);
        check(session.snapshot(135000).history.size() <= 121, "trend storage is bounded to two minutes");
        check(session.snapshot(135000).history.get(0).at >= 15000, "expired curve points are removed by timestamp");
        session.start(200000);
        check(session.snapshot(200000).history.isEmpty() && session.snapshot(200000).elapsedMs == 0
                && Double.isNaN(session.snapshot(200000).peak) && session.snapshot(200000).etaMs == -1, "replug resets history, timer and peak together");
        for (int i = 0; i < 5; i++) session.add(200000 + i * 1000, (i + 1) * 10, 70, 36, 3, 4, 2);
        check(session.snapshot(204000).displayWatts(5) == 30 && session.snapshot(204000).displayWatts(3) == 40,
                "five-second and three-second windows remain selectable");
        session.start(0);
        for (long t = 0; t <= 180000; t += 1000) {
            session.add(t, 30, 50 + (int)(t / 60000), 36, 7.5, 4, 2);
        }
        check(session.snapshot(180000).etaMs == 2820000,
                "missing system ETA falls back to observed percent-boundary progress");
        check(session.snapshot(180000).etaSource.equals("trend"), "fallback identifies its source");
        session.updateEstimate(600000, 180000);
        check(session.snapshot(180000).etaMs == 600000 && session.snapshot(180000).etaSource.equals("system"),
                "valid system ETA takes precedence over a trend estimate");
        session.updateEstimate(60000, 180000);
        check(session.snapshot(180000).etaSource.equals("trend")
                && session.snapshot(180000).etaReason.equals("system_implausible"), "rejected system ETA keeps a reason and uses the trend");
        check(session.snapshot(196000).etaMs == -1, "stale telemetry must not keep a fallback alive");
        session.add(181000, 0, 53, 36, 0, 4, 4);
        check(session.snapshot(181000).etaMs == -1, "paused charging clears the trend");
        session.add(182000, 30, 53, 36, 7.5, 4, 2);
        check(session.snapshot(182000).etaMs == -1, "resuming must gather new progress");
        session.start(0);
        for (long t = 0; t <= 180000; t += 1000) session.add(t, 30, 50, 36, 7.5, 4, 2);
        check(session.snapshot(180000).etaMs == -1, "power alone must not invent battery capacity or an ETA");
        session.add(181000, 30, 51, 36, 7.5, 4, 2);
        session.add(182000, 30, 52, 36, 7.5, 4, 2);
        session.add(183000, 30, 53, 36, 7.5, 4, 2);
        check(session.snapshot(183000).etaMs == -1, "rapid level corrections do not produce a premature ETA");
        session.add(184000, 30, 49, 36, 7.5, 4, 2);
        check(session.snapshot(184000).etaMs == -1, "level rollback resets progress");
        session.start(300000);
        check(session.snapshot(300000).etaMs == -1, "replug clears the fallback as well as the system ETA");
        System.out.println("PASS: " + assertions + " charging session assertions");
    }
}
