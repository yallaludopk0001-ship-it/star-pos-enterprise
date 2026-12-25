package com.starpos.enterprise;

/**
 * Configuration for the Business Admin local server.
 * Reads from app preferences and determines if the local server
 * should be started and its configuration.
 */
public class LocalServerConfig {

    // Shared preferences keys
    private static final String PREFS_NAME = "LocalServerConfig";
    private static final String KEY_SERVER_ENABLED = "server_enabled";
    private static final String KEY_MAX_CONNECTIONS = "max_connections";
    private static final String KEY_AUTO_RESTART = "auto_restart";
    private static final String KEY_SESSION_TIMEOUT = "session_timeout";

    /**
     * Check if the local server should be enabled for this Business app instance.
     * 
     * @param context the application context
     * @return true if the local server should be started
     */
    public static boolean isServerEnabled(Context context) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_SERVER_ENABLED, true);
    }

    /**
     * Set whether the local server should be enabled.
     * 
     * @param context the application context
     * @param enabled true to enable the local server
     */
    public static void setServerEnabled(Context context, boolean enabled) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_SERVER_ENABLED, enabled).apply();
    }

    /**
     * Get the maximum number of concurrent client connections.
     * 
     * @param context the application context
     * @return max connections (default 5)
     */
    public static int getMaxConnections(Context context) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getInt(KEY_MAX_CONNECTIONS, 5);
    }

    /**
     * Set the maximum number of concurrent client connections.
     * 
     * @param context the application context
     * @param max max connections
     */
    public static void setMaxConnections(Context context, int max) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putInt(KEY_MAX_CONNECTIONS, max).apply();
    }

    /**
     * Get the auto-restart preference.
     * When true, the server will attempt to restart after device reboot.
     * 
     * @param context the application context
     * @return true if auto-restart is enabled
     */
    public static boolean isAutoRestartEnabled(Context context) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_AUTO_RESTART, true);
    }

    /**
     * Set the auto-restart preference.
     * 
     * @param context the application context
     * @param enabled true to enable auto-restart
     */
    public static void setAutoRestartEnabled(Context context, boolean enabled) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_AUTO_RESTART, enabled).apply();
    }

    /**
     * Get the session timeout in seconds before an idle client connection
     * is automatically terminated.
     * 
     * @param context the application context
     * @return session timeout in seconds (default 300 = 5 minutes)
     */
    public static int getSessionTimeout(Context context) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getInt(KEY_SESSION_TIMEOUT, 300);
    }

    /**
     * Set the session timeout in seconds.
     * 
     * @param context the application context
     * @param timeout session timeout in seconds
     */
    public static void setSessionTimeout(Context context, int timeout) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putInt(KEY_SESSION_TIMEOUT, timeout).apply();
    }

    /**
     * Default initialization - called when the app first installs.
     * Sets default configuration values.
     * 
     * @param context the application context
     */
    public static void initializeDefaults(Context context) {
        SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        boolean alreadyInitialized = prefs.getBoolean("already_initialized", false);

        if (!alreadyInitialized) {
            // Set defaults
            prefs.edit()
                .putBoolean(KEY_SERVER_ENABLED, true)
                .putInt(KEY_MAX_CONNECTIONS, 5)
                .putBoolean(KEY_AUTO_RESTART, true)
                .putInt(KEY_SESSION_TIMEOUT, 300)
                .putBoolean("already_initialized", true)
                .apply();
        }
    }