package com.tgwgroup.MiRearScreenSwitcher;

import java.util.ArrayList;
import java.util.List;

public final class RearChargeChartTest {
    private static int assertions;
    private static void check(boolean value, String message) {
        assertions++;
        if (!value) throw new AssertionError(message);
    }
    private static RearChargeSession.Snapshot snapshot(long now, long start, double... watts) {
        List<RearChargeSession.Sample> samples = new ArrayList<>();
        for (int i = 0; i < watts.length; i++)
            samples.add(new RearChargeSession.Sample(now - (watts.length - 1 - i) * 1000L, watts[i]));
        return new RearChargeSession.Snapshot(now, now - start,
                watts.length == 0 ? Double.NaN : watts[watts.length - 1],
                50, 37, 7.62, 4.11, 66.3, "charging", samples, -1, "unavailable", "test");
    }
    private static boolean near(double a, double b) { return Math.abs(a - b) < 1e-6; }

    public static void main(String[] args) {
        RearChargeChart chart = new RearChargeChart();
        RearChargeChart.Frame frame = chart.update(snapshot(120000, 0, 30, 31, 32), 1);
        check(frame.points.get(2).y - frame.points.get(0).y >= .4,
                "a real 2 W swing near 31 W uses at least 40 percent of the chart height");
        check(frame.upper - frame.lower >= 4, "minimum scale span prevents amplifying tiny noise");
        check(near(frame.points.get(2).x, 1), "latest sample is at the right edge");
        check(near(frame.points.get(0).x, 118.0 / 120), "time axis does not stretch a new session across two minutes");
        check(frame.latestFresh && frame.points.get(2).connect, "fresh continuous sample has endpoint and segment");

        frame = new RearChargeChart().update(snapshot(120000, 0, 31, 31, 31), 1);
        check(near(frame.points.get(0).y, frame.points.get(2).y), "stable samples remain flat");
        check(frame.points.get(0).y > .1 && frame.points.get(0).y < .9, "stable nonzero power is away from chart edges");
        frame = new RearChargeChart().update(snapshot(120000, 0, 31, 31.05, 31.1), 1);
        check(frame.points.get(2).y - frame.points.get(0).y < .03, "0.1 W noise is not a large swing");
        frame = new RearChargeChart().update(snapshot(120000, 0, 0, 0), 1);
        check(frame.lower == 0 && frame.upper >= 4 && frame.points.get(0).y == 0, "zero power has a finite nonnegative scale");
        frame = new RearChargeChart().update(snapshot(120000, 0, -30, -32), 1);
        check(frame.points.get(1).y > frame.points.get(0).y, "vendor polarity uses power magnitude");
        frame = new RearChargeChart().update(snapshot(120000, 0, 30, 32), 10);
        check(frame.lower <= 300 && frame.upper >= 320, "calibration applies to plotted values and range together");

        chart = new RearChargeChart();
        chart.update(snapshot(120000, 0, 30, 31, 32), 1);
        frame = chart.update(snapshot(121000, 0, 30, 31, 66), 1);
        check(frame.upper > 66 && frame.lower < 30, "a new spike expands the axis immediately with padding");
        check(frame.points.get(2).y < 1, "spikes are not clipped to the boundary");
        double wide = frame.upper;
        frame = chart.update(snapshot(122000, 0, 30, 31, 32), 1);
        check(frame.upper < wide && frame.upper > 50, "axis contracts gradually after spike leaves visible history");
        double held = frame.upper;
        frame = chart.update(snapshot(122000, 0, 30, 31, 32), 1);
        check(near(frame.upper, held), "redrawing identical snapshot cannot shrink the axis");
        for (long now = 123000; now <= 182000; now += 1000)
            frame = chart.update(snapshot(now, 0, 30, 31, 32), 1);
        check(frame.upper < 34, "axis eventually recovers sensitivity after the spike");
        RearChargeChart frequent = new RearChargeChart(), sparse = new RearChargeChart();
        frequent.update(snapshot(120000, 0, 30, 66), 1);
        sparse.update(snapshot(120000, 0, 30, 66), 1);
        for (long now = 121000; now <= 130000; now += 1000)
            frame = frequent.update(snapshot(now, 0, 30, 32), 1);
        RearChargeChart.Frame sparseFrame = sparse.update(snapshot(130000, 0, 30, 32), 1);
        check(near(frame.upper, sparseFrame.upper) && near(frame.lower, sparseFrame.lower),
                "axis recovery uses elapsed time rather than update frequency");
        chart.update(snapshot(183000, 0, 100), 1);
        frame = chart.update(snapshot(184000, 184000, 30, 31, 32), 1);
        check(frame.upper < 34, "new plug session does not inherit the previous wide range");
        chart.update(snapshot(185000, 184000, 30, 32), 10);
        frame = chart.update(snapshot(186000, 184000, 30, 32), 1);
        check(frame.upper < 34, "changing calibration resets range without a long recovery");
        frame = chart.update(snapshot(1000, 0, 1, 2), 1);
        check(frame.upper < 6, "clock rollback resets the scale");

        frame = chart.update(snapshot(20000, 0, 30, Double.NaN, 32), 1);
        check(frame.points.size() == 2 && !frame.points.get(1).connect, "missing samples create a gap instead of a bridge");
        frame = chart.update(snapshot(21000, 0, 30, Double.NaN), 1);
        check(!frame.latestFresh, "no live dot is shown when the latest measurement is invalid");
        RearChargeSession.Snapshot stale = snapshot(20000, 0, 30, 32);
        stale = new RearChargeSession.Snapshot(23000, 23000, 32, 50, 37, 8, 4, 66, "charging", stale.history, -1, "unavailable", "test");
        frame = chart.update(stale, 1);
        check(!frame.latestFresh && frame.points.size() == 2, "stale history remains visible without a live marker");
        List<RearChargeSession.Sample> gaps = List.of(
                new RearChargeSession.Sample(-1, 999), new RearChargeSession.Sample(110000, 30),
                new RearChargeSession.Sample(115000, 31), new RearChargeSession.Sample(120001, 999));
        frame = chart.update(new RearChargeSession.Snapshot(120000, 120000, 31, 50, 37, 8, 4, 66, "charging", gaps, -1, "unavailable", "test"), 1);
        check(frame.points.size() == 2 && !frame.points.get(1).connect, "old/future samples are excluded and a 5 s gap is not joined");
        check(frame.upper < 50, "excluded samples cannot distort the scale");
        frame = chart.update(snapshot(121000, 0, Double.NaN, Double.POSITIVE_INFINITY), 1);
        check(frame.points.isEmpty() && !frame.latestFresh, "invalid readings do not create zero-valued points");
        frame = chart.update(snapshot(122000, 0, 31), 1);
        check(frame.points.size() == 1 && frame.latestFresh && !frame.points.get(0).connect,
                "first sample is a dot, not an invented horizontal history");
        frame = chart.update(null, 1);
        check(frame.points.isEmpty(), "empty service state clears the chart");
        frame = chart.update(snapshot(123000, 0, 31), Double.NaN);
        check(frame.points.isEmpty(), "invalid calibration never produces invalid draw coordinates");
        System.out.println("PASS: " + assertions + " adaptive chart assertions");
    }
}
