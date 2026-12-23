package com.starpos.enterprise;

import android.content.Context;
import android.os.Build;
import android.provider.Settings;

/**
 * Stable device identity for license / device registration.
 * The raw Android ID is never stored: only a salted SHA-256 hash.
 */
public final class DeviceIdentity {

    private DeviceIdentity() {
    }

    public static String deviceId(Context context) {
        String androidId = Settings.Secure.getString(
            context.getContentResolver(),
            Settings.Secure.ANDROID_ID
        );

        if (androidId == null || androidId.trim().isEmpty()) {
            androidId = "unknown-device";
        }

        return PasswordHasher.sha256(
            "starpos-device:" + androidId
        ).substring(0, 32);
    }

    public static String deviceName() {
        return Build.MANUFACTURER + " " + Build.MODEL;
    }

    public static String appVersion(Context context) {
        try {
            return context.getPackageManager()
                .getPackageInfo(context.getPackageName(), 0)
                .versionName;
        } catch (Exception e) {
            return "unknown";
        }
    }
}
