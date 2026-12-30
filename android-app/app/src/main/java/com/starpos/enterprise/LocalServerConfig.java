package com.starpos.enterprise;

import android.content.Context;
import android.content.SharedPreferences;

/** Configuration for the Business Admin local server. */
public class LocalServerConfig {
    private static final String PREFS_NAME = "LocalServerConfig";
    private static final String KEY_SERVER_ENABLED = "server_enabled";
    private static final String KEY_MAX_CONNECTIONS = "max_connections";
    private static final String KEY_AUTO_RESTART = "auto_restart";
    private static final String KEY_SESSION_TIMEOUT = "session_timeout";

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean isServerEnabled(Context context) {
        return prefs(context).getBoolean(KEY_SERVER_ENABLED, true);
    }

    public static void setServerEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_SERVER_ENABLED, enabled).apply();
    }

    public static int getMaxConnections(Context context) {
        return prefs(context).getInt(KEY_MAX_CONNECTIONS, 5);
    }

    public static void setMaxConnections(Context context, int max) {
        prefs(context).edit().putInt(KEY_MAX_CONNECTIONS, max).apply();
    }

    public static boolean isAutoRestartEnabled(Context context) {
        return prefs(context).getBoolean(KEY_AUTO_RESTART, true);
    }

    public static void setAutoRestartEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_AUTO_RESTART, enabled).apply();
    }

    public static int getSessionTimeout(Context context) {
        return prefs(context).getInt(KEY_SESSION_TIMEOUT, 300);
    }

    public static void setSessionTimeout(Context context, int timeout) {
        prefs(context).edit().putInt(KEY_SESSION_TIMEOUT, timeout).apply();
    }

    public static void initializeDefaults(Context context) {
        SharedPreferences preferences = prefs(context);
        if (!preferences.getBoolean("already_initialized", false)) {
            preferences.edit()
                    .putBoolean(KEY_SERVER_ENABLED, true)
                    .putInt(KEY_MAX_CONNECTIONS, 5)
                    .putBoolean(KEY_AUTO_RESTART, true)
                    .putInt(KEY_SESSION_TIMEOUT, 300)
                    .putBoolean("already_initialized", true)
                    .apply();
        }
    }

    public static String getBusinessLicenseKey(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences("STAR_POS_LICENSE", Context.MODE_PRIVATE)
                .getString("license_key", "");
    }
}
