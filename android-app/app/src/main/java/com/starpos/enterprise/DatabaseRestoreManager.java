
package com.starpos.enterprise;

import android.content.Context;

public class DatabaseRestoreManager {

    private final Context appContext;

    public DatabaseRestoreManager(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public boolean hasPendingRestore() {
        // Pending restore detection will be added
        // after the safety validation system is ready.
        return false;
    }
}
