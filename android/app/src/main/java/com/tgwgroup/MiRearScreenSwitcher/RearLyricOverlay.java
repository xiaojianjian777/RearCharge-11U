package com.tgwgroup.MiRearScreenSwitcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowManager;

/**
 * 副屏歌词页的悬浮窗壳子，逻辑与 {@link RearChargeOverlay} 一致：
 * Activity 会被官方背屏 UI 抢占，只有 display 2 上的 overlay 能稳定常驻。
 */
final class RearLyricOverlay {
    private static final String TAG = "RearLyricOverlay";

    private final Context service;
    private final SharedPreferences panelPreferences;
    private final SharedPreferences lyricPreferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener paletteListener =
            (preferences, key) -> applyPalette();
    /** 设置里改「歌词页方向」要立即生效，不用等重建窗口。 */
    private final SharedPreferences.OnSharedPreferenceChangeListener flipListener =
            (preferences, key) -> { if ("lyric_flip".equals(key)) applyFlip(); };
    /** 改「歌词高亮色」也要立即生效。 */
    private final SharedPreferences.OnSharedPreferenceChangeListener litColorListener =
            (preferences, key) -> { if ("lyric_lit_color".equals(key)) applyLitColor(); };
    private WindowManager windowManager;
    private RearLyricPanelView view;
    private Bitmap artwork;
    private int displayId = -1;

    RearLyricOverlay(Context service) {
        this.service = service;
        this.panelPreferences = service.getSharedPreferences(RearChargeSettings.PREFERENCES, Context.MODE_PRIVATE);
        this.lyricPreferences = service.getSharedPreferences("mrss_settings", Context.MODE_PRIVATE);
    }

    static boolean permitted(Context context) {
        try {
            return Settings.canDrawOverlays(context);
        } catch (Exception error) {
            return false;
        }
    }

    boolean showing() { return view != null; }

    int displayId() { return displayId; }

    synchronized boolean show() {
        if (view != null) return true;
        if (!permitted(service)) {
            Log.w(TAG, "overlay permission missing");
            return false;
        }
        DisplayManager manager = (DisplayManager) service.getSystemService(Context.DISPLAY_SERVICE);
        int rear = RearDisplay.resolve(service);
        Display display = manager == null ? null : manager.getDisplay(rear);
        if (display == null) {
            Log.w(TAG, "rear display " + rear + " unavailable");
            return false;
        }
        Context displayContext = service.createDisplayContext(display);
        WindowManager wm = (WindowManager) displayContext.getSystemService(Context.WINDOW_SERVICE);
        if (wm == null) return false;

        RearLyricPanelView panel = new RearLyricPanelView(displayContext, null);
        // 歌词页往上滑 → 交还充电页；左右滑切歌；双击暂停/继续。
        panel.setOnSwipeBack(RearLyricService::hidePage);
        panel.setOnSkipPrevious(RearLyricService::skipPrevious);
        panel.setOnSkipNext(RearLyricService::skipNext);
        panel.setOnTogglePlay(RearLyricService::togglePlayPause);
        panel.setFlip(lyricPreferences.getInt("lyric_flip", 180));
        applyPalette(panel);
        applyLitColor(panel);
        applyArtwork(panel);
        panelPreferences.registerOnSharedPreferenceChangeListener(paletteListener);
        lyricPreferences.registerOnSharedPreferenceChangeListener(flipListener);
        lyricPreferences.registerOnSharedPreferenceChangeListener(litColorListener);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.setTitle("RearLyricPanel");
        params.alpha = 1f;
        try {
            wm.addView(panel, params);
        } catch (Exception error) {
            Log.w(TAG, "add lyric overlay on display " + rear + " failed", error);
            return false;
        }
        view = panel;
        windowManager = wm;
        displayId = rear;
        Log.i(TAG, "Lyric overlay shown on display " + rear);
        return true;
    }

    /** 专辑封面背景：窗口晚建时也要补上已有的封面。 */
    void setArtwork(Bitmap bitmap) {
        artwork = bitmap;
        RearLyricPanelView panel = view;
        if (panel != null) applyArtwork(panel);
    }

    private void applyArtwork(RearLyricPanelView panel) {
        panel.setArtwork(artwork);
    }

    void setContent(String title, String artist, String previous, String current, String next,
                    float progress, float lineProgress, long sungMs, long[] charTimes,
                    String positionText, String durationText, String hint) {
        RearLyricPanelView panel = view;
        if (panel == null) return;
        panel.setContent(title, artist, previous, current, next, progress, lineProgress, sungMs, charTimes,
                positionText, durationText, hint);
    }

    private void applyPalette() {
        RearLyricPanelView panel = view;
        if (panel != null) applyPalette(panel);
    }

    private void applyFlip() {
        RearLyricPanelView panel = view;
        if (panel != null) panel.setFlip(lyricPreferences.getInt("lyric_flip", 180));
    }

    private void applyLitColor() {
        RearLyricPanelView panel = view;
        if (panel != null) applyLitColor(panel);
    }

    private void applyLitColor(RearLyricPanelView panel) {
        panel.setLyricLitColor(lyricPreferences.getString("lyric_lit_color", ""));
    }

    private void applyPalette(RearLyricPanelView panel) {
        java.util.Map<String, Object> profile = RearChargeSettings.profile(
                RearChargeSettings.fromStored(panelPreferences.getAll()));
        panel.setPalette(String.valueOf(profile.get("background")), String.valueOf(profile.get("powerColor")),
                String.valueOf(profile.get("levelColor")), String.valueOf(profile.get("textSize")));
    }

    synchronized void hide() {
        panelPreferences.unregisterOnSharedPreferenceChangeListener(paletteListener);
        lyricPreferences.unregisterOnSharedPreferenceChangeListener(flipListener);
        lyricPreferences.unregisterOnSharedPreferenceChangeListener(litColorListener);
        RearLyricPanelView panel = view;
        WindowManager wm = windowManager;
        view = null;
        windowManager = null;
        displayId = -1;
        if (panel != null && wm != null) {
            try {
                wm.removeViewImmediate(panel);
                Log.i(TAG, "Lyric overlay hidden");
            } catch (Exception error) {
                Log.w(TAG, "remove lyric overlay failed", error);
            }
        }
    }
}
