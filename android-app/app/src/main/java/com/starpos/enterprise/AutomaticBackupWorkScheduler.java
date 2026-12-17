
package com.starpos.enterprise;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

public final class AutomaticBackupWorkScheduler {

    private static final String TAG =
            "STAR_BACKUP_SCHEDULER";

    private static final String WORK_NAME =
            "STAR_POS_AUTO_BACKUP";

    private static final String RECOVERY_WORK_NAME =
            "STAR_POS_BACKUP_RECOVERY";

    private static final String BACKUP_TAG =
            "STAR_POS_LOCAL_BACKUP";

    private static final String RECOVERY_TAG =
            "STAR_POS_BACKUP_RECOVERY";

    private static final long INITIAL_DELAY_SECONDS = 3L;

    private static final long RETRY_DELAY_SECONDS = 30L;

    private static final long RECOVERY_INTERVAL_MINUTES = 15L;

    private static final long MAX_SCHEDULER_DELAY_MILLIS =
            TimeUnit.DAYS.toMillis(30);

    private AutomaticBackupWorkScheduler() {
        // Utility class
    }

    // -------------------------------------------------
    // COMMON CONSTRAINTS
    // -------------------------------------------------

    private static Constraints createConstraints() {

        return new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                .setRequiresBatteryNotLow(false)
                .setRequiresCharging(false)
                .build();
    }

    // -------------------------------------------------
    // GET NEXT BACKUP DELAY
    // -------------------------------------------------

    private static long getNextBackupDelayMillis(
            Context context
    ) {

        long defaultDelay = TimeUnit.SECONDS.toMillis(
                INITIAL_DELAY_SECONDS
        );

        try {

            BackupQueueDatabase queue =
                    BackupQueueDatabase.getInstance(context);

            long nextAttemptAt =
                    queue.getNextPendingAttemptAt();

            if (nextAttemptAt < 0) {
                return defaultDelay;
            }

            long now = System.currentTimeMillis();

            long remaining;

            if (nextAttemptAt <= now) {
                remaining = 0L;
            } else {
                remaining = nextAttemptAt - now;
            }

            remaining = Math.min(
                    remaining,
                    MAX_SCHEDULER_DELAY_MILLIS
            );

            return Math.max(defaultDelay, remaining);

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Could not read next backup attempt time.",
                    e
            );

            return defaultDelay;
        }
    }

    // -------------------------------------------------
    // SCHEDULE BACKUP
    // -------------------------------------------------

    public static void schedule(
            @NonNull Context context
    ) {

        Context appContext =
                context.getApplicationContext();

        try {

            WorkManager workManager =
                    WorkManager.getInstance(appContext);

            scheduleRecoveryInternal(workManager);

            long delayMillis =
                    getNextBackupDelayMillis(appContext);

            OneTimeWorkRequest backupRequest =
                    new OneTimeWorkRequest.Builder(
                            AutomaticBackupWorker.class
                    )
                    .setInitialDelay(
                            delayMillis,
                            TimeUnit.MILLISECONDS
                    )
                    .setConstraints(createConstraints())
                    .setBackoffCriteria(
                            BackoffPolicy.EXPONENTIAL,
                            RETRY_DELAY_SECONDS,
                            TimeUnit.SECONDS
                    )
                    .addTag(TAG)
                    .addTag(BACKUP_TAG)
                    .build();

            /*
             * APPEND_OR_REPLACE:
             *
             * Existing running work is not deliberately cancelled.
             * New work is appended to the unique work chain.
             * A failed or cancelled chain can be replaced.
             */

            workManager.enqueueUniqueWork(
                    WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    backupRequest
            );

            Log.i(
                    TAG,
                    "Automatic backup scheduled. Delay ms: "
                            + delayMillis
            );

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Could not schedule automatic backup.",
                    e
            );
        }
    }

    // -------------------------------------------------
    // SCHEDULE NEXT PENDING BACKUP
    // -------------------------------------------------

    /*
     * Worker should call this after finishing a job.
     *
     * It schedules another worker only when pending jobs exist.
     * The next attempt time is read from BackupQueueDatabase.
     */

    public static void scheduleNext(
            @NonNull Context context
    ) {

        Context appContext =
                context.getApplicationContext();

        try {

            BackupQueueDatabase queue =
                    BackupQueueDatabase.getInstance(appContext);

            int pendingCount =
                    queue.getPendingCount();

            if (pendingCount <= 0) {

                Log.i(
                        TAG,
                        "No pending backup jobs. No follow-up scheduled."
                );

                return;
            }

            Log.i(
                    TAG,
                    "Pending backup jobs found: " + pendingCount
            );

            schedule(appContext);

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Could not schedule next pending backup.",
                    e
            );

            // Periodic recovery remains available.
        }
    }

    // -------------------------------------------------
    // SCHEDULE PERIODIC RECOVERY
    // -------------------------------------------------

    public static void scheduleRecovery(
            @NonNull Context context
    ) {

        try {

            WorkManager workManager =
                    WorkManager.getInstance(
                            context.getApplicationContext()
                    );

            scheduleRecoveryInternal(workManager);

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Could not schedule backup recovery.",
                    e
            );
        }
    }

    // -------------------------------------------------
    // INTERNAL PERIODIC RECOVERY
    // -------------------------------------------------

    private static void scheduleRecoveryInternal(
            WorkManager workManager
    ) {

        PeriodicWorkRequest recoveryRequest =
                new PeriodicWorkRequest.Builder(
                        AutomaticBackupWorker.class,
                        RECOVERY_INTERVAL_MINUTES,
                        TimeUnit.MINUTES
                )
                .setConstraints(createConstraints())
                .setBackoffCriteria(
                        BackoffPolicy.EXPONENTIAL,
                        RETRY_DELAY_SECONDS,
                        TimeUnit.SECONDS
                )
                .addTag(TAG)
                .addTag(RECOVERY_TAG)
                .build();

        /*
         * KEEP:
         * Prevents duplicate periodic recovery requests.
         */

        workManager.enqueueUniquePeriodicWork(
                RECOVERY_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                recoveryRequest
        );

        Log.i(
                TAG,
                "Periodic recovery registered."
        );
    }

    // -------------------------------------------------
    // CANCEL SCHEDULED WORK
    // -------------------------------------------------

    public static void cancelScheduledWork(
            @NonNull Context context
    ) {

        try {

            WorkManager workManager =
                    WorkManager.getInstance(
                            context.getApplicationContext()
                    );

            workManager.cancelUniqueWork(WORK_NAME);

            workManager.cancelUniqueWork(
                    RECOVERY_WORK_NAME
            );

            Log.w(
                    TAG,
                    "Backup work cancellation requested."
            );

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Could not cancel scheduled backup work.",
                    e
            );
        }
    }
}
