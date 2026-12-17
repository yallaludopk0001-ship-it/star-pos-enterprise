
package com.starpos.enterprise;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public class AutomaticBackupWorker extends Worker {

    private static final String TAG =
            "STAR_BACKUP_WORKER";

    // -------------------------------------------------
    // BACKUP SETTINGS
    // -------------------------------------------------

    private static final long LEASE_DURATION =
            TimeUnit.MINUTES.toMillis(10);

    private static final long LEASE_RENEW_INTERVAL =
            TimeUnit.MINUTES.toMillis(2);

    private static final long BACKUP_TIMEOUT =
            TimeUnit.MINUTES.toMillis(8);

    private static final long CANCELLATION_WAIT_TIMEOUT =
            TimeUnit.SECONDS.toMillis(90);

    private static final long RECOVERY_LEASE_DURATION =
            TimeUnit.HOURS.toMillis(1);

    private static final int MAX_TOTAL_ATTEMPTS = 8;

    private static final int MAX_RETRY_DELAY_SECONDS = 3600;

    private static final String[] REQUIRED_TABLES = {
            "products",
            "product_code_counter",
            "sales",
            "sale_items",
            "bill_counter",
            "suppliers",
            "purchases",
            "purchase_items",
            "purchase_counter",
            "customers",
            "customer_transactions"
    };

    // -------------------------------------------------
    // ACTIVE WORKER STATE
    // -------------------------------------------------

    private volatile AutomaticBackupManager.BackupHandle
            activeBackupHandle;

    private volatile BackupQueueDatabase activeQueue;

    private volatile long activeJobId = -1;

    // -------------------------------------------------
    // WAIT RESULTS
    // -------------------------------------------------

    private static final int WAIT_COMPLETED = 1;
    private static final int WAIT_CANCELLED = 2;
    private static final int WAIT_STOPPED = 3;
    private static final int WAIT_CANCELLATION_PENDING = 4;

    // -------------------------------------------------
    // CONSTRUCTOR
    // -------------------------------------------------

    public AutomaticBackupWorker(
            @NonNull Context context,
            @NonNull WorkerParameters params
    ) {
        super(context, params);
    }

    // -------------------------------------------------
    // WORKER STOP CALLBACK
    // -------------------------------------------------

    @Override
    public void onStopped() {

        super.onStopped();

        Log.w(
                TAG,
                "Worker stop requested."
        );

        AutomaticBackupManager.BackupHandle handle =
                activeBackupHandle;

        if (handle != null) {

            try {

                handle.cancel();

                Log.w(
                        TAG,
                        "Backup cancellation requested."
                );

            } catch (Exception e) {

                Log.e(
                        TAG,
                        "Backup cancellation request failed.",
                        e
                );
            }
        }

        BackupQueueDatabase queue =
                activeQueue;

        long jobId = activeJobId;

        if (queue != null && jobId > 0) {

            extendLeaseForRecovery(
                    queue,
                    jobId
            );
        }
    }

    // -------------------------------------------------
    // MAIN WORKER
    // -------------------------------------------------

    @NonNull
    @Override
    public Result doWork() {

        Context context = getApplicationContext();

        BackupQueueDatabase queue = null;

        BackupQueueDatabase.BackupJob job = null;

        ScheduledExecutorService leaseExecutor = null;

        ScheduledFuture<?> leaseTask = null;

        AutomaticBackupManager.BackupHandle backupHandle = null;

        try {

            // STEP 1: OPEN BACKUP QUEUE

            queue =
                    BackupQueueDatabase.getInstance(context);

            activeQueue = queue;

            // STEP 2: RECOVER EXPIRED JOBS

            int recovered =
                    queue.recoverExpiredRunningJobs();

            if (recovered > 0) {

                Log.w(
                        TAG,
                        "Recovered expired backup jobs: " +
                                recovered
                );
            }

            if (isStopped()) {
                return Result.success();
            }

            // STEP 3: CLAIM NEXT PENDING JOB

            job = queue.claimNextPendingJob(
                    LEASE_DURATION
            );

            if (job == null) {

                Log.i(
                        TAG,
                        "No due backup job available."
                );

                return Result.success();
            }

            final long jobId = job.id;

            activeJobId = jobId;

            Log.i(
                    TAG,
                    "Backup job claimed. ID: " +
                            jobId
            );

            // STEP 4: START LEASE RENEWAL

            leaseExecutor =
                    Executors.newSingleThreadScheduledExecutor(
                            runnable -> {

                                Thread thread = new Thread(
                                        runnable,
                                        "STAR-Backup-Lease"
                                );

                                thread.setDaemon(true);

                                return thread;
                            }
                    );

            final BackupQueueDatabase activeQueueReference =
                    queue;

            leaseTask = leaseExecutor.scheduleAtFixedRate(
                    () -> {

                        try {

                            if (isStopped()) {
                                return;
                            }

                            boolean renewed =
                                    activeQueueReference.extendLease(
                                            jobId,
                                            LEASE_DURATION
                                    );

                            if (!renewed) {

                                Log.w(
                                        TAG,
                                        "Lease renewal failed. Job: " +
                                                jobId
                                );
                            }

                        } catch (Exception e) {

                            Log.e(
                                    TAG,
                                    "Lease renewal error.",
                                    e
                            );
                        }

                    },
                    LEASE_RENEW_INTERVAL,
                    LEASE_RENEW_INTERVAL,
                    TimeUnit.MILLISECONDS
            );

            // STEP 5: PREPARE CALLBACK

            CountDownLatch latch =
                    new CountDownLatch(1);

            AtomicReference<File> backupFile =
                    new AtomicReference<>();

            AtomicReference<String> backupError =
                    new AtomicReference<>();

            // STEP 6: START BACKUP AND GET HANDLE

            backupHandle =
                    AutomaticBackupManager.createBackup(
                            context,
                            new AutomaticBackupManager.BackupCallback() {

                                @Override
                                public void onSuccess(File file) {

                                    backupFile.set(file);

                                    latch.countDown();
                                }

                                @Override
                                public void onFailure(String error) {

                                    backupError.set(error);

                                    latch.countDown();
                                }
                            }
                    );

            activeBackupHandle = backupHandle;

            // STEP 7: HANDLE STOP RACE

            if (isStopped()) {

                backupHandle.cancel();

                extendLeaseForRecovery(
                        queue,
                        jobId
                );

                return Result.success();
            }

            // STEP 8: WAIT FOR BACKUP

            int waitResult =
                    awaitBackup(
                            backupHandle,
                            latch,
                            queue,
                            jobId
                    );

            if (waitResult == WAIT_STOPPED) {

                Log.w(
                        TAG,
                        "Worker stopped. Backup cancellation requested."
                );

                return Result.success();
            }

            if (waitResult == WAIT_CANCELLATION_PENDING) {

                Log.w(
                        TAG,
                        "Backup cancellation is still finishing. Job left leased."
                );

                return Result.success();
            }

            if (waitResult == WAIT_CANCELLED) {

                Log.w(
                        TAG,
                        "Backup cancelled safely. Saving retry status."
                );

                return handleFailure(
                        queue,
                        job,
                        "Backup cancelled before completion."
                );
            }

            // STEP 9: CHECK CALLBACK RESULT

            File completedFile =
                    backupFile.get();

            if (completedFile == null) {

                String error = backupError.get();

                if (error == null ||
                        error.trim().isEmpty()) {

                    error =
                            "Backup failed without an error message.";
                }

                return handleFailure(
                        queue,
                        job,
                        error
                );
            }

            // STEP 10: CHECK FILE

            if (!completedFile.exists()
                    || !completedFile.isFile()
                    || completedFile.length() <= 0) {

                return handleFailure(
                        queue,
                        job,
                        "Backup file is missing or empty."
                );
            }

            if (isStopped()) {

                extendLeaseForRecovery(
                        queue,
                        jobId
                );

                return Result.success();
            }

            // STEP 11: VERIFY SQLITE DATABASE

            String integrityError =
                    verifyDatabase(completedFile);

            if (integrityError != null) {

                return handleFailure(
                        queue,
                        job,
                        integrityError
                );
            }

            if (isStopped()) {

                extendLeaseForRecovery(
                        queue,
                        jobId
                );

                return Result.success();
            }

            // STEP 12: CALCULATE SHA-256

            String sha256 =
                    AutomaticBackupManager.calculateSHA256(
                            completedFile
                    );

            if (sha256 == null
                    || !sha256.matches("(?i)[0-9a-f]{64}")) {

                return handleFailure(
                        queue,
                        job,
                        "SHA-256 calculation or verification failed."
                );
            }

            if (isStopped()) {

                extendLeaseForRecovery(
                        queue,
                        jobId
                );

                return Result.success();
            }

            // STEP 13: SAVE COMPLETED JOB

            boolean saved =
                    queue.markLocalComplete(
                            job.id,
                            completedFile.getAbsolutePath(),
                            sha256
                    );

            if (!saved) {

                return handleFailure(
                        queue,
                        job,
                        "Could not save completed backup status."
                );
            }

            Log.i(
                    TAG,
                    "Backup successfully completed. Job ID: " +
                            job.id
            );

            return Result.success();

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            Log.e(
                    TAG,
                    "Worker interrupted.",
                    e
            );

            cancelActiveBackup();

            if (queue != null && job != null) {

                extendLeaseForRecovery(
                        queue,
                        job.id
                );
            }

            return Result.success();

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Backup worker error.",
                    e
            );

            cancelActiveBackup();

            if (queue != null && job != null) {

                /*
                 * If backup cancellation has not finished,
                 * do not make the job immediately available.
                 */

                AutomaticBackupManager.BackupHandle handle =
                        activeBackupHandle;

                if (handle != null &&
                        !handle.isFinished()) {

                    extendLeaseForRecovery(
                            queue,
                            job.id
                    );

                    return Result.success();
                }

                return handleFailure(
                        queue,
                        job,
                        getErrorMessage(e)
                );
            }

            return Result.retry();

        } finally {

            // STEP 14: STOP LEASE RENEWAL

            if (leaseTask != null) {

                leaseTask.cancel(false);
            }

            if (leaseExecutor != null) {

                leaseExecutor.shutdownNow();
            }

            activeBackupHandle = null;
            activeQueue = null;
            activeJobId = -1;

            // STEP 15: SCHEDULE NEXT JOB

            try {

                AutomaticBackupWorkScheduler.scheduleNext(
                        context
                );

            } catch (Exception e) {

                Log.e(
                        TAG,
                        "Could not schedule next backup.",
                        e
                );
            }
        }
    }

    // -------------------------------------------------
    // WAIT FOR BACKUP AND CANCELLATION
    // -------------------------------------------------

    private int awaitBackup(
            AutomaticBackupManager.BackupHandle handle,
            CountDownLatch callbackLatch,
            BackupQueueDatabase queue,
            long jobId
    ) throws InterruptedException {

        if (handle == null) {

            throw new IllegalStateException(
                    "Backup handle دستیاب نہیں۔"
            );
        }

        long deadline =
                System.nanoTime()
                        + TimeUnit.MILLISECONDS.toNanos(
                                BACKUP_TIMEOUT
                        );

        while (callbackLatch.getCount() > 0 &&
                !handle.isFinished()) {

            if (isStopped()) {

                handle.cancel();

                extendLeaseForRecovery(
                        queue,
                        jobId
                );

                boolean finished =
                        waitForCancellationFinish(handle);

                if (!finished) {

                    extendLeaseForRecovery(
                            queue,
                            jobId
                    );
                }

                return WAIT_STOPPED;
            }

            long remaining =
                    deadline - System.nanoTime();

            if (remaining <= 0) {

                Log.e(
                        TAG,
                        "Backup timeout. Requesting cancellation."
                );

                handle.cancel();

                boolean finished =
                        waitForCancellationFinish(handle);

                if (finished) {

                    return WAIT_CANCELLED;
                }

                extendLeaseForRecovery(
                        queue,
                        jobId
                );

                return WAIT_CANCELLATION_PENDING;
            }

            callbackLatch.await(
                    Math.min(
                            TimeUnit.NANOSECONDS.toMillis(
                                    remaining
                            ) + 1,
                            500
                    ),
                    TimeUnit.MILLISECONDS
            );
        }

        // Cancellation may suppress the callback.

        if (handle.isCancellationRequested()) {

            boolean finished =
                    waitForCancellationFinish(handle);

            if (finished) {
                return WAIT_CANCELLED;
            }

            extendLeaseForRecovery(
                    queue,
                    jobId
            );

            return WAIT_CANCELLATION_PENDING;
        }

        /*
         * Manager marks the handle finished before posting
         * its callback to the main thread.
         * Give that callback time to arrive.
         */

        if (callbackLatch.getCount() > 0) {

            boolean callbackReceived =
                    callbackLatch.await(
                            5,
                            TimeUnit.SECONDS
                    );

            if (!callbackReceived) {

                throw new IllegalStateException(
                        "Backup finished but callback was not received."
                );
            }
        }

        return WAIT_COMPLETED;
    }

    // -------------------------------------------------
    // WAIT FOR MANAGER TO FINISH CANCELLATION
    // -------------------------------------------------

    private boolean waitForCancellationFinish(
            AutomaticBackupManager.BackupHandle handle
    ) throws InterruptedException {

        if (handle == null) {
            return true;
        }

        long deadline =
                System.nanoTime()
                        + TimeUnit.MILLISECONDS.toNanos(
                                CANCELLATION_WAIT_TIMEOUT
                        );

        while (!handle.isFinished()) {

            long remaining =
                    deadline - System.nanoTime();

            if (remaining <= 0) {
                return false;
            }

            TimeUnit.MILLISECONDS.sleep(250);
        }

        Log.i(
                TAG,
                "Backup manager confirmed operation finished."
        );

        return true;
    }

    // -------------------------------------------------
    // CANCEL ACTIVE BACKUP
    // -------------------------------------------------

    private void cancelActiveBackup() {

        AutomaticBackupManager.BackupHandle handle =
                activeBackupHandle;

        if (handle == null) {
            return;
        }

        try {

            handle.cancel();

            Log.w(
                    TAG,
                    "Active backup cancellation requested."
            );

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Could not cancel active backup.",
                    e
            );
        }
    }

    // -------------------------------------------------
    // EXTEND LEASE FOR SAFE RECOVERY
    // -------------------------------------------------

    private void extendLeaseForRecovery(
            BackupQueueDatabase queue,
            long jobId
    ) {

        try {

            boolean extended =
                    queue.extendLease(
                            jobId,
                            RECOVERY_LEASE_DURATION
                    );

            if (extended) {

                Log.i(
                        TAG,
                        "Recovery lease extended for job: " +
                                jobId
                );

            } else {

                Log.w(
                        TAG,
                        "Could not extend recovery lease for job: " +
                                jobId
                );
            }

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Recovery lease extension error.",
                    e
            );
        }
    }

    // -------------------------------------------------
    // HANDLE FAILED BACKUP
    // -------------------------------------------------

    private Result handleFailure(
            BackupQueueDatabase queue,
            BackupQueueDatabase.BackupJob job,
            String error
    ) {

        try {

            int nextAttempt =
                    job.attempts + 1;

            if (nextAttempt >= MAX_TOTAL_ATTEMPTS) {

                boolean failed =
                        queue.markFailed(
                                job.id,
                                error
                        );

                if (!failed) {

                    Log.e(
                            TAG,
                            "Could not mark job permanently failed: " +
                                    job.id
                    );

                    return Result.retry();
                }

                Log.e(
                        TAG,
                        "Maximum backup attempts reached. Job: " +
                                job.id
                );

                return Result.success();
            }

            boolean updated =
                    queue.markRetry(
                            job.id,
                            error,
                            MAX_RETRY_DELAY_SECONDS
                    );

            if (!updated) {

                Log.e(
                        TAG,
                        "Could not save retry status for job: " +
                                job.id
                );

                return Result.retry();
            }

            Log.w(
                    TAG,
                    "Backup retry saved. Attempt: " +
                            nextAttempt
            );

            return Result.success();

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Could not save backup failure status.",
                    e
            );

            return Result.retry();
        }
    }

    // -------------------------------------------------
    // SQLITE DATABASE VERIFICATION
    // -------------------------------------------------

    private String verifyDatabase(File file) {

        SQLiteDatabase database = null;

        Cursor cursor = null;

        try {

            database = SQLiteDatabase.openDatabase(
                    file.getAbsolutePath(),
                    null,
                    SQLiteDatabase.OPEN_READONLY
            );

            // CHECK 1: SQLITE INTEGRITY

            cursor = database.rawQuery(
                    "PRAGMA integrity_check",
                    null
            );

            if (!cursor.moveToFirst()
                    || !"ok".equalsIgnoreCase(
                            cursor.getString(0)
                    )) {

                return "SQLite integrity check failed.";
            }

            cursor.close();
            cursor = null;

            // CHECK 2: DATABASE VERSION

            cursor = database.rawQuery(
                    "PRAGMA user_version",
                    null
            );

            if (!cursor.moveToFirst()) {

                return "Could not read database version.";
            }

            int version =
                    cursor.getInt(0);

            if (version < 5) {

                return "Backup database version is older than required.";
            }

            cursor.close();
            cursor = null;

            // CHECK 3: REQUIRED TABLES

            for (String table : REQUIRED_TABLES) {

                cursor = database.rawQuery(
                        "SELECT COUNT(*) FROM sqlite_master " +
                                "WHERE type='table' AND name=?",
                        new String[]{table}
                );

                boolean exists =
                        cursor.moveToFirst()
                                && cursor.getInt(0) == 1;

                cursor.close();
                cursor = null;

                if (!exists) {

                    return "Required database table missing: " +
                            table;
                }
            }

            return null;

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "SQLite verification failed.",
                    e
            );

            return "Database verification error: " +
                    getErrorMessage(e);

        } finally {

            if (cursor != null) {

                try {
                    cursor.close();
                } catch (Exception ignored) {
                }
            }

            if (database != null &&
                    database.isOpen()) {

                try {
                    database.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    // -------------------------------------------------
    // ERROR MESSAGE
    // -------------------------------------------------

    private String getErrorMessage(Exception e) {

        if (e == null) {
            return "Unknown backup error.";
        }

        String message =
                e.getMessage();

        if (message == null ||
                message.trim().isEmpty()) {

            message =
                    e.getClass().getSimpleName();
        }

        if (message.length() > 2000) {

            message =
                    message.substring(0, 2000);
        }

        return message;
    }
}
