package com.starpos.enterprise;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * App-private Employee activation state.  First launch collects Server URL,
 * Employee License Key, username and password; once activated only username
 * and password are shown, while the license key / Business server identity
 * stay pinned here.
 */
public final class EmployeeActivationStore {

    private static final String PREFS = "STAR_POS_EMPLOYEE_ACTIVATION";
    private static final String KEY_ACTIVATED = "activated";
    private static final String KEY_LICENSE_KEY = "employee_license_key";
    private static final String KEY_SERVER_URL = "business_server_url";
    private static final String KEY_BUSINESS_ID = "business_id";
    private static final String KEY_SERVER_KEY_HASH = "server_key_hash";
    private static final String KEY_USERNAME = "username";

    private EmployeeActivationStore() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isActivated(Context context) {
        return prefs(context).getBoolean(KEY_ACTIVATED, false);
    }

    public static String getLicenseKey(Context context) {
        return prefs(context).getString(KEY_LICENSE_KEY, "");
    }

    public static String getServerUrl(Context context) {
        return prefs(context).getString(KEY_SERVER_URL, "");
    }

    public static long getBusinessId(Context context) {
        return prefs(context).getLong(KEY_BUSINESS_ID, 0);
    }

    public static String getServerKeyHash(Context context) {
        return prefs(context).getString(KEY_SERVER_KEY_HASH, "");
    }

    public static String getUsername(Context context) {
        return prefs(context).getString(KEY_USERNAME, "");
    }

    public static void saveActivation(
        Context context,
        String serverUrl,
        String licenseKey,
        long businessId,
        String serverPublicKeyHash,
        String username
    ) {
        prefs(context).edit()
            .putBoolean(KEY_ACTIVATED, true)
            .putString(KEY_SERVER_URL, serverUrl)
            .putString(KEY_LICENSE_KEY, licenseKey)
            .putLong(KEY_BUSINESS_ID, businessId)
            .putString(KEY_SERVER_KEY_HASH, serverPublicKeyHash)
            .putString(KEY_USERNAME, username)
            .apply();
    }

    public static void saveUsername(Context context, String username) {
        prefs(context).edit().putString(KEY_USERNAME, username).apply();
    }

    public static void clear(Context context) {
        prefs(context).edit().clear().apply();
    }
}
