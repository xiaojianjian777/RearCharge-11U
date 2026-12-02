package com.tgwgroup.MiRearScreenSwitcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Stateful display scale only; never alters battery readings or session statistics. */
final class RearChargeChart {
    static final long WINDOW_MS = 120000;
    static final class Point {
        final float x, y;
        final boolean connect;
        Point(float x, float y, boolean connect) { this.x = x; this.y = y; this.connect = connect; }
    }
    static final class Frame {
        final List<Point> points;
        final double lower, upper;
        final boolean latestFresh;
        Frame(List<Point> points, double lower, double upper, boolean latestFresh) {
            this.points = Collections.unmodifiableList(points);
            this.lower = lower; this.upper = upper; this.latestFresh = latestFresh;
        }
    }
    private double lower = Double.NaN, upper, lastMultiplier;
    private long lastNow = -1, sessionStart = Long.MIN_VALUE;

    Frame update(RearChargeSession.Snapshot data, double multiplier) {
        if (data == null || !Double.isFinite(multiplier) || multiplier <= 0) return clear();
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        for (RearChargeSession.Sample sample : data.history) {
            if (!visible(sample, data.now, multiplier)) continue;
            double watts = Math.abs(sample.watts) * multiplier;
            min = Math.min(min, watts); max = Math.max(max, watts);
        }
        if (!Double.isFinite(min)) return clear();
        double center = min / 2 + max / 2;
        double span = Math.max(Math.max(4, center * .12), (max - min) * 1.3);
        double targetLower = Math.max(0, center - span / 2), targetUpper = targetLower + span;
        long start = data.now - data.elapsedMs;
        if (!Double.isFinite(lower) || start != sessionStart || multiplier != lastMultiplier || data.now < lastNow) {
            lower = targetLower; upper = targetUpper;
        } else {
            // Expand immediately for new extrema. Shrink over seconds, never per redraw.
            double blend = 1 - Math.exp(-Math.max(0, data.now - lastNow) / 8000.0);
            lower = targetLower < lower ? targetLower : lower + (targetLower - lower) * blend;
            upper = targetUpper > upper ? targetUpper : upper + (targetUpper - upper) * blend;
        }
        sessionStart = start; lastNow = data.now; lastMultiplier = multiplier;
        List<Point> points = new ArrayList<>();
        boolean connected = false;
        long previous = -1;
        for (RearChargeSession.Sample sample : data.history) {
            if (!visible(sample, data.now, multiplier)) { connected = false; continue; }
            float x = (float) ((sample.at - (data.now - WINDOW_MS)) / (double) WINDOW_MS);
            float y = (float) Math.max(0, Math.min(1, (Math.abs(sample.watts) * multiplier - lower) / (upper - lower)));
            points.add(new Point(x, y, connected && sample.at > previous && sample.at - previous <= 2500));
            connected = true; previous = sample.at;
        }
        RearChargeSession.Sample latest = data.history.get(data.history.size() - 1);
        boolean fresh = visible(latest, data.now, multiplier) && data.now - latest.at < 3000 && Double.isFinite(data.watts);
        return new Frame(points, lower, upper, fresh);
    }

    private static boolean visible(RearChargeSession.Sample sample, long now, double multiplier) {
        return sample.at >= now - WINDOW_MS && sample.at <= now && Double.isFinite(sample.watts)
                && Double.isFinite(Math.abs(sample.watts) * multiplier);
    }

    private Frame clear() {
        lower = Double.NaN; lastNow = -1; sessionStart = Long.MIN_VALUE;
        return new Frame(Collections.emptyList(), 0, 4, false);
    }
}
