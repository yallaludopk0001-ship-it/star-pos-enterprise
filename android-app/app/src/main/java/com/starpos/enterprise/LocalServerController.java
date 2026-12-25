package com.starpos.enterprise;

import android.app.Activity;
import android.content.Context;
import.content.Intent;
import android.util.Log;

import androidx.annotation.Nullable;

/**
 * Controller for the Business Admin local server service.
 * Handles starting, stopping, and monitoring the local server.
 * Provides a simple API for the Business app to control the server.
 */
public class LocalServerController {

    private static final String TAG = "LocalServerController";

    /**
     * Start the local business server foreground service.
     * This should be called after successful Business license activation
     * and Business Admin login.
     * 
     * @param context the application context
     * @param businessId the Business ID (from the central license)
     * @param businessLicenseKey the Business License Key
     * @return true if the server was started successfully, false otherwise
     */
    @Nullable
    public static boolean start(Context context, long businessId, String businessLicenseKey) {
        if (context == null) {
            Log.e(TAG, "Context is null cannot start local server");
            return false;
        }

        // Check if the local server is already running
        if (LocalServerService.isLocalServerRunning(context)) {
            Log.i(TAG, "Local server already running");
            return true;
        }

        // Initialize defaults if not already done
        LocalServerConfig.initializeDefaults(context);

        // Start the foreground service
        Intent serviceIntent = LocalServerService.startLocalServerService(
                context, businessId, businessLicenseKey);

        if (serviceIntent == null) {
            Log.e(TAG, "Failed to create service intent");
            return false;
        }

        //noinspection deprecation
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent);
        } else {
            context.startService(serviceIntent);
        }

        // Wait briefly and check if the service is actually running
        // In production, would use a proper callback or interface
        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        boolean isRunning = LocalServerService.isLocalServerRunning(context);
        if (isRunning) {
            Log.i(TAG, "Local Business Server started successfully via controller");
        } else {
            Log.w(TAG, "Local server start did not result in running service");
        }

        return isRunning;
    }

    /**
     * Stop the local business server.
     * 
     * @param context the application context
     * @return true if the server was stopped successfully
     */
    public static boolean stop(Context context) {
        if (context == null) {
            Log.e(TAG, "Context is null cannot stop local server");
            return false;
        }

        // Stop the service
        Intent serviceIntent = LocalServerService.stopLocalServerService(context);

        if (serviceIntent == null) {
            Log.e(TAG, "Failed to create stop intent");
            return false;
        }

        context.stopService(serviceIntent);

        // Wait briefly and verify
        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        boolean wasRunning = LocalServerService.isLocalServerRunning(context);
        if (!wasRunning) {
            Log.i(TAG, "Local Business Server stopped successfully");
        } else {
            Log.w(TAG, "Local server stop did not result in stopped service");
        }

        return !wasRunning;
    }

    /**
     * Check if the local server is currently running.
     * 
     * @param context the application context
     * @return true if the server is running
     */
    public static boolean isRunning(Context context) {
        if (context == null) {
            return false;
        }
        return LocalServerService.isLocalServerRunning(context);
    }

    /**
     * Get the current server URL if the server is running.
     * 
     * @param context the application context
     * @return the server URL, or null if not running
     */
    @Nullable
    public static String getServerUrl(Context context) {
        if (context == null) {
            return null;
        }
        return LocalServerService.getCurrentServerUrl(context);
    }

    /**
     * Ping the local server to verify it's responding.
     * 
     * @param context the application context
     * @return true if the server responds to ping
     */
    public static boolean ping(Context context) {
        if (context == null) {
            return false;
        }
        return LocalServerService.pingServer(context);
    }

    /**
     * Get the cached business data from the local server.
     * 
     * @param context the application context
     * @return business data object, or null if not available
     */
    @Nullable
    public static android.os.Bundle getCachedBusinessData(Context context) {
        if (context == null) {
            return null;
        }
        String serverUrl = LocalServerService.getCurrentServerUrl(context);
        if (serverUrl == null || serverUrl.isEmpty()) {
            return null;
        }

        // Try to get status from the server
        try {
            java.net.URL url = new java.net.URL(serverUrl + "/status");
            java.net.HttpURLConnection connection =
                    (java.net.HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);

            int responseCode = connection.getResponseCode();
            if (responseCode == 200) {
                java.io.InputStream in = connection.getInputStream();
                java.util.Scanner scanner = new java.util.Scanner(in).useDelimiter("\\A");
                String json = scanner.hasNext() ? scanner.next() : "{}";

                android.os.Bundle data = new android.os.Bundle();
                data.putString("status", "running");
                data.putLong("business_id", -1);
                // Parse the JSON to extract business_id and license_key
                // In production, use proper JSON parsing
                return data;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error getting cached business data", e);
        }

        return null;
    }