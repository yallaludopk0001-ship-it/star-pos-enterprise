package com.starpos.enterprise;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.annotation.Nullable;

/**
 * Controller for the Business Admin local server service.
 * Handles starting, stopping, and monitoring the local server.
 */
public class LocalServerController {

    private static final String TAG = "LocalServerController";

    public static boolean isBusinessApp(Context context) {
        return context != null && "business".equals(BuildConfig.FLAVOR);
    }

    public static boolean start(Context context) {
        if (context == null || !isBusinessApp(context)) return false;
        android.content.SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences("STAR_POS_LICENSE", Context.MODE_PRIVATE);
        long businessId = prefs.getLong("business_id", -1);
        String licenseKey = LocalServerConfig.getBusinessLicenseKey(context);
        if (businessId < 0 || licenseKey == null || licenseKey.isEmpty()) {
            Log.w(TAG, "Business activation data is not available; local server not started");
            return false;
        }
        return start(context, businessId, licenseKey);
    }

    public static boolean start(Context context, long businessId, String businessLicenseKey) {
        if (context == null) {
            Log.e(TAG, "Context is null; cannot start local server");
            return false;
        }
        if (LocalServerService.isLocalServerRunning(context)) {
            return true;
        }
        LocalServerConfig.initializeDefaults(context);
        Intent serviceIntent = LocalServerService.startLocalServerService(
                context, businessId, businessLicenseKey);
        if (serviceIntent == null) {
            Log.e(TAG, "Failed to create service intent");
            return false;
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent);
        } else {
            context.startService(serviceIntent);
        }

        // Service startup and socket binding happen on a background thread.
        // Wait briefly for the actual bind result instead of checking the
        // volatile flag immediately after startService().
        long deadline = android.os.SystemClock.elapsedRealtime() + 3000L;
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            if (LocalServerService.isLocalServerRunning(context)) {
                return true;
            }
            try {
                Thread.sleep(100L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        Log.w(TAG, "Local server did not become ready within 3 seconds");
        return false;
    }

    public static boolean stop(Context context) {
        if (context == null) return false;
        Intent serviceIntent = LocalServerService.stopLocalServerService(context);
        if (serviceIntent == null) return false;
        context.stopService(serviceIntent);
        return !LocalServerService.isLocalServerRunning(context);
    }

    public static boolean isRunning(Context context) {
        return context != null && LocalServerService.isLocalServerRunning(context);
    }

    @Nullable
    public static String getServerUrl(Context context) {
        return context == null ? null : LocalServerService.getCurrentServerUrl(context);
    }

    public static boolean ping(Context context) {
        return context != null && LocalServerService.pingServer(context);
    }

    @Nullable
    public static android.os.Bundle getCachedBusinessData(Context context) {
        if (context == null) return null;
        String serverUrl = LocalServerService.getCurrentServerUrl(context);
        if (serverUrl == null || serverUrl.isEmpty()) return null;
        try {
            java.net.URL url = new java.net.URL(serverUrl + "/status");
            java.net.HttpURLConnection connection =
                    (java.net.HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);
            if (connection.getResponseCode() == 200) {
                StringBuilder body = new StringBuilder();
                try (java.io.BufferedReader reader = new java.io.BufferedReader(
                        new java.io.InputStreamReader(connection.getInputStream(),
                                java.nio.charset.StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) body.append(line);
                }
                android.os.Bundle data = new android.os.Bundle();
                data.putString("status", "running");
                data.putString("response", body.toString());
                return data;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error getting cached business data", e);
        }
        return null;
    }
}
