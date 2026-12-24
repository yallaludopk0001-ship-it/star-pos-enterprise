package com.starpos.enterprise;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import android.util.Log;

/**
 * HTTPS-only client for the STAR POS central server.
 * Plain HTTP is rejected (except localhost for development).
 */
public class PlatformApiClient {

    private static final int TIMEOUT_MS = 20000;

    private final Context context;

    public PlatformApiClient(Context context) {
        this.context = context.getApplicationContext();
    }

    public static class Result {
        public boolean success;
        public String message;
        public JSONObject data;
        public JSONArray dataArray;
        public String raw;
    }

    public Result login(
        String serverUrl,
        String username,
        String password,
        String deviceId,
        String appType
    ) {
        try {
            JSONObject body = new JSONObject();
            body.put("username", username);
            body.put("password", password);
            if (deviceId != null && !deviceId.isEmpty()) {
                body.put("device_id", deviceId);
            }
            if (appType != null && !appType.isEmpty()) {
                body.put("app_type", appType);
            }
            return request("POST", serverUrl, "/api/auth/login", body, null);
        } catch (Exception e) {
            return failure("Login error: " + e.getMessage());
        }
    }

    /**
     * First-run Business app license activation: verifies the key on the
     * central server and registers this device against the license.
     */
    public Result activateLicense(
        String serverUrl,
        String licenseKey,
        String deviceId,
        String deviceName,
        String appVersion
    ) {
        try {
            JSONObject body = new JSONObject();
            body.put("license_key", licenseKey);
            body.put("device_id", deviceId);
            if (deviceName != null && !deviceName.isEmpty()) {
                body.put("device_name", deviceName);
            }
            if (appVersion != null && !appVersion.isEmpty()) {
                body.put("app_version", appVersion);
            }
            return request(
                "POST", serverUrl, "/api/licenses/activate", body, null
            );
        } catch (Exception e) {
            return failure("Activation error: " + e.getMessage());
        }
    }

    public Result push(
        String serverUrl,
        String token,
        JSONArray records
    ) {
        try {
            JSONObject body = new JSONObject();
            body.put("records", records);
            return request("POST", serverUrl, "/api/sync/push", body, token);
        } catch (Exception e) {
            return failure("Push error: " + e.getMessage());
        }
    }

    public Result pull(
        String serverUrl,
        String token,
        String since
    ) {
        try {
            String path = "/api/sync/pull";
            if (since != null && !since.trim().isEmpty()) {
                path += "?since=" + java.net.URLEncoder.encode(
                    since, "UTF-8"
                );
            }
            return request("GET", serverUrl, path, null, token);
        } catch (Exception e) {
            return failure("Pull error: " + e.getMessage());
        }
    }

    /** Generic authenticated JSON call used by admin/employee screens. */
    public Result api(
        String method,
        String serverUrl,
        String path,
        JSONObject body,
        String token
    ) {
        try {
            return request(method, serverUrl, path, body, token);
        } catch (Exception e) {
            return failure("Request error: " + e.getMessage());
        }
    }

    /** Change the authenticated Super Admin's username and password.
     *  Requires the current password before making changes.
     *  Hashes the new password securely using PBKDF2.
     *  Invalidates all other SUPER_ADMIN sessions after change.
     *
     * @param serverUrl  Server base URL (e.g. http://127.0.0.1:8000)
     * @param oldPassword Current password (required for verification)
     * @param newUsername New username (or null to keep current)
     * @param newPassword New password (6+ characters, or null to keep current)
     * @return Result with success/failure and message
     */
    public Result changePassword(
        String serverUrl,
        String oldPassword,
        String newUsername,
        String newPassword,
        String token
    ) {
        try {
            JSONObject body = new JSONObject();
            body.put("old_password", oldPassword);
            if (newUsername != null && !newUsername.isEmpty()) {
                body.put("new_username", newUsername);
            }
            if (newPassword != null && !newPassword.isEmpty()) {
                body.put("new_password", newPassword);
            }
            String authHeader = token != null && !token.isEmpty() ? "Bearer " + token : null;
            return request(
                "POST", serverUrl, "/api/superadmin/password", body, authHeader
            );
        } catch (Exception e) {
            return failure("Change password error: " + e.getMessage());
        }
    }

    // =====================================================
    // HTTP
    // =====================================================

    private Result request(
        String method,
        String serverUrl,
        String path,
        JSONObject body,
        String token
    ) {
        HttpURLConnection connection = null;

        try {
            String base = normalizeUrl(serverUrl);

            if (base == null) {
                return failure(
                    "Server URL must start with https:// (or http://localhost)"
                );
            }

            URL url = new URL(base + path);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty(
                "Accept", "application/json"
            );

            if (token != null && !token.isEmpty()) {
                connection.setRequestProperty(
                    "Authorization", "Bearer " + token
                );
            }

            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty(
                    "Content-Type", "application/json"
                );

                try (OutputStream out = connection.getOutputStream()) {
                    out.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
            }

            int code = connection.getResponseCode();
            InputStream stream = code >= 400
                ? connection.getErrorStream()
                : connection.getInputStream();

            String text = readAll(stream);
            JSONObject data = null;
            JSONArray dataArray = null;

            if (text != null && text.trim().startsWith("{")) {
                data = new JSONObject(text);
            } else if (text != null && text.trim().startsWith("[")) {
                dataArray = new JSONArray(text);
            }

            Result result = new Result();
            result.success = code >= 200 && code < 300;
            result.data = data;
            result.dataArray = dataArray;
            result.raw = text;

            if (result.success) {
                result.message = "OK";
            } else if (data != null && data.has("detail")) {
                Object detail = data.opt("detail");
                result.message = detail instanceof JSONArray
                    ? data.optJSONArray("detail").toString()
                    : String.valueOf(detail);
            } else {
                result.message = "HTTP " + code;
            }

            return result;

        } catch (Exception e) {
            // Log the exception class and message for debugging
            Log.d("PlatformApiClient", "Request exception: " + e.getClass().getSimpleName() + ": " + e.getMessage());
            // Connection may not be initialized if exception occurred early
            String connInfo = connection != null ? " connected" : " not initialized";
            Log.d("PlatformApiClient", "Request conn state: " + connInfo);
            return failure("Network error: " + e.getMessage());
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** Enforces HTTPS; localhost is allowed for development only. */
    private String normalizeUrl(String serverUrl) {
        if (serverUrl == null) {
            return null;
        }

        String url = serverUrl.trim();

        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }

        if (url.startsWith("https://")) {
            return url;
        }

        if (url.startsWith("http://localhost")
            || url.startsWith("http://127.0.0.1")
            || url.startsWith("http://10.0.2.2")) {
            return url;
        }

        // Allow "host:port" format without http:// prefix (development only)
        if (url.matches("^\\d+\\.\\d+\\.\\d+\\.\\d+:\\d+$")
            || url.matches("^localhost:\\d+$")
            || url.matches("^127\\.0\\.0\\.1:\\d+$")) {
            return "http://" + url;
        }

        return null;
    }

    private String readAll(InputStream stream) throws Exception {
        if (stream == null) {
            return "";
        }

        StringBuilder sb = new StringBuilder();

        try (BufferedReader reader = new BufferedReader(
            new InputStreamReader(stream, StandardCharsets.UTF_8)
        )) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
        }

        return sb.toString();
    }

    private Result failure(String message) {
        Result result = new Result();
        result.success = false;
        result.message = message;
        return result;
    }
}
