package com.starpos.enterprise;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restores the Business local server after reboot or app update. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)) {
            if (LocalServerController.isBusinessApp(context)
                    && LocalServerConfig.isServerEnabled(context)) {
                LocalServerController.start(context);
            }
        }
    }
}
