package com.tgwgroup.MiRearScreenSwitcher;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A single plug connection. All times are monotonic elapsedRealtime milliseconds. */
final class RearChargeSession {
    static final class Sample {
        final long at;
        final double watts;
        Sample(long at, double watts) { this.at = at; this.watts = watts; }
    }

    static final class Snapshot {
        final long now, elapsedMs, etaMs;
        final double watts, temperature, amps, volts, peak;
        final int level;
        final String state, etaSource, etaReason;
        final List<Sample> history;
        Snapshot(long now, long elapsedMs, double watts, int level, double temperature,
                double amps, double volts, double peak, String state, List<Sample> history, long etaMs,
                String etaSource, String etaReason) {
            this.now = now; this.elapsedMs = elapsedMs; this.watts = watts; this.level = level;
            this.temperature = temperature; this.amps = amps; this.volts = volts;
            this.peak = peak; this.state = state; this.history = Collections.unmodifiableList(history);
            this.etaMs = etaMs;
            this.etaSource = etaSource; this.etaReason = etaReason;
        }
        double displayWatts(int averageSeconds) {
            if (history.isEmpty() || now - history.get(history.size() - 1).at >= 3000 || !Double.isFinite(watts)) return Double.NaN;
            if (averageSeconds <= 0) return watts;
            double total = 0;
            int count = 0;
            // A direction change or missing reading ends the smoothing window.
            for (int i = history.size() - 1; i >= 0; i--) {
                Sample sample = history.get(i);
                if (now - sample.at >= averageSeconds * 1000L || !Double.isFinite(sample.watts)
                        || Math.signum(sample.watts) != Math.signum(watts)) break;
                total += sample.watts;
                count++;
            }
            return count == 0 ? watts : total / count;
        }
    }

    private final ArrayDeque<Sample> samples = new ArrayDeque<>();
    // Percent transitions avoid treating a partially completed first percent as a whole one.
    private final ArrayDeque<LevelPoint> progress = new ArrayDeque<>();
    private static final class LevelPoint {
        final long at;
        final int level;
        LevelPoint(long at, int level) { this.at = at; this.level = level; }
    }
    private long lastSampleAt = -1;
    private String estimateReadReason = "system_unavailable";
    private long started;
    private long estimatedMs = -1, estimatedAt;
    private int level = -1;
    private double watts = Double.NaN, temperature = Double.NaN, amps = Double.NaN, volts = Double.NaN, peak = Double.NaN;
    private String state = "unknown";

    synchronized void start(long now) {
        started = now;
        estimatedMs = -1;
        estimatedAt = 0;
        estimateReadReason = "system_unavailable";
        lastSampleAt = -1;
        progress.clear();
        samples.clear();
        level = -1;
        watts = temperature = amps = volts = peak = Double.NaN;
        state = "unknown";
    }

    synchronized void add(long now, double power, int level, double temperature, double amps, double volts, int status) {
        boolean continuous = lastSampleAt >= 0 && now >= lastSampleAt && now - lastSampleAt <= 15000;
        if (!continuous || status != 2 || !state.equals("charging") || level < this.level || level < 0 || level > 100) {
            progress.clear();
        } else if (level > this.level) {
            progress.addLast(new LevelPoint(now, level));
        }
        while (!progress.isEmpty() && progress.getFirst().at < now - 600000) progress.removeFirst();
        lastSampleAt = now;
        // Vendor current polarity is not consistent; Android's explicit status owns direction.
        this.watts = directed(power, status);
        this.level = level;
        this.temperature = temperature;
        this.amps = directed(amps, status);
        this.volts = volts;
        state = status == 5 ? "full" : status == 2 ? "charging" : status == 3 ? "discharging" : status == 4 ? "paused" : "unknown";
        if (status != 2) estimatedMs = -1;
        if (status == 2 && watts >= 0) peak = Double.isNaN(peak) ? watts : Math.max(peak, watts);
        if (!samples.isEmpty() && samples.getLast().at == now) samples.removeLast();
        samples.addLast(new Sample(now, watts));
        while (!samples.isEmpty() && (samples.getFirst().at < now - 120000 || samples.size() > 121)) samples.removeFirst();
    }

    private static double directed(double reading, int status) {
        if (!Double.isFinite(reading)) return Double.NaN;
        return status == 2 ? Math.abs(reading) : status == 3 ? -Math.abs(reading) : reading;
    }

    synchronized void updateEstimate(long remainingMs, long now) {
        updateEstimate(remainingMs, now, remainingMs < 0 ? "system_unavailable" : "system_value");
    }

    synchronized void updateEstimate(long remainingMs, long now, String readReason) {
        estimatedMs = remainingMs;
        estimatedAt = now;
        estimateReadReason = readReason;
    }

    synchronized Snapshot snapshot(long now) {
        long age = Math.max(0, now - estimatedAt);
        String reason = !state.equals("charging") ? "not_charging"
                : lastSampleAt < 0 || now - lastSampleAt > 15000 ? "telemetry_stale"
                : level < 0 || level > 100 ? "level_unavailable"
                : estimatedMs < 0 ? estimateReadReason
                : age > 15000 ? "system_stale"
                : estimatedMs <= age ? "system_expired"
                : level < 95 && estimatedMs <= 60000 ? "system_implausible" : "system_valid";
        long eta = reason.equals("system_valid") ? estimatedMs - age : -1;
        String source = eta > 0 ? "system" : "unavailable";
        if (eta < 0 && state.equals("charging") && level >= 0 && level < 100
                && lastSampleAt >= 0 && now - lastSampleAt <= 15000 && progress.size() >= 2) {
            LevelPoint first = progress.getFirst();
            int gained = level - first.level;
            long observed = now - first.at;
            if (gained >= 2 && observed >= 60000) {
                long trend = Math.round((100.0 - level) * observed / gained);
                if (trend > 0 && trend <= 86400000) {
                    eta = Math.max(60000, trend);
                    source = "trend";
                }
            }
        }
        if (state.equals("full")) { eta = 0; source = "full"; }
        return new Snapshot(now, Math.max(0, now - started), watts, level, temperature, amps, volts, peak, state,
                new ArrayList<>(samples), eta, source, reason);
    }
}
