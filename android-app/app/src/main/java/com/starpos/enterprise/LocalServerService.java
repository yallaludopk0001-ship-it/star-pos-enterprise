package com.starpos.enterprise;

import android.app.Service;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import android.database.sqlite.SQLiteDatabase;
import android.database.Cursor;
import android.content.ContentValues;

import org.json.JSONObject;
import org.json.JSONArray;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Enumeration;

/**
 * Local Business Server foreground service running on the Business Admin device.
 * Provides authenticated HTTP endpoints for Employee devices to connect to.
 * 
 * @param app_type "business" - this is a Business Server
 * @param business_id the Business ID
 * @param business_license_key the Business License Key
 */
public class LocalServerService extends Service {

    private static final String TAG = "LocalServerService";
    private static final String CHANNEL_ID = "starpos_local_server";
    private static volatile boolean serviceRunning = false;

    // Server configuration
    private static final int LOCAL_SERVER_PORT = 8080;
    private static final String SERVER_BIND_ADDRESS = "0.0.0.0";

    // Server state
    private boolean isRunning = false;
    private Thread serverThread = null;
    private ServerSocket serverSocket = null;

    // Bound concurrent LAN requests to protect the phone from thread exhaustion.
    private final ThreadPoolExecutor clientExecutor = new ThreadPoolExecutor(
        2, 8, 60L, TimeUnit.SECONDS,
        new ArrayBlockingQueue<Runnable>(16),
        new ThreadPoolExecutor.AbortPolicy()
    );

    // Business data
    private long businessId = -1;
    private String businessLicenseKey = "";

    // Server capabilities
    public static final String SERVICE_ACTION_PING = "com.starpos.ping";
    public static final String SERVICE_ACTION_STATUS = "com.starpos.status";
    public static final String SERVICE_ACTION_SYNC_PUSH = "com.starpos.sync.push";
    public static final String SERVICE_ACTION_SYNC_PULL = "com.starpos.sync.pull";
    public static final String SERVICE_ACTION_EMPLOYEES = "com.starpos.employees";
    public static final String SERVICE_ACTION_PRODUCTS = "com.starpos.products";
    public static final String SERVICE_ACTION_INVENTORY = "com.starpos.inventory";
    public static final String SERVICE_ACTION_SALES = "com.starpos.sales";
    public static final String SERVICE_ACTION_PURCHASES = "com.starpos.purchases";
    public static final String SERVICE_ACTION_CUSTOMERS = "com.starpos.customers";
    public static final String SERVICE_ACTION_SUPPLIERS = "com.starpos.suppliers";

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        Log.i(TAG, "LocalServerService onCreate");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(8080, buildNotification());
        String action = intent != null ? intent.getAction() : null;

        if ("com.starpos.start_local_server".equals(action)) {
            startLocalServer(intent);
        } else if ("com.starpos.stop_local_server".equals(action)) {
            stopLocalServer();
        } else if (action == null && LocalServerConfig.isServerEnabled(this)) {
            // Android may recreate a START_STICKY foreground service with a
            // null Intent after reclaiming the process. Restore the saved
            // Business identity and license so the embedded server actually
            // binds again instead of leaving an empty foreground service.
            android.content.SharedPreferences licensePrefs =
                getSharedPreferences("STAR_POS_LICENSE", MODE_PRIVATE);
            long savedBusinessId = licensePrefs.getLong("business_id", -1L);
            String savedLicenseKey = licensePrefs.getString("license_key", "");
            if (savedBusinessId > 0L && savedLicenseKey != null
                    && !savedLicenseKey.trim().isEmpty()) {
                Intent restoreIntent = new Intent(this, LocalServerService.class);
                restoreIntent.putExtra("business_id", savedBusinessId);
                restoreIntent.putExtra("business_license_key", savedLicenseKey);
                startLocalServer(restoreIntent);
                Log.i(TAG, "Restoring embedded server after system service restart");
            } else {
                Log.w(TAG, "Cannot restore embedded server: activation data missing");
                stopSelf();
            }
        }

