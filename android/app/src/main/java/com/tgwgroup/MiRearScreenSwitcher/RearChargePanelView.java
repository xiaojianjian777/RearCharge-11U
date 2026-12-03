package com.tgwgroup.MiRearScreenSwitcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import androidx.core.graphics.ColorUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Draws only inside the activity's measured camera-safe area. */
public final class RearChargePanelView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Map<String, Object> profile = RearChargeSettings.profile(RearChargeSettings.fromStored(Map.of()));
    private RearChargeSession.Snapshot data;
    private final RearChargeChart chart = new RearChargeChart();
    private RearChargeChart.Frame chartFrame = chart.update(null, 1);
    private int ink;
    private float textScale;
    /** 指标翻页：一屏只能放 3 行，其余靠上下滑动查看。 */
    private int metricPage = 0;
    private int metricPages = 1;
    private float touchDownY = -1f;
    private float touchDownX = -1f;

    public RearChargePanelView(Context context, AttributeSet attributes) {
        super(context, attributes);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void setProfile(Map<String, Object> settings) {
        profile = settings;
        chartFrame = chart.update(data, multiplier());
        setBackgroundColor(color("background"));
        invalidate();
    }

    void setSnapshot(RearChargeSession.Snapshot snapshot) {
        data = snapshot;
        chartFrame = chart.update(snapshot, multiplier());
        setContentDescription(powerLabel() + " " + power()
                + ", " + label("panel_metric_level") + " " + metric("level")
                + ", " + label("panel_metric_temperature") + " " + metric("temperature"));
        invalidate();
    }

    /** 1.1 寸竖条屏的短标签：中文原标签（“系统预计充满”）在小屏上会挤成小字。 */
    private String compactLabel(String name) {
        switch (name) {
            case "temperature": return getResources().getString(R.string.panel_compact_temperature);
            case "elapsed": return getResources().getString(R.string.panel_compact_elapsed);
            case "peak": return getResources().getString(R.string.panel_compact_peak);
            case "current": return getResources().getString(R.string.panel_compact_current);
            case "voltage": return getResources().getString(R.string.panel_compact_voltage);
            case "average": return getResources().getString(R.string.panel_compact_average);
            case "eta": return getResources().getString(R.string.panel_compact_eta);
            default: return label("panel_metric_" + name);
        }
    }

    private String label(String key) {
        switch (key) {
            case "panel_metric_average": return getResources().getString(R.string.panel_metric_average);
            case "panel_metric_none": return getResources().getString(R.string.panel_metric_none);
            case "panel_metric_level": return getResources().getString(R.string.panel_metric_level);
            case "panel_metric_temperature": return getResources().getString(R.string.panel_metric_temperature);
            case "panel_metric_elapsed": return getResources().getString(R.string.panel_metric_elapsed);
            case "panel_metric_peak": return getResources().getString(R.string.panel_metric_peak);
            case "panel_metric_current": return getResources().getString(R.string.panel_metric_current);
            case "panel_metric_voltage": return getResources().getString(R.string.panel_metric_voltage);
            case "panel_state_charging": return getResources().getString(R.string.panel_state_charging);
            case "panel_state_discharging": return getResources().getString(R.string.panel_state_discharging);
            case "panel_state_full": return getResources().getString(R.string.panel_state_full);
            case "panel_state_paused": return getResources().getString(R.string.panel_state_paused);
            case "panel_state_unknown": return getResources().getString(R.string.panel_state_unknown);
            case "panel_power": return getResources().getString(R.string.panel_power);
            case "panel_power_smoothed": return getResources().getString(R.string.panel_power_smoothed);
            case "panel_recent": return getResources().getString(R.string.panel_recent);
            case "panel_now": return getResources().getString(R.string.panel_now);
            case "panel_power_smoothed5": return getResources().getString(R.string.panel_power_smoothed5);
            case "panel_swipe": return getResources().getString(R.string.panel_swipe);
            case "panel_swipe_back": return getResources().getString(R.string.panel_swipe_back);
            case "panel_eta": return getResources().getString(data != null && data.etaSource.equals("system")
                    ? R.string.panel_eta : R.string.panel_eta_estimated);
            case "panel_eta_learning": return getResources().getString(R.string.panel_eta_learning);
            case "panel_minutes": return getResources().getString(R.string.panel_minutes);
            case "panel_raw_power": return getResources().getString(R.string.panel_raw_power);
            case "panel_cells": return getResources().getString(R.string.panel_cells);
            case "panel_unknown": return getResources().getString(R.string.panel_unknown);
            case "panel_multiplier": return getResources().getString(R.string.panel_multiplier);
            case "panel_range": return getResources().getString(R.string.panel_range);
            case "panel_details": return getResources().getString(R.string.panel_details);
            default: return key;
        }
    }
    private int color(String key) { return Color.parseColor((String) profile.get(key)); }
    private boolean on(String key) { return Boolean.TRUE.equals(profile.get(key)); }
    private String value(String key) { return (String) profile.get(key); }
    private String format(double n, String unit, int decimals) {
        return Double.isFinite(n) ? String.format(Locale.getDefault(), "%." + decimals + "f%s", n == 0 ? 0 : n, unit) : "—";
    }
    private double multiplier() { return Double.parseDouble(value("powerMultiplier")); }
    private int averageSeconds() { return value("smoothing").equals("5s") ? 5 : value("smoothing").equals("3s") ? 3 : 0; }
    private String powerLabel() { return label(averageSeconds() == 5 ? "panel_power_smoothed5" : averageSeconds() == 3 ? "panel_power_smoothed" : "panel_power"); }
    private String power() { return format(data == null ? Double.NaN : RearChargeReadings.magnitude(data.displayWatts(averageSeconds())) * multiplier(), " W", 1); }
    private String metric(String name) {
        if (data == null) return "—";
        switch (name) {
            case "level": return data.level < 0 ? "—" : data.level + "%";
            case "temperature": return format(data.temperature, " °C", 1);
            case "average": return format(RearChargeReadings.magnitude(data.displayWatts(3)) * multiplier(), " W", 1);
            case "eta": return data.etaMs < 0 ? (data.state.equals("charging") ? label("panel_eta_learning") : "—") : data.state.equals("full") ? label("panel_state_full") : Math.max(1, (data.etaMs + 59999) / 60000) + " " + label("panel_minutes");
            case "peak": return format(data.peak * multiplier(), " W", 1);
            case "current": return format(RearChargeReadings.magnitude(data.amps), " A", 2);
            case "voltage": return format(data.volts, " V", 2);
            case "elapsed":
                long seconds = data.elapsedMs / 1000;
                return seconds < 3600 ? String.format(Locale.getDefault(), "%02d:%02d", seconds / 60, seconds % 60)
                        : String.format(Locale.getDefault(), "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
            default: return "—";
        }
    }

    private void text(Canvas c, String s, float x, float y, float width, float height, float size, int color, boolean bold, boolean center) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        paint.setTypeface(bold ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.create("sans-serif", Typeface.NORMAL));
        paint.setTextSize(size * textScale);
        Paint.FontMetrics fm = paint.getFontMetrics();
        float ratio = Math.min(1, Math.min(width / Math.max(1, paint.measureText(s)), height / (fm.descent - fm.ascent)));
        paint.setTextSize(paint.getTextSize() * ratio);
        fm = paint.getFontMetrics();
        c.drawText(s, x + (center ? (width - paint.measureText(s)) / 2 : 0), y + (height - fm.descent - fm.ascent) / 2, paint);
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) return;
        ink = ColorUtils.calculateLuminance(color("background")) > .18 ? Color.rgb(25, 26, 33) : Color.rgb(248, 248, 242);
        textScale = value("textSize").equals("large") ? 1.15f : value("textSize").equals("small") ? .85f : 1f;
        if (RearChargeCompactLayout.isCompact(getWidth(), getHeight())) { drawCompact(canvas); return; }
        float scale = Math.min(getWidth() / 600f, getHeight() / 500f);
        canvas.save();
        canvas.translate((getWidth() - scale * 600) / 2, (getHeight() - scale * 500) / 2);
        canvas.scale(scale, scale);
        List<String> fields = RearChargeSettings.visibleMetrics(profile);
        boolean hot = ChargingService.temperatureAlertActive();
        int warning = ColorUtils.calculateLuminance(color("background")) > .18 ? Color.rgb(156, 78, 0) : Color.rgb(255, 184, 108);
        if (hot || on("showStatus")) {
            String state = data == null ? "unknown" : data.state;
            int statusColor = hot ? warning : color("levelColor");
            paint.setStyle(Paint.Style.FILL); paint.setColor(statusColor);
            canvas.drawCircle(29, 32, 5, paint);
            text(canvas, hot ? getResources().getString(R.string.panel_temperature_alert) : label("panel_state_" + state),
                    44, 12, 390, 40, 24, hot ? warning : ink, false, false);
        }
        boolean ring = value("layout").equals("ring") && on("showRing");
        if (on("showChart")) drawChart(canvas, ring);
        if (fields.contains("level") && !ring)
            text(canvas, metric("level"), 460, 12, 114, 40, 28, color("levelColor"), true, false);
        if (ring) {
            RectF bounds = new RectF(26, 72, 174, 220);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(9); paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(ColorUtils.setAlphaComponent(ink, 35)); canvas.drawOval(bounds, paint);
            if (data != null && data.level >= 0) {
                paint.setColor(color("levelColor")); canvas.drawArc(bounds, -90, 360f * data.level / 100, false, paint);
            }
            text(canvas, metric("level"), 34, 111, 132, 57, 39, color("levelColor"), true, true);
            text(canvas, label("panel_metric_level"), 34, 167, 132, 28, 20, ink, false, true);
        }
        if (fields.contains("power")) {
            float x = ring ? 207 : 26, width = ring ? 367 : 548;
            text(canvas, power(), x, 82, width, 116, ring ? 72 : value("layout").equals("classic") ? 108 : 94,
                    color("powerColor"), true, false);
        }
        List<String> grid = new ArrayList<>(), footer = new ArrayList<>();
        for (String name : fields) {
            if (List.of("current", "voltage", "peak", "average").contains(name)) grid.add(name);
            if (List.of("temperature", "elapsed", "eta").contains(name)) footer.add(name);
        }
        for (int i = 0; i < grid.size(); i++) {
            float x = 26 + (i % 2) * 284, y = 262 + (i / 2) * 80;
            text(canvas, label("panel_metric_" + grid.get(i)), x, y, 264, 30, 27, ink, false, false);
            text(canvas, metric(grid.get(i)), x, y + 32, 264, 45, 41, color("detailColor"), true, false);
        }
        for (int i = 0; i < footer.size(); i++) {
            String name = footer.get(i);
            float width = 548f / footer.size(), x = 26 + i * width;
            text(canvas, label(name.equals("eta") ? "panel_eta" : "panel_metric_" + name), x, 428, width - 10, 30, 25, ink, false, false);
            text(canvas, metric(name), x, 461, width - 10, 38, 34,
                    name.equals("temperature") ? hot ? warning : color("temperatureColor") : color("detailColor"), true, false);
        }
        canvas.restore();
    }

    /** 滑到最后一页还要继续往下滑时，翻到副屏的歌词页。 */
    private Runnable onSwitchToLyrics;
    private Runnable onSkipPrevious;
    private Runnable onSkipNext;
    private Runnable onTogglePlay;
    private long touchDownAt;
    private long lastTapAt;
    private float lastTapX, lastTapY;

    void setOnSwitchToLyrics(Runnable action) { onSwitchToLyrics = action; }
    /** 充电页上也能控歌：左右滑切歌，双击暂停/继续。 */
    void setOnSkipPrevious(Runnable action) { onSkipPrevious = action; }
    void setOnSkipNext(Runnable action) { onSkipNext = action; }
    void setOnTogglePlay(Runnable action) { onTogglePlay = action; }

    /** 副屏上下滑：上滑看其余指标（一屏只放 3 行），退回第一页后再下滑切歌词页。 */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchDownX = event.getX();
                touchDownY = event.getY();
                touchDownAt = SystemClock.uptimeMillis();
                return true;
            case MotionEvent.ACTION_UP:
                if (touchDownY >= 0f) {
                    float dy = event.getY() - touchDownY;
                    float dx = event.getX() - touchDownX;
                    long now = SystemClock.uptimeMillis();
                    if (Math.hypot(dx, dy) < getWidth() * 0.16f && now - touchDownAt < 400) {
                        // 双击：暂停 / 继续。单击不动作，避免误触。
                        if (lastTapAt > 0 && now - lastTapAt < 280
                                && Math.abs(lastTapX - event.getX()) < 24
                                && Math.abs(lastTapY - event.getY()) < 24) {
                            lastTapAt = 0;
                            performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                            if (onTogglePlay != null) onTogglePlay.run();
                        } else {
                            lastTapAt = now;
                            lastTapX = event.getX();
                            lastTapY = event.getY();
                        }
                        touchDownY = -1f;
                        touchDownX = -1f;
                        return true;
                    }
                    lastTapAt = 0;
                    if (Math.abs(dx) > getWidth() * 0.25f && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                        Runnable action = dx < 0f ? onSkipPrevious : onSkipNext;
                        if (action != null) action.run();
                        touchDownY = -1f;
                        touchDownX = -1f;
                        return true;
                    }
                    if (Math.abs(dy) > Math.abs(dx) && Math.abs(dy) > getHeight() * 0.10f) {
                        if (dy < 0f) {
                            if (metricPage < metricPages - 1) {
                                metricPage++;
                                performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                                invalidate();
                            }
                        } else if (metricPage > 0) {
                            metricPage--;
                            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                            invalidate();
                        } else if (onSwitchToLyrics != null) {
                            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                            onSwitchToLyrics.run();
                        }
                    }
                }
                touchDownY = -1f;
                touchDownX = -1f;
                return true;
            case MotionEvent.ACTION_CANCEL:
                touchDownY = -1f;
                touchDownX = -1f;
                return true;
            default:
                return true;
        }
    }

    /** 竖条小屏（126×294 一类）：按真实像素竖排，不再缩放到 600×500 虚拟画布。 */
    private void drawCompact(Canvas canvas) {
        RearChargeCompactLayout.Spec spec = compactSpec();
        List<RearChargeCompactLayout.Item> items = RearChargeCompactLayout.build(getWidth(), getHeight(), spec);
        metricPages = spec.pages;
        // 环形电量画在内容下面：进度绕屏幕外圈走一圈，不和百分比/功率抢位置。
        if (spec.ringLevel) drawCompactRing(canvas, spec.levelRatio, spec.levelColor, spec.inkFaint);
        for (RearChargeCompactLayout.Item item : items) {
            switch (item.type) {
                case RearChargeCompactLayout.TEXT: drawCompactText(canvas, item); break;
                case RearChargeCompactLayout.RECT:
                    paint.setShader(null);
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(item.color);
                    if (item.radius > 0) {
                        canvas.drawRoundRect(new RectF(item.x, item.y, item.x + item.w, item.y + item.h),
                                item.radius, item.radius, paint);
                    } else {
                        canvas.drawRect(item.x, item.y, item.x + item.w, item.y + item.h, paint);
                    }
                    break;
                case RearChargeCompactLayout.CURVE: drawCompactCurve(canvas, item); break;
                default: break;
            }
        }
    }

    /** 绕屏一圈的电量进度：圆角矩形描边，已充电量按周长比例点亮。 */
    private void drawCompactRing(Canvas canvas, float ratio, int levelColor, int trackColor) {
        float min = Math.min(getWidth(), getHeight());
        float stroke = Math.max(3f, min * 0.036f);
        float inset = stroke * 0.5f + Math.max(1.5f, min * 0.012f);
        RectF frame = new RectF(inset, inset, getWidth() - inset, getHeight() - inset);
        float radius = Math.max(stroke, min * 0.14f);
        Path path = new Path();
        path.addRoundRect(frame, radius, radius, Path.Direction.CW);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(trackColor);
        canvas.drawPath(path, paint);
        if (ratio <= 0f) return;
        PathMeasure measure = new PathMeasure(path, false);
        float length = measure.getLength();
        if (length <= 0f) return;
        Path lit = new Path();
        measure.getSegment(0f, Math.max(stroke, length * Math.min(1f, ratio)), lit, true);
        paint.setColor(levelColor);
        canvas.drawPath(lit, paint);
    }

    private RearChargeCompactLayout.Spec compactSpec() {
        RearChargeCompactLayout.Spec spec = new RearChargeCompactLayout.Spec();
        spec.textScale = textScale;
        spec.ink = ink;
        spec.inkSoft = ColorUtils.setAlphaComponent(ink, 170);
        spec.inkFaint = ColorUtils.setAlphaComponent(ink, 40);
        spec.powerColor = color("powerColor");
        spec.levelColor = color("levelColor");
        spec.detailColor = color("detailColor");
        spec.chartColor = color("chartColor");
        boolean light = ColorUtils.calculateLuminance(color("background")) > .18;
        spec.warning = light ? Color.rgb(156, 78, 0) : Color.rgb(255, 184, 108);
        boolean hot = ChargingService.temperatureAlertActive();
        spec.hot = hot;
        spec.showStatus = on("showStatus");
        // 三个版式在 1.1 寸竖条屏上原来都画同一套；现在按版式分开：
        // 大字速读只留百分比+功率，环形电量把进度条改成绕屏一圈。
        String layout = String.valueOf(profile.get("layout"));
        spec.bigRead = "classic".equals(layout);
        spec.ringLevel = "ring".equals(layout);
        spec.stateText = hot ? getResources().getString(R.string.panel_temperature_alert)
                : label("panel_state_" + (data == null ? "unknown" : data.state));

        List<String> fields = RearChargeSettings.visibleMetrics(profile);
        spec.showPower = fields.contains("power");        // 1.1 寸竖条屏宽度只有 126px，小数位会把功率大字挤小；
        // 10W 以上只留整数（12.5W -> 13W），字高能再大 30% 以上。
        double watts = data == null ? Double.NaN
                : RearChargeReadings.magnitude(data.displayWatts(averageSeconds())) * multiplier();
        spec.powerValue = Double.isFinite(watts) && Math.abs(watts) >= 10
                ? format(watts, "", 0) : format(watts, "", 1);
        spec.powerUnit = " W";
        spec.showLevel = fields.contains("level");
        spec.levelText = metric("level");
        spec.levelRatio = data == null || data.level < 0 ? -1f : data.level / 100f;

        int temperatureColor = hot ? spec.warning : color("temperatureColor");
        for (String name : fields) {
            if (name.equals("power") || name.equals("level")) continue;
            spec.metrics.add(new RearChargeCompactLayout.Metric(
                    // 小屏用短标签（温度/已充/预计…）：中文原标签“系统预计充满”宽过整条屏，
                    // 会被宽度自适应压回小字号，字号设置就完全看不出来。
                    compactLabel(name),
                    metric(name),
                    name.equals("temperature") ? temperatureColor : spec.detailColor));
        }

        spec.showChart = on("showChart");
        if (spec.showChart) {
            for (RearChargeChart.Point point : chartFrame.points) {
                spec.curve.add(new float[]{point.x, point.y, point.connect ? 1f : 0f});
            }
        }
        spec.page = metricPage;
        // 充满时的大字页：竖排“已充满” + 电量，其余内容全部隐藏（设置里可关）。
        spec.fullMode = !Boolean.FALSE.equals(profile.get("showFull"));
        spec.full = data != null && ("full".equals(data.state)
                // 部分充电器到 100% 仍报 charging，不会给 status=FULL，补一层兜底。
                || (data.level >= 100 && "charging".equals(data.state)));
        spec.fullText = label("panel_state_full");
        spec.fullValue = spec.levelText;
        return spec;
    }

    private void drawCompactText(Canvas canvas, RearChargeCompactLayout.Item item) {
        if (item.text == null || item.text.isEmpty()) return;
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(item.color);
        paint.setTypeface(item.bold ? Typeface.create("sans-serif-medium", Typeface.NORMAL)
                : Typeface.create("sans-serif", Typeface.NORMAL));
        paint.setTextSize(item.size);
        Paint.FontMetrics fm = paint.getFontMetrics();
        float measured = paint.measureText(item.text);
        float ratio = Math.min(1f, Math.min(item.w / Math.max(1f, measured),
                item.h / Math.max(1f, fm.descent - fm.ascent)));
        if (ratio < 1f) {
            paint.setTextSize(item.size * ratio);
            measured = paint.measureText(item.text);
            fm = paint.getFontMetrics();
        }
        float x = item.right ? item.x + item.w - measured
                : item.centered ? item.x + (item.w - measured) / 2f
                : item.x;
        canvas.drawText(item.text, x, item.y + (item.h - (fm.descent + fm.ascent)) / 2f, paint);
    }

    private void drawCompactCurve(Canvas canvas, RearChargeCompactLayout.Item item) {
        if (item.points == null || item.points.isEmpty()) return;
        Path line = new Path();
        float lastX = item.x, lastY = item.y + item.h;
        boolean started = false;
        for (float[] point : item.points) {
            float x = item.x + point[0] * item.w;
            float y = item.y + item.h - point[1] * item.h;
            if (point[2] == 0f) line.moveTo(x, y); else line.lineTo(x, y);
            started = true; lastX = x; lastY = y;
        }
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.5f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(item.color);
        canvas.drawPath(line, paint);
        if (started && chartFrame.latestFresh) {
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(lastX, lastY, 2.2f, paint);
        }
    }

    private void drawChart(Canvas canvas, boolean ring) {
        if (chartFrame.points.isEmpty()) return;
        float left = ring ? 207 : 26, width = 574 - left, top = 146, bottom = 246;
        Path line = new Path(), fill = new Path();
        float lastX = left, lastY = bottom;
        boolean started = false;
        for (RearChargeChart.Point point : chartFrame.points) {
            float x = left + point.x * width, y = bottom - point.y * (bottom - top);
            if (!point.connect) {
                if (started) { fill.lineTo(lastX, bottom); fill.close(); }
                line.moveTo(x, y);
                fill.moveTo(x, bottom); fill.lineTo(x, y);
            } else { line.lineTo(x, y); fill.lineTo(x, y); }
            started = true; lastX = x; lastY = y;
        }
        fill.lineTo(lastX, bottom); fill.close();
        int chartColor = color("chartColor");
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(chartColor);
        paint.setShader(new LinearGradient(0, top, 0, bottom,
                ColorUtils.setAlphaComponent(chartColor, 55), ColorUtils.setAlphaComponent(chartColor, 0), Shader.TileMode.CLAMP));
        canvas.drawPath(fill, paint);
        paint.setShader(null);
        paint.setColor(ColorUtils.setAlphaComponent(chartColor, 205));
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2.5f);
        paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(line, paint);
        if (chartFrame.latestFresh) {
            paint.setStyle(Paint.Style.FILL); paint.setColor(chartColor);
            canvas.drawCircle(lastX, lastY, 3.5f, paint);
        }
    }
}

