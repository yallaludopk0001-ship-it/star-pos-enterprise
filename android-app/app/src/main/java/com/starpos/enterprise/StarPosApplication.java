package com.starpos.enterprise;

import android.app.Application;
import android.util.Log;

public class StarPosApplication extends Application {

    private static final String TAG = "STAR_POS_RESTORE";

    @Override
    public void onCreate() {
        super.onCreate();

        DatabaseRestoreManager restoreManager =
                new DatabaseRestoreManager(this);

        try {

            // STEP 1: Recover an interrupted restore.

            boolean recovered =
                    restoreManager.recoverInterruptedRestore();

            if (recovered) {
                Log.i(TAG,
                        "INTERRUPTED RESTORE RECOVERED SUCCESSFULLY.");
            }

            // STEP 2: Check for a pending restore.

            if (restoreManager.hasPendingRestore()) {

                Log.i(TAG,
                        "PENDING DATABASE RESTORE DETECTED.");

                // STEP 3: Apply the pending database.

                boolean restored =
                        restoreManager.applyPendingRestore();

                if (!restored) {
                    throw new IllegalStateException(
                            "Pending database restore was not completed."
                    );
                }

                Log.i(TAG,
                        "DATABASE RESTORE COMPLETED SUCCESSFULLY.");
            }

            // STEP 4: Startup verification completed.

            Log.i(TAG,
                    "STAR POS DATABASE STARTUP CHECK COMPLETED.");

        } catch (Exception e) {

            Log.e(TAG,
                    "DATABASE RECOVERY FAILED. STARTUP BLOCKED.",
                    e);

            // Do not allow the app to use an uncertain database.

            throw new IllegalStateException(
                    "STAR POS database recovery failed. "
                            + "Do not continue using the app.",
                    e
            );
        }
    }
}