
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

    /*
     * If the worker stops or times out, the backup manager
     * may still be working in the background.
     *
     * Keep the job leased for longer before recovery can
     * make it available to another worker.
     */

    private static final long RECOVERY_LEASE_DURATION =
            TimeUnit.HOURS.toMillis(1);

    private static final int MAX_TOTAL_ATTEMPTS = 8;

    private static final int MAX_RETRY_DELAY_SECONDS = 3600;

    private static final String[] REQUIRED_TABLES = {
            "products",
            "sales",
            "sale_items",
            "suppliers",
            "purchases",
            "purchase_items",
            "customers",
            "customer_transactions"
    };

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

        try {

            // STEP 1: OPEN BACKUP QUEUE

            queue = BackupQueueDatabase.getInstance(context);

            // STEP 2: RECOVER EXPIRED JOBS

            int recovered =
                    queue.recoverExpiredRunningJobs();

            if (recovered > 0) {

                Log.w(
                        TAG,
                        "Recovered expired backup jobs: " + recovered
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

                /*
                 * finally will check whether a future
                 * pending job needs to be scheduled.
                 */

                return Result.success();
            }

            final long jobId = job.id;

            Log.i(
                    TAG,
                    "Backup job claimed. ID: " + jobId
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

            final BackupQueueDatabase activeQueue = queue;

            leaseTask = leaseExecutor.scheduleAtFixedRate(
                    () -> {

                        try {

                            if (isStopped()) {
                                return;
                            }

                            boolean renewed =
                                    activeQueue.extendLease(
                                            jobId,
                                            LEASE_DURATION
                                    );

                            if (!renewed) {

                                Log.w(
                                        TAG,
                                        "Lease renewal failed. Job: "
                                                + jobId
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

            // STEP 5: START AUTOMATIC BACKUP

            CountDownLatch latch =
                    new CountDownLatch(1);

            AtomicReference<File> backupFile =
                    new AtomicReference<>();

            AtomicReference<String> backupError =
                    new AtomicReference<>();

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

            // STEP 6: WAIT FOR BACKUP RESULT

            long deadline =
                    System.nanoTime()
                            + TimeUnit.MILLISECONDS.toNanos(
                                    BACKUP_TIMEOUT
                            );

            while (latch.getCount() > 0) {

                if (isStopped()) {

                    Log.w(
                            TAG,
                            "Worker stopped. Job will be recovered later."
                    );

                    extendLeaseForRecovery(queue, jobId);

                    return Result.success();
                }

                long remaining =
                        deadline - System.nanoTime();

                if (remaining <= 0) {
                    break;
                }

                latch.await(
                        Math.min(
                                TimeUnit.NANOSECONDS.toMillis(
                                        remaining
                                ) + 1,
                                1000
                        ),
                        TimeUnit.MILLISECONDS
                );
            }

            // STEP 7: HANDLE TIMEOUT

            if (latch.getCount() > 0) {

                Log.e(
                        TAG,
                        "Backup timeout. Job left leased for recovery."
                );

                /*
                 * Do not mark retry here.
                 * The backup manager may still be writing.
                 */

                extendLeaseForRecovery(queue, jobId);

                return Result.success();
            }

            // STEP 8: CHECK BACKUP RESULT

            File completedFile = backupFile.get();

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

            // STEP 9: CHECK FILE

            if (!completedFile.exists()
                    || !completedFile.isFile()
                    || completedFile.length() <= 0) {

                return handleFailure(
                        queue,
                        job,
                        "Backup file is missing or empty."
                );
            }

            // STEP 10: VERIFY SQLITE DATABASE

            String integrityError =
                    verifyDatabase(completedFile);

            if (integrityError != null) {

                return handleFailure(
                        queue,
                        job,
                        integrityError
                );
            }

            // STEP 11: CALCULATE SHA-256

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

            // STEP 12: SAVE COMPLETED JOB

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
                    "Backup successfully completed. Job ID: "
                            + job.id
            );

            return Result.success();

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            Log.e(
                    TAG,
                    "Worker interrupted.",
                    e
            );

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

            if (queue != null && job != null) {

                return handleFailure(
                        queue,
                        job,
                        getErrorMessage(e)
                );
            }

            /*
             * If the queue could not be opened or no job
             * was claimed, WorkManager may retry this work.
             */

            return Result.retry();

        } finally {

            // STEP 13: STOP LEASE RENEWAL

            if (leaseTask != null) {

                leaseTask.cancel(false);
            }

            if (leaseExecutor != null) {

                leaseExecutor.shutdownNow();
            }

            /*
             * STEP 14:
             * Schedule the next pending job.
             *
             * Scheduler reads the next attempt time
             * from BackupQueueDatabase.
             */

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
                        "Recovery lease extended for job: "
                                + jobId
                );

            } else {

                Log.w(
                        TAG,
                        "Could not extend recovery lease for job: "
                                + jobId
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

            int nextAttempt = job.attempts + 1;

            if (nextAttempt >= MAX_TOTAL_ATTEMPTS) {

                boolean failed =
                        queue.markFailed(
                                job.id,
                                error
                        );

                if (!failed) {

                    Log.e(
                            TAG,
                            "Could not mark job permanently failed: "
                                    + job.id
                    );

                    return Result.retry();
                }

                Log.e(
                        TAG,
                        "Maximum backup attempts reached. Job: "
                                + job.id
                );

                /*
                 * The permanent failure has been saved
                 * in the queue. This worker has completed
                 * its processing successfully.
                 */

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
                        "Could not save retry status for job: "
                                + job.id
                );

                return Result.retry();
            }

            Log.w(
                    TAG,
                    "Backup retry saved. Attempt: "
                            + nextAttempt
            );

            /*
             * Do not use Result.retry() here.
             *
             * The queue stores the retry time.
             * finally schedules the next worker using that time.
             */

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

            int version = cursor.getInt(0);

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

                    return "Required database table missing: "
                            + table;
                }
            }

            // ALL CHECKS PASSED

            return null;

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "SQLite verification failed.",
                    e
            );

            return "Database verification error: "
                    + getErrorMessage(e);

        } finally {

            if (cursor != null) {

                try {
                    cursor.close();
                } catch (Exception ignored) {
                    // Ignore cursor close failure.
                }
            }

            if (database != null && database.isOpen()) {

                try {
                    database.close();
                } catch (Exception ignored) {
                    // Ignore database close failure.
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

        String message = e.getMessage();

        if (message == null ||
                message.trim().isEmpty()) {

            message = e.getClass().getSimpleName();
        }

        if (message.length() > 2000) {

            message = message.substring(0, 2000);
        }

        return message;
    }
}
