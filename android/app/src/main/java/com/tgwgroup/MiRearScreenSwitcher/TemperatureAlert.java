package com.tgwgroup.MiRearScreenSwitcher;

/** Charging-only reminder state; never controls charging or thermal protection. */
final class TemperatureAlert {
    private boolean active;
    private long highSince = -1, coolSince = -1, lastSample = -1;
    private double threshold = Double.NaN;
    static boolean validThreshold(double value) { return Double.isFinite(value) && value >= 35 && value <= 60; }
    boolean isActive() { return active; }
    long confirmationRemainingMs(long now) {
        long since = active ? coolSince : highSince;
        return since < 0 ? 0 : Math.max(0, (active ? 30000 : 10000) - Math.max(0, now - since));
    }
    void reset() { active = false; highSince = coolSince = lastSample = -1; }

    boolean update(long now, double temperature, boolean connected, boolean enabled, double limit) {
        if (!connected || !enabled || !validThreshold(limit)) { reset(); return false; }
        if (threshold != limit) { reset(); threshold = limit; }
        if (lastSample >= 0 && (now < lastSample || now - lastSample > 5000)) highSince = coolSince = -1;
        lastSample = now;
        if (!Double.isFinite(temperature)) { highSince = coolSince = -1; return false; }
        if (!active) {
            if (temperature < threshold) highSince = -1;
            else {
                if (highSince < 0) highSince = now;
                if (now - highSince >= 10000) { active = true; highSince = -1; return true; }
            }
        } else {
            if (temperature > threshold - 2) coolSince = -1;
            else {
                if (coolSince < 0) coolSince = now;
                if (now - coolSince >= 30000) { active = false; coolSince = -1; }
            }
        }
        return false;
    }
}
