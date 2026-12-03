package com.tgwgroup.MiRearScreenSwitcher;

import android.content.Context;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * 小米 11 Ultra：把充电面板直接画在副屏上的悬浮窗实现。
 *
 * 为什么不继续用 Activity：HyperOS 在副屏上对第三方 Activity 有强策略，
 * 页面刚 resume 就会被系统拉起的官方背屏 UI 顶掉（或息屏时被判不可见），
 * 表现为 10~40ms 内 onPause/onStop 循环。悬浮窗不属于 Activity 栈，
 * 层级在 Activity 之上，因此官方背屏 UI 无论怎么拉起都盖不到它。
 */
final class RearChargeOverlay {
    private static final String TAG = "RearChargeOverlay";

    private final Context service;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private RearChargePanelView view;
    private int displayId = -1;
    private android.content.SharedPreferences panelPreferences;
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener settingsListener =
            (preferences, key) -> applySettings();

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (view != null) view.setSnapshot(ChargingService.chargeSnapshot());
            handler.postDelayed(this, 1000);
        }
    };

    RearChargeOverlay(Context service) {
        this.service = service;
    }

    /** 需要“显示在其他应用上层”权限。 */
    static boolean permitted(Context context) {
        try {
            return Settings.canDrawOverlays(context);
        } catch (Exception error) {
            return false;
        }
    }

    boolean showing() { return view != null; }

    boolean visible() {
        RearChargePanelView panel = view;
        return panel != null && panel.isShown() && panel.getWindowVisibility() == View.VISIBLE;
    }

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

        RearChargePanelView panel = new RearChargePanelView(displayContext, null);
        // 充电页上继续下滑 → 切到同一块副屏的歌词页。
        panel.setOnSwitchToLyrics(() -> RearLyricService.showPage(service));
        // 左右滑切歌、双击暂停/继续，和歌词页保持同一套手势。
        panel.setOnSkipPrevious(RearLyricService::skipPrevious);
        panel.setOnSkipNext(RearLyricService::skipNext);
        panel.setOnTogglePlay(RearLyricService::togglePlayPause);
        panelPreferences = service.getSharedPreferences(RearChargeSettings.PREFERENCES, Context.MODE_PRIVATE);
        panelPreferences.registerOnSharedPreferenceChangeListener(settingsListener);
        panel.setProfile(profile());

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.setTitle("RearChargePanel");
        // 副屏上没有窗口叠层，不需要透明度；保持 1.0 让白字不发灰。
        params.alpha = 1f;
        try {
            wm.addView(panel, params);
        } catch (Exception error) {
            Log.w(TAG, "add overlay on display " + rear + " failed", error);
            return false;
        }
        view = panel;
        windowManager = wm;
        displayId = rear;
        panel.setSnapshot(ChargingService.chargeSnapshot());
        handler.postDelayed(tick, 1000);
        Log.i(TAG, "Overlay shown on display " + rear);
        // 充电窗新加进来会盖到歌词窗上面，歌词页正开着就重新提一层。
        RearLyricService.onChargingOverlayShown();
        return true;
    }

    /** App 里「充电页」各项设置（配色/字号/指标开关）在这里生效。 */
    private java.util.Map<String, Object> profile() {
        android.content.SharedPreferences prefs = panelPreferences;
        java.util.Map<String, ?> stored = prefs == null
                ? java.util.Collections.<String, Object>emptyMap() : prefs.getAll();
        return RearChargeSettings.profile(RearChargeSettings.fromStored(stored));
    }

    private void applySettings() {
        RearChargePanelView panel = view;
        if (panel == null) return;
        java.util.Map<String, Object> resolved = profile();
        Log.d(TAG, "panel settings applied layout=" + resolved.get("layout")
                + " textSize=" + resolved.get("textSize"));
        panel.setProfile(resolved);
    }

    synchronized void hide() {
        handler.removeCallbacks(tick);
        if (panelPreferences != null) {
            panelPreferences.unregisterOnSharedPreferenceChangeListener(settingsListener);
            panelPreferences = null;
        }
        RearChargePanelView panel = view;
        WindowManager wm = windowManager;
        view = null;
        windowManager = null;
        displayId = -1;
        if (panel != null && wm != null) removeWithRetry(wm, panel, 0);
    }

    /**
     * 拔电时副屏可能刚熄屏/显示正在切换，removeViewImmediate 会抛异常。
     * 一旦抛异常旧窗口就留在副屏上，看起来就是“拔了线还在显示充电中”，
     * 所以这里带几次退避重试，直到真的摘掉。
     */
    private void removeWithRetry(WindowManager wm, RearChargePanelView panel, int attempt) {
        try {
            wm.removeViewImmediate(panel);
            Log.i(TAG, "Overlay hidden");
        } catch (Exception error) {
            Log.w(TAG, "remove overlay failed attempt=" + attempt, error);
            if (attempt < 4) {
                handler.postDelayed(() -> removeWithRetry(wm, panel, attempt + 1), 300L * (attempt + 1));
            } else {
                Log.e(TAG, "remove overlay gave up, window may stay on rear display");
            }
        }
    }
}
