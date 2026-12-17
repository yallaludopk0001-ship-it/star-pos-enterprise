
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

    private static final String TAG = "STAR_BACKUP_SCHEDULER";

    private static final String WORK_NAME =
            "STAR_POS_AUTO_BACKUP";

    private static final String RECOVERY_WORK_NAME =
            "STAR_POS_BACKUP_RECOVERY";

    private static final long INITIAL_DELAY_SECONDS = 3;

    private static final long RETRY_DELAY_SECONDS = 30;

    private static final long RECOVERY_INTERVAL_MINUTES = 15;

    private AutomaticBackupWorkScheduler() {
        // Utility class
    }

    // -------------------------------------------------
    // SCHEDULE BACKUP
    // -------------------------------------------------

    public static void schedule(@NonNull Context context) {

        Context appContext = context.getApplicationContext();

        try {

            WorkManager workManager =
                    WorkManager.getInstance(appContext);

            // Ensure periodic recovery is registered.

            scheduleRecoveryInternal(workManager);

            // No network required for local database backup.

            Constraints constraints = new Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                    .setRequiresBatteryNotLow(false)
                    .setRequiresCharging(false)
                    .build();

            OneTimeWorkRequest backupRequest =
                    new OneTimeWorkRequest.Builder(
                            AutomaticBackupWorker.class
                    )
                    .setInitialDelay(
                            INITIAL_DELAY_SECONDS,
                            TimeUnit.SECONDS
                    )
                    .setConstraints(constraints)
                    .setBackoffCriteria(
                            BackoffPolicy.EXPONENTIAL,
                            RETRY_DELAY_SECONDS,
                            TimeUnit.SECONDS
                    )
                    .addTag(TAG)
                    .addTag("STAR_POS_LOCAL_BACKUP")
                    .build();

            /*
             * APPEND_OR_REPLACE:
             * - Does not cancel a running worker.
             * - Adds new work after the existing unique chain.
             * - Replaces a failed/cancelled chain safely.
             */

            workManager.enqueueUniqueWork(
                    WORK_NAME,
                    ExistingWorkPolicy.APPEND_OR_REPLACE,
                    backupRequest
            );

            Log.i(
                    TAG,
                    "Backup work successfully scheduled."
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

    private static void scheduleRecoveryInternal(
            WorkManager workManager
    ) {

        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
                .setRequiresBatteryNotLow(false)
                .setRequiresCharging(false)
                .build();

        PeriodicWorkRequest recoveryRequest =
                new PeriodicWorkRequest.Builder(
                        AutomaticBackupWorker.class,
                        RECOVERY_INTERVAL_MINUTES,
                        TimeUnit.MINUTES
                )
                .setConstraints(constraints)
                .setBackoffCriteria(
                        BackoffPolicy.EXPONENTIAL,
                        RETRY_DELAY_SECONDS,
                        TimeUnit.SECONDS
                )
                .addTag(TAG)
                .addTag("STAR_POS_BACKUP_RECOVERY")
                .build();

        /*
         * KEEP prevents duplicate periodic recovery workers.
         */

        workManager.enqueueUniquePeriodicWork(
                RECOVERY_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                recoveryRequest
        );

        Log.i(
                TAG,
                "Periodic backup recovery registered."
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
                    "Scheduled backup work cancellation requested."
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
