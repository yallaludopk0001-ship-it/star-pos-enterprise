
package com.starpos.enterprise;

import android.app.Application;
import android.util.Log;

public class StarPosApplication extends Application {

    private static final String TAG = "STAR_POS_RESTORE";

    @Override
    public void onCreate() {
        super.onCreate();

        try {

            DatabaseRestoreManager restoreManager =
                    new DatabaseRestoreManager(this);

            if (restoreManager.hasPendingRestore()) {

                Log.i(TAG, "Pending restore detected.");

                boolean restored =
                        restoreManager.applyPendingRestore();

                if (restored) {
                    Log.i(
                            TAG,
                            "DATABASE RESTORE COMPLETED SUCCESSFULLY."
                    );
                }

            } else {

                Log.i(TAG, "No pending restore found.");
            }

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "DATABASE RESTORE FAILED.",
                    e
            );
        }
    }
}
