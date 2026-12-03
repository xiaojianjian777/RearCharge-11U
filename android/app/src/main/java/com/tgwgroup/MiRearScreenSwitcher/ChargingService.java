/*
 * Author: AntiOblivionis
 * QQ: 319641317
 * Github: https://github.com/GoldenglowSusie/
 * Bilibili: 罗德岛T0驭械术师澄闪
 * 
 * Chief Tester: 汐木泽
 * 
 * Co-developed with AI assistants:
 * - Cursor
 * - Claude-4.5-Sonnet
 * - GPT-5
 * - Gemini-2.5-Pro
 */

package com.tgwgroup.MiRearScreenSwitcher;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.os.IBinder;
import android.os.Handler;
import android.util.Log;

import rikka.shizuku.Shizuku;

/**
 * 充电状态监听服务
 * 监听电源连接事件，插电后在背屏显示充电电量动画
 */
public class ChargingService extends Service {
    private volatile boolean destroyed;
    private volatile boolean chargingConnected;
    private final RearChargeSession chargeSession = new RearChargeSession();
    private long lastEstimateAt;
    private long connectionGeneration;
    private boolean telemetryInFlight;
    private final java.util.concurrent.ExecutorService telemetryWorker = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final RearChargeLaunchWindow launchWindow = new RearChargeLaunchWindow();
    private static final int HEAL_LIMIT = 30;
    private int recoveryHeals;
    private RearChargeOverlay rearOverlay;
    private boolean overlayFallback;

    /** 副屏悬浮窗模式（小米 11 Ultra 默认开）：绕开副屏 Activity 被官方 UI 抢占的问题。 */
    private boolean rearOverlayMode() {
        if (overlayFallback) return false;
        if (!RearChargeOverlay.permitted(this)) return false;
        return prefs.getBoolean("charging_rear_overlay_enabled", true);
    }

    private static final String REAR_TIMEOUT_BACKUP_KEY = "rear_timeout_backup";
    private static final String REAR_TIMEOUT_DEFAULT = "15000";
    private static final long REAR_TIMEOUT_ALWAYS_ON = 2147483647L;

    /**
     * 备份值必须是真实原值。若读到“常亮值”本身（上次异常退出/数据被清导致备份缺失），
     * 说明不能拿它当原值，一律退回默认 15s，否则拔电后副屏会永不熄屏、看起来像一直在充电。
     */
    private static String sanitizeRearTimeout(String value) {
        if (value == null) return REAR_TIMEOUT_DEFAULT;
        String trimmed = value.trim();
        if (trimmed.isEmpty() || "null".equalsIgnoreCase(trimmed)) return REAR_TIMEOUT_DEFAULT;
        try {
            long parsed = Long.parseLong(trimmed);
            if (parsed <= 0 || parsed >= REAR_TIMEOUT_ALWAYS_ON - 1) return REAR_TIMEOUT_DEFAULT;
            return Long.toString(parsed);
        } catch (NumberFormatException ignored) {
            return REAR_TIMEOUT_DEFAULT;
        }
    }

    /**
     * 小米 11 Ultra 副屏有自己的熄屏超时（system.subscreen_display_time，默认 15s）。
     * 充电时常亮需要把它调大，拔电时还原用户原值。
     */
    private void applyRearAlwaysOn(boolean enable) {
        final ITaskService service = taskService;
        if (service == null) return;
        RearAnimationManager.LAUNCHES.execute(() -> {
            try {
                if (enable) {
                    if (!prefs.contains(REAR_TIMEOUT_BACKUP_KEY)) {
                        String current = service.executeShellCommandWithResult("settings get system subscreen_display_time");
                        prefs.edit().putString(REAR_TIMEOUT_BACKUP_KEY, sanitizeRearTimeout(current)).apply();
                    }
                    service.executeShellCommand("settings put system subscreen_display_time " + REAR_TIMEOUT_ALWAYS_ON);
                    service.wakeDisplay(RearDisplay.resolve(ChargingService.this));
                    Log.i(TAG, "Rear display kept awake while charging");
                } else {
                    String saved = prefs.getString(REAR_TIMEOUT_BACKUP_KEY, null);
                    if (saved == null) return;
                    String restore = sanitizeRearTimeout(saved);
                    service.executeShellCommand("settings put system subscreen_display_time " + restore);
                    prefs.edit().remove(REAR_TIMEOUT_BACKUP_KEY).apply();
                    Log.i(TAG, "Rear display timeout restored to " + restore);
                }
            } catch (Exception error) {
                Log.w(TAG, "Rear always-on adjust failed", error);
            }
        });
    }

