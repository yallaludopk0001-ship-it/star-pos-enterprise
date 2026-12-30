package com.starpos.enterprise;

import android.content.Context;
import android.util.Log;

import java.util.Timer;
import java.util.TimerTask;

/** Schedules server availability checks; transaction sync is not implemented here. */
public class SyncScheduler {
    private static final String TAG = "SyncScheduler";
    private static final long BUSINESS_SYNC_INTERVAL = 60000;
    private static final long EMPLOYEE_SYNC_INTERVAL = 30000;
    private static final long OFFLINE_CHECK_INTERVAL = 120000;

    public static final int SYNC_TYPE_BUSINESS_TO_EMPLOYEE = 1;
    public static final int SYNC_TYPE_EMPLOYEE_TO_ADMIN = 2;
    public static final int SYNC_TYPE_HEARTBEAT = 3;

    private static Timer businessSyncTimer;
    private static Timer employeeSyncTimer;
    private static Timer offlineCheckTimer;

    public static void scheduleBusinessSync(Context context) {
        if (businessSyncTimer != null) businessSyncTimer.cancel();
        businessSyncTimer = new Timer("starpos-business-check", true);
        businessSyncTimer.scheduleAtFixedRate(new TimerTask() {
            @Override public void run() {
                Log.d(TAG, "Business server running: " + LocalServerController.isRunning(context));
            }
        }, 0, BUSINESS_SYNC_INTERVAL);
    }

    public static void scheduleEmployeeSync(Context context) {
        if (employeeSyncTimer != null) employeeSyncTimer.cancel();
        employeeSyncTimer = new Timer("starpos-employee-check", true);
        employeeSyncTimer.scheduleAtFixedRate(new TimerTask() {
            @Override public void run() {
                Log.d(TAG, "Admin server reachable: " + new LocalServerClient(context).isServerAccessible());
            }
        }, 0, EMPLOYEE_SYNC_INTERVAL);
    }

    public static void scheduleOfflineCheck(Context context) {
        if (offlineCheckTimer != null) offlineCheckTimer.cancel();
        offlineCheckTimer = new Timer("starpos-offline-check", true);
        offlineCheckTimer.scheduleAtFixedRate(new TimerTask() {
            @Override public void run() {
                Log.d(TAG, "Business server running: " + LocalServerController.isRunning(context));
            }
        }, 0, OFFLINE_CHECK_INTERVAL);
    }

    public static void triggerSync(Context context, int syncType) {
        if (context == null) return;
        if (syncType == SYNC_TYPE_HEARTBEAT) {
            new LocalServerClient(context).pingServer();
        } else if (syncType == SYNC_TYPE_BUSINESS_TO_EMPLOYEE) {
            scheduleBusinessSync(context);
        } else if (syncType == SYNC_TYPE_EMPLOYEE_TO_ADMIN) {
            scheduleEmployeeSync(context);
        }
    }

    public static void stopAllSyncTimers(Context context) {
        if (businessSyncTimer != null) { businessSyncTimer.cancel(); businessSyncTimer = null; }
        if (employeeSyncTimer != null) { employeeSyncTimer.cancel(); employeeSyncTimer = null; }
        if (offlineCheckTimer != null) { offlineCheckTimer.cancel(); offlineCheckTimer = null; }
    }
}
