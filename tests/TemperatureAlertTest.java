package com.tgwgroup.MiRearScreenSwitcher;

public final class TemperatureAlertTest {
    private static int assertions;
    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
    private static void feed(TemperatureAlert alert, long from, long to, double temp) {
        for (long at = from; at <= to; at += 1000) alert.update(at, temp, true, true, 45);
    }
    public static void main(String[] args) {
        TemperatureAlert alert = new TemperatureAlert();
        feed(alert, 0, 9000, 45);
        check(!alert.isActive(), "a brief high reading must not alert");
        check(alert.confirmationRemainingMs(9000) == 1000, "wake only for the remaining confirmation window");
        check(alert.update(10000, 45, true, true, 45), "exact threshold sustained 10 seconds triggers once");
        check(alert.isActive(), "active visual state");
        check(alert.confirmationRemainingMs(10000) == 0, "stable hot state needs no thermal wake lock");
        check(!alert.update(11000, 46, true, true, 45), "hot episode must not notify again");
        feed(alert, 12000, 60000, 44);
        check(alert.isActive(), "threshold jitter does not clear an alert");
        feed(alert, 61000, 90000, 43);
        check(alert.confirmationRemainingMs(90000) == 1000, "cooling has a bounded confirmation window");
        check(alert.isActive(), "recovery needs the full 30 seconds");
        alert.update(91000, 43, true, true, 45);
        check(!alert.isActive(), "cooling by 2 degrees for 30 seconds recovers");
        feed(alert, 92000, 101000, 47);
        check(alert.update(102000, 47, true, true, 45), "a new hot episode can alert");
        alert.update(103000, 47, false, true, 45);
        check(!alert.isActive(), "unplug clears charging-only alert");
        feed(alert, 104000, 113000, 47);
        alert.update(114000, Double.NaN, true, true, 45);
        check(alert.confirmationRemainingMs(114000) == 0, "missing data releases confirmation wake lock");
        check(!alert.update(115000, 47, true, true, 45), "invalid reading breaks high debounce");
        check(!alert.update(130000, 47, true, true, 45), "a long sampling gap cannot count as sustained heat");
        feed(alert, 131000, 140000, 47);
        check(alert.isActive(), "fresh continuous samples trigger after a gap");
        alert.update(141000, Double.NaN, true, true, 45);
        check(alert.isActive(), "missing data is not proof of cooling");
        alert.update(142000, 47, true, false, 45);
        check(!alert.isActive(), "disabling resets active alert");
        feed(alert, 143000, 153000, 47);
        alert.update(154000, 47, true, true, 50);
        check(!alert.isActive(), "changing threshold resets the previous episode");
        check(TemperatureAlert.validThreshold(35) && TemperatureAlert.validThreshold(60), "valid configurable range");
        check(!TemperatureAlert.validThreshold(Double.NaN) && !TemperatureAlert.validThreshold(61), "reject invalid threshold");
        System.out.println("PASS: " + assertions + " temperature-alert assertions");
    }
}