    /** 上次若被写成常亮值且没有备份（进程被杀/数据被清），开机先把它恢复成默认 15s。 */
    private void healRearTimeoutIfStuck() {
        final ITaskService service = taskService;
        if (service == null || prefs.contains(REAR_TIMEOUT_BACKUP_KEY)) return;
        RearAnimationManager.LAUNCHES.execute(() -> {
            try {
                String current = service.executeShellCommandWithResult("settings get system subscreen_display_time");
                long value;
                try { value = Long.parseLong(current == null ? "" : current.trim()); }
                catch (NumberFormatException ignored) { return; }
                if (value < REAR_TIMEOUT_ALWAYS_ON - 1) return;
                service.executeShellCommand("settings put system subscreen_display_time " + REAR_TIMEOUT_DEFAULT);
                Log.i(TAG, "Rear display timeout recovered from stuck always-on to " + REAR_TIMEOUT_DEFAULT);
            } catch (Exception error) {
                Log.w(TAG, "Rear timeout recovery failed", error);
            }
        });
    }
    private android.hardware.display.DisplayManager displays;
    private volatile int projectedRearTaskId = -1;
    private final TemperatureAlert temperatureAlert = new TemperatureAlert();
    private boolean temperatureNotificationPosted;
    private PowerManager.WakeLock temperatureWakeLock;
    static boolean temperatureAlertActive() {
        ChargingService owner = instance;
        return owner != null && !owner.destroyed && owner.chargingConnected && owner.temperatureAlert.isActive();
    }
    static void resetTemperatureAlert() {
        ChargingService owner = instance;
        if (owner == null) return;
        owner.temperatureAlert.reset();
        owner.temperatureNotificationPosted = false;
        owner.updateTemperatureWakeLock(0);
        TemperatureNotifications.cancel(owner);
    }
    private final Handler sampleHandler = new Handler(android.os.Looper.getMainLooper());
    private final Runnable sampleTelemetry = new Runnable() {
        @Override public void run() {
            if (destroyed || !chargingConnected) return;
            if (!telemetryInFlight) {
                telemetryInFlight = true;
                final long connection = connectionGeneration;
                final boolean readEstimate = lastEstimateAt == 0 || android.os.SystemClock.elapsedRealtime() - lastEstimateAt >= 5000;
                telemetryWorker.execute(() -> {
                    try { sampleBattery(connection, readEstimate); }
                    catch (RuntimeException error) { Log.w(TAG, "Battery sample failed", error); }
                    finally { sampleHandler.post(() -> telemetryInFlight = false); }
                });
            }
            if (!destroyed && chargingConnected) sampleHandler.postDelayed(this, 1000);
        }
    };

    static RearChargeSession.Snapshot chargeSnapshot() {
        ChargingService owner = instance;
        return owner == null || owner.destroyed || !owner.chargingConnected ? null
                : owner.chargeSession.snapshot(android.os.SystemClock.elapsedRealtime());
    }

