/* Rear Charge, derived from MRSS by AntiOblivionis, GPL-3.0. */
package com.tgwgroup.MiRearScreenSwitcher;

import android.Manifest;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import io.flutter.embedding.android.FlutterActivity;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.plugin.common.MethodChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import rikka.shizuku.Shizuku;

public class MainActivity extends FlutterActivity {
    private MethodChannel channel;
    private final Shizuku.OnBinderReceivedListener received = this::permissionChanged;
    private final Shizuku.OnBinderDeadListener dead = this::permissionChanged;
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> permissionChanged();
    private boolean authorized() {
        try { return Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED; }
        catch (RuntimeException e) { return false; }
    }
    private void permissionChanged() {
        runOnUiThread(() -> { if (channel != null) channel.invokeMethod("onShizukuPermissionChanged", authorized()); });
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Shizuku.addBinderReceivedListenerSticky(received);
        Shizuku.addBinderDeadListener(dead);
        Shizuku.addRequestPermissionResultListener(permission);
        // Removed MRSS utility services must not survive a configuration restored from an older release.
        getSharedPreferences("mrss_settings", MODE_PRIVATE).edit()
                .putBoolean("always_wakeup_enabled", false).putBoolean("notification_service_enabled", false).apply();
        stopService(new Intent(this, AlwaysWakeUpService.class));
        stopService(new Intent(this, NotificationService.class));
        stopService(new Intent(this, RearScreenKeeperService.class));
        // 歌词开关是常驻设置：进程被杀/重装后回到应用时把它接回来，否则用户会以为开关失效。
        if (getSharedPreferences("mrss_settings", MODE_PRIVATE).getBoolean("lyric_rear_enabled", true)) {
            try { ContextCompat.startForegroundService(this, new Intent(this, RearLyricService.class)); }
            catch (RuntimeException error) { android.util.Log.w("MainActivity", "restart lyric service failed", error); }
        }
    }
    @Override public void onDestroy() {
        Shizuku.removeBinderReceivedListener(received);
        Shizuku.removeBinderDeadListener(dead);
        Shizuku.removeRequestPermissionResultListener(permission);
        if (channel != null) channel.setMethodCallHandler(null);
        channel = null;
        super.onDestroy();
    }
    @Override public void configureFlutterEngine(FlutterEngine engine) {
        super.configureFlutterEngine(engine);
        channel = new MethodChannel(engine.getDartExecutor().getBinaryMessenger(), "com.display.switcher/task");
        channel.setMethodCallHandler((call, result) -> {
            try {
                SharedPreferences prefs = getSharedPreferences("mrss_settings", MODE_PRIVATE);
                switch (call.method) {
                    case "checkShizuku": result.success(authorized()); break;
                    case "requestShizukuPermission":
                        if (!Shizuku.pingBinder()) throw new IllegalStateException("Start Shizuku first");
                        if (!authorized()) Shizuku.requestPermission(0); else permissionChanged();
                        result.success(null); break;
                    case "requestNotificationPermission":
                        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001);
                        result.success(null); break;
                    case "getChargingControls": {
                        boolean legacy = getSharedPreferences("FlutterSharedPreferences", MODE_PRIVATE).getBoolean("flutter.charging_animation_enabled", true);
                        result.success(Map.of("enabled", prefs.getBoolean("charging_animation_enabled", legacy), "alwaysOn", prefs.getBoolean("charging_always_on_enabled", true)));
                        break;
                    }
                    case "getTemperatureSettings":
                        result.success(Map.of("enabled", prefs.getBoolean("temperature_alert_enabled", true),
                                "threshold", prefs.getFloat("temperature_alert_threshold", 45),
                                "notificationsAllowed", TemperatureNotifications.allowed(this))); break;
                    case "setTemperatureSettings": {
                        Object enabled = call.argument("enabled"), threshold = call.argument("threshold");
                        if (!(enabled instanceof Boolean) || !(threshold instanceof Number)
                                || !TemperatureAlert.validThreshold(((Number) threshold).doubleValue()))
                            throw new IllegalArgumentException("Invalid temperature reminder setting");
                        boolean changed = prefs.getBoolean("temperature_alert_enabled", true) != (Boolean) enabled
                                || prefs.getFloat("temperature_alert_threshold", 45) != ((Number) threshold).floatValue();
                        prefs.edit().putBoolean("temperature_alert_enabled", (Boolean) enabled)
                                .putFloat("temperature_alert_threshold", ((Number) threshold).floatValue()).apply();
                        if (changed) ChargingService.resetTemperatureAlert();
                        result.success(true); break;
                    }
                    case "testTemperatureNotification": result.success(TemperatureNotifications.post(this, 0, true)); break;
                    case "openTemperatureNotificationSettings":
                        TemperatureNotifications.createChannel(this);
                        startActivity(new Intent(android.os.Build.VERSION.SDK_INT >= 26 ? android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS : android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(android.os.Build.VERSION.SDK_INT >= 26 ? null : android.net.Uri.parse("package:" + getPackageName()))
                                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName())
                                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, TemperatureNotifications.CHANNEL));
                        result.success(null); break;
                    case "toggleChargingService": {
                        boolean enabled = Boolean.TRUE.equals(call.argument("enabled"));
                        Intent service = new Intent(this, ChargingService.class);
                        boolean previous = prefs.getBoolean("charging_animation_enabled", true);
                        prefs.edit().putBoolean("charging_animation_enabled", enabled).apply();
                        // The switch controls rear visibility, not the battery-monitoring session.
                        try { ContextCompat.startForegroundService(this, service); }
                        catch (RuntimeException error) {
                            prefs.edit().putBoolean("charging_animation_enabled", previous).apply();
                            throw error;
                        }
                        result.success(true); break;
                    }
                    case "setChargingAlwaysOnEnabled": {
                        boolean enabled = Boolean.TRUE.equals(call.argument("enabled"));
                        prefs.edit().putBoolean("charging_always_on_enabled", enabled).apply();
                        sendBroadcast(new Intent("com.tgwgroup.MiRearScreenSwitcher.RELOAD_CHARGING_SETTINGS").setPackage(getPackageName()));
                        result.success(true); break;
                    }
                    case "getLyricRear":
                        result.success(Map.of("enabled", prefs.getBoolean("lyric_rear_enabled", true),
                                "notificationAccess", RearLyricService.notificationAccessGranted(this),
                                "running", RearLyricService.running(),
                                "flip", prefs.getInt("lyric_flip", 180),
                                "litColor", prefs.getString("lyric_lit_color", ""))); break;
                    case "setLyricLitColor": {
                        String color = call.argument("color");
                        String clean = color == null ? "" : color.trim().toUpperCase();
                        if (!clean.isEmpty() && !clean.matches("#[0-9A-F]{6}")) {
                            result.error("bad_color", "颜色需为 #RRGGBB", null); break;
                        }
                        prefs.edit().putString("lyric_lit_color", clean).apply();
                        RearLyricService.requestRefresh();
                        result.success(true); break;
                    }
                    case "setLyricFlip": {
                        int degrees = call.argument("degrees") == null ? 180 : ((Number) call.argument("degrees")).intValue();
                        int flip = degrees == 0 ? 0 : 180;
                        prefs.edit().putInt("lyric_flip", flip).apply();
                        RearLyricService.requestRefresh();
                        result.success(true); break;
                    }
                    case "setLyricRearEnabled": {
                        boolean enabled = Boolean.TRUE.equals(call.argument("enabled"));
                        prefs.edit().putBoolean("lyric_rear_enabled", enabled).apply();
                        if (enabled) {
                            try { ContextCompat.startForegroundService(this, new Intent(this, RearLyricService.class)); }
                            catch (RuntimeException error) { prefs.edit().putBoolean("lyric_rear_enabled", false).apply(); throw error; }
                        } else {
                            stopService(new Intent(this, RearLyricService.class));
                        }
                        RearLyricService.requestRefresh();
                        result.success(true); break;
                    }
                    case "grantLyricNotificationAccess": {
                        // 通知使用权归系统设置管；能用 Shizuku 就直接开，省掉用户点来点去。
                        ITaskService service = ChargingService.getTaskService();
                        boolean granted = false;
                        if (service != null) {
                            try {
                                String component = getPackageName() + "/" + RearLyricListener.class.getName();
                                service.executeShellCommand("cmd notification allow_listener " + component);
                                granted = RearLyricService.notificationAccessGranted(this);
                            } catch (Exception error) {
                                android.util.Log.w("MainActivity", "allow_listener via Shizuku failed", error);
                            }
                        }
                        if (!granted) {
                            startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        }
                        RearLyricService.onListenerChanged();
                        result.success(granted); break;
                    }

                    case "getChargePanelSettings":
                        result.success(RearChargeSettings.fromStored(getSharedPreferences(RearChargeSettings.PREFERENCES, MODE_PRIVATE).getAll())); break;
                    case "setChargePanelSettings": {
                        Map<String, Object> values = RearChargeSettings.validate(call.arguments);
                        SharedPreferences.Editor editor = getSharedPreferences(RearChargeSettings.PREFERENCES, MODE_PRIVATE).edit();
                        for (Map.Entry<String, Object> entry : values.entrySet()) {
                            if (entry.getValue() instanceof Boolean) editor.putBoolean(entry.getKey(), (Boolean) entry.getValue());
                            else editor.putString(entry.getKey(), (String) entry.getValue());
                        }
                        editor.apply(); result.success(true); break;
                    }
                    case "getBatteryDashboard": result.success(dashboard()); break;
                    case "openExternalUrl": {
                        // 关于弹窗里的项目地址：只允许 https，交给系统浏览器打开。
                        Object raw = call.argument("url");
                        String url = raw instanceof String ? (String) raw : null;
                        if (url == null || !url.startsWith("https://")) {
                            result.success(false);
                            break;
                        }
                        Intent view = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
                        view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(view);
                        result.success(true);
                        break;
                    }
                    default: result.notImplemented();
                }
            } catch (Exception error) { result.error("CHARGE_ERROR", error.getMessage(), null); }
        });
    }

    private static Double finite(double n) { return Double.isFinite(n) ? n : null; }
    private Map<String, Object> dashboard() {
        Map<String, Object> values = new LinkedHashMap<>();
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = -1, millivolts = 0, status = 1;
        double temperature = Double.NaN;
        boolean connected = false;
        if (battery != null) {
            level = RearChargeReadings.percent(battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1));
            millivolts = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, 1);
            temperature = RearChargeReadings.celsius(battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE));
            connected = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        }
        long current = Long.MIN_VALUE;
        try { current = ((BatteryManager) getSystemService(BATTERY_SERVICE)).getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW); }
        catch (RuntimeException ignored) { }
        Map<String, Object> profile = RearChargeSettings.profile(RearChargeSettings.fromStored(getSharedPreferences(RearChargeSettings.PREFERENCES, MODE_PRIVATE).getAll()));
        double multiplier = Double.parseDouble((String) profile.get("powerMultiplier"));
        int average = profile.get("smoothing").equals("5s") ? 5 : profile.get("smoothing").equals("3s") ? 3 : 0;
        RearChargeSession.Snapshot session = connected ? ChargingService.chargeSnapshot() : null;
        double power = session == null ? RearChargeReadings.watts(millivolts, current) : session.displayWatts(average);
        values.put("watts", finite(RearChargeReadings.magnitude(power) * multiplier));
        values.put("amps", current == Long.MIN_VALUE ? null : finite(Math.abs(current / 1000000.0)));
        values.put("volts", millivolts <= 0 ? null : millivolts / 1000.0);
        values.put("temperature", finite(temperature)); values.put("level", level);
        values.put("temperatureAlert", connected && ChargingService.temperatureAlertActive());
        values.put("connected", connected);
        // 未插电时一律不算“充电中”：HyperOS 拔电后 battery status 偶尔会滞后在 2，
        // 直接按 status 判断会出现“已经拔线还显示充电中”。
        String state;
        if (!connected) {
            state = "discharging";
        } else if (status == 2) {
            state = "charging";
        } else if (status == 5) {
            state = "full";
        } else if (status == 4) {
            state = "paused";
        } else {
            state = status == 3 ? "discharging" : "unknown";
        }
        values.put("state", state);
        values.put("peak", session == null ? null : finite(session.peak * multiplier));
        values.put("elapsedMs", session == null ? null : session.elapsedMs);
        values.put("etaSource", session == null ? "unavailable" : session.etaSource);
        values.put("etaReason", session == null ? "service_unavailable" : session.etaReason);
        values.put("etaMs", session == null || session.etaMs < 0 ? null : session.etaMs);
        // 背屏曲线用的同一套归一化点（120s 窗口 + 原生纵轴范围），设置页预览直接复用，
        // 不再自己按采样点重算，两边曲线才会逐点一致。
        List<Object> chart = new ArrayList<>();
        if (session != null) {
            RearChargeChart.Frame frame = new RearChargeChart().update(session, multiplier);
            for (RearChargeChart.Point point : frame.points) {
                chart.add(Arrays.asList((double) point.x, (double) point.y, point.connect ? 1.0 : 0.0));
            }
        }
        values.put("chart", chart);
        return values;
    }
}
