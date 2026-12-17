
package com.starpos.enterprise;

import android.app.Application;
import android.util.Log;

public class StarPosApplication extends Application {

    private static final String TAG = "STAR_POS_STARTUP";

    @Override
    public void onCreate() {
        super.onCreate();

        // =============================================
        // STEP 1: DATABASE RESTORE AND RECOVERY
        // =============================================

        DatabaseRestoreManager restoreManager =
                new DatabaseRestoreManager(this);

        try {

            boolean recovered =
                    restoreManager.recoverInterruptedRestore();

            if (recovered) {

                Log.i(
                        TAG,
                        "INTERRUPTED RESTORE RECOVERED."
                );
            }

            if (restoreManager.hasPendingRestore()) {

                Log.i(
                        TAG,
                        "PENDING DATABASE RESTORE DETECTED."
                );

                boolean restored =
                        restoreManager.applyPendingRestore();

                if (!restored) {

                    throw new IllegalStateException(
                            "Pending database restore failed."
                    );
                }

                Log.i(
                        TAG,
                        "DATABASE RESTORE COMPLETED."
                );
            }

            Log.i(
                    TAG,
                    "DATABASE STARTUP VERIFICATION COMPLETED."
            );

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "DATABASE RECOVERY FAILED.",
                    e
            );

            throw new IllegalStateException(
                    "STAR POS database recovery failed. "
                            + "App startup has been blocked.",
                    e
            );
        }

        // =============================================
        // STEP 2: BACKUP QUEUE RECOVERY
        // =============================================

        try {

            BackupQueueDatabase queue =
                    BackupQueueDatabase.getInstance(this);

            if (!queue.isDatabaseAccessible()) {

                Log.e(
                        TAG,
                        "BACKUP QUEUE DATABASE HEALTH CHECK FAILED."
                );

            } else {

                int recoveredJobs =
                        queue.recoverExpiredRunningJobs();

                Log.i(
                        TAG,
                        "EXPIRED BACKUP JOBS RECOVERED: "
                                + recoveredJobs
                );

                // =====================================
                // STEP 3: REGISTER PERIODIC RECOVERY
                // =====================================

                AutomaticBackupWorkScheduler.scheduleRecovery(
                        this
                );

                // =====================================
                // STEP 4: SCHEDULE PENDING BACKUPS
                // =====================================

                int pendingJobs =
                        queue.getPendingCount();

                if (pendingJobs > 0) {

                    AutomaticBackupWorkScheduler.schedule(this);

                    Log.i(
                            TAG,
                            "PENDING BACKUP JOBS SCHEDULED: "
                                    + pendingJobs
                    );

                } else {

                    Log.i(
                            TAG,
                            "NO PENDING BACKUP JOBS."
                    );
                }
            }

        } catch (Exception e) {

            // Backup queue errors must not automatically
            // block access to the main POS application.

            Log.e(
                    TAG,
                    "BACKUP QUEUE STARTUP RECOVERY FAILED.",
                    e
            );
        }

        // =============================================
        // STEP 5: STARTUP COMPLETED
        // =============================================

        Log.i(
                TAG,
                "STAR POS APPLICATION STARTUP COMPLETED."
        );
    }
}
