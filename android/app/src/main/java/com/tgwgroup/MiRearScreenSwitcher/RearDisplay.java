package com.tgwgroup.MiRearScreenSwitcher;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 后置副屏的逻辑 displayId。
 *
 * <p>15/17 Pro 一代的背屏是 display 1；小米 11 Ultra（M2102K1C，126×294）在 HyperOS 2 上是 display 2。
 * 原实现到处写死 1，会把充电页投到主屏、唤醒主屏、或永远认为背屏不可见。这里统一动态解析，
 * 解析失败时退回 1，保持对老机型的行为。</p>
 */
final class RearDisplay {
    private static final String TAG = "RearDisplay";
    private static final Pattern VIEWPORT = Pattern.compile("DisplayViewport\\{[^}]*\\}");
    private static final Pattern ID = Pattern.compile("\\bdisplayId=(\\d+)");
    private static final Pattern WIDTH = Pattern.compile("\\bdeviceWidth=(\\d+)");
    private static final Pattern HEIGHT = Pattern.compile("\\bdeviceHeight=(\\d+)");

    private static volatile int cached = -1;

    private RearDisplay() {}

    /** 已解析的副屏 id；没有解析过时返回 1（老机型默认）。 */
    static int id() {
        return cached > 0 ? cached : 1;
    }

    /** 解析过才算可用，供需要区分“未知”的调用方使用。 */
    static boolean known() {
        return cached > 0;
    }

    static void remember(int id) {
        if (id > 0) {
            cached = id;
            Log.i(TAG, "rear display id = " + id);
        }
    }

    /** 从 `dumpsys display` 的 mViewports 里挑面积最小的那块副屏（主屏 display 0 不算）。 */
    static int fromViewports(String dump) {
        if (dump == null || dump.isEmpty()) return -1;
        Matcher viewports = VIEWPORT.matcher(dump);
        int best = -1, bestArea = Integer.MAX_VALUE;
        while (viewports.find()) {
            String viewport = viewports.group();
            Matcher id = ID.matcher(viewport);
            Matcher width = WIDTH.matcher(viewport);
            Matcher height = HEIGHT.matcher(viewport);
            if (!id.find() || !width.find() || !height.find()) continue;
            int logicalId = Integer.parseInt(id.group(1));
            if (logicalId == Display.DEFAULT_DISPLAY) continue;
            int area = Integer.parseInt(width.group(1)) * Integer.parseInt(height.group(1));
            if (area > 0 && area < bestArea) {
                bestArea = area;
                best = logicalId;
            }
        }
        return best;
    }

    /** 通过 DisplayManager 现场解析：排除主屏，取面积最小的那块。 */
    static int resolve(Context context) {
        if (cached > 0) return cached;
        if (context == null) return -1;
        try {
            DisplayManager manager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            if (manager == null) return -1;
            int best = -1, bestArea = Integer.MAX_VALUE;
            for (Display display : manager.getDisplays()) {
                if (display == null || display.getDisplayId() == Display.DEFAULT_DISPLAY) continue;
                DisplayMetrics metrics = new DisplayMetrics();
                display.getRealMetrics(metrics);
                int area = metrics.widthPixels * metrics.heightPixels;
                if (metrics.widthPixels > 0 && metrics.heightPixels > 0 && area < bestArea) {
                    bestArea = area;
                    best = display.getDisplayId();
                }
            }
            remember(best);
            return best;
        } catch (Exception e) {
            Log.w(TAG, "display resolve failed", e);
            return -1;
        }
    }

    static boolean isRear(int displayId, Context context) {
        int rear = resolve(context);
        return rear > 0 ? displayId == rear : displayId == 1;
    }
}
