package com.starpos.enterprise;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import org.json.JSONArray;

import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Periodic offline-first sync with the configured central STAR POS API.
 * Pending local outbox records are pushed; remote records are retained in
 * the local sync review queue. POS tables are never overwritten implicitly.
 */
public final class SyncScheduler {
    private static final String TAG = "SyncScheduler";
    private static final long BUSINESS_SYNC_INTERVAL = 60000L;
    private static final long EMPLOYEE_SYNC_INTERVAL = 30000L;
    private static final long OFFLINE_CHECK_INTERVAL = 120000L;

    public static final int SYNC_TYPE_BUSINESS_TO_EMPLOYEE = 1;
    public static final int SYNC_TYPE_EMPLOYEE_TO_ADMIN = 2;
    public static final int SYNC_TYPE_HEARTBEAT = 3;

    private static Timer businessSyncTimer;
    private static Timer employeeSyncTimer;
    private static Timer offlineCheckTimer;
    private static final AtomicBoolean SYNC_RUNNING = new AtomicBoolean(false);

    private SyncScheduler() {}

    public static void scheduleBusinessSync(Context context) {
        if (businessSyncTimer != null) businessSyncTimer.cancel();
        final Context app = context.getApplicationContext();
        businessSyncTimer = new Timer("starpos-business-sync", true);
        businessSyncTimer.scheduleAtFixedRate(new TimerTask() {
            @Override public void run() { performSync(app); }
        }, 0L, BUSINESS_SYNC_INTERVAL);
    }

    public static void scheduleEmployeeSync(Context context) {
        if (employeeSyncTimer != null) employeeSyncTimer.cancel();
        final Context app = context.getApplicationContext();
        employeeSyncTimer = new Timer("starpos-employee-sync", true);
        employeeSyncTimer.scheduleAtFixedRate(new TimerTask() {
            @Override public void run() { performSync(app); }
        }, 0L, EMPLOYEE_SYNC_INTERVAL);
    }

    public static void scheduleOfflineCheck(Context context) {
        if (offlineCheckTimer != null) offlineCheckTimer.cancel();
        final Context app = context.getApplicationContext();
        offlineCheckTimer = new Timer("starpos-offline-check", true);
        offlineCheckTimer.scheduleAtFixedRate(new TimerTask() {
            @Override public void run() {
                if (SyncManager.getToken(app) != null) performSync(app);
            }
        }, 0L, OFFLINE_CHECK_INTERVAL);
    }

    /** Executes one push-then-pull cycle; safe to call from a background thread. */
    public static void performSync(Context context) {
        if (context == null || !SYNC_RUNNING.compareAndSet(false, true)) return;
        ProductDatabaseHelper helper = null;
        try {
            Context app = context.getApplicationContext();
            String token = SyncManager.getToken(app);
            if (token == null || token.trim().isEmpty()) return;

            helper = new ProductDatabaseHelper(app);
            SQLiteDatabase db = helper.getWritableDatabase();
            String serverUrl = SyncManager.getServerUrl(db);
            if (serverUrl == null || serverUrl.trim().isEmpty()) return;

            PlatformApiClient client = new PlatformApiClient(app);
            SyncManager.OutboxBatch batch = SyncManager.nextBatch(db, 100);

            if (!batch.ids.isEmpty()) {
                PlatformApiClient.Result pushed = client.push(
                        serverUrl, token, batch.records);
                if (!pushed.success) {
                    Log.w(TAG, "Push deferred: " + pushed.message);
                    return; // Keep every item pending for retry.
                }
                SyncManager.markSynced(db, batch.ids);
                Log.i(TAG, "Pushed " + batch.ids.size() + " queued changes");
            }

            String since = SyncManager.getLastSync(db);
            PlatformApiClient.Result pulled = client.pull(serverUrl, token, since);
            if (!pulled.success || pulled.data == null) {
                Log.w(TAG, "Pull deferred: " + pulled.message);
                return;
            }

            JSONArray records = pulled.data.optJSONArray("records");
            int stored = SyncManager.storePulled(
                    db, SyncManager.getServerBusinessId(app), records);
            String serverTime = pulled.data.optString("server_time", "");
            if (!serverTime.isEmpty()) SyncManager.setLastSync(db, serverTime);
            Log.i(TAG, "Sync cycle complete; retained " + stored +
                    " remote change(s) for review");
        } catch (Exception e) {
            Log.e(TAG, "Sync cycle failed; pending records will be retried", e);
        } finally {
            if (helper != null) helper.close();
            SYNC_RUNNING.set(false);
        }
    }

    public static void triggerSync(Context context, int syncType) {
        if (context == null) return;
        if (syncType == SYNC_TYPE_HEARTBEAT ||
                syncType == SYNC_TYPE_BUSINESS_TO_EMPLOYEE ||
                syncType == SYNC_TYPE_EMPLOYEE_TO_ADMIN) {
            performSync(context);
        }
    }

    public static void stopAllSyncTimers(Context context) {
        if (businessSyncTimer != null) { businessSyncTimer.cancel(); businessSyncTimer = null; }
        if (employeeSyncTimer != null) { employeeSyncTimer.cancel(); employeeSyncTimer = null; }
        if (offlineCheckTimer != null) { offlineCheckTimer.cancel(); offlineCheckTimer = null; }
    }
}
