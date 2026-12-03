package com.tgwgroup.MiRearScreenSwitcher;

import java.util.ArrayList;
import java.util.List;

/**
 * 竖条副屏（小米 11 Ultra 1.1"/126×294）的紧凑排版。
 *
 * <p>原项目按 17 Pro 的 904×572 横向背屏设计，绘制在固定的 600×500 虚拟画布上；
 * 小屏上整块内容被缩到宽度的 1/5，实际不可读。这里改为按真实像素竖排：
 * 状态 · 电量 · 功率大字 · 逐行指标 · 底部曲线。</p>
 *
 * <p>纯几何计算，不依赖 Android，便于离线测试与预览渲染。</p>
 */
public final class RearChargeCompactLayout {

    public static final int TEXT = 0;
    public static final int RECT = 1;
    public static final int CURVE = 2;

    public static final class Item {
        public final int type;
        public final float x, y, w, h;
        public final String text;
        public final float size;
        public final int color;
        public final boolean bold, right, centered;
        public final float radius, ratio;
        public final List<float[]> points;

        private Item(int type, float x, float y, float w, float h, String text, float size,
                     int color, boolean bold, boolean right, boolean centered, float radius, float ratio,
                     List<float[]> points) {
            this.type = type; this.x = x; this.y = y; this.w = w; this.h = h;
            this.text = text; this.size = size; this.color = color;
            this.bold = bold; this.right = right; this.centered = centered;
            this.radius = radius; this.ratio = ratio; this.points = points;
        }

        static Item text(float x, float y, float w, float h, String text, float size, int color, boolean bold) {
            return new Item(TEXT, x, y, w, h, text, size, color, bold, false, false, 0f, 0f, null);
        }

        static Item textRight(float x, float y, float w, float h, String text, float size, int color, boolean bold) {
            return new Item(TEXT, x, y, w, h, text, size, color, bold, true, false, 0f, 0f, null);
        }

        static Item textCenter(float x, float y, float w, float h, String text, float size, int color, boolean bold) {
            return new Item(TEXT, x, y, w, h, text, size, color, bold, false, true, 0f, 0f, null);
        }

        static Item rect(float x, float y, float w, float h, float radius, int color, float ratio) {
            return new Item(RECT, x, y, w, h, null, 0f, color, false, false, false, radius, ratio, null);
        }

        static Item curve(float x, float y, float w, float h, int color, List<float[]> points) {
            return new Item(CURVE, x, y, w, h, null, 0f, color, false, false, false, 0f, 0f, points);
        }
    }

    /** 由调用方填好的绘制参数。 */
    public static final class Spec {
        public boolean showStatus, showLevel, showPower, showChart, hot;
        public String stateText = "";
        public String levelText = "—";
        public float levelRatio = -1f;
        public String powerValue = "—";
        public String powerUnit = "W";
        public final List<Metric> metrics = new ArrayList<>();
        public final List<float[]> curve = new ArrayList<>();
        /** 指标分页：小屏一屏只能放 3 行，其余指标翻页显示。 */
        public int page = 0;
        /** 当前一屏能放几页指标（供手势判断是否需要翻页）。 */
        public int pages = 1;
        /** 充满后只显示竖排“已充满”+ 电量，其余内容隐藏。 */
        public boolean fullMode, full;
        /** 大字速读：只留电量百分比和功率，字尽量大，状态/指标/曲线都不画。 */
        public boolean bigRead;
        /** 环形电量：进度条改成绕屏幕一圈的描边进度。 */
        public boolean ringLevel;
        public String fullText = "", fullValue = "100%";
        public float textScale = 1f;
        public int ink = 0xFFF8F8F2, inkSoft = 0x59F8F8F2, inkFaint = 0x23F8F8F2;
        public int powerColor = 0xFFBD93F9, levelColor = 0xFF50FA7B, detailColor = 0xFFF8F8F2;
        public int chartColor = 0xFF8BE9FD;
        public int warning = 0xFFFFB86C;
    }

    public static final class Metric {
        public final String label, value;
        public final int color;

        public Metric(String label, String value, int color) {
            this.label = label; this.value = value; this.color = color;
        }
    }

    private RearChargeCompactLayout() {}

    public static boolean isCompact(int width, int height) {
        return Math.min(width, height) < 260;
    }

