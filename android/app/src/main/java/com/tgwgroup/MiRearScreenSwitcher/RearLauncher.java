package com.tgwgroup.MiRearScreenSwitcher;

/**
 * 官方背屏桌面的包名各代 ROM 不统一：17 系列用 com.xiaomi.subscreencenter，
 * 11 Ultra(M2102K1C / HyperOS 2) 用 com.xiaomi.misubscreenui。
 * 所有“官方背屏桌面”判断都要走这里，避免再写死单一包名。
 * 安装情况与入口组件的解析放在 TaskService 里（走 shell，不依赖 Context）。
 */
final class RearLauncher {
    private static final String[] PACKAGES = {
            "com.xiaomi.misubscreenui", "com.xiaomi.subscreencenter" };

    private RearLauncher() { }

    static String[] packages() { return PACKAGES.clone(); }

    /** 进程名形如 "com.xiaomi.misubscreenui:15297"，也接受纯包名。 */
    static boolean matches(String processName) {
        if (processName == null || processName.isEmpty()) return false;
        int colon = processName.indexOf(':');
        String packageName = colon < 0 ? processName : processName.substring(0, colon);
        for (String candidate : PACKAGES) {
            if (candidate.equals(packageName)) return true;
        }
        return false;
    }
}