    private void sampleBattery(long connection, boolean readEstimate) {
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = -1, millivolts = 0, status = BatteryManager.BATTERY_STATUS_UNKNOWN;
        double temperature = Double.NaN;
        if (battery != null) {
            level = RearChargeReadings.percent(battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                    battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1));
            millivolts = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            temperature = RearChargeReadings.celsius(battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE));
            status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        }
        long current = Long.MIN_VALUE;
        BatteryManager manager = (BatteryManager) getSystemService(BATTERY_SERVICE);
        try { if (manager != null) current = manager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW); }
        catch (RuntimeException error) { Log.w(TAG, "Current reading failed", error); }
        long at = android.os.SystemClock.elapsedRealtime(), estimate = -1;
        String reason = "system_unavailable";
        if (readEstimate && manager != null && android.os.Build.VERSION.SDK_INT >= 28) {
            try {
                estimate = manager.computeChargeTimeRemaining();
                reason = estimate < 0 ? "system_unavailable" : "system_value";
            } catch (RuntimeException error) {
                reason = "system_error";
                Log.w(TAG, "System ETA read failed", error);
            }
        }
        final long sampleAt = at, rawEstimate = estimate;
        final String readReason = reason;
        final int batteryLevel = level, batteryStatus = status, voltage = millivolts;
        final double batteryTemperature = temperature, amperes = current == Long.MIN_VALUE ? Double.NaN : current / 1000000.0;
        final double power = RearChargeReadings.watts(millivolts, current);
        sampleHandler.post(() -> {
            if (destroyed || !chargingConnected || connectionGeneration != connection) return;
            chargeSession.add(sampleAt, power, batteryLevel, batteryTemperature, amperes,
                    voltage <= 0 ? Double.NaN : voltage / 1000.0, batteryStatus);
            if (readEstimate) {
                chargeSession.updateEstimate(batteryStatus == 2 ? rawEstimate : -1, sampleAt, readReason);
                lastEstimateAt = sampleAt;
                RearChargeSession.Snapshot snapshot = chargeSession.snapshot(android.os.SystemClock.elapsedRealtime());
                Log.d(TAG, "ETA rawMs=" + rawEstimate + " reason=" + snapshot.etaReason + " source=" + snapshot.etaSource);
            }
            updateTemperature(batteryTemperature);
        });
    }

    private void updateTemperature(double temperature) {
        if (destroyed || prefs == null) return;
        long now = android.os.SystemClock.elapsedRealtime();
        temperatureAlert.update(now, temperature, chargingConnected,
                prefs.getBoolean("temperature_alert_enabled", true), prefs.getFloat("temperature_alert_threshold", 45));
        // Battery broadcasts wake detection; hold the CPU only to confirm a transition.
        updateTemperatureWakeLock(temperatureAlert.confirmationRemainingMs(now));
        if (!temperatureAlert.isActive()) {
            if (temperatureNotificationPosted) TemperatureNotifications.cancel(this);
            temperatureNotificationPosted = false;
        } else if (!temperatureNotificationPosted && Double.isFinite(temperature)) {
            temperatureNotificationPosted = TemperatureNotifications.post(this, temperature, false);
        }
    }

    private void updateTemperatureWakeLock(long remainingMs) {
        try {
            if (remainingMs <= 0) {
                if (temperatureWakeLock != null && temperatureWakeLock.isHeld()) temperatureWakeLock.release();
            } else {
                if (temperatureWakeLock == null) {
                    PowerManager manager = (PowerManager) getSystemService(POWER_SERVICE);
                    if (manager == null) return;
                    temperatureWakeLock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RearCharge:TemperatureConfirmation");
                    temperatureWakeLock.setReferenceCounted(false);
                }
                if (!temperatureWakeLock.isHeld()) temperatureWakeLock.acquire(Math.min(32000, remainingMs + 2000));
            }
        } catch (RuntimeException error) { Log.w(TAG, "Temperature confirmation wake lock unavailable", error); }
    }

    private static final String TAG = "ChargingService";
    private SharedPreferences prefs;
    private volatile ITaskService taskService;
    private PowerManager.WakeLock wakeLock;
    
    // 静态实例，供RearScreenChargingActivity访问
    private static volatile ChargingService instance;
    
    private boolean chargingAlwaysOnEnabled;

    public static ITaskService getTaskService() {
        return instance != null ? instance.taskService : null;
    }

    static boolean mayRecoverCharging(long session) {
        ChargingService owner = instance;
        return owner != null && !owner.destroyed && owner.chargingConnected
                && owner.prefs != null && owner.prefs.getBoolean("charging_animation_enabled", true)
                && owner.prefs.getBoolean("charging_always_on_enabled", true)
                && RearAnimationManager.isCurrent(RearAnimationManager.AnimationType.CHARGING, session);
    }
    
    private final Shizuku.UserServiceArgs serviceArgs = 
        new Shizuku.UserServiceArgs(new ComponentName(BuildConfig.APPLICATION_ID, TaskService.class.getName()))
            .daemon(false)
            .processNameSuffix("charging_task_service")
            .debuggable(false)
            .version(1);
    
    private final ServiceConnection taskServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            Log.d(TAG, "✓ TaskService connected");
            taskService = ITaskService.Stub.asInterface(binder);
            
            // 初始化显示屏信息缓存
            try {
                DisplayInfoCache.getInstance().initializeAsync(taskService);
            } catch (Exception e) {
                Log.w(TAG, "初始化显示屏缓存失败: " + e.getMessage());
            }
            startChargingPageIfReady();
            healRearTimeoutIfStuck();
        }
        
        @Override
        public void onServiceDisconnected(ComponentName name) {
            Log.d(TAG, "✗ TaskService disconnected");
            taskService = null;
            // 自动重连
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                if (taskService == null) {
                    bindTaskService();
                }
            }, 1000);
        }
    };
    
    // Shizuku监听器
    private final Shizuku.OnBinderReceivedListener binderReceivedListener = 
        () -> {
            Log.d(TAG, "Shizuku binder received");
            bindTaskService();
        };
    
    private final Shizuku.OnBinderDeadListener binderDeadListener = 
        () -> {
            Log.d(TAG, "Shizuku binder dead");
            taskService = null;
            // 尝试重连
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                bindTaskService();
            }, 1000);
        };
    
    // V3.5: 设置变化广播接收器
    private BroadcastReceiver settingsReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            Log.d(TAG, "收到设置变化广播");
            chargingAlwaysOnEnabled = prefs.getBoolean("charging_always_on_enabled", true);
            Log.d(TAG, "充电动画常亮: " + chargingAlwaysOnEnabled);
            if (!chargingAlwaysOnEnabled || !prefs.getBoolean("charging_animation_enabled", true)) {
                closeChargingPage();
            } else if (chargingConnected) {
                if (RearAnimationManager.getCurrentAnimation() == RearAnimationManager.AnimationType.CHARGING) {
                    startWakeupAndUpdateLoop();
                } else {
                    startChargingPageIfReady();
                }
            }
        }
    };
    
    // V3.5: 恢复充电动画广播接收器
    private BroadcastReceiver resumeChargingReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if ("com.tgwgroup.MiRearScreenSwitcher.RESUME_CHARGING_ANIMATION".equals(intent.getAction())) {
                Log.d(TAG, "🔋 收到恢复充电动画广播，准备恢复");
                
                // 获取当前电量
                final long finishedSession = RearAnimationManager.getGeneration();
                
                // 延迟后重新启动充电动画
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                    try {
                        if (destroyed || !chargingConnected || !chargingAlwaysOnEnabled || !prefs.getBoolean("charging_animation_enabled", true)
                                || RearAnimationManager.getGeneration() != finishedSession || RearAnimationManager.isAnimationPlaying()) return;
                        // 通知动画管理器：开始充电动画
                        RearAnimationManager.startAnimation(RearAnimationManager.AnimationType.CHARGING);
                        
                        // 启动充电动画
                        showChargingOnRearScreen();
                        
                        // 如果常亮模式开启，启动唤醒循环
                        if (chargingAlwaysOnEnabled) {
                            Log.d(TAG, "💡 常亮模式开启，启动wakeup循环");
                            startWakeupAndUpdateLoop();
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "恢复充电动画失败", e);
                    }
                }, 300);  // 300ms延迟，确保通知Activity完全销毁
            }
        }
    };
    
    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                updateChargingConnection(intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
                updateTemperature(RearChargeReadings.celsius(intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE)));
            } else if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
                updateChargingConnection(true);
            } else if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
                updateChargingConnection(false);
            } else if (Intent.ACTION_SCREEN_OFF.equals(action) || Intent.ACTION_DREAMING_STARTED.equals(action)) {
                requestLockRecovery();
            }
        }
    };

    private void updateChargingConnection(boolean connected) {
        if (chargingConnected == connected) return;
        chargingConnected = connected;
        connectionGeneration++;
        resetTemperatureAlert();
        sampleHandler.removeCallbacks(sampleTelemetry);
        chargeSession.start(android.os.SystemClock.elapsedRealtime());
        lastEstimateAt = 0;
        if (connected) {
            Log.i(TAG, "Power connected, preparing rear page");
            startChargingPageIfReady();
            sampleTelemetry.run();
        } else {
            Log.i(TAG, "Power disconnected, closing rear page");
            closeChargingPage();
        }
    }

    private void startChargingPageIfReady() {
        Log.d(TAG, "charging page gate: charging=" + chargingConnected + " task=" + (taskService != null)
                + " animEnabled=" + prefs.getBoolean("charging_animation_enabled", true)
                + " current=" + RearAnimationManager.getCurrentAnimation());
        if (destroyed || !chargingConnected || taskService == null
                || !prefs.getBoolean("charging_animation_enabled", true)
                || RearAnimationManager.getCurrentAnimation() == RearAnimationManager.AnimationType.CHARGING) return;

        RearAnimationManager.AnimationType interrupted =
                RearAnimationManager.startAnimation(RearAnimationManager.AnimationType.CHARGING);
        if (interrupted == RearAnimationManager.AnimationType.NOTIFICATION) {
            RearAnimationManager.sendInterruptBroadcast(this, interrupted);
        }
        showChargingOnRearScreen();
        if (chargingAlwaysOnEnabled) startWakeupAndUpdateLoop();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "ChargingService created");
        
        // 保存实例
        instance = this;
        TemperatureNotifications.cancel(this);
        
        prefs = getSharedPreferences("mrss_settings", Context.MODE_PRIVATE);
        chargingAlwaysOnEnabled = prefs.getBoolean("charging_always_on_enabled", true);
        
        displays = (android.hardware.display.DisplayManager) getSystemService(DISPLAY_SERVICE);
        if (displays != null) displays.registerDisplayListener(displayListener, sampleHandler);

        // 添加Shizuku监听器
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener);
        Shizuku.addBinderDeadListener(binderDeadListener);
        
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_DREAMING_STARTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);  // 监听拔电事件
        Intent battery = registerReceiver(batteryReceiver, filter);
        if (battery != null) {
            updateChargingConnection(battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
        }
        
        // V3.5: 注册设置变化广播接收器
        IntentFilter settingsFilter = new IntentFilter("com.tgwgroup.MiRearScreenSwitcher.RELOAD_CHARGING_SETTINGS");
        androidx.core.content.ContextCompat.registerReceiver(this, settingsReceiver, settingsFilter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        
        // V3.5: 注册恢复充电动画广播接收器
        IntentFilter resumeFilter = new IntentFilter("com.tgwgroup.MiRearScreenSwitcher.RESUME_CHARGING_ANIMATION");
        androidx.core.content.ContextCompat.registerReceiver(this, resumeChargingReceiver, resumeFilter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        
        // 绑定TaskService
        bindTaskService();
        
        // 启动前台服务保活（使用统一的内核服务通知）
        startForeground(NOTIFICATION_ID, RearScreenKeeperService.createServiceNotification(this));
        Log.d(TAG, "✓ 前台服务已启动（使用内核服务通知）");
    }
    
    private static final int NOTIFICATION_ID = 1001; // 与其他Service共用ID

    private void acquireWakeLock(long timeoutMs) {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                if (wakeLock == null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MRSS:ChargingWake");
                    wakeLock.setReferenceCounted(false);
                }
                if (!wakeLock.isHeld()) {
                    wakeLock.acquire(timeoutMs);
                    Log.d(TAG, "🔒 PARTIAL_WAKE_LOCK acquired for " + timeoutMs + "ms");
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to acquire wakelock: " + t.getMessage());
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
                Log.d(TAG, "🔓 PARTIAL_WAKE_LOCK released");
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to release wakelock: " + t.getMessage());
        }
    }
    
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d(TAG, "ChargingService started");
        if (!prefs.getBoolean("charging_animation_enabled", true)) closeChargingPage();
        else startChargingPageIfReady();
        
        // 确保TaskService已绑定
        if (taskService == null) {
            bindTaskService();
        }
        
        return START_STICKY;
    }
    
    private void bindTaskService() {
        if (!destroyed) TaskServiceClient.bind(null, taskServiceConnection);
    }
    
    private void closeChargingPage() {
        launchWindow.cancel();
        if (rearOverlay != null) rearOverlay.hide();
        applyRearAlwaysOn(false);
        overlayFallback = false;
        sampleHandler.removeCallbacks(reconcileChargingDisplay);
        stopWakeupLoop();
        RearAnimationManager.clearChargingAlwaysOnFlag();
        // A pending launch may not have created an activity to release the session.
        long session = RearAnimationManager.cancelCurrent(RearAnimationManager.AnimationType.CHARGING);
        if (session < 0) return;
        sendBroadcast(new Intent("com.tgwgroup.MiRearScreenSwitcher.FINISH_CHARGING_ANIMATION")
                .setPackage(getPackageName()).putExtra("animationSession", session));
        RearScreenKeeperService.resumeMonitoring();
    }
    
    private void showChargingOnRearScreen() {
        projectedRearTaskId = -1;
        recoveryHeals = 0;
        launchWindow.start(RearAnimationManager.getGeneration(), android.os.SystemClock.elapsedRealtime(), false);
        Log.i(TAG, "Plug session requested rear page");
        scheduleDisplayCheck(0);
    }

    private boolean primaryLocked() {
        android.app.KeyguardManager keyguard = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        return keyguard != null && keyguard.isKeyguardLocked();
    }

    private final android.hardware.display.DisplayManager.DisplayListener displayListener =
            new android.hardware.display.DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { }
        @Override public void onDisplayRemoved(int id) { }
        @Override public void onDisplayChanged(int id) {
            android.view.Display display = displays.getDisplay(id);
            if ((id == 0 || RearDisplay.isRear(id, ChargingService.this)) && display != null
                    && display.getState() != android.view.Display.STATE_ON) requestLockRecovery();
        }
    };

    static void chargingPagePaused(long session) {
        ChargingService owner = instance;
        if (owner != null && mayRecoverCharging(session)) owner.requestLockRecovery();
    }

    static void dismissChargingPage(long session) {
        ChargingService owner = instance;
        if (owner != null && RearAnimationManager.isCurrent(RearAnimationManager.AnimationType.CHARGING, session)) {
            owner.closeChargingPage();
        }
    }

    static boolean retainChargingSession(long session, boolean finishing) {
        ChargingService owner = instance;
        if (owner == null) return false;
        if (mayRecoverCharging(session) && (!finishing || owner.primaryLocked()
                || owner.launchWindow.active(session, android.os.SystemClock.elapsedRealtime()))) {
            owner.requestLockRecovery();
            return true;
        }
        if (RearAnimationManager.isCurrent(RearAnimationManager.AnimationType.CHARGING, session)) {
            owner.launchWindow.cancel();
            owner.stopWakeupLoop();
        }
        return false;
    }

    private void requestLockRecovery() {
        long session = RearAnimationManager.getGeneration();
        if (!mayRecoverCharging(session)) return;
        launchWindow.start(session, android.os.SystemClock.elapsedRealtime(), true);
        scheduleDisplayCheck(150);
    }

    private void scheduleDisplayCheck(long delay) {
        sampleHandler.removeCallbacks(reconcileChargingDisplay);
        sampleHandler.postDelayed(reconcileChargingDisplay, delay);
    }

    private final Runnable reconcileChargingDisplay = () -> {
        final long session = RearAnimationManager.getGeneration();
        if (destroyed || !chargingConnected || !prefs.getBoolean("charging_animation_enabled", true)
                || !RearAnimationManager.isCurrent(RearAnimationManager.AnimationType.CHARGING, session)) {
            launchWindow.cancel();
            stopWakeupLoop();
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        // 11 Ultra：改用副屏悬浮窗，绕开 HyperOS 对副屏 Activity 的抢占。
        if (rearOverlayMode() && (rearOverlay == null || !rearOverlay.showing())) {
            if (rearOverlay == null) rearOverlay = new RearChargeOverlay(this);
            launchWindow.cancel();
            if (!rearOverlay.show()) {
                Log.w(TAG, "Rear overlay unavailable, fallback to activity");
                rearOverlay = null;
                overlayFallback = true;
            } else if (chargingAlwaysOnEnabled) {
                // 副屏默认 15s 后熄屏；常亮模式下把它拉长到不熄，拔电时还原。
                applyRearAlwaysOn(true);
            }
            scheduleDisplayCheck(rearOverlay == null ? 250 : 1500);
            return;
        }
        if (rearOverlayMode() && rearOverlay != null && rearOverlay.showing()) {
            launchWindow.cancel();
            scheduleDisplayCheck(1500);
            return;
        }
        boolean visible = RearScreenChargingActivity.isSessionVisible(session);
        if (!launchWindow.active(session, now)) {
            if (!visible) {
                // MIUI(HyperOS) 在充电息屏时会自动拉起官方背屏桌面（自带充电动效），
                // 盖住我们的页面导致确认超时。此时先清掉官方桌面并重开一次恢复窗口，
                // 而不是直接结束充电页；最多自愈 HEAL_LIMIT 次，避免异常rom打转。
                ITaskService service = taskService;
                if (service != null && recoveryHeals < HEAL_LIMIT && officialRearHome(service)) {
                    recoveryHeals++;
                    Log.i(TAG, "Official rear home covers charging page; reclaiming #" + recoveryHeals);
                    RearAnimationManager.LAUNCHES.execute(() -> {
                        try { service.disableSubScreenLauncher(); } catch (Exception error) {
                            Log.w(TAG, "Rear home cleanup failed", error);
                        }
                    });
                    launchWindow.start(session, now, true);
                    scheduleDisplayCheck(300);
                    return;
                }
                Log.w(TAG, "Rear page confirmation timed out; ending bounded recovery");
                closeChargingPage();
            } else launchWindow.cancel();
            return;
        }
        if (visible && !launchWindow.isRecovery()) {
            Log.i(TAG, "Rear charging page started and visible");
            launchWindow.cancel();
            return;
        }
        ITaskService service = taskService;
        final long ticket = launchWindow.ticket();
        if (service != null && launchWindow.claim(session, now, chargingConnected,
                prefs.getBoolean("charging_animation_enabled", true), chargingAlwaysOnEnabled, primaryLocked(), visible)) {
            final boolean recovery = launchWindow.isRecovery();
            RearAnimationManager.LAUNCHES.execute(() -> {
                try {
                    if (!launchWindow.enterWorker(session, ticket, android.os.SystemClock.elapsedRealtime())) return;
                    if (!launchAllowed(session, ticket)) return;
                    String foreground = service.getForegroundAppOnDisplay(RearDisplay.resolve(this));
                    boolean ownPage = foreground != null && foreground.startsWith(getPackageName() + ":");
                    boolean officialHome = RearLauncher.matches(foreground);
                    if (recovery) {
                        if (!mayRecoverCharging(session) || !primaryLocked()) return;
                        // Unknown/OEM transition: wait for another bounded attempt. Never cover another app.
                        if (foreground == null) return;
                        if (!ownPage && !officialHome) {
                            sampleHandler.post(() -> {
                                if (launchAllowed(session, ticket)) closeChargingPage();
                            });
                            return;
                        }
                    } else if (foreground != null && !ownPage && !officialHome) {
                        projectedRearTaskId = Integer.parseInt(foreground.substring(foreground.lastIndexOf(':') + 1));
                    }
                    if (!launchAllowed(session, ticket)) return;
                    // 官方背屏桌面窗口在我们的页之上时，页面会被判定为不可见并超时收回，先清掉它。
                    if (officialHome) service.disableSubScreenLauncher();
                    android.os.Bundle extras = new android.os.Bundle();
                    RearChargeSession.Snapshot snapshot = chargeSnapshot();
                    extras.putInt("batteryLevel", snapshot == null ? -1 : snapshot.level);
                    extras.putInt("rearTaskId", projectedRearTaskId);
                    extras.putLong("animationSession", session);
                    acquireWakeLock(10000);
                    boolean accepted = service.launchRearActivity(getPackageName() + "/" + RearScreenChargingActivity.class.getName(), extras);
                    Log.i(TAG, "Rear " + (recovery ? "lock recovery" : "launch") + " accepted=" + accepted);
                } catch (Exception error) {
                    Log.w(TAG, "Rear page launch failed", error);
                } finally {
                    releaseWakeLock();
                    launchWindow.finished(session, ticket, android.os.SystemClock.elapsedRealtime());
                }
            });
        }
        scheduleDisplayCheck(250);
    };

    /** 背屏当前前台是不是官方背屏桌面（不同 ROM 包名不同）。 */
    private boolean officialRearHome(ITaskService service) {
        try {
            return RearLauncher.matches(service.getForegroundAppOnDisplay(RearDisplay.resolve(this)));
        } catch (Exception error) {
            Log.w(TAG, "Rear foreground query failed", error);
            return false;
        }
    }

    private boolean launchAllowed(long session, long ticket) {
        return !destroyed && chargingConnected && prefs.getBoolean("charging_animation_enabled", true)
                && RearAnimationManager.isCurrent(RearAnimationManager.AnimationType.CHARGING, session)
                && launchWindow.active(session, ticket, android.os.SystemClock.elapsedRealtime());
    }

    @Override
    public void onDestroy() {
        resetTemperatureAlert();
        if (rearOverlay != null) rearOverlay.hide();
        destroyed = true;
        connectionGeneration++;
        telemetryWorker.shutdownNow();
        if (displays != null) displays.unregisterDisplayListener(displayListener);
        sampleHandler.removeCallbacks(sampleTelemetry);
        closeChargingPage();
        TaskServiceClient.unbind(null, taskServiceConnection, false);

        super.onDestroy();
        
        // 停止前台服务
        stopForeground(true);
        
        // 清除静态实例
        instance = null;
        
        // 移除Shizuku监听器
        try {
            Shizuku.removeBinderReceivedListener(binderReceivedListener);
            Shizuku.removeBinderDeadListener(binderDeadListener);
        } catch (Exception e) {
            Log.e(TAG, "Error removing Shizuku listeners", e);
        }
        
        try {
            unregisterReceiver(batteryReceiver);
        } catch (Exception e) {
            Log.e(TAG, "Error unregistering battery receiver", e);
        }
        
        // V3.5: 注销设置变化接收器
        try {
            unregisterReceiver(settingsReceiver);
        } catch (Exception e) {
            Log.e(TAG, "Error unregistering settings receiver", e);
        }
        
        // V3.5: 注销恢复充电动画接收器
        try {
            unregisterReceiver(resumeChargingReceiver);
        } catch (Exception e) {
            Log.e(TAG, "Error unregistering resume charging receiver", e);
        }
        
        // 解绑TaskService
        try {
            if (taskService != null) {
                TaskServiceClient.unbind(serviceArgs, taskServiceConnection, true);
                taskService = null;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error unbinding TaskService", e);
        }
    }
    
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
    
    // V3.5: 启动唤醒和更新电量循环
    private void startWakeupAndUpdateLoop() {
        if (destroyed) return;
        RearWakeController.acquireKeepingBright(this, this, () -> !destroyed && chargingConnected
                && prefs.getBoolean("charging_animation_enabled", true)
                && prefs.getBoolean("charging_always_on_enabled", true)
                && RearAnimationManager.getCurrentAnimation() == RearAnimationManager.AnimationType.CHARGING);
    }
    
    // V3.5: 停止唤醒循环
    private void stopWakeupLoop() {
        RearWakeController.release(this);
    }
}