        return START_STICKY;
    }

    private void startLocalServer(Intent intent) {
        if (isRunning) {
            Log.i(TAG, "Local server already running");
            return;
        }

        // Extract business data from intent
        businessId = intent.getLongExtra("business_id", -1);
        businessLicenseKey = intent.getStringExtra("business_license_key");

        if (businessId < 0 || businessLicenseKey == null || businessLicenseKey.isEmpty()) {
            Log.e(TAG, "Missing business data to start server");
            return;
        }

        isRunning = true;
        serverThread = new Thread(() -> {
            try {
                // Try to bind to all interfaces on port 8080
                serverSocket = new java.net.ServerSocket(LOCAL_SERVER_PORT, 50, 
                    InetAddress.getByName(SERVER_BIND_ADDRESS));
                serverSocket.setSoTimeout(5000); // 5 second timeout for checks
                serviceRunning = true;

                Log.i(TAG, "Local Business Server started on port " + LOCAL_SERVER_PORT);

                // Main server loop - accept connections
                while (isRunning && !Thread.currentThread().isInterrupted()) {
                    try {
                        final java.net.Socket clientSocket = serverSocket.accept();
                        
                        try {
                            clientExecutor.execute(() -> {
                                try {
                                    handleClient(clientSocket);
                                } catch (Exception e) {
                                    Log.e(TAG, "Error handling client connection", e);
                                    try { clientSocket.close(); } catch (IOException ignored) { }
                                }
                            });
                        } catch (RejectedExecutionException busy) {
                            Log.w(TAG, "Wireless server is busy; rejecting connection");
                            try { clientSocket.close(); } catch (IOException ignored) { }
                        }
                    } catch (java.net.SocketTimeoutException toe) {
                        // Timeout - just continue the loop for checks
                        if (!isRunning) break;
                    }
                }
            } catch (IOException e) {
                if (isRunning) {
                    Log.e(TAG, "Error starting local server", e);
                }
                isRunning = false;
                serviceRunning = false;
            }
        });

        serverThread.start();

        // Also register for reboot recovery via BootReceiver
        // The BootReceiver will restart this service on device reboot

        Log.i(TAG, "LocalBusinessServer started successfully");
    }

    private void handleClient(Socket clientSocket) {
        ProductDatabaseHelper helper = null;
        try (Socket socket = clientSocket) {
            socket.setSoTimeout(8000);
            InputStream raw = new BufferedInputStream(socket.getInputStream());
            String requestLine = readHttpLine(raw, 2048);
            if (requestLine == null || requestLine.isEmpty()) {
                writeHttpResponse(socket, 400, "{\"error\":\"Bad request\"}");
                return;
            }

            String[] requestParts = requestLine.split(" ");
            if (requestParts.length != 3) {
                writeHttpResponse(socket, 400, "{\"error\":\"Bad request\"}");
                return;
            }
            String method = requestParts[0].toUpperCase(Locale.US);
            String requestTarget = requestParts[1];
            int queryStart = requestTarget.indexOf('?');
            String path = queryStart >= 0
                ? requestTarget.substring(0, queryStart) : requestTarget;
            String query = queryStart >= 0
                ? requestTarget.substring(queryStart + 1) : "";
            int contentLength = 0;
            String authorization = null;
            int headerBytes = requestLine.length();
            while (true) {
                String line = readHttpLine(raw, 4096);
                if (line == null) throw new IOException("Incomplete HTTP headers");
                headerBytes += line.length();
                if (headerBytes > 16384) {
                    writeHttpResponse(socket, 431, "{\"error\":\"Headers too large\"}");
                    return;
                }
                if (line.isEmpty()) break;
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
                String value = line.substring(colon + 1).trim();
                if ("content-length".equals(name)) {
                    try { contentLength = Integer.parseInt(value); }
                    catch (NumberFormatException e) {
                        writeHttpResponse(socket, 400, "{\"error\":\"Invalid content length\"}");
                        return;
                    }
                } else if ("authorization".equals(name)) {
                    authorization = value;
                } else if ("transfer-encoding".equals(name)) {
                    writeHttpResponse(socket, 400, "{\"error\":\"Transfer encoding is not supported\"}");
                    return;
                }
            }
            if (contentLength < 0 || contentLength > 65536) {
                writeHttpResponse(socket, 413, "{\"error\":\"Request body too large\"}");
                return;
            }
            byte[] bodyBytes = new byte[contentLength];
            int offset = 0;
            while (offset < contentLength) {
                int count = raw.read(bodyBytes, offset, contentLength - offset);
                if (count < 0) throw new IOException("Incomplete request body");
                offset += count;
            }
            String body = new String(bodyBytes, StandardCharsets.UTF_8);
            String response;
            int status = 200;

            if ("GET".equals(method) && "/ping".equals(path)) {
                response = "{\"status\":\"ok\",\"message\":\"Admin server running\"}";
            } else if ("GET".equals(method) && "/status".equals(path)) {
                response = String.format(Locale.US,
                    "{\"status\":\"running\",\"business_id\":%d}", businessId);
            } else if ("POST".equals(method) && "/lan/auth/login".equals(path)) {
                JSONObject input = new JSONObject(body);
                String username = input.optString("username", "");
                String password = input.optString("password", "");
                String remoteDeviceId = input.optString("device_id", "");
                helper = new ProductDatabaseHelper(getApplicationContext());
                SQLiteDatabase db = helper.getWritableDatabase();
                db.beginTransaction();
                try {
                    AuthManager auth = new AuthManager(getApplicationContext());
                    AuthManager.LoginResult login = auth.authenticateEmployeeForLan(
                        db, username, password, remoteDeviceId, businessId);
                    if (!login.success) {
                        status = 401;
                        response = "{\"error\":\"Invalid employee credentials\"}";
                    } else {
                        SessionManager.Session session = SessionManager.create(
                            db, SessionManager.PRINCIPAL_EMPLOYEE,
                            login.principalId, businessId, remoteDeviceId);
                        JSONObject result = new JSONObject();
                        result.put("token", session.rawToken);
                        result.put("principal_type", SessionManager.PRINCIPAL_EMPLOYEE);
                        result.put("principal_id", session.principalId);
                        result.put("business_id", businessId);
                        result.put("display_name", login.displayName == null ? username : login.displayName);
                        result.put("expires_at", session.expiresAt);
                        response = result.toString();
                    }
                    db.setTransactionSuccessful();
                } finally {
                    db.endTransaction();
                }
            } else if ("GET".equals(method) && "/lan/auth/check".equals(path)) {
                String token = authorization != null && authorization.startsWith("Bearer ")
                    ? authorization.substring(7).trim() : "";
                helper = new ProductDatabaseHelper(getApplicationContext());
                SQLiteDatabase db = helper.getReadableDatabase();
                SessionManager.Session session = SessionManager.validate(db, token);
                if (session == null
                    || !SessionManager.PRINCIPAL_EMPLOYEE.equals(session.principalType)
                    || session.businessId != businessId) {
                    status = 401;
                    response = "{\"error\":\"Unauthorized\"}";
                } else {
                    response = "{\"status\":\"authenticated\"}";
                }
            } else if ("GET".equals(method) && "/products".equals(path)) {
                String token = authorization != null && authorization.startsWith("Bearer ")
                    ? authorization.substring(7).trim() : "";
                helper = new ProductDatabaseHelper(getApplicationContext());
                SQLiteDatabase db = helper.getReadableDatabase();
                SessionManager.Session session = SessionManager.validate(db, token);
                if (session == null
                    || !SessionManager.PRINCIPAL_EMPLOYEE.equals(session.principalType)
                    || session.businessId != businessId) {
                    status = 401;
                    response = "{\"error\":\"Unauthorized\"}";
                } else {
                    int limit = Math.max(1, Math.min(500, queryInt(query, "limit", 500)));
                    long afterId = Math.max(0L, queryLong(query, "after_id", 0L));
                    long currentMaxId;
                    Cursor maxCursor = db.rawQuery(
                        "SELECT COALESCE(MAX(id), 0) FROM products", null);
                    try {
                        currentMaxId = maxCursor.moveToFirst() ? maxCursor.getLong(0) : 0L;
                    } finally {
                        maxCursor.close();
                    }
                    long snapshotMaxId = queryLong(query, "max_id", -1L);
                    if (snapshotMaxId < 0L) snapshotMaxId = currentMaxId;

                    JSONArray products = new JSONArray();
                    Cursor productCursor = db.rawQuery(
                        "SELECT id, sku, name, sale_price, quantity, min_stock, " +
                        "category, brand, barcode, sales_tax, additional_tax, " +
                        "advance_tax, apply_advance_tax, tax_per_unit, tax_mode " +
                        "FROM products WHERE id > ? AND id <= ? ORDER BY id ASC LIMIT ?",
                        new String[]{String.valueOf(afterId), String.valueOf(snapshotMaxId),
                            String.valueOf(limit)});
                    long nextAfterId = afterId;
                    try {
                        while (productCursor.moveToNext()) {
                            JSONObject product = new JSONObject();
                            long productId = productCursor.getLong(0);
                            product.put("id", productId);
                            product.put("sku", productCursor.getString(1));
                            product.put("name", productCursor.getString(2));
                            product.put("sale_price", productCursor.getDouble(3));
                            product.put("quantity", productCursor.getDouble(4));
                            product.put("min_stock", productCursor.getDouble(5));
                            product.put("category", productCursor.getString(6));
                            product.put("brand", productCursor.getString(7));
                            product.put("barcode", productCursor.getString(8));
                            product.put("sales_tax", productCursor.getDouble(9));
                            product.put("additional_tax", productCursor.getDouble(10));
                            product.put("advance_tax", productCursor.getDouble(11));
                            product.put("apply_advance_tax", productCursor.getInt(12));
                            product.put("tax_per_unit", productCursor.getDouble(13));
                            product.put("tax_mode", productCursor.getString(14));
                            products.put(product);
                            nextAfterId = productId;
                        }
                    } finally {
                        productCursor.close();
                    }
                    Cursor moreCursor = db.rawQuery(
                        "SELECT EXISTS(SELECT 1 FROM products WHERE id > ? AND id <= ?)",
                        new String[]{String.valueOf(nextAfterId), String.valueOf(snapshotMaxId)});
                    boolean hasMore;
                    try {
                        hasMore = moreCursor.moveToFirst() && moreCursor.getInt(0) == 1;
                    } finally {
                        moreCursor.close();
                    }
                    JSONObject result = new JSONObject();
                    result.put("business_id", businessId);
                    result.put("products", products);
                    result.put("snapshot_max_id", snapshotMaxId);
                    result.put("next_after_id", nextAfterId);
                    result.put("has_more", hasMore);
                    response = result.toString();
                }
            } else if ("POST".equals(method) && "/sync/push".equals(path)) {
                String token = authorization != null && authorization.startsWith("Bearer ")
                    ? authorization.substring(7).trim() : "";
                helper = new ProductDatabaseHelper(getApplicationContext());
                SQLiteDatabase db = helper.getWritableDatabase();
                SessionManager.Session session = SessionManager.validate(db, token);
                if (session == null
                    || !SessionManager.PRINCIPAL_EMPLOYEE.equals(session.principalType)
                    || session.businessId != businessId) {
                    status = 401;
                    response = "{\"error\":\"Unauthorized\"}";
                } else {
                    JSONObject input = new JSONObject(body);
                    JSONArray records = input.optJSONArray("records");
                    if (records == null || records.length() > 100) {
                        status = 400;
                        response = "{\"error\":\"records must be an array of at most 100 events\"}";
                    } else {
                        int accepted = 0;
                        int duplicates = 0;
                        int rejected = 0;
                        db.beginTransaction();
                        try {
                            for (int i = 0; i < records.length(); i++) {
                                JSONObject event = records.optJSONObject(i);
                                if (event == null) { rejected++; continue; }
                                String eventId = event.optString("event_id", "").trim();
                                String entity = event.optString("entity", "").trim().toLowerCase(Locale.US);
                                String operation = event.optString("operation", "").trim().toUpperCase(Locale.US);
                                String entityId = event.optString("entity_id", "").trim();
                                Object payloadValue = event.opt("payload");
                                String payload = payloadValue == null ? "{}"
                                    : payloadValue instanceof JSONObject ? payloadValue.toString()
                                    : String.valueOf(payloadValue);
                                if (!eventId.matches("(?i)([0-9a-f]{32}|[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12})")
                                    || !("product".equals(entity) || "sale".equals(entity)
                                        || "purchase".equals(entity) || "stock_adjustment".equals(entity))
                                    || entityId.isEmpty() || payload.length() > 48000
                                    || !("CREATE".equals(operation) || "UPDATE".equals(operation)
                                        || "DELETE".equals(operation) || "UPSERT".equals(operation))) {
                                    rejected++;
                                    continue;
                                }
                                ContentValues values = new ContentValues();
                                values.put("event_uuid", eventId.toLowerCase(Locale.US));
                                values.put("business_id", businessId);
                                values.put("employee_id", session.principalId);
                                values.put("device_id", session.deviceId);
                                values.put("entity", entity);
                                values.put("entity_id", entityId);
                                values.put("operation", operation);
                                values.put("payload", payload);
                                values.put("received_at", ActivityLogger.now());
                                values.put("status", "PENDING_REVIEW");
                                long rowId = db.insertWithOnConflict(
                                    "lan_sync_inbox", null, values, SQLiteDatabase.CONFLICT_IGNORE);
                                if (rowId == -1) duplicates++; else accepted++;
                            }
                            db.setTransactionSuccessful();
                        } finally {
                            db.endTransaction();
                        }
                        JSONObject result = new JSONObject();
                        result.put("accepted", accepted);
                        result.put("duplicates", duplicates);
                        result.put("rejected", rejected);
                        result.put("status", "PENDING_REVIEW");
                        response = result.toString();
                    }
                }
            } else if ("GET".equals(method) && "/sync/pull".equals(path)) {
                String token = authorization != null && authorization.startsWith("Bearer ")
                    ? authorization.substring(7).trim() : "";
                helper = new ProductDatabaseHelper(getApplicationContext());
                SQLiteDatabase db = helper.getReadableDatabase();
                SessionManager.Session session = SessionManager.validate(db, token);
                if (session == null
                    || !SessionManager.PRINCIPAL_EMPLOYEE.equals(session.principalType)
                    || session.businessId != businessId
                    || session.deviceId == null || session.deviceId.trim().isEmpty()) {
                    status = 401;
                    response = "{\"error\":\"Unauthorized\"}";
                } else {
                    // Return review receipts only. Never expose pending event payloads
                    // or other employees' records to an Employee device.
                    long since = Math.max(0L, queryLong(query, "since", 0L));
                    int limit = Math.max(1, Math.min(100, queryInt(query, "limit", 100)));
                    JSONArray receipts = new JSONArray();
                    Cursor receiptCursor = db.rawQuery(
                        "SELECT event_uuid, status, reviewed_at, review_note " +
                        "FROM lan_sync_inbox WHERE business_id = ? AND employee_id = ? " +
                        "AND device_id = ? AND status IN ('APPLIED','REJECTED') " +
                        "AND CAST(COALESCE(reviewed_at, '0') AS INTEGER) > ? " +
                        "ORDER BY id ASC LIMIT ?",
                        new String[]{String.valueOf(businessId),
                            String.valueOf(session.principalId), session.deviceId,
                            String.valueOf(since), String.valueOf(limit)});
                    try {
                        while (receiptCursor.moveToNext()) {
                            JSONObject receipt = new JSONObject();
                            receipt.put("event_id", receiptCursor.getString(0));
                            receipt.put("status", receiptCursor.getString(1));
                            receipt.put("reviewed_at", receiptCursor.getString(2));
                            receipt.put("review_note", receiptCursor.getString(3));
                            receipts.put(receipt);
                        }
                    } finally {
                        receiptCursor.close();
                    }
                    JSONObject result = new JSONObject();
                    result.put("business_id", businessId);
                    result.put("receipts", receipts);
                    result.put("count", receipts.length());
                    response = result.toString();
                }
            } else {
                status = 404;
                response = "{\"error\":\"Endpoint not found\"}";
            }
            writeHttpResponse(socket, status, response);
        } catch (org.json.JSONException e) {
            Log.w(TAG, "Malformed JSON request", e);
            try { writeHttpResponse(clientSocket, 400, "{\"error\":\"Malformed JSON\"}"); }
            catch (IOException ignored) { }
        } catch (Exception e) {
            Log.e(TAG, "Error handling client connection", e);
            try { writeHttpResponse(clientSocket, 500, "{\"error\":\"Internal server error\"}"); }
            catch (IOException ignored) { }
        } finally {
            if (helper != null) helper.close();
        }
    }

    private String readHttpLine(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int value;
        while ((value = input.read()) != -1) {
            if (value == '\n') break;
            if (value != '\r') line.write(value);
            if (line.size() > maxBytes) throw new IOException("HTTP line too long");
        }
        if (value == -1 && line.size() == 0) return null;
        return line.toString("UTF-8");
    }

    private int queryInt(String query, String key, int fallback) {
        if (query == null || query.isEmpty()) return fallback;
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2 && key.equals(parts[0])) {
                try { return Integer.parseInt(parts[1]); }
                catch (NumberFormatException ignored) { return fallback; }
            }
        }
        return fallback;
    }

    private long queryLong(String query, String key, long fallback) {
        if (query == null || query.isEmpty()) return fallback;
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            if (parts.length == 2 && key.equals(parts[0])) {
                try { return Long.parseLong(parts[1]); }
                catch (NumberFormatException ignored) { return fallback; }
            }
        }
        return fallback;
    }

    private void writeHttpResponse(Socket socket, int statusCode, String response)
            throws IOException {
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        String reason = statusCode == 200 ? "OK"
            : statusCode == 400 ? "Bad Request"
            : statusCode == 401 ? "Unauthorized"
            : statusCode == 404 ? "Not Found"
            : statusCode == 413 ? "Payload Too Large"
            : statusCode == 431 ? "Request Header Fields Too Large"
            : statusCode == 501 ? "Not Implemented" : "Internal Server Error";
        String headers = "HTTP/1.1 " + statusCode + " " + reason + "\r\n"
            + "Content-Type: application/json; charset=utf-8\r\n"
            + "Content-Length: " + bytes.length + "\r\n"
            + "Connection: close\r\n"
            + "Cache-Control: no-store\r\n\r\n";
        socket.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
        socket.getOutputStream().write(bytes);
        socket.getOutputStream().flush();
    }

    private void stopLocalServer() {
        isRunning = false;
        serviceRunning = false;
        if (serverThread != null) {
            serverThread.interrupt();
            serverThread = null;
        }
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException e) {
                // Ignore
            }
            serverSocket = null;
        }
        Log.i(TAG, "LocalBusinessServer stopped");
    }

    @Override
    public IBinder onBind(Intent intent) {
        // This is a foreground service, not bound to other components
        return null;
    }

    /**
     * Start the local business server on the Admin device.
     * 
     * @param context the application context
     * @param businessId the Business ID
     * @param businessLicenseKey the Business License Key
     * @return intent to start the service
     */
    public static Intent startLocalServerService(Context context, long businessId, String businessLicenseKey) {
        Intent intent = new Intent(context, LocalServerService.class);
        intent.setAction("com.starpos.start_local_server");
        intent.putExtra("business_id", businessId);
        intent.putExtra("business_license_key", businessLicenseKey);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            return intent;
        } else {
            return intent;
        }
    }

    /**
     * Stop the local business server.
     * 
     * @param context the application context
     * @return intent to stop the service
     */
    public static Intent stopLocalServerService(Context context) {
        Intent intent = new Intent(context, LocalServerService.class);
        intent.setAction("com.starpos.stop_local_server");
        return intent;
    }

    /**
     * Check if the local server is currently running.
     * 
     * @param context the application context
     * @return true if the server is running
     */
    public static boolean isLocalServerRunning(Context context) {
        return serviceRunning;
    }

    public static String getCurrentServerUrl(Context context) {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                Enumeration<InetAddress> addresses = interfaces.nextElement().getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (!address.isLoopbackAddress() && address.isSiteLocalAddress()) {
                        return "http://" + address.getHostAddress() + ":" + LOCAL_SERVER_PORT;
                    }
                }
            }
        } catch (SocketException e) {
            Log.e(TAG, "Unable to determine local server address", e);
        }
        return null;
    }

    public static boolean pingServer(Context context) {
        if (!serviceRunning) return false;
        try (Socket socket = new Socket()) {
            socket.connect(new java.net.InetSocketAddress(
                    InetAddress.getByName("127.0.0.1"), LOCAL_SERVER_PORT), 1500);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        serviceRunning = false;
        if (serverSocket != null) {
            try { serverSocket.close(); } catch (IOException ignored) { }
        }
        clientExecutor.shutdownNow();
        super.onDestroy();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "STAR POS Local Server", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder.setContentTitle("STAR POS Business Server")
                .setContentText("Local employee synchronization server is running")
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setOngoing(true)
                .build();
    }
}
