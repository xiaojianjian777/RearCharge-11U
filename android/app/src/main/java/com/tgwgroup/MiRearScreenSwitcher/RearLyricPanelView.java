package com.tgwgroup.MiRearScreenSwitcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.core.graphics.ColorUtils;

/**
 * 小米 11 Ultra 副屏（126×294）上的歌词页：歌名 · 歌手 · 三行歌词（当前句加亮）· 进度条 · 时间。
 *
 * <p>沿用充电页的取色与字号档位，但排版按竖条屏重新算：屏幕上只有 126px 宽，
 * 长歌词必须按宽度自适应缩小，宁可小一点也不能出界。</p>
 */
final class RearLyricPanelView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int background = 0xFF0A0B10;
    private int ink = 0xFFF8F8F2;
    private int accent = 0xFFBD93F9;
    private int levelColor = 0xFF50FA7B;
    /** 歌词已唱部分的自定义颜色（0 表示跟随进度条颜色）。 */
    private int litOverride = 0;
    private float textScale = 1f;
    private Bitmap artwork;
    private Bitmap artworkBlur;

    private String title = "";
    private String artist = "";
    private String previous = "";
    private String current = "";
    private String next = "";
    private String hint = "";
    private float progress = -1f;
    private String positionText = "";
    private String durationText = "";

    /** 副屏竖条转横向画：歌名歌手在左，歌词在右，进度贴底。 */
    private static final boolean LANDSCAPE = true;
    /** 横向之后再整体翻 180°（0°/180° 由设置里的「歌词页方向」决定）。 */
    private int flip = 180;

    private Runnable onSwipeBack;
    private Runnable onSkipNext;
    private Runnable onSkipPrevious;
    private Runnable onTogglePlay;
    private float downX = -1f;
    private float downY = -1f;
    private long downAt;
    private long lastTapAt;
    private float lastTapX, lastTapY;

    /** 在歌词页往上滑：交回充电页（同一块副屏，两块内容轮流用）。 */
    void setOnSwipeBack(Runnable action) { onSwipeBack = action; }
    /** 左滑上一首 / 右滑下一首 / 双击暂停或继续。 */
    void setOnSkipPrevious(Runnable action) { onSkipPrevious = action; }
    void setOnSkipNext(Runnable action) { onSkipNext = action; }
    void setOnTogglePlay(Runnable action) { onTogglePlay = action; }

    /** 0 或 180：影响绘制朝向，也影响手势方向的换算。 */
    void setFlip(int degrees) {
        int normalized = degrees == 0 ? 0 : 180;
        if (flip == normalized) return;
        flip = normalized;
        invalidate();
    }

    RearLyricPanelView(Context context, AttributeSet attributes) {
        super(context, attributes);
        setBackgroundColor(background);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                downAt = SystemClock.uptimeMillis();
                return true;
            case MotionEvent.ACTION_UP: {
                float rawX = event.getX() - downX;
                float rawY = event.getY() - downY;
                long now = SystemClock.uptimeMillis();
                long held = now - downAt;
                downX = -1f;
                downY = -1f;
                // 手势按副屏的物理方向判断（不用画布旋转）：手指左右划=切歌，往上划=交还充电页。
                // 画布只是把内容转 90°/180° 显示，手是横着划还是竖着划跟朝向无关。
                float logicalW = Math.max(getWidth(), getHeight());
                float logicalH = Math.min(getWidth(), getHeight());
                float dx = rawX;
                float dy = rawY;
                float travel = (float) Math.hypot(dx, dy);
                if (travel < logicalW * 0.05f && held < 400) {
                    // 双击：上一拍也是轻点在附近，且间隔够短。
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
                    return true;
                }
                lastTapAt = 0;
                if (Math.abs(dx) > Math.max(40f, logicalW * 0.13f) && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                    // dx < 0 = 往左 → 上一首。
                    performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                    Runnable action = dx < 0 ? onSkipPrevious : onSkipNext;
                    if (action != null) action.run();
                    return true;
                }
                if (dy < 0 && Math.abs(dy) > logicalH * 0.22f && Math.abs(dy) > Math.abs(dx) * 1.6f) {
                    performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                    if (onSwipeBack != null) onSwipeBack.run();
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                downX = -1f;
                downY = -1f;
                return true;
            default:
                return true;
        }
    }

    /** 专辑封面：存图并提前做一张极小的缩略图，绘制时放大会自带柔和模糊。 */
    void setArtwork(Bitmap bitmap) {
        artwork = bitmap;
        artworkBlur = null;
        if (bitmap != null) {
            try {
                artworkBlur = Bitmap.createScaledBitmap(bitmap, 16, 38, true);
            } catch (Exception ignored) {
                artworkBlur = null;
            }
        }
        invalidate();
    }

    void setPalette(String background, String accent, String level, String textSize) {
        try { this.background = Color.parseColor(background); } catch (Exception ignored) { }
        try { this.accent = Color.parseColor(accent); } catch (Exception ignored) { }
        try { this.levelColor = Color.parseColor(level); } catch (Exception ignored) { }
        textScale = "large".equals(textSize) ? 1.15f : "small".equals(textSize) ? 0.85f : 1f;
        ink = ColorUtils.calculateLuminance(this.background) > .18 ? Color.rgb(25, 26, 33) : Color.rgb(248, 248, 242);
        setBackgroundColor(this.background);
        invalidate();
    }

    /** 当前句已经唱到的位置（0–1），用来做 KTV 式逐字点亮；小于 0 表示这段歌词没有逐句时间轴。 */
    private float lineProgress = -1f;
    /** 当前句的逐字时间（绝对毫秒）；有它就不用按字数估，直接对真人演唱。 */
    private long[] charTimes;
    /** 已经播放到的时间，用来和 charTimes 比。 */
    private long sungMs;

    void setContent(String title, String artist, String previous, String current, String next,
                    float progress, float lineProgress, long sungMs, long[] charTimes,
                    String positionText, String durationText, String hint) {
        this.title = clean(title);
        this.artist = clean(artist);
        this.previous = clean(previous);
        this.current = clean(current);
        this.next = clean(next);
        this.progress = progress;
        this.lineProgress = lineProgress;
        this.sungMs = sungMs;
        this.charTimes = charTimes;
        this.positionText = clean(positionText);
        this.durationText = clean(durationText);
        this.hint = clean(hint);
        setContentDescription(this.title + " " + this.artist + " " + this.current);
        invalidate();
    }

    private static String clean(String value) {
        return value == null ? "" : value.trim();
    }

    private void drawText(Canvas canvas, String text, float x, float y, float width, float height,
                          float size, int color, boolean bold, boolean center) {
        if (text == null || text.isEmpty()) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(color);
        paint.setTypeface(bold ? Typeface.create("sans-serif-medium", Typeface.NORMAL)
                : Typeface.create("sans-serif", Typeface.NORMAL));
        paint.setTextSize(size * textScale);
        float measured = paint.measureText(text);
        Paint.FontMetrics metrics = paint.getFontMetrics();
        float ratio = Math.min(1f, Math.min(width / Math.max(1f, measured),
                height / Math.max(1f, metrics.descent - metrics.ascent)));
        paint.setTextSize(paint.getTextSize() * ratio);
        metrics = paint.getFontMetrics();
        float drawX = x + (center ? (width - paint.measureText(text)) / 2f : 0f);
        canvas.drawText(text, drawX, y + (height - metrics.descent - metrics.ascent) / 2f, paint);
    }

    /** 当前句太长时折成两行：先找中点附近的空格/标点断句，再各自自适应宽度。 */
    private static String[] wrap(String text) {
        if (text.isEmpty()) return new String[]{"", ""};
        int limit = 12;
        if (text.length() <= limit) return new String[]{text, ""};
        int mid = text.length() / 2;
        int best = mid;
        for (int offset = 0; offset < text.length() / 2; offset++) {
            int left = mid - offset, right = mid + offset;
            if (left > 0 && isBreak(text.charAt(left - 1))) { best = left; break; }
            if (right < text.length() && isBreak(text.charAt(right - 1))) { best = right; break; }
        }
        return new String[]{text.substring(0, best), text.substring(best)};
    }

    private static boolean isBreak(char c) {
        return c == ' ' || c == '，' || c == '。' || c == '、' || c == ',' || c == '.' || c == '！' || c == '？';
    }

    /**
     * 统一字号：所有歌词句都用同一个基准字号（只由歌词区高度决定），
     * 只有特别长的句子放不下两行时才整体缩一点。
     * 以前每句各自缩放到刚好铺满，短句字巨大、长句字很小，换句时字号乱跳。
     */
    private float uniformLyricSize(String text, float width, float height) {
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setShader(null);
        float size = height * 0.42f * textScale;
        float band = height / 2f;
        for (int attempt = 0; attempt < 8; attempt++) {
            paint.setTextSize(size);
            Paint.FontMetrics metrics = paint.getFontMetrics();
            // 两行排版时每行只有半高，字形高度超过 94% 就会和另一行叠字，先按真实字体度量压下来。
            if (metrics.descent - metrics.ascent > band * 0.94f || !fitsTwoRows(text, width)) {
                size *= 0.9f;
                continue;
            }
            return size;
        }
        return size;
    }

    /** 按当前字号测一遍：这句话能否在两行内排下（逐字量宽，中文按字断行）。 */
    private boolean fitsTwoRows(String text, float width) {
        if (text.isEmpty()) return true;
        float lineWidth = 0f;
        int rows = 1;
        for (int i = 0; i < text.length(); i++) {
            float advance = paint.measureText(text, i, i + 1);
            if (lineWidth > 0 && lineWidth + advance > width) {
                rows++;
                if (rows > 2) return false;
                lineWidth = 0f;
                if (" ，。、,.!！?？".indexOf(text.charAt(i)) >= 0) continue;
            }
            lineWidth += advance;
        }
        return rows <= 2;
    }

    /** 按实际字宽折行，最多两行；优先在标点或空格处断开。 */
    private String[] wrapToWidth(String text, float width, float size) {
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setTextSize(size);
        if (text.isEmpty() || paint.measureText(text) <= width) return new String[]{text, ""};
        int split = 1;
        for (int i = 1; i <= text.length(); i++) {
            if (paint.measureText(text, 0, i) > width) { split = Math.max(1, i - 1); break; }
            split = i;
        }
        if (split >= text.length()) return new String[]{text, ""};
        for (int i = Math.max(1, split - 3); i <= Math.min(split, text.length() - 1); i++) {
            if (isBreak(text.charAt(i - 1))) { split = i; break; }
        }
        return new String[]{text.substring(0, split), text.substring(split)};
    }

    /**
     * 画当前句。fraction ≥ 0 时按「唱到第几个字」切分：没唱到的用暗色，唱过的用亮色。
     * 高亮宽度按逐字时间连续增长，正在唱的那个字用 alpha 渐入，不会整字一下跳亮。
     */
    private void drawLyricLines(Canvas canvas, String[] lines, float x, float y, float width, float height,
                                int dimColor, int litColor, float fraction, float size) {
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setTextSize(size);
        paint.setColor(dimColor);
        boolean two = lines[1] != null && !lines[1].isEmpty();
        Paint.FontMetrics metrics = paint.getFontMetrics();
        int total = lines[0].length() + (two ? lines[1].length() : 0);
        float litChars = fraction < 0f
                ? -1f
                : (charTimes != null && charTimes.length == total
                ? litFractionByTimes(charTimes, sungMs) : litFractionByWeight(lines, two, fraction));
        int consumed = 0;
        float band = height / (two ? 2f : 1f);
        for (int index = 0; index < (two ? 2 : 1); index++) {
            String line = lines[index];
            if (line.isEmpty()) { consumed += 0; continue; }
            float bandTop = y + band * index;
            float drawY = bandTop + (band - metrics.descent - metrics.ascent) / 2f;
            float drawX = x + (width - paint.measureText(line)) / 2f;
            paint.setAlpha(255);
            paint.setColor(dimColor);
            canvas.drawText(line, drawX, drawY, paint);
            float sung = litChars <= 0f ? 0f : Math.min(line.length(), litChars - consumed);
            if (sung > 0f) {
                int full = Math.min(line.length(), (int) Math.floor(sung));
                float partial = Math.max(0f, Math.min(1f, sung - full));
                paint.setColor(litColor);
                if (full > 0) canvas.drawText(line.substring(0, full), drawX, drawY, paint);
                if (partial > 0.01f && full < line.length()) {
                    // 当前这个字按演唱进度淡入，形成过渡，而不是整字瞬亮
                    paint.setAlpha((int) (255 * partial));
                    canvas.drawText(line.substring(full, full + 1),
                            drawX + paint.measureText(line, 0, full), drawY, paint);
                    paint.setAlpha(255);
                }
            }
            consumed += line.length();
        }
    }

    /** 每个字占多少“演唱时间”。空格不占时间、标点只占一点点，真字占 1—— */
    private static float charWeight(char c) {
        if (c == ' ' || c == '\u3000' || c == '\t') return 0f;
        if ("，。、,.!！?？；;：:…—-～~「」『』《》()（）\"'“”‘’".indexOf(c) >= 0) return 0.25f;
        return 1f;
    }

    /** 有逐字时间时：每个字从自己的起始时间开始点亮，按 (当前字时长) 连续推进，跨行继续。 */
    private static float litFractionByTimes(long[] times, long sungMs) {
        float lit = 0f;
        for (int i = 0; i < times.length; i++) {
            long start = times[i];
            long end = i + 1 < times.length ? times[i + 1] : start + 320L;
            if (end <= start) {
                // 零时长的字（空格/同步时间戳重复）不占时间，到点就算唱完。
                if (sungMs >= start) { lit += 1f; continue; }
                break;
            }
            if (sungMs >= end) { lit += 1f; continue; }
            if (sungMs <= start) break;
            lit += (sungMs - start) * 1f / (end - start);
            break;
        }
        return lit;
    }

    /** 没有逐字时间时的回退：按字重把整句进度换算成“已唱到第几个字（可带小数）”。 */
    private static float litFractionByWeight(String[] lines, boolean two, float fraction) {
        float total = 0f;
        for (int row = 0; row < (two ? 2 : 1); row++) {
            String line = lines[row];
            for (int i = 0; i < line.length(); i++) total += charWeight(line.charAt(i));
        }
        if (total <= 0f) return 0f;
        float target = total * Math.min(1f, Math.max(0f, fraction));
        float acc = 0f, lit = 0f;
        for (int row = 0; row < (two ? 2 : 1); row++) {
            String line = lines[row];
            for (int i = 0; i < line.length(); i++) {
                float weight = charWeight(line.charAt(i));
                if (weight <= 0f) { lit += 1f; continue; }
                if (acc + weight <= target) { acc += weight; lit += 1f; }
                else { lit += Math.max(0f, (target - acc) / weight); return lit; }
            }
        }
        return lit;
    }


    private int lyricDim(boolean placeholder) {
        if (placeholder) return ColorUtils.setAlphaComponent(ink, 110);
        return lineProgress < 0f ? ink : ColorUtils.setAlphaComponent(ink, 130);
    }

    /** 唱过的部分用进度条同色（KTV 那种“已唱亮色”）；设置里选了颜色就优先用那个。 */
    private int lyricLit(boolean placeholder) {
        if (placeholder || lineProgress < 0f) return lyricDim(placeholder);
        return litOverride != 0 ? litOverride : levelColor;
    }

    /** 自定义高亮色：传 #RRGGBB；空或非法值表示恢复跟随进度条颜色。 */
    void setLyricLitColor(String hex) {
        int parsed = 0;
        if (hex != null && hex.trim().length() == 7 && hex.trim().charAt(0) == '#') {
            try {
                parsed = Color.parseColor(hex.trim()) | 0xFF000000;
            } catch (Exception ignored) {
                parsed = 0;
            }
        }
        if (litOverride == parsed) return;
        litOverride = parsed;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() <= 0 || getHeight() <= 0) return;
        if (LANDSCAPE) {
            drawLandscape(canvas);
            return;
        }
        float width = getWidth(), height = getHeight();
        float pad = Math.max(4f, width * 0.05f);

        // 1. 歌名 / 歌手：歌名占主要视觉，字号按屏高约 9.5% 起，过长自动缩到可用宽度。
        float titleH = height * 0.095f;
        drawText(canvas, title.isEmpty() ? "背屏歌词" : title, pad, pad, width - pad * 2f, titleH,
                titleH * 0.96f, ink, true, false);
        float artistY = pad + titleH * 0.94f;
        drawText(canvas, artist, pad, artistY, width - pad * 2f, titleH * 0.66f,
                titleH * 0.58f, ColorUtils.setAlphaComponent(ink, 140), false, false);

        // 2. 歌词区：上一句 / 当前句（两行）/ 下一句
        float lyricTop = artistY + titleH * 1.25f;
        float barH = Math.max(3f, height * 0.016f);
        float timeH = height * 0.055f;
        float lyricBottom = height - pad - barH - timeH - pad * 2f;
        float block = Math.max(1f, lyricBottom - lyricTop);
        float prevH = block * 0.10f, gap = block * 0.04f, nextH = block * 0.10f;
        float currentH = block * 0.52f;
        float groupTop = lyricTop + (block - (prevH + gap + currentH + gap + nextH)) / 2f;

        drawText(canvas, previous, pad, groupTop, width - pad * 2f, prevH,
                prevH * 0.82f, ColorUtils.setAlphaComponent(ink, 90), false, true);

        float currentTop = groupTop + prevH + gap;
        boolean placeholder = current.isEmpty();
        String text = placeholder ? (hint.isEmpty() ? "暂无歌词" : hint) : current;
        float lyricSize = uniformLyricSize(text, width - pad * 2f, currentH);
        String[] lines = wrapToWidth(text, width - pad * 2f, lyricSize);
        drawLyricLines(canvas, lines, pad, currentTop, width - pad * 2f, currentH,
                lyricDim(placeholder), lyricLit(placeholder), placeholder ? -1f : lineProgress, lyricSize);

        float nextTop = currentTop + currentH + gap;
        drawText(canvas, next, pad, nextTop, width - pad * 2f, nextH,
                nextH * 0.82f, ColorUtils.setAlphaComponent(ink, 90), false, true);

        // 3. 进度条 + 时间
        float barY = height - pad - timeH - barH - pad * 0.6f;
        float barW = width - pad * 2f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ColorUtils.setAlphaComponent(ink, 40));
        canvas.drawRoundRect(pad, barY, pad + barW, barY + barH, barH / 2f, barH / 2f, paint);
        if (progress > 0f) {
            paint.setColor(levelColor);
            float fill = Math.max(barH, barW * Math.min(1f, progress));
            canvas.drawRoundRect(pad, barY, pad + fill, barY + barH, barH / 2f, barH / 2f, paint);
        }
        float timeY = height - pad - timeH;
        drawText(canvas, positionText, pad, timeY, barW * 0.55f, timeH, timeH * 0.7f,
                ColorUtils.setAlphaComponent(ink, 170), false, false);
        drawText(canvas, durationText.isEmpty() ? "" : "/ " + durationText, pad + barW * 0.45f, timeY,
                barW * 0.55f, timeH, timeH * 0.7f, ColorUtils.setAlphaComponent(ink, 110), false, true);
    }

    /** 横向版：竖条 126×294 转 90° 后按 294×126 排版，再按 LANDSCAPE_FLIP 决定朝向。 */
    private void drawLandscape(Canvas canvas) {
        float screenW = getWidth(), screenH = getHeight();
        float lw = screenH, lh = screenW;
        canvas.save();
        if (artworkBlur != null && !artworkBlur.isRecycled()) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setAlpha(255);
            paint.setFilterBitmap(true);
            canvas.drawBitmap(artworkBlur, null, new Rect(0, 0, getWidth(), getHeight()), paint);
            paint.setFilterBitmap(false);
        }
        canvas.rotate(flip, screenW / 2f, screenH / 2f);
        canvas.translate(screenW, 0f);
        canvas.rotate(90f);

        // 封面压暗：上深下更深，保证白字始终压在暗底上。
        if (artworkBlur != null && !artworkBlur.isRecycled()) {
            paint.setShader(new LinearGradient(0, 0, 0, lh,
                    ColorUtils.setAlphaComponent(0x000000, 150),
                    ColorUtils.setAlphaComponent(0x000000, 215), Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, lw, lh, paint);
            paint.setShader(null);
        }

        float pad = Math.max(3f, lh * 0.055f);
        float timeH = lh * 0.105f;
        float barH = Math.max(3f, lh * 0.030f);
        float contentBottom = lh - pad - timeH - barH - pad * 0.3f;

        float leftW = lw * 0.33f;
        drawText(canvas, title.isEmpty() ? "背屏歌词" : title, pad, pad, leftW, lh * 0.36f,
                lh * 0.30f, ink, true, false);
        drawText(canvas, artist, pad, pad + lh * 0.36f, leftW, lh * 0.16f,
                lh * 0.13f, ColorUtils.setAlphaComponent(ink, 140), false, false);

        float rightX = pad + leftW + pad * 0.5f;
        float rightW = lw - rightX - pad;
        // 上一句不再显示，把那一行的高度整块让给当前句，字号跟着变大。
        float nextH = lh * 0.13f, gap = lh * 0.025f;
        float currentH = Math.max(1f, contentBottom - pad - nextH - gap);
        float currentTop = pad;

        boolean placeholder = current.isEmpty();
        String text = placeholder ? (hint.isEmpty() ? "暂无歌词" : hint) : current;
        float lyricSize = uniformLyricSize(text, rightW, currentH);
        String[] lines = wrapToWidth(text, rightW, lyricSize);
        drawLyricLines(canvas, lines, rightX, currentTop, rightW, currentH,
                lyricDim(placeholder), lyricLit(placeholder), placeholder ? -1f : lineProgress, lyricSize);

        drawText(canvas, next, rightX, currentTop + currentH + gap, rightW, nextH, nextH * 0.80f,
                ColorUtils.setAlphaComponent(ink, 90), false, true);

        float barY = lh - pad - timeH - barH - pad * 0.3f;
        float barW = lw - pad * 2f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ColorUtils.setAlphaComponent(ink, 40));
        canvas.drawRoundRect(pad, barY, pad + barW, barY + barH, barH / 2f, barH / 2f, paint);
        if (progress > 0f) {
            paint.setColor(levelColor);
            float fill = Math.max(barH, barW * Math.min(1f, progress));
            canvas.drawRoundRect(pad, barY, pad + fill, barY + barH, barH / 2f, barH / 2f, paint);
        }
        float timeY = lh - pad - timeH;
        drawText(canvas, positionText, pad, timeY, barW * 0.55f, timeH, timeH * 0.75f,
                ColorUtils.setAlphaComponent(ink, 170), false, false);
        drawText(canvas, durationText.isEmpty() ? "" : "/ " + durationText, pad + barW * 0.45f, timeY,
                barW * 0.55f, timeH, timeH * 0.75f, ColorUtils.setAlphaComponent(ink, 110), false, true);
        canvas.restore();
    }
}
