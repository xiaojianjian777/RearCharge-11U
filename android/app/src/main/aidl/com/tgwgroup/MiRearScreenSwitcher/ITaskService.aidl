package com.tgwgroup.MiRearScreenSwitcher;

import com.tgwgroup.MiRearScreenSwitcher.ITaskObserver;
import com.tgwgroup.MiRearScreenSwitcher.IRecordingObserver;
import android.os.Bundle;

interface ITaskService {
    void destroy() = 16777114;  // Shizuku required
    
    /**
     * taskId
     * @return "package:taskId" 
     */
    String getCurrentForegroundApp() = 1;
    
    /**
     * taskId
     * @param packageName 
     * @return taskId?1
     */
    int getTaskIdByPackage(String packageName) = 2;
    
    /**
     * 
     * @param taskId ID
     * @param displayId D (0=, 1=)
     * @return 
     */
    boolean moveTaskToDisplay(int taskId, int displayId) = 3;
    
    /**
     * Activity
     * FLAG_KEEP_SCREEN_ON
     * @param displayId D (0=, 1=)
     * @return 
     */
    boolean launchWakeActivity(int displayId) = 4;
    
    /**
     * ystemUI?     * @return 
     */
    boolean forceStatusBarToMainDisplay() = 5;
    
    /**
     * Launcher
     * @return 
     */
    boolean disableSubScreenLauncher() = 6;
    
    /**
     * Launcher
     * @return 
     */
    boolean enableSubScreenLauncher() = 7;
    
    /**
     * V9auncher?     * @return true=? false=?     */
    boolean isLauncherProcessRunning() = 8;
    
    /**
     * V9auncher?     * @return 
     */
    boolean killLauncherProcess() = 9;
    
    // wakeUpDisplay
    
    /**
     * V14.4/
     * @return 
     */
    boolean collapseStatusBar() = 11;
    
    /**
     * V15PI
     * @return DPI?     */
    int getCurrentRearDpi() = 12;
    
    /**
     * V15PI
     * @param dpi DPI?     * @return 
     */
    boolean setRearDpi(int dpi) = 13;
    
    /**
     * V15PI?     * @return 
     */
    boolean resetRearDpi() = 14;
    
    /**
     * V15?     * @return 
     */
    boolean takeRearScreenshot() = 15;
    
    /**
     * V15.1
     * @param taskId ID
     * @param displayId D (0=, 1=)
     * @return true=? false=?     */
    boolean isTaskOnDisplay(int taskId, int displayId) = 16;
    
    /**
     * V15.2?     * @param displayId D (0=, 1=)
     * @return "package:taskId" ull
     */
    String getForegroundAppOnDisplay(int displayId) = 17;
    
    /**
     * V2.1
     * @param displayId D (0=, 1=)
     * @param rotation  (0=0, 1=90, 2=180, 3=270)
     * @return 
     */
    boolean setDisplayRotation(int displayId, int rotation) = 18;
    
    /**
     * V2.1
     * @param displayId D (0=, 1=)
     * @return  (0-3)?1
     */
    int getDisplayRotation(int displayId) = 19;
    
    /**
     * V2.3hell
     * @param cmd 
     * @return 
     */
    boolean executeShellCommand(String cmd) = 20;
    String executeShellCommandWithResult(String cmd) = 21;
    boolean registerTaskObserver(ITaskObserver observer) = 22;
    void unregisterTaskObserver(ITaskObserver observer) = 23;
    boolean wakeDisplay(int displayId) = 24;
    String getRearPhysicalDisplayId() = 25;
    String startRearRecording(IRecordingObserver observer) = 26;
    boolean stopRearRecording(String path) = 27;
    boolean launchRearActivity(String component, in Bundle extras) = 28;
    boolean setRearScreenWakeLock(IBinder owner, boolean enabled) = 29;
    int getRearInteractiveState() = 30;
}

