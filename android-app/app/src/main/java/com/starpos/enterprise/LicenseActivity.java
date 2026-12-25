package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Super Admin: license keys and registered devices.
 *
 * Licenses are generated and managed on the central server through the
 * existing /api/licenses and /api/devices endpoints. Local SQLite license
 * rows are never modified here. Keys generated here exist on the server and
 * can therefore be activated by the Business app via /api/licenses/activate.
 */
public class LicenseActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_NAV = Color.rgb(20, 65, 110);
    private static final int COLOR_TEXT = Color.rgb(31, 41, 55);
    private static final int COLOR_OK = Color.rgb(46, 125, 50);
    private static final int COLOR_DANGER = Color.rgb(198, 40, 40);
    private static final int COLOR_WARNING = Color.rgb(180, 95, 6);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private SessionManager.Session session;
    private LinearLayout licenseContainer;
    private LinearLayout deviceContainer;
    private TextView statusView;

    private interface ApiCallback {
        void done(boolean ok, PlatformApiClient.Result result);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);
        session = auth.getCurrentSession(db());

        if (session == null
            || !SessionManager.PRINCIPAL_SUPER_ADMIN
            .equals(session.principalType)) {
            finish();
            return;
        }

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(30));
        root.setBackgroundColor(Color.rgb(242, 245, 250));
        scroll.addView(root);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("LICENSES & DEVICES");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText(
            "Generate central license keys, control their status and manage " +
            "registered devices. Assign keys to Admins from ADMIN MANAGEMENT."
        );
        hint.setTextSize(12);
        hint.setTextColor(COLOR_MUTED);
        hint.setPadding(0, dp(4), 0, dp(10));
        root.addView(hint);

        android.widget.Button generate = new android.widget.Button(this);
        generate.setText("+ GENERATE LICENSE KEY");
        generate.setAllCaps(false);
        generate.setTypeface(null, Typeface.BOLD);
        generate.setTextColor(Color.WHITE);
        generate.setBackgroundColor(COLOR_NAV);
        generate.setOnClickListener(v -> showGenerateDialog());
        root.addView(generate);

        statusView = new TextView(this);
        statusView.setTextSize(12);
        statusView.setTextColor(COLOR_MUTED);
        statusView.setPadding(0, dp(6), 0, dp(6));
        root.addView(statusView);

        root.addView(sectionTitle("LICENSE KEYS"));
        licenseContainer = new LinearLayout(this);
        licenseContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(licenseContainer);

        root.addView(sectionTitle("REGISTERED DEVICES"));
        deviceContainer = new LinearLayout(this);
        deviceContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(deviceContainer);

        reload();
    }

    private SQLiteDatabase db() {
        return database.getWritableDatabase();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private String serverUrl() {
        return SyncManager.getServerUrl(db());
    }

    private String serverToken() {
        return SyncManager.getToken(this);
    }

    private void api(
        final String method,
        final String path,
        final JSONObject body,
        final ApiCallback callback
    ) {
        final String url = serverUrl();
        final String token = serverToken();
        if (url == null || url.isEmpty() || token == null || token.isEmpty()) {
            statusView.setText(
                "Server session missing. Please login again."
            );
            return;
        }
        new Thread(() -> {
            PlatformApiClient.Result result = new PlatformApiClient(this)
                .api(method, url, path, body, token);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                callback.done(result.success, result);
            });
        }).start();
    }

    private TextView sectionTitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(17);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(COLOR_TITLE);
        t.setPadding(0, dp(16), 0, dp(6));
        return t;
    }

    private TextView card(String text, int color, View.OnClickListener listener) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(color);
        t.setBackgroundColor(Color.WHITE);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, 0, 0, dp(6));
        t.setLayoutParams(lp);

        if (listener != null) {
            t.setOnClickListener(listener);
        }
        return t;
    }

    private static String value(JSONObject json, String key, String fallback) {
        if (json == null || json.isNull(key)) {
            return fallback;
        }
        String text = json.optString(key, fallback);
        return text == null || text.isEmpty() ? fallback : text;
    }

    private void reload() {
        statusView.setText("Loading from central server...");
        licenseContainer.removeAllViews();
        deviceContainer.removeAllViews();

        api("GET", "/api/licenses", null, (ok, result) -> {
            if (!ok || result.dataArray == null) {
                statusView.setText(
                    "Load licenses failed: " + result.message
                );
                return;
            }
            renderLicenses(result.dataArray);
            api("GET", "/api/devices", null, (ok2, result2) -> {
                if (!ok2 || result2.dataArray == null) {
                    statusView.setText(
                        "Load devices failed: " + result2.message
                    );
                    return;
                }
                renderDevices(result2.dataArray);
                statusView.setText("Synced with central server");
            });
        });
    }

    private void renderLicenses(JSONArray licenses) {
        licenseContainer.removeAllViews();
        if (licenses.length() == 0) {
            licenseContainer.addView(card(
                "No licenses yet. Generate one above.", COLOR_MUTED, null
            ));
            return;
        }
        for (int i = 0; i < licenses.length(); i++) {
            final JSONObject license = licenses.optJSONObject(i);
            if (license == null) {
                continue;
            }
            String status = value(license, "status", "");
            String text =
                value(license, "license_key", "") + "\n" +
                "Status: " + status +
                "   |   Devices: " + value(license, "max_devices", "1") +
                "   |   Active: " + value(license, "active_devices", "0") +
                "\nAdmin: " + value(license, "admin_name", "-") +
                "   |   Business: " + value(license, "business_name", "-") +
                "\nExpiry: " + value(license, "expiry_date", "-") +
                "\nTap to manage";

            int color = COLOR_TEXT;
            if ("ACTIVE".equals(status)) color = COLOR_OK;
            else if ("EXPIRED".equals(status)
                || "REVOKED".equals(status)) color = COLOR_DANGER;
            else if ("SUSPENDED".equals(status)) color = COLOR_WARNING;

            licenseContainer.addView(card(text, color, v ->
                showLicenseOptions(license)
            ));
        }
    }

    private void renderDevices(JSONArray devices) {
        deviceContainer.removeAllViews();
        if (devices.length() == 0) {
            deviceContainer.addView(card(
                "No registered devices yet.", COLOR_MUTED, null
            ));
            return;
        }
        for (int i = 0; i < devices.length(); i++) {
            final JSONObject device = devices.optJSONObject(i);
            if (device == null) {
                continue;
            }
            String status = value(device, "status", "");
            String text =
                value(device, "device_name", "-") + "\n" +
                "Device: " + value(device, "device_id", "-") + "\n" +
                "Status: " + status +
                "   |   Admin: " + value(device, "admin_name", "-") +
                "\nLicense: " + value(device, "license_key", "-") +
                "\nApp: " + value(device, "app_version", "-") +
                "   |   Last seen: " +
                value(device, "last_seen_at", "-") +
                "\nTap to manage";

            int color = "ACTIVE".equals(status) ? COLOR_OK : COLOR_DANGER;
            deviceContainer.addView(card(text, color, v ->
                showDeviceOptions(device)
            ));
        }
    }

    // =====================================================
    // GENERATE (CENTRAL SERVER)
    // =====================================================

    private void showGenerateDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));

        final EditText expiry = new EditText(this);
        expiry.setHint("Expiry date (yyyy-MM-dd, empty = no expiry)");
        expiry.setSingleLine(true);
        form.addView(expiry);

        final EditText devices = new EditText(this);
        devices.setHint("Max devices (default 1)");
        devices.setSingleLine(true);
        devices.setInputType(InputType.TYPE_CLASS_NUMBER);
        form.addView(devices);

        final EditText notes = new EditText(this);
        notes.setHint("Notes (optional)");
        notes.setSingleLine(true);
        form.addView(notes);

        new AlertDialog.Builder(this)
            .setTitle("GENERATE CENTRAL LICENSE")
            .setView(form)
            .setPositiveButton("GENERATE", (dialog, which) -> {
                int max = 1;
                String deviceText = devices.getText().toString().trim();
                if (!deviceText.isEmpty()) {
                    try {
                        max = Math.max(1, Integer.parseInt(deviceText));
                    } catch (NumberFormatException e) {
                        max = 1;
                    }
                }
                try {
                    JSONObject body = new JSONObject();
                    String expiryValue = expiry.getText().toString().trim();
                    if (!expiryValue.isEmpty()) {
                        body.put("expiry_date", expiryValue);
                    }
                    body.put("max_devices", max);
                    String notesValue = notes.getText().toString().trim();
                    if (!notesValue.isEmpty()) {
                        body.put("notes", notesValue);
                    }
                    api("POST", "/api/licenses", body, (ok, result) -> {
                        if (!ok || result.data == null) {
                            toast("License generation failed: "
                                + result.message);
                            return;
                        }
                        String key = value(
                            result.data, "license_key", ""
                        );
                        toast("License generated: " + key);
                        reload();
                    });
                } catch (Exception e) {
                    toast("License generation error: " + e.getMessage());
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    // =====================================================
    // LICENSE OPTIONS (CENTRAL SERVER)
    // =====================================================

    private void showLicenseOptions(final JSONObject license) {
        final String key = value(license, "license_key", "");
        final long licenseId = license.optLong("id", 0);
        String status = value(license, "status", "");
        String[] options = {
            "Copy key",
            "Activate",
            "Suspend",
            "Revoke",
            "Reset to unused"
        };

        new AlertDialog.Builder(this)
            .setTitle(key + " - " + status)
            .setItems(options, (dialog, which) -> {
                switch (which) {
                    case 0:
                        copyKey(key);
                        break;
                    case 1:
                        updateLicenseStatus(licenseId, "ACTIVE");
                        break;
                    case 2:
                        updateLicenseStatus(licenseId, "SUSPENDED");
                        break;
                    case 3:
                        updateLicenseStatus(licenseId, "REVOKED");
                        break;
                    case 4:
                        updateLicenseStatus(licenseId, "UNUSED");
                        break;
                    default:
                        break;
                }
            })
            .show();
    }

    private void copyKey(String key) {
        ClipboardManager clipboard = (ClipboardManager)
            getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("license", key));
            toast("License key copied");
        }
    }

    private void updateLicenseStatus(long licenseId, String status) {
        try {
            JSONObject body = new JSONObject();
            body.put("status", status);
            api("POST", "/api/licenses/" + licenseId + "/status", body,
                (ok, result) -> {
                    toast(ok ? "License " + status
                        : "Update failed: " + result.message);
                    reload();
                });
        } catch (Exception e) {
            toast("Update error: " + e.getMessage());
        }
    }

    // =====================================================
    // DEVICE OPTIONS (CENTRAL SERVER)
    // =====================================================

    private void showDeviceOptions(final JSONObject device) {
        final long deviceRowId = device.optLong("id", 0);
        String name = value(device, "device_name", "Device");
        String status = value(device, "status", "");
        String[] options = {"Activate", "Block", "Revoke"};

        new AlertDialog.Builder(this)
            .setTitle(name + " - " + status)
            .setItems(options, (dialog, which) -> {
                String target = which == 0
                    ? "ACTIVE" : (which == 1 ? "BLOCKED" : "REVOKED");
                try {
                    JSONObject body = new JSONObject();
                    body.put("status", target);
                    api("PATCH", "/api/devices/" + deviceRowId + "/status",
                        body, (ok, result) -> {
                            toast(ok ? "Device " + target
                                : "Update failed: " + result.message);
                            reload();
                        });
                } catch (Exception e) {
                    toast("Update error: " + e.getMessage());
                }
            })
            .show();
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
