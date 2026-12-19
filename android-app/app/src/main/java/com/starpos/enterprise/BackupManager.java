
package com.starpos.enterprise;

import android.content.Context;

public class BackupManager {

    private BackupManager() {
        // Private constructor
    }

    /**
     * Schedule automatic database backup.
     */
    public static void scheduleAutomaticBackup(Context context) {

        if (context == null) {
            return;
        }

        Context appContext = context.getApplicationContext();

        AutomaticBackupWorkScheduler.schedule(appContext);
    }
}
