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

import android.app.Activity;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;

import android.os.Bundle;
import android.util.Log;
import android.view.Display;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;


import java.util.Map;

/**
 * Shows live battery readings on MRSS's existing rear charging session.
 */
public class RearScreenChargingActivity extends Activity {
    private long animationSession;
    private boolean contentInitialized;
    private boolean finishReceiverRegistered;
    private SharedPreferences panelPreferences;
    private RearChargePanelView panelView;
    private final SharedPreferences.OnSharedPreferenceChangeListener panelSettingsListener =
            (preferences, key) -> applyPanelSettings();
    private GestureDetector doubleTapDetector;
    private final android.os.Handler recoveryHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.concurrent.atomic.AtomicLong recoveryGeneration = new java.util.concurrent.atomic.AtomicLong();
    private final Runnable sampleBattery = new Runnable() {
        @Override public void run() {
            if (!chargingPageStarted || isFinishing() || !ensureRearDisplay()) return;
            refreshBatteryReadings();
            recoveryHandler.postDelayed(this, 1000);
        }
    };
    private Runnable pendingRecovery;
    private long pendingRecoveryDeadline;
    private volatile boolean chargingPageStarted;

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        if (!RearAnimationManager.isCurrent(RearAnimationManager.AnimationType.CHARGING, intent.getLongExtra("animationSession", -1))) return;
        if (intent.getLongExtra("animationSession", -1) != animationSession) {
            setIntent(intent);
            recreate();
        }
    }

    private static final String TAG = "RearScreenChargingActivity";
    private int rearTaskId = -1;  // 背屏投送的app的taskId，-1表示没有投送app
    
    // 静态实例追踪，防止旧实例干扰新实例
    private static volatile RearScreenChargingActivity currentInstance = null;
    
    static boolean isSessionVisible(long session) {
        RearScreenChargingActivity activity = currentInstance;
        if (activity == null || activity.animationSession != session || !activity.contentInitialized
                || !activity.chargingPageStarted || activity.isFinishing() || activity.isDestroyed()) {
            Log.d("RearVisibility", "instance session=" + (activity == null ? "null" : activity.animationSession)
                    + " want=" + session + " content=" + (activity != null && activity.contentInitialized)
                    + " started=" + (activity != null && activity.chargingPageStarted)
                    + " finishing=" + (activity != null && activity.isFinishing()));
            return false;
        }
        Display rear = activity.getWindowManager().getDefaultDisplay();
        View content = activity.findViewById(R.id.charging_container);
        boolean rearOk = rear != null && RearDisplay.isRear(rear.getDisplayId(), activity);
        boolean on = rear != null && rear.getState() == Display.STATE_ON;
        boolean shown = content != null && content.isShown();
        boolean visible = rearOk && on && shown;
        Log.d("RearVisibility", "id=" + (rear == null ? -1 : rear.getDisplayId()) + " rear=" + rearOk
                + " state=" + (rear == null ? -1 : rear.getState()) + " shown=" + shown
                + " containerVis=" + (content == null ? -1 : content.getVisibility()) + " visible=" + visible);
        return visible;
    }

    // 广播接收器：接收立即结束的命令和电量更新
    private android.content.BroadcastReceiver finishReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context context, android.content.Intent intent) {
            String action = intent.getAction();
            if ("com.tgwgroup.MiRearScreenSwitcher.FINISH_CHARGING_ANIMATION".equals(action)) {
                if (intent.getLongExtra("animationSession", -1) != animationSession) return;
                Log.d(TAG, "🔌 收到拔电广播，立即销毁");
                finish();
            } else if ("com.tgwgroup.MiRearScreenSwitcher.INTERRUPT_CHARGING_ANIMATION".equals(action)) {
                if (RearAnimationManager.isCurrent(RearAnimationManager.AnimationType.CHARGING, animationSession)) return;
                Log.d(TAG, "🔄 收到打断广播（新动画来了），立即销毁但不恢复Launcher");
                // 标记为被打断，onDestroy不恢复Launcher
                finish();
            }
        }
    };
    
    public RearScreenChargingActivity() {
        super();
        long time = System.currentTimeMillis();
        Log.d(TAG, String.format("[%tT.%tL] 🟢 构造函数被调用", time, time));
    }
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        long onCreateStartTime = System.currentTimeMillis();
        Log.d(TAG, String.format("[%tT.%tL] 🟡 onCreate开始", onCreateStartTime, onCreateStartTime));
        
        super.onCreate(savedInstanceState);
        animationSession = getIntent().getLongExtra("animationSession", -1);
        if (!RearAnimationManager.isCurrent(RearAnimationManager.AnimationType.CHARGING, animationSession)) { finish(); return; }
        // 判断当前所在的屏幕
        int displayId = getWindowManager().getDefaultDisplay().getDisplayId();
        Log.d(TAG, String.format("[%tT.%tL] 📍 当前displayId=%d", onCreateStartTime, onCreateStartTime, displayId));
        
        rearTaskId = getIntent().getIntExtra("rearTaskId", -1);
        
        // Never render or remain as a show-when-locked window outside the rear display.
        if (!RearDisplay.isRear(displayId, this)) {
            Log.w(TAG, "Charging activity launched outside the rear display; closing");
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) setShowWhenLocked(false);
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            finish();
            return;
        }
        currentInstance = this;
        // --- 以下代码只在背屏(displayId == 1)执行 ---
        Log.d(TAG, String.format("[%tT.%tL] 🎯 在背屏执行，开始设置内容", onCreateStartTime, onCreateStartTime));
        
        // V3.3: 保持常亮 + 锁屏显示
        getWindow().addFlags(
            android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON |
            android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
            android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        );
        
        // 适配新API：锁屏时显示。11 Ultra 的主屏熄屏后仍会把这页判为不可见，
        // 必须同时请求“点亮屏幕”，让副屏进入 interactive 状态才会保持 resumed。
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        
        // V3.5: 优化渲染性能（解决DequeueBuffer超时）
        getWindow().setFlags(
            android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        );
        
        // V3.16: 移除120Hz重新设置，系统自动管理刷新率
        
        // ⚠️ 关键：在 setContentView 之前强制使用背屏DPI！
        forceRearScreenDensityBeforeInflate();
        
        setContentView(R.layout.activity_rear_screen_charging);
        View chargingContainer = findViewById(R.id.charging_container);
        View panel = findViewById(R.id.charging_panel);
        chargingContainer.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) ->
                applySafeArea(panel, right - left, bottom - top));
        panelView = findViewById(R.id.charging_panel);
        panelPreferences = getSharedPreferences(RearChargeSettings.PREFERENCES, MODE_PRIVATE);
        applyPanelSettings();


        // Keep this screen's touch stream together so the second tap can be associated with
        // this charging session even when the vendor's global gesture monitor also sees it.
        doubleTapDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) { return true; }
            @Override public boolean onDoubleTap(MotionEvent event) {
                scheduleDoubleTapRecovery();
                return true;
            }
        });
        
        if (!getSharedPreferences("mrss_settings", MODE_PRIVATE)
                .getBoolean("charging_always_on_enabled", true)) {
            recoveryHandler.postDelayed(finishBriefDisplay, 8000);
        }

        IntentFilter finishFilter = new IntentFilter();
        finishFilter.addAction("com.tgwgroup.MiRearScreenSwitcher.FINISH_CHARGING_ANIMATION");
        finishFilter.addAction("com.tgwgroup.MiRearScreenSwitcher.INTERRUPT_CHARGING_ANIMATION");
        androidx.core.content.ContextCompat.registerReceiver(this, finishReceiver, finishFilter,
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        finishReceiverRegistered = true;
        contentInitialized = true;
    }

    private final Runnable finishBriefDisplay = () -> {
        if (!getSharedPreferences("mrss_settings", MODE_PRIVATE)
                .getBoolean("charging_always_on_enabled", true)) finish();
    };

    @Override
    protected void onStart() {
        super.onStart();
        Log.d(TAG, "onStart hash=" + System.identityHashCode(this) + " content=" + contentInitialized + " rear="
                + RearDisplay.isRear(getWindowManager().getDefaultDisplay().getDisplayId(), this));
        if (!contentInitialized || !ensureRearDisplay()) return;
        chargingPageStarted = true;
        View container = findViewById(R.id.charging_container);
        if (container != null) container.setVisibility(View.VISIBLE);
        panelPreferences.registerOnSharedPreferenceChangeListener(panelSettingsListener);
        applyPanelSettings();
        sampleBattery.run();
    }

    @Override protected void onResume() {
        super.onResume();
        View container = findViewById(R.id.charging_container);
        Log.d(TAG, "onResume hash=" + System.identityHashCode(this) + " started=" + chargingPageStarted
                + " shown=" + (container != null && container.isShown())
                + " focused=" + hasWindowFocus());
    }

    private boolean ensureRearDisplay() {
        android.view.Display display = getWindowManager().getDefaultDisplay();
        if (display != null && RearDisplay.isRear(display.getDisplayId(), this)) return true;
        View container = findViewById(R.id.charging_container);
        if (container != null) container.setVisibility(View.INVISIBLE);
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) setShowWhenLocked(false);
        Log.w(TAG, "Charging activity left the rear display; hiding and closing");
        if (!isFinishing()) finish();
        return false;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (doubleTapDetector != null && contentInitialized) {
            doubleTapDetector.onTouchEvent(event);
            // Keep swipes and double taps within this rear-page session.
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
    }

    private boolean isRecoveryCurrent(long session, long gesture, long deadline) {
        return currentInstance == this && !isFinishing() && !isDestroyed()
                && recoveryGeneration.get() == gesture && android.os.SystemClock.elapsedRealtime() <= deadline
                && ChargingService.mayRecoverCharging(session);
    }

    private void scheduleDoubleTapRecovery() {
        if (!ChargingService.mayRecoverCharging(animationSession)) return;
        if (pendingRecovery != null) recoveryHandler.removeCallbacks(pendingRecovery);
        final long gesture = recoveryGeneration.incrementAndGet();
        final long session = animationSession;
        final long deadline = android.os.SystemClock.elapsedRealtime() + 2500;
        pendingRecoveryDeadline = deadline;
        final int task = rearTaskId;
        final int level = getIntent().getIntExtra("batteryLevel", 0);
        final java.util.concurrent.atomic.AtomicBoolean started = new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.concurrent.atomic.AtomicInteger attempts = new java.util.concurrent.atomic.AtomicInteger();
        Log.i(TAG, "Charging double tap observed; checking for a system sleep transition");
        pendingRecovery = () -> RearAnimationManager.LAUNCHES.execute(() -> {
            if (started.get() || attempts.incrementAndGet() > 2 || !isRecoveryCurrent(session, gesture, deadline)) return;
            ITaskService service = ChargingService.getTaskService();
            if (service == null) return;
            try {
                String foreground = service.getForegroundAppOnDisplay(RearDisplay.resolve(this));
                // Do not cover a notification, a projected app, or an unknown task.
                if (foreground == null || !RearLauncher.matches(foreground)) {
                    Log.i(TAG, "Double-tap recovery skipped: rear home is not foreground");
                    return;
                }
                if (!isRecoveryCurrent(session, gesture, deadline)) return;
                if (!started.compareAndSet(false, true)) return;
                android.os.Bundle extras = new android.os.Bundle();
                extras.putInt("batteryLevel", level);
                extras.putInt("rearTaskId", task);
                extras.putLong("animationSession", session);
                boolean restored = service.launchRearActivity(getPackageName() + "/" + RearScreenChargingActivity.class.getName(), extras);
                if (!restored) started.set(false);
                Log.i(TAG, "Double-tap charging recovery requested: " + restored);
            } catch (Exception e) {
                started.set(false);
                Log.w(TAG, "Double-tap charging recovery failed", e);
            }
        });
        // At most two checks for this gesture, never a watchdog or repeated relaunch.
        recoveryHandler.postDelayed(pendingRecovery, 350);
    }

    @Override protected void onPause() {
        Log.d(TAG, "onPause hash=" + System.identityHashCode(this));
        // A front-screen lock can pause this rear Activity while its surface remains visible.
        // Only hide if the window actually migrates off display 1.
        ensureRearDisplay();
        ChargingService.chargingPagePaused(animationSession);
        super.onPause();
        if (pendingRecovery != null && android.os.SystemClock.elapsedRealtime() <= pendingRecoveryDeadline) {
            // The OEM has moved the charging page away. Try promptly; the original delayed
            // check remains as a bounded fallback if task visibility has not settled yet.
            recoveryHandler.postDelayed(pendingRecovery, 30);
        }
    }

    @Override protected void onStop() {
        Log.d(TAG, "onStop hash=" + System.identityHashCode(this));
        chargingPageStarted = false;
        recoveryHandler.removeCallbacks(sampleBattery);
        if (panelPreferences != null) panelPreferences.unregisterOnSharedPreferenceChangeListener(panelSettingsListener);
        ChargingService.chargingPagePaused(animationSession);
        super.onStop();
    }

    @Override public void onBackPressed() {
        ChargingService.dismissChargingPage(animationSession);
        super.onBackPressed();
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        if (contentInitialized && ensureRearDisplay()) {
            View container = findViewById(R.id.charging_container);
            applySafeArea(findViewById(R.id.charging_panel), container.getWidth(), container.getHeight());
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (contentInitialized && !ensureRearDisplay()) return;
    }

    @Override
    protected void onDestroy() {
        recoveryGeneration.incrementAndGet();
        if (pendingRecovery != null) recoveryHandler.removeCallbacks(pendingRecovery);
        recoveryHandler.removeCallbacks(sampleBattery);
        recoveryHandler.removeCallbacks(finishBriefDisplay);
        long destroyTime = System.currentTimeMillis();
        if (finishReceiverRegistered) unregisterReceiver(finishReceiver);

        super.onDestroy();
        
        // 检查是否是当前实例，防止旧实例干扰新实例
        if (this != currentInstance) {
            Log.w(TAG, String.format("[%tT.%tL] ⚠️ 这是旧实例，跳过恢复操作", destroyTime, destroyTime));
            return;
        }
        
        // 通知动画管理器：充电动画结束
        currentInstance = null;
        if (isChangingConfigurations()) return;
        if (ChargingService.retainChargingSession(animationSession, isFinishing())) return;
        boolean shouldRestore = RearAnimationManager.endAnimation(RearAnimationManager.AnimationType.CHARGING, animationSession);
        
        // 只有正常结束时才恢复Launcher，被打断时不恢复
        if (!shouldRestore) {
            Log.d(TAG, String.format("[%tT.%tL] 🔄 充电动画被打断，跳过恢复Launcher", destroyTime, destroyTime));
            return;
        }
        
        // 在背屏恢复投送app或官方Launcher（仅当在背屏时）
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            int currentDisplayId = getDisplay() != null ? getDisplay().getDisplayId() : 0;
            Log.d(TAG, String.format("[%tT.%tL] 📍 当前displayId=%d", destroyTime, destroyTime, currentDisplayId));
            
            if (RearDisplay.isRear(currentDisplayId, this)) {
                final int finalTaskId = rearTaskId;
                
                // 在后台线程执行恢复操作，不阻塞onDestroy
                RearAnimationManager.LAUNCHES.execute(() -> {
                    try {
                        if (RearAnimationManager.getGeneration() != animationSession) return;
                        
                        if (finalTaskId > 0) {
                            Log.d(TAG, "⚡ 恢复投送app (taskId=" + finalTaskId + ")");
                            restoreProjectedApp(finalTaskId);
                        } else {
                            Log.d(TAG, "⚡ 恢复官方Launcher");
                            restoreOfficialLauncher();
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error in restore thread", e);
                    }
                });
            }
        }
    }
    
    private void restoreProjectedApp(int taskId) {
        // The existing keeper owns its persisted identity. Do not recreate it from stale tile state.
        RearScreenKeeperService.resumeMonitoring();
    }

    private void restoreOfficialLauncher() {
        try {
            ITaskService service = ChargingService.getTaskService();
            if (service != null) service.enableSubScreenLauncher();
        } catch (Exception e) { Log.w(TAG, "Launcher restore failed", e); }
        finally { RearScreenKeeperService.resumeMonitoring(); }
    }
    
    /**
     * 在inflate布局之前强制使用背屏DPI
     */
    private void forceRearScreenDensityBeforeInflate() {
        try {
            // 从缓存获取背屏DPI（适配所有小米双屏设备）
            RearDisplayHelper.RearDisplayInfo info = DisplayInfoCache.getInstance().getCachedInfo(this);
            int rearScreenDpi = info.densityDpi;
            
            // DisplayManager provides live metrics; never sleep or query a shell on the UI thread.
            if (rearScreenDpi <= 0) return;

            android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
            int currentDpi = metrics.densityDpi;
            
            Log.d(TAG, String.format("🔧 inflate前 - 当前DPI=%d, 背屏DPI=%d", currentDpi, rearScreenDpi));
            
            metrics.densityDpi = rearScreenDpi;
            metrics.density = rearScreenDpi / 160f;
            metrics.scaledDensity = metrics.density;
            
            android.content.res.Configuration config = new android.content.res.Configuration(getResources().getConfiguration());
            config.densityDpi = rearScreenDpi;
            
            getResources().updateConfiguration(config, metrics);
            
            Log.d(TAG, String.format("✅ inflate前已强制应用背屏DPI: %d", metrics.densityDpi));
                
        } catch (Exception e) {
            Log.e(TAG, "❌ inflate前应用DPI失败", e);
        }
    }
    
    private void applyPanelSettings() {
        Map<String, Object> settings = RearChargeSettings.profile(RearChargeSettings.fromStored(panelPreferences.getAll()));
        findViewById(R.id.charging_container).setBackgroundColor(Color.parseColor((String) settings.get("background")));
        panelView.setProfile(settings);
    }

    private void refreshBatteryReadings() {
        panelView.setSnapshot(ChargingService.chargeSnapshot());
    }
    private void applySafeArea(View panel, int width, int height) {
        // 小米 11 Ultra 的 1.1" 副屏（126×294）整块都是可视区，没有横向镜头挖孔，
        // 且原按 17 Pro 预估的 30% 留黑会把小屏挤到只剩一条。小屏一律清零边距。
        if (RearChargeCompactLayout.isCompact(width, height)) {
            FrameLayout.LayoutParams zero = (FrameLayout.LayoutParams) panel.getLayoutParams();
            if (zero.leftMargin != 0 || zero.topMargin != 0 || zero.rightMargin != 0 || zero.bottomMargin != 0) {
                zero.setMargins(0, 0, 0, 0);
                panel.setLayoutParams(zero);
            }
            return;
        }
        RearDisplayHelper.RearDisplayInfo info = DisplayInfoCache.getInstance().getCachedInfo(this);
        android.graphics.Rect safe = info == null ? new android.graphics.Rect() : info.cutout;
        int left = safe.left;
        // The 17 Pro's two cameras are at the left in landscape.
        if (left == 0 && safe.top == 0 && safe.right == 0 && safe.bottom == 0 && width > height) left = Math.round(width * 0.30f);
        FrameLayout.LayoutParams margins = (FrameLayout.LayoutParams) panel.getLayoutParams();
        if (margins.leftMargin == left && margins.topMargin == safe.top
                && margins.rightMargin == safe.right && margins.bottomMargin == safe.bottom) return;
        margins.setMargins(left, safe.top, safe.right, safe.bottom);
        panel.setLayoutParams(margins);
    }
}
