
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

    private static final String TAG = "STAR_BACKUP_WORKER";

    private static final long LEASE_DURATION =
            TimeUnit.MINUTES.toMillis(10);

    private static final long LEASE_RENEW_INTERVAL =
            TimeUnit.MINUTES.toMillis(2);

    private static final long BACKUP_TIMEOUT =
            TimeUnit.MINUTES.toMillis(8);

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

    public AutomaticBackupWorker(
            @NonNull Context context,
            @NonNull WorkerParameters params
    ) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {

        Context context = getApplicationContext();

        BackupQueueDatabase queue =
                BackupQueueDatabase.getInstance(context);

        BackupQueueDatabase.BackupJob job = null;

        ScheduledExecutorService leaseExecutor = null;

        ScheduledFuture<?> leaseTask = null;

        try {

            // STEP 1: Recover expired jobs

            queue.recoverExpiredRunningJobs();

            // STEP 2: Claim one pending job atomically

            job = queue.claimNextPendingJob(
                    LEASE_DURATION
            );

            if (job == null) {

                Log.i(TAG, "No due backup job available.");

                return Result.success();
            }

            final long jobId = job.id;

            Log.i(TAG, "Claimed backup job: " + jobId);

            // STEP 3: Renew lease while backup is running

            leaseExecutor = Executors.newSingleThreadScheduledExecutor(
                    runnable -> {
                        Thread thread = new Thread(
                                runnable,
                                "STAR-Backup-Lease"
                        );
                        thread.setDaemon(true);
                        return thread;
                    }
            );

            leaseTask = leaseExecutor.scheduleAtFixedRate(
                    () -> {

                        try {

                            boolean renewed = queue.extendLease(
                                    jobId,
                                    LEASE_DURATION
                            );

                            if (!renewed) {
                                Log.w(
                                        TAG,
                                        "Lease renewal failed for job: " + jobId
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

            // STEP 4: Start backup

            CountDownLatch latch = new CountDownLatch(1);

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

            // STEP 5: Wait for result, checking cancellation

            long deadline = System.nanoTime()
                    + TimeUnit.MILLISECONDS.toNanos(BACKUP_TIMEOUT);

            while (latch.getCount() > 0) {

                if (isStopped()) {

                    Log.w(
                            TAG,
                            "Worker stopped. Job will be recovered after lease expiry."
                    );

                    // Do not mark retry here:
                    // the Manager may still be creating the backup.
                    return Result.retry();
                }

                long remaining = deadline - System.nanoTime();

                if (remaining <= 0) {
                    break;
                }

                latch.await(
                        Math.min(
                                TimeUnit.NANOSECONDS.toMillis(remaining) + 1,
                                1000
                        ),
                        TimeUnit.MILLISECONDS
                );
            }

            // STEP 6: Handle timeout

            if (latch.getCount() > 0) {

                Log.e(
                        TAG,
                        "Backup timed out. Job left RUNNING for safe recovery."
                );

                // Do not release the job while the Manager may
                // still be writing its backup.
                return Result.retry();
            }

            // STEP 7: Check backup result

            File completedFile = backupFile.get();

            if (completedFile == null) {

                String error = backupError.get();

                if (error == null || error.trim().isEmpty()) {
                    error = "Backup failed without an error message.";
                }

                return handleFailure(queue, job, error);
            }

            // STEP 8: Check file existence and size

            if (!completedFile.exists()
                    || !completedFile.isFile()
                    || completedFile.length() <= 0) {

                return handleFailure(
                        queue,
                        job,
                        "Backup file is missing or empty."
                );
            }

            // STEP 9: Verify SQLite database

            String integrityError =
                    verifyDatabase(completedFile);

            if (integrityError != null) {

                return handleFailure(
                        queue,
                        job,
                        integrityError
                );
            }

            // STEP 10: Calculate SHA-256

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

            // STEP 11: Save completed job

            boolean saved = queue.markLocalComplete(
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
                    "Backup successfully completed. Job ID: " + job.id
            );

            return Result.success();

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            Log.e(TAG, "Worker interrupted.", e);

            // Leave the running job leased.
            // Recovery will handle it after lease expiry.
            return Result.retry();

        } catch (Exception e) {

            Log.e(TAG, "Backup worker error.", e);

            if (job != null) {

                return handleFailure(
                        queue,
                        job,
                        getErrorMessage(e)
                );
            }

            return Result.retry();

        } finally {

            // Stop lease renewal

            if (leaseTask != null) {
                leaseTask.cancel(false);
            }

            if (leaseExecutor != null) {
                leaseExecutor.shutdownNow();
            }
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

                boolean failed = queue.markFailed(
                        job.id,
                        error
                );

                Log.e(
                        TAG,
                        "Maximum attempts reached. Job ID: " + job.id
                );

                return failed
                        ? Result.failure()
                        : Result.retry();
            }

            boolean updated = queue.markRetry(
                    job.id,
                    error,
                    MAX_RETRY_DELAY_SECONDS
            );

            if (!updated) {

                Log.e(
                        TAG,
                        "Could not update retry status for job: " + job.id
                );

                return Result.retry();
            }

            Log.w(
                    TAG,
                    "Backup retry scheduled. Attempt: " + nextAttempt
            );

            return Result.retry();

        } catch (Exception e) {

            Log.e(TAG, "Could not save failure status.", e);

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

            cursor = database.rawQuery(
                    "PRAGMA integrity_check",
                    null
            );

            if (!cursor.moveToFirst()
                    || !"ok".equalsIgnoreCase(cursor.getString(0))) {

                return "SQLite integrity check failed.";
            }

            cursor.close();
            cursor = null;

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

            // Check required application tables

            for (String table : REQUIRED_TABLES) {

                cursor = database.rawQuery(
                        "SELECT COUNT(*) FROM sqlite_master " +
                                "WHERE type='table' AND name=?",
                        new String[]{table}
                );

                boolean exists = cursor.moveToFirst()
                        && cursor.getInt(0) == 1;

                cursor.close();
                cursor = null;

                if (!exists) {
                    return "Required database table missing: " + table;
                }
            }

            return null;

        } catch (Exception e) {

            Log.e(TAG, "SQLite verification failed.", e);

            return "Database verification error: "
                    + getErrorMessage(e);

        } finally {

            if (cursor != null) {
                cursor.close();
            }

            if (database != null && database.isOpen()) {
                database.close();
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

        if (message == null || message.trim().isEmpty()) {
            message = e.getClass().getSimpleName();
        }

        if (message.length() > 2000) {
            message = message.substring(0, 2000);
        }

        return message;
    }
}
