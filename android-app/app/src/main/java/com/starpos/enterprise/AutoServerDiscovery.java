package com.starpos.enterprise;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Finds the STAR POS central FastAPI server without asking the user to type
 * its URL. It checks the saved server first, then this device, then the
 * current local IPv4 /24 network on port 8000.
 *
 * Call find() from a worker thread; it performs network I/O synchronously.
 */
public final class AutoServerDiscovery {
    private static final String TAG = "AutoServerDiscovery";
    private static final int PORT = 8000;
    private static final int CONNECT_TIMEOUT_MS = 450;
    private static final int READ_TIMEOUT_MS = 650;

    private AutoServerDiscovery() {}

    public static String find(Context context, String savedUrl) {
        if (savedUrl != null && !savedUrl.trim().isEmpty()
                && isStarPosServer(savedUrl.trim())) {
            return trimSlash(savedUrl.trim());
        }

        String local = "http://127.0.0.1:" + PORT;
        if (isStarPosServer(local)) return local;

        List<String> candidates = localNetworkCandidates();
        if (candidates.isEmpty()) return null;

        ExecutorService pool = Executors.newFixedThreadPool(32);
        CompletionService<String> completion =
                new ExecutorCompletionService<>(pool);
        List<Future<String>> futures = new ArrayList<>();

        try {
            for (String candidate : candidates) {
                futures.add(completion.submit(() ->
                        isStarPosServer(candidate) ? candidate : null));
            }

            long deadline = System.nanoTime()
                    + TimeUnit.SECONDS.toNanos(8);
            for (int i = 0; i < candidates.size(); i++) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) break;
                Future<String> result = completion.poll(
                        remaining, TimeUnit.NANOSECONDS);
                if (result == null) break;
                try {
                    String found = result.get();
                    if (found != null) return found;
                } catch (Exception ignored) {
                    // Continue checking other hosts.
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            for (Future<String> future : futures) future.cancel(true);
            pool.shutdownNow();
        }
        return null;
    }

    private static boolean isStarPosServer(String baseUrl) {
        HttpURLConnection connection = null;
        try {
            String base = trimSlash(baseUrl);
            URL url = new URL(base + "/health");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setUseCaches(false);
            int code = connection.getResponseCode();
            if (code != 200) return false;

            StringBuilder body = new StringBuilder();
            try (java.io.BufferedReader reader =
                    new java.io.BufferedReader(new java.io.InputStreamReader(
                            connection.getInputStream(),
                            java.nio.charset.StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) body.append(line);
            }
            JSONObject json = new JSONObject(body.toString());
            return "healthy".equalsIgnoreCase(json.optString("status"))
                    && "ok".equalsIgnoreCase(json.optString("database"));
        } catch (Exception e) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static List<String> localNetworkCandidates() {
        List<String> result = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces =
                    NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface network = interfaces.nextElement();
                if (!network.isUp() || network.isLoopback()) continue;
                for (InterfaceAddress item : network.getInterfaceAddresses()) {
                    InetAddress address = item.getAddress();
                    if (!(address instanceof java.net.Inet4Address)
                            || !address.isSiteLocalAddress()) continue;

                    byte[] bytes = address.getAddress();
                    // Scan the current IPv4 /24 segment. This covers common
                    // home/router LANs while avoiding enormous subnet scans.
                    String prefix = (bytes[0] & 255) + "."
                            + (bytes[1] & 255) + "."
                            + (bytes[2] & 255) + ".";
                    int own = bytes[3] & 255;
                    for (int host = 1; host <= 254; host++) {
                        if (host != own) result.add(
                                "http://" + prefix + host + ":" + PORT);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to enumerate local network", e);
        }
        return result;
    }

    private static String trimSlash(String value) {
        String result = value;
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }
}