    public static List<Item> build(int width, int height, Spec spec) {
        List<Item> out = new ArrayList<>();
        if (width <= 0 || height <= 0) return out;

        float pad = clamp(width * 0.045f, 3f, 9f);
        // 环形电量时描边贴在四周，内容要往里让一截，否则百分比和指标会压到环上。
        if (spec.ringLevel) pad = Math.max(pad, clamp(Math.min(width, height) * 0.085f, 8f, 14f));
        float gap = clamp(height * 0.012f, 2f, 6f);
        float innerW = width - pad * 2f;
        float cursor = pad;
        float bottom = height - pad;
        float scale = spec.textScale <= 0 ? 1f : spec.textScale;

        // 0. 充满页：竖排大字“已充满” + 电量，其余全部不画
        if (spec.fullMode && spec.full) {
            String text = spec.fullText == null || spec.fullText.isEmpty() ? "已充满" : spec.fullText;
            float available = height - pad * 2f;
            float charH = clamp(height * 0.200f, 30f, 90f) * scale;
            float valueH = clamp(height * 0.280f, 50f, 120f) * scale;
            // 字号档位调大、或英文 “Full” 是 4 个字母时，按剩余高度整体等比缩回，避免出界。
            float need = charH * text.length() + gap * 3f + valueH;
            if (need > available) {
                float k = (available - gap * 3f) / (charH * text.length() + valueH);
                charH *= k;
                valueH *= k;
            }
            float charsTotal = charH * text.length();
            float block = charsTotal + gap * 3f + valueH;
            float top = Math.max(pad, (height - block) / 2f);
            for (int i = 0; i < text.length(); i++) {
                out.add(Item.textCenter(pad, top + i * charH, innerW, charH,
                        text.substring(i, i + 1), charH * 0.94f, spec.ink, true));
            }
            out.add(Item.textCenter(pad, top + charsTotal + gap * 3f, innerW, valueH,
                    spec.fullValue, valueH * 0.94f, spec.levelColor, true));
            return out;
        }

        // 0b. 大字速读：状态小字 + 电量百分比 + 功率，指标/曲线/进度条都不画。
        if (spec.bigRead) {
            float levelH = clamp(height * 0.285f, 46f, 130f) * scale;
            float powerH = clamp(height * 0.215f, 34f, 96f) * scale;
            float stateH = clamp(height * 0.062f, 11f, 20f) * scale;
            float block = stateH + gap * 2f + levelH + gap * 3f + powerH;
            float top = Math.max(pad + gap, (height - block) / 2f);
            out.add(Item.textCenter(pad, top, innerW, stateH,
                    spec.stateText, stateH * 0.90f, spec.ink, false));
            float levelTop = top + stateH + gap * 2f;
            out.add(Item.textCenter(pad, levelTop, innerW, levelH,
                    spec.levelText, levelH * 0.92f, spec.levelColor, true));
            String power = spec.powerValue + (spec.powerUnit == null ? "" : spec.powerUnit);
            out.add(Item.textCenter(pad, levelTop + levelH + gap * 3f, innerW, powerH,
                    power, powerH * 0.92f, spec.powerColor, true));
            return out;
        }

        // 1. 状态行：圆点 + 状态文字
        if (spec.showStatus || spec.hot) {
            float rowH = clamp(height * 0.070f, 12f, 24f) * scale;
            float dot = rowH * 0.42f;
            if (cursor + rowH <= bottom) {
                int statusColor = spec.hot ? spec.warning : spec.levelColor;
                out.add(Item.rect(pad, cursor + (rowH - dot) / 2f, dot, dot, dot / 2f, statusColor, 1f));
                // 指标不止一屏时，右上角留出翻页圆点的位置，长状态词才不会压到点上。
                float hintW = spec.metrics.size() > 3 ? Math.max(2.2f, rowH * 0.26f) * 6f : 0f;
                out.add(Item.text(pad + dot + gap, cursor, innerW - dot - gap - hintW, rowH,
                        spec.stateText, rowH * 0.92f, spec.hot ? spec.warning : spec.ink, false));
                cursor += rowH + gap;
            }
        }

        // 2. 电量：大号百分比 + 进度条
        if (spec.showLevel) {
            float rowH = clamp(height * 0.144f, 28f, 52f) * scale;
            if (cursor + rowH <= bottom) {
                float barH = clamp(rowH * 0.13f, 3f, 5f);
                out.add(Item.text(pad, cursor, innerW, rowH - barH - 2f,
                        spec.levelText, (rowH - barH) * 0.92f, spec.levelColor, true));
                // 环形电量：进度绕屏幕一圈，百分比下面就不再画条。
                if (!spec.ringLevel) {
                    float barY = cursor + rowH - barH;
                    out.add(Item.rect(pad, barY, innerW, barH, barH / 2f, spec.inkFaint, 1f));
                    if (spec.levelRatio >= 0f) {
                        float fill = Math.max(barH, innerW * Math.min(1f, spec.levelRatio));
                        out.add(Item.rect(pad, barY, fill, barH, barH / 2f, spec.levelColor, 1f));
                    }
                }
                cursor += rowH + gap;
            }
        }

        // 3. 功率大字：数值 + 单位
        if (spec.showPower) {
            float rowH = clamp(height * 0.300f, 48f, 112f) * scale;
            if (cursor + rowH <= bottom) {
                float size = rowH * 0.96f;
                float valueW = innerW * 0.84f;
                // 单位紧贴数字右侧：窄屏会放大数字后贴边，横屏时也不至于飘到另一端。
                float used = Math.min(valueW, estimateWidth(spec.powerValue, size) + gap);
                out.add(Item.text(pad, cursor, valueW, rowH, spec.powerValue, size, spec.powerColor, true));
                out.add(Item.text(pad + used, cursor + rowH * 0.54f, innerW - used, rowH * 0.46f,
                        spec.powerUnit, rowH * 0.30f, spec.powerColor, false));
                cursor += rowH + gap;
            }
        }

        // 4. 指标行：标签左、数值右；一屏放不下的其余指标分页，滑动背屏翻页
        int pages = 1;
        int page = 0;
        if (!spec.metrics.isEmpty()) {
            float rowH = clamp(height * 0.086f, 17f, 30f) * scale;
            float chartReserve = spec.showChart ? clamp(height * 0.10f, 18f, 46f) + gap : 0f;
            int rows = Math.max(1, (int) ((bottom - chartReserve - cursor) / rowH));
            int total = spec.metrics.size();
            pages = (total + rows - 1) / rows;
            spec.pages = pages;
            page = pages <= 1 ? 0 : Math.floorMod(spec.page, pages);
            int from = page * rows;
            int to = Math.min(total, from + rows);
            for (int i = from; i < to; i++) {
                Metric metric = spec.metrics.get(i);
                if (cursor + rowH > bottom - chartReserve) break;
                // 标签占到 58%，长标签（如“系统预计充满”）才不会顶到右边数值。
                float labelW = innerW * 0.58f;
                out.add(Item.text(pad, cursor, labelW - 2f, rowH, metric.label, rowH * 0.62f, spec.inkSoft, false));
                out.add(Item.textRight(pad + labelW, cursor, innerW - labelW, rowH,
                        metric.value, rowH * 0.80f, metric.color, true));
                cursor += rowH;
            }
            cursor += gap;
        }

        // 4b. 翻页圆点：贴右上角，当前页实心、其余淡色
        if (pages > 1) {
            float dotRow = clamp(height * 0.070f, 12f, 24f) * scale;
            float d = Math.max(2.2f, dotRow * 0.26f);
            float dotGap = d * 1.5f;
            float width0 = pages * d + (pages - 1) * dotGap;
            float x = pad + innerW - width0;
            float cy = pad + dotRow / 2f;
            for (int i = 0; i < pages; i++) {
                out.add(Item.rect(x + i * (d + dotGap), cy - d / 2f, d, d, d / 2f,
                        i == page ? spec.levelColor : spec.inkSoft, 1f));
            }
        }

        // 5. 底部两分钟曲线
        if (spec.showChart && !spec.curve.isEmpty() && bottom - cursor > 14f) {
            out.add(Item.curve(pad, cursor, innerW, bottom - cursor - gap, spec.chartColor, spec.curve));
        }
        return out;
    }

    /** 粗略字宽估算：数字 0.56em，点号/空格 0.28em，用于把单位贴到数字右侧。 */
    private static float estimateWidth(String text, float size) {
        if (text == null) return 0f;
        float em = 0f;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            em += (c == '.' || c == ',' || c == ' ') ? 0.28f : 0.56f;
        }
        return em * size;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
