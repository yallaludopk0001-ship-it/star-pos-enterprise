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

import java.util.List;

/** Super Admin: license keys and registered devices. */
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
            "Generate license keys, control their status and manage " +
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

    private void reload() {
        reloadLicenses();
        reloadDevices();
    }

    private void reloadLicenses() {
        licenseContainer.removeAllViews();

        List<LicenseManager.LicenseRow> licenses =
            LicenseManager.getLicenses(db());

        if (licenses.isEmpty()) {
            licenseContainer.addView(card(
                "No licenses yet. Generate one above.", COLOR_MUTED, null
            ));
            return;
        }

        for (final LicenseManager.LicenseRow license : licenses) {
            String text =
                license.key + "\n" +
                "Status: " + license.status +
                "   |   Devices: " + license.maxDevices + "\n" +
                "Admin: " +
                (license.adminName == null || license.adminName.isEmpty()
                    ? "-" : license.adminName) +
                "   |   Business: " +
                (license.businessName == null
                    || license.businessName.isEmpty()
                        ? "-" : license.businessName) + "\n" +
                "Expiry: " +
                (license.expiryDate == null || license.expiryDate.isEmpty()
                    ? "-" : license.expiryDate) +
                "\nTap to manage";

            int color = COLOR_TEXT;
            if ("ACTIVE".equals(license.status)) color = COLOR_OK;
            else if ("EXPIRED".equals(license.status)
                || "REVOKED".equals(license.status)) color = COLOR_DANGER;
            else if ("SUSPENDED".equals(license.status)) color = COLOR_WARNING;

            licenseContainer.addView(card(text, color, v ->
                showLicenseOptions(license)
            ));
        }
    }

    private void reloadDevices() {
        deviceContainer.removeAllViews();

        List<LicenseManager.DeviceRow> devices =
            LicenseManager.getDevices(db());

        if (devices.isEmpty()) {
            deviceContainer.addView(card(
                "No registered devices yet.", COLOR_MUTED, null
            ));
            return;
        }

        for (final LicenseManager.DeviceRow device : devices) {
            String text =
                device.deviceName + "\n" +
                "Device: " + device.deviceId + "\n" +
                "Status: " + device.status +
                "   |   Admin: " +
                (device.adminName == null || device.adminName.isEmpty()
                    ? "-" : device.adminName) + "\n" +
                "App: " + device.appVersion +
                "   |   Last seen: " + device.lastSeenAt + "\n" +
                "Tap to manage";

            int color = "ACTIVE".equals(device.status)
                ? COLOR_OK : COLOR_DANGER;

            deviceContainer.addView(card(text, color, v ->
                showDeviceOptions(device)
            ));
        }
    }

    // =====================================================
    // GENERATE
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
            .setTitle("GENERATE LICENSE")
            .setView(form)
            .setPositiveButton("GENERATE", (dialog, which) -> {
                int max = 1;
                String deviceText = devices.getText().toString().trim();
                if (!deviceText.isEmpty()) {
                    try {
                        max = Integer.parseInt(deviceText);
                    } catch (NumberFormatException e) {
                        max = 1;
                    }
                }

                long id = LicenseManager.createLicense(
                    db(),
                    expiry.getText().toString().trim(),
                    max,
                    notes.getText().toString().trim()
                );

                if (id > 0) {
                    toast("License generated");
                    reload();
                } else {
                    toast("License generation failed");
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    // =====================================================
    // LICENSE OPTIONS
    // =====================================================

    private void showLicenseOptions(final LicenseManager.LicenseRow license) {
        String[] options = {
            "Copy key",
            "Activate",
            "Suspend",
            "Revoke",
            "Reset to unused"
        };

        new AlertDialog.Builder(this)
            .setTitle(license.key + " - " + license.status)
            .setItems(options, (dialog, which) -> {
                switch (which) {
                    case 0:
                        copyKey(license.key);
                        break;
                    case 1:
                        updateLicenseStatus(license, LicenseManager.STATUS_ACTIVE);
                        break;
                    case 2:
                        updateLicenseStatus(license, LicenseManager.STATUS_SUSPENDED);
                        break;
                    case 3:
                        updateLicenseStatus(license, LicenseManager.STATUS_REVOKED);
                        break;
                    case 4:
                        resetLicense(license);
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

    private void updateLicenseStatus(
        LicenseManager.LicenseRow license,
        String status
    ) {
        boolean ok = LicenseManager.setLicenseStatus(
            db(), license.id, status
        );
        toast(ok ? "License " + status : "Update failed");
        reload();
    }

    private void resetLicense(LicenseManager.LicenseRow license) {
        if (license.adminId > 0) {
            LicenseManager.unassignLicense(db(), license.adminId);
            toast("License unassigned and reset");
        } else {
            LicenseManager.setLicenseStatus(
                db(), license.id, LicenseManager.STATUS_UNUSED
            );
            toast("License reset to unused");
        }
        reload();
    }

    // =====================================================
    // DEVICE OPTIONS
    // =====================================================

    private void showDeviceOptions(final LicenseManager.DeviceRow device) {
        String[] options = {"Activate", "Block", "Revoke"};

        new AlertDialog.Builder(this)
            .setTitle(device.deviceName + " - " + device.status)
            .setItems(options, (dialog, which) -> {
                String status = which == 0
                    ? "ACTIVE" : (which == 1 ? "BLOCKED" : "REVOKED");
                boolean ok = LicenseManager.setDeviceStatus(
                    db(), device.id, status
                );
                toast(ok ? "Device " + status : "Update failed");
                reload();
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
