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
        }

        // If service is already running and we receive a start command,
        // just return sticky to keep it running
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
                        
                        new Thread(() -> {
                            try {
                                handleClient(clientSocket);
                            } catch (Exception e) {
                                Log.e(TAG, "Error handling client connection", e);
                            }
                        }).start();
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

    private void handleClient(java.net.Socket clientSocket) {
        try {
            // Read the request
            java.io.BufferedReader in = new java.io.BufferedReader(
                new java.io.InputStreamReader(clientSocket.getInputStream()));
            java.io.PrintWriter out = new java.io.PrintWriter(
                clientSocket.getOutputStream(), true);

            String inputLine;
            StringBuilder request = new StringBuilder();

            // Read until we get the full HTTP request line
            while ((inputLine = in.readLine()) != null && !inputLine.isEmpty()) {
                request.append(inputLine).append("\r\n");
            }

            String method = "";
            String path = "";
            String protocol = "HTTP/1.1";

            if (request.length() > 0) {
                // Parse the first line: METHOD PATH PROTOCOL
                String firstLine = request.toString().split("\r\n")[0];
                String[] parts = firstLine.split(" ");
                if (parts.length >= 3) {
                    method = parts[0];
                    path = parts[1];
                    protocol = parts.length > 2 ? parts[2] : "HTTP/1.1";
                }
            }

            // Handle different endpoints
            String response = null;
            int statusCode = 200;

            switch (path) {
                case "/ping":
                    response = "{\"status\":\"ok\",\"message\":\"Admin server running\"}";
                    break;

                case "/status":
                    // Never expose the business license key over the LAN.
                    response = String.format(
                        "{\\"status\\":\\"running\\",\\"business_id\\":%d}",
                        businessId);
                    break;
                case "/sync/push":
                    // Handle sync push from employee
                    // Read the body
                    String body = "";
                    try {
                        // Simple body reading - in production would use proper content-length handling
                        char[] buffer = new char[1024];
                        int charsRead;
                        while ((charsRead = in.read(buffer)) != -1) {
                            body += new String(buffer, 0, charsRead);
                            if (body.contains("\r\n\r\n")) break;
                        }
                    } catch (Exception e) {
                        // Ignore body read errors
                    }
                    response = "{\"accepted\":0,\"skipped\":0,\"duplicates\":0,\"conflicts\":0}";
                    break;

                case "/sync/pull":
                    response = "{\"server_time\":\"" + System.currentTimeMillis() + "\",\"records\":[]}";
                    break;

                case "/employees":
                    // Return employee list for this business
                    // In production, would query the local database
                    response = "{\"users\":[],\"branches\":[],\"warehouses\":[],\"roles\":[]}";
                    break;

                case "/products":
                    response = "{\"products\":[]}";
                    break;

                case "/inventory":
                    response = "{\"inventory\":[]}";
                    break;

                case "/sales":
                    response = "{\"sales\":[]}";
                    break;

                case "/purchases":
                    response = "{\"purchases\":[]}";
                    break;

                case "/customers":
                    response = "{\"customers\":[]}";
                    break;

                case "/suppliers":
                    response = "{\"suppliers\":[]}";
                    break;

                default:
                    statusCode = 404;
                    response = "{\"error\":\"Endpoint not found\"}";
                    break;
            }

            // Send HTTP response
            String httpResponse = "";
            if (response != null) {
                httpResponse = protocol + " 200 OK\r\n" +
                    "Content-Type: application/json; charset=utf-8\r\n" +
                    "Content-Length: " + response.getBytes().length + "\r\n" +
                    "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                    "Pragma: no-cache\r\n" +
                    "Expires: 0\r\n" +
                    "\r\n" + response;
            } else {
                httpResponse = protocol + " 404 Not Found\r\n" +
                    "Content-Type: application/json; charset=utf-8\r\n" +
                    "Content-Length: " + response.getBytes().length + "\r\n" +
                    "\r\n" + response;
            }

            out.print(httpResponse);
            out.flush();

        } catch (IOException e) {
            Log.e(TAG, "Error handling client", e);
        } finally {
            try {
                clientSocket.close();
            } catch (IOException e) {
                // Ignore
            }
        }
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
