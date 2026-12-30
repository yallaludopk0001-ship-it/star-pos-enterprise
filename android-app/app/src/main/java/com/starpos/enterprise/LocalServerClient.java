package com.starpos.enterprise;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.Timer;
import java.util.TimerTask;

import androidx.annotation.Nullable;

/**
 * Client for connecting to the Business Admin's local server.
 * Employee devices use this to communicate with their Admin's server
 * when on the same local network.
 */
public class LocalServerClient {

    private static final String TAG = "LocalServerClient";

    // Local server default port
    private static final int LOCAL_SERVER_PORT = 8080;

    // Shared preferences keys
    private static final String PREFS_NAME = "LocalServerPrefs";
    private static final String KEY_SERVER_DISCOVERED = "server_discovered";
    private static final String KEY_BUSINESS_ID = "business_id";
    private static final String KEY_LICENSE_KEY = "license_key";
    private static final String KEY_LAST_SYNC = "last_sync";
    private static final String KEY_SERVER_URL = "server_url";

    private Context context;
    private SharedPreferences sharedPrefs;
    private String currentServerUrl = "";
    private long cachedBusinessId = -1;
    private String cachedLicenseKey = "";
    private long lastSyncTime = 0;

    private Timer syncCheckTimer = null;
    private static final long SYNC_CHECK_INTERVAL = 30000; // 30 seconds

