
package com.starpos.enterprise;

import android.content.Context;

import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

public class AutomaticBackupWorkScheduler {

    private static final String WORK_NAME =
            "STAR_POS_AUTO_BACKUP";

    public static void schedule(Context context) {

        OneTimeWorkRequest backupRequest =
                new OneTimeWorkRequest.Builder(
                        AutomaticBackupWorker.class
                )
                .setInitialDelay(3, TimeUnit.SECONDS)
                .build();

        WorkManager.getInstance(
                context.getApplicationContext()
        ).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                backupRequest
        );
    }
}
