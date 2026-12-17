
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
                Log.i(
                        TAG,
                        "INTERRUPTED RESTORE RECOVERED."
                );
            }

            // STEP 2: Apply a newly requested restore.

            if (restoreManager.hasPendingRestore()) {

                Log.i(
                        TAG,
                        "Pending restore detected."
                );

                boolean restored =
                        restoreManager.applyPendingRestore();

                if (restored) {
                    Log.i(
                            TAG,
                            "DATABASE RESTORE COMPLETED SUCCESSFULLY."
                    );
                }
            }

            Log.i(
                    TAG,
                    "STAR POS DATABASE STARTUP CHECK COMPLETED."
            );

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "DATABASE RESTORE FAILED. STARTUP BLOCKED.",
                    e
            );

            throw new IllegalStateException(
                    "STAR POS database recovery failed. " +
                    "Do not continue using the app.",
                    e
            );
        }
    }
}
