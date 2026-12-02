package com.tgwgroup.MiRearScreenSwitcher;

final class RearChargeReadings {
    static double magnitude(double reading) {
        return Double.isFinite(reading) ? Math.abs(reading) : Double.NaN;
    }

    static double watts(int millivolts, long microamps) {
        if (millivolts <= 0 || microamps == Long.MIN_VALUE) return Double.NaN;
        return (double) millivolts * microamps / 1_000_000_000.0;
    }

    static int percent(int level, int scale) {
        if (scale <= 0 || level < 0 || level > scale) return -1;
        return Math.round(100f * level / scale);
    }

    static double celsius(int tenths) {
        return tenths == Integer.MIN_VALUE ? Double.NaN : tenths / 10.0;
    }
}