    public LocalServerClient(Context context) {
        this.context = context.getApplicationContext();
        this.sharedPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    /**
     * Discover the Business Admin's local server on the local network.
     * Scans the subnet for the server listening on port 8080.
     * 
     * @param callback called when discovery completes
     */
    public void discoverServer(final ServerDiscoveredCallback callback) {
        new Thread(() -> {
            try {
                // Reuse a previously discovered address first.
                String saved = sharedPrefs.getString(KEY_SERVER_DISCOVERED, "");
                if (saved != null && !saved.trim().isEmpty()
                        && testConnection(saved.trim())) {
                    publishDiscoveredServer(saved.trim(), callback);
                    return;
                }

                String localIp = getLocalIpAddress();
                if (localIp == null) {
                    callback.onError("Could not determine local Wi-Fi/LAN IP");
                    return;
                }

                // The Business Admin phone hosts port 8080. Scan the local
                // /24 only; probing the Employee phone's own address is wrong.
                String[] octets = localIp.split("\\.");
                if (octets.length != 4) {
                    callback.onError("Unsupported local IPv4 address");
                    return;
                }
                String subnet = octets[0] + "." + octets[1] + "." + octets[2] + ".";
                java.util.concurrent.ExecutorService probes =
                        java.util.concurrent.Executors.newFixedThreadPool(16);
                java.util.concurrent.CountDownLatch finished =
                        new java.util.concurrent.CountDownLatch(254);
                java.util.concurrent.atomic.AtomicReference<String> found =
                        new java.util.concurrent.atomic.AtomicReference<>(null);
                java.util.concurrent.atomic.AtomicBoolean completed =
                        new java.util.concurrent.atomic.AtomicBoolean(false);

                for (int host = 1; host <= 254; host++) {
                    final String candidate = subnet + host;
                    if (candidate.equals(localIp)) {
                        finished.countDown();
                        continue;
                    }
                    probes.execute(() -> {
                        try {
                            if (found.get() == null
                                    && testConnection("http://" + candidate + ":" + LOCAL_SERVER_PORT)) {
                                found.compareAndSet(null,
                                        "http://" + candidate + ":" + LOCAL_SERVER_PORT);
                            }
                        } finally {
                            finished.countDown();
                        }
                    });
                }

                boolean completedScan = finished.await(12, java.util.concurrent.TimeUnit.SECONDS);
                probes.shutdownNow();
                String serverUrl = found.get();
                if (serverUrl != null && completed.compareAndSet(false, true)) {
                    publishDiscoveredServer(serverUrl, callback);
                } else {
                    callback.onError(completedScan
                            ? "Business server not found on this local network"
                            : "Local server scan timed out; check that both phones use the same Wi-Fi");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                callback.onError("Server discovery was interrupted");
            } catch (Exception e) {
                Log.e(TAG, "Error discovering server", e);
                callback.onError(e.getMessage() == null ? "Server discovery failed" : e.getMessage());
            }
        }, "starpos-server-discovery").start();
    }

    private void publishDiscoveredServer(String serverUrl,
            ServerDiscoveredCallback callback) {
        currentServerUrl = serverUrl;
        cachedBusinessId = sharedPrefs.getLong(KEY_BUSINESS_ID, -1);
        cachedLicenseKey = sharedPrefs.getString(KEY_LICENSE_KEY, "");
        sharedPrefs.edit()
                .putString(KEY_SERVER_DISCOVERED, serverUrl)
                .putString(KEY_SERVER_URL, serverUrl)
                .apply();
        callback.onDiscovered(serverUrl);
    }

    /**
     * Get the current connected server URL.
     */
    @Nullable
    public String getCurrentServerUrl() {
        // First check shared prefs
        String saved = sharedPrefs.getString(KEY_SERVER_URL, null);
        if (saved != null && !saved.isEmpty()) {
            return saved;
        }
        SharedPreferences lanSession = context.getSharedPreferences(
            "STAR_POS_LAN_SESSION", Context.MODE_PRIVATE);
        String loginUrl = lanSession.getString("lan_server_url", null);
        if (loginUrl != null && !loginUrl.trim().isEmpty()) {
            return loginUrl.trim();
        }
        return currentServerUrl;
    }

    private String getLanToken() {
        return context.getSharedPreferences(
            "STAR_POS_LAN_SESSION", Context.MODE_PRIVATE
        ).getString("lan_token", null);
    }

    /**
     * Set the current server URL (after discovery or manual configuration).
     */
    public void setCurrentServerUrl(String url) {
        this.currentServerUrl = url;
        sharedPrefs.edit()
            .putString(KEY_SERVER_URL, url)
            .apply();
    }

    /**
     * Ping the local server to verify it's running.
     * 
     * @return true if server responds, false otherwise
     */
    public boolean pingServer() {
        String serverUrl = getCurrentServerUrl();
        if (serverUrl == null || serverUrl.isEmpty()) {
            return false;
        }
        return testConnection(serverUrl);
    }

    /**
     * Get the server status including business data.
     * 
     * @param callback called with the status JSON
     */
    public void getStatus(final ServerStatusCallback callback) {
        String serverUrl = getCurrentServerUrl();
        if (serverUrl == null || serverUrl.isEmpty()) {
            callback.onError("No server configured");
            return;
        }

        new Thread(() -> {
            try {
                URL url = new URL(serverUrl + "/status");
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                String token = getLanToken();
                if (token == null || token.trim().isEmpty()) {
                    callback.onError("Employee LAN session is missing; please sign in again");
                    connection.disconnect();
                    return;
                }
                connection.setRequestProperty("Authorization", "Bearer " + token);
                connection.setRequestProperty("Accept", "application/json");

                int code = connection.getResponseCode();
                if (code == 200) {
                    InputStream in = connection.getInputStream();
                    String response = readAll(in);
                    JSONObject data = new JSONObject(response);
                    callback.onSuccess(data);
                } else {
                    callback.onError("Server returned code: " + code);
                }
            } catch (IOException | org.json.JSONException e) {
                Log.e(TAG, "Error getting server status", e);
                callback.onError(e.getMessage());
            }
        }).start();
    }

    /**
     * Push sync records to the local server.
     * 
     * @param records the sync records to push
     * @param callback called with the push result
     */
    public void syncPush(JSONArray records, final SyncPushCallback callback) {
        String serverUrl = getCurrentServerUrl();
        if (serverUrl == null || serverUrl.isEmpty()) {
            callback.onError("No server configured");
            return;
        }

        new Thread(() -> {
            try {
                URL url = new URL(serverUrl + "/sync/push");
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setRequestProperty("Accept", "application/json");
                String token = getLanToken();
                if (token == null || token.trim().isEmpty()) {
                    callback.onError("Employee LAN session is missing; please sign in again");
                    connection.disconnect();
                    return;
                }
                connection.setRequestProperty("Authorization", "Bearer " + token);
                connection.setDoOutput(true);

                // The server accepts an authenticated envelope, not a bare array.
                JSONObject envelope = new JSONObject();
                envelope.put("records", records);
                String jsonPayload = envelope.toString();
                try (OutputStream os = connection.getOutputStream()) {
                    os.write(jsonPayload.getBytes(StandardCharsets.UTF_8));
                }

                int code = connection.getResponseCode();
                InputStream in;
                if (code >= 400) {
                    in = connection.getErrorStream();
                } else {
                    in = connection.getInputStream();
                }
                String response = readAll(in);
                
                JSONObject data = new JSONObject(response);
                callback.onSuccess(code, data);
            } catch (IOException | org.json.JSONException e) {
                Log.e(TAG, "Error pushing sync records", e);
                callback.onError(e.getMessage());
            }
        }).start();
    }

    /**
     * Pull sync records from the local server.
     * 
     * @param since sync records after this timestamp
     * @param callback called with the pull result
     */
    public void syncPull(long since, final SyncPullCallback callback) {
        String serverUrl = getCurrentServerUrl();
        if (serverUrl == null || serverUrl.isEmpty()) {
            callback.onError("No server configured");
            return;
        }

        new Thread(() -> {
            try {
                String path = "/sync/pull";
                if (since > 0) {
                    path += "?since=" + since;
                }
                URL url = new URL(serverUrl + path);
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                String token = getLanToken();
                if (token == null || token.trim().isEmpty()) {
                    callback.onError("Employee LAN session is missing; please sign in again");
                    connection.disconnect();
                    return;
                }
                connection.setRequestProperty("Authorization", "Bearer " + token);
                connection.setRequestProperty("Accept", "application/json");

                int code = connection.getResponseCode();
                if (code == 200) {
                    InputStream in = connection.getInputStream();
                    String response = readAll(in);
                    JSONObject data = new JSONObject(response);
                    callback.onSuccess(data);
                } else {
                    callback.onError("Server returned code: " + code);
                }
                connection.disconnect();
            } catch (IOException | org.json.JSONException e) {
                Log.e(TAG, "Error pulling sync records", e);
                callback.onError(e.getMessage());
            }
        }).start();
    }

    /**
     * Get the list of employees for this business from the local server.
     * 
     * @param callback called with the employee list
     */
    public void getEmployees(final ServerResponseCallback<JSONObject> callback) {
        String serverUrl = getCurrentServerUrl();
        if (serverUrl == null || serverUrl.isEmpty()) {
            callback.onError("No server configured");
            return;
        }

        new Thread(() -> {
            try {
                URL url = new URL(serverUrl + "/employees");
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);

                int code = connection.getResponseCode();
                if (code == 200) {
                    InputStream in = connection.getInputStream();
                    String response = readAll(in);
                    callback.onSuccess(new JSONObject(response));
                } else {
                    callback.onError("Server returned code: " + code);
                }
            } catch (IOException | org.json.JSONException e) {
                Log.e(TAG, "Error getting employees", e);
                callback.onError(e.getMessage());
            }
        }).start();
    }

    /**
     * Get the list of products from the local server.
     * 
     * @param callback called with the product list
     */
    public void getProducts(final ServerResponseCallback<JSONObject> callback) {
        String serverUrl = getCurrentServerUrl();
        if (serverUrl == null || serverUrl.isEmpty()) {
            callback.onError("No server configured");
            return;
        }

        new Thread(() -> {
            HttpURLConnection connection = null;
            try {
                String token = getLanToken();
                if (token == null || token.trim().isEmpty()) {
                    callback.onError("Employee LAN session is missing; please sign in again");
                    return;
                }

                final int pageSize = 500;
                long afterId = 0L;
                long snapshotMaxId = -1L;
                long remoteBusinessId = 0L;
                boolean hasMore = true;
                int pageCount = 0;
                JSONArray allProducts = new JSONArray();

                while (hasMore) {
                    String pageUrl = serverUrl + "/products?limit=" + pageSize
                        + "&after_id=" + afterId;
                    if (snapshotMaxId >= 0L) pageUrl += "&max_id=" + snapshotMaxId;
                    URL url = new URL(pageUrl);
                    connection = (HttpURLConnection) url.openConnection();
                    connection.setRequestMethod("GET");
                    connection.setConnectTimeout(10000);
                    connection.setReadTimeout(20000);
                    connection.setRequestProperty("Authorization", "Bearer " + token);
                    connection.setRequestProperty("Accept", "application/json");

                    int code = connection.getResponseCode();
                    if (code != 200) {
                        callback.onError("Server returned code: " + code);
                        return;
                    }

                    String response = readAll(connection.getInputStream());
                    connection.disconnect();
                    connection = null;
                    JSONObject page = new JSONObject(response);
                    long pageBusinessId = page.optLong("business_id", 0L);
                    JSONArray pageProducts = page.optJSONArray("products");
                    if (pageBusinessId <= 0 || pageProducts == null) {
                        callback.onError("Invalid product catalog response");
                        return;
                    }
                    if (remoteBusinessId == 0L) remoteBusinessId = pageBusinessId;
                    if (remoteBusinessId != pageBusinessId) {
                        callback.onError("Business changed during catalog download");
                        return;
                    }

                    // Support older full-catalog servers and the previous offset-paged API.
                    if (!page.has("snapshot_max_id")) {
                        for (int i = 0; i < pageProducts.length(); i++) {
                            allProducts.put(pageProducts.getJSONObject(i));
                        }
                        int legacyTotal = page.optInt("total", -1);
                        int legacyOffset = page.optInt("offset", 0) + pageProducts.length();
                        while (legacyTotal >= 0 && legacyOffset < legacyTotal) {
                            URL legacyUrl = new URL(serverUrl + "/products?limit=" + pageSize
                                + "&offset=" + legacyOffset);
                            connection = (HttpURLConnection) legacyUrl.openConnection();
                            connection.setRequestMethod("GET");
                            connection.setConnectTimeout(10000);
                            connection.setReadTimeout(20000);
                            connection.setRequestProperty("Authorization", "Bearer " + token);
                            connection.setRequestProperty("Accept", "application/json");
                            int legacyCode = connection.getResponseCode();
                            if (legacyCode != 200) {
                                callback.onError("Server returned code: " + legacyCode);
                                return;
                            }
                            String legacyResponse = readAll(connection.getInputStream());
                            connection.disconnect();
                            connection = null;
                            JSONObject legacyPage = new JSONObject(legacyResponse);
                            if (legacyPage.optLong("business_id", 0L) != remoteBusinessId) {
                                callback.onError("Business changed during catalog download");
                                return;
                            }
                            JSONArray legacyProducts = legacyPage.optJSONArray("products");
                            if (legacyProducts == null) {
                                callback.onError("Invalid legacy catalog page");
                                return;
                            }
                            for (int i = 0; i < legacyProducts.length(); i++) {
                                allProducts.put(legacyProducts.getJSONObject(i));
                            }
                            if (legacyProducts.length() == 0) break;
                            legacyOffset += legacyProducts.length();
                            if (legacyOffset > legacyTotal) {
                                callback.onError("Invalid legacy catalog paging response");
                                return;
                            }
                        }
                        break;
                    }

                    long pageMaxId = page.optLong("snapshot_max_id", -1L);
                    if (pageMaxId < 0L || (snapshotMaxId >= 0L && pageMaxId != snapshotMaxId)) {
                        callback.onError("Invalid catalog snapshot");
                        return;
                    }
                    snapshotMaxId = pageMaxId;
                    long nextAfterId = afterId;
                    for (int i = 0; i < pageProducts.length(); i++) {
                        JSONObject product = pageProducts.getJSONObject(i);
                        long productId = product.optLong("id", -1L);
                        if (productId <= nextAfterId || productId > snapshotMaxId) {
                            callback.onError("Catalog page contains an invalid product cursor");
                            return;
                        }
                        allProducts.put(product);
                        nextAfterId = productId;
                    }
                    boolean pageHasMore = page.optBoolean("has_more", false);
                    if (pageHasMore && nextAfterId == afterId) {
                        callback.onError("Catalog paging made no progress");
                        return;
                    }
                    afterId = nextAfterId;
                    hasMore = pageHasMore;
                    pageCount++;
                    if (pageCount > 1000) {
                        callback.onError("Catalog exceeds safe paging limit");
                        return;
                    }
                }

                JSONObject combined = new JSONObject();
                combined.put("business_id", remoteBusinessId);
                combined.put("products", allProducts);
                combined.put("total", allProducts.length());
                callback.onSuccess(combined);
            } catch (IOException | org.json.JSONException e) {
                Log.e(TAG, "Error getting products", e);
                callback.onError(e.getMessage());
            } finally {
                if (connection != null) connection.disconnect();
            }
        }).start();
    }

    /**
     * Check if the local server is accessible.
     */
    public boolean isServerAccessible() {
        String serverUrl = getCurrentServerUrl();
        if (serverUrl == null || serverUrl.isEmpty()) {
            return false;
        }
        return testConnection(serverUrl);
    }

    /**
     * Set the cached business ID and license key after discovery.
     */
    public void setCachedData(long businessId, String licenseKey) {
        this.cachedBusinessId = businessId;
        this.cachedLicenseKey = licenseKey;
        sharedPrefs.edit()
            .putLong(KEY_BUSINESS_ID, businessId)
            .putString(KEY_LICENSE_KEY, licenseKey)
            .apply();
    }

    /**
     * Get the cached business ID.
     */
    public long getCachedBusinessId() {
        return cachedBusinessId;
    }

    /**
     * Get the cached license key.
     */
    public String getCachedLicenseKey() {
        return cachedLicenseKey;
    }

    /**
     * Update the last sync time.
     */
    public void updateLastSync() {
        lastSyncTime = System.currentTimeMillis();
        sharedPrefs.edit().putLong(KEY_LAST_SYNC, lastSyncTime).apply();
    }

    /**
     * Get the last sync time.
     */
    public long getLastSync() {
        return sharedPrefs.getLong(KEY_LAST_SYNC, 0);
    }

    /**
     * Start periodic sync checking timer.
     */
    public void startSyncTimer() {
        if (syncCheckTimer != null) {
            syncCheckTimer.cancel();
        }
        syncCheckTimer = new Timer();
        syncCheckTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                checkServerAvailability();
            }
        }, 0, SYNC_CHECK_INTERVAL);
    }

    /**
     * Stop the sync checking timer.
     */
    public void stopSyncTimer() {
        if (syncCheckTimer != null) {
            syncCheckTimer.cancel();
            syncCheckTimer = null;
        }
    }

    /**
     * Check if the server is still available (periodic check).
     */
    private void checkServerAvailability() {
        if (currentServerUrl != null && !currentServerUrl.isEmpty()) {
            boolean accessible = testConnection(currentServerUrl);
            if (!accessible) {
                // Server became unavailable - mark for reconnection
                Log.w(TAG, "Local server became unavailable");
                // Could trigger reconnection UI or offline mode
            }
        }
    }

    /**
     * Get the device's local IP address for server discovery.
     */
    private String getLocalIpAddress() {
        try {
            for (Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces(); en.hasMoreElements();) {
                NetworkInterface intf = en.nextElement();
                for (Enumeration<InetAddress> addr = intf.getInetAddresses(); addr.hasMoreElements();) {
                    InetAddress inetAddress = addr.nextElement();
                    if (!inetAddress.isLoopbackAddress() && inetAddress.isSiteLocalAddress()) {
                        return inetAddress.getHostAddress();
                    }
                }
            }
        } catch (SocketException e) {
            Log.e(TAG, "Error getting local IP", e);
        }
        return null;
    }

    /**
     * Test HTTP connection to a URL.
     */
    private boolean testConnection(String urlString) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(urlString.endsWith("/")
                    ? urlString + "ping" : urlString + "/ping");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(450);
            connection.setReadTimeout(650);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            int response = connection.getResponseCode();
            return response == 200;
        } catch (IOException e) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /**
     * Read all content from an InputStream.
     */
    private String readAll(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append("\n");
            }
        }
        return sb.toString();
    }

    /**
     * Callback interface for server discovery.
     */
    public interface ServerDiscoveredCallback {
        void onDiscovered(String serverUrl);
        void onError(String error);
    }

    /**
     * Callback interface for server status.
     */
    public interface ServerStatusCallback {
        void onSuccess(JSONObject data);
        void onError(String error);
    }

    /**
     * Callback interface for sync push results.
     */
    public interface SyncPushCallback {
        void onSuccess(int code, JSONObject data);
        void onError(String error);
    }

    /**
     * Callback interface for sync pull results.
     */
    public interface SyncPullCallback {
        void onSuccess(JSONObject data);
        void onError(String error);
    }

    /**
     * Callback interface for general server responses.
     */
    public interface ServerResponseCallback<T> {
        void onSuccess(T data);
        void onError(String error);
    }
}
