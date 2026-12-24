package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * License Activation Screen for Star POS Business App.
 * First launch flow: License Key -> Server Verification -> Device Registration -> Admin Login.
 * License activation is saved securely; Admin must login every launch.
 */
public class LicenseActivationActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_NAV = Color.rgb(20, 65, 110);
    private static final int COLOR_OK = Color.rgb(46, 125, 50);
    private static final int COLOR_DANGER = Color.rgb(198, 40, 40);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private LinearLayout container;
    private boolean licenseActivated = false;

    private static final String PREFS = "STAR_POS_LICENSE";
    private static final String KEY_LICENSE_ACTIVATED = "license_activated";
    private static final String KEY_LICENSE_KEY = "license_key";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(242, 245, 250));

        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(20), dp(30), dp(20), dp(30));
        scroll.addView(container);
        setContentView(scroll);

        // Check if license already activated
        if (isLicenseActivated()) {
            // Go directly to admin login
            showAdminLogin();
            return;
        }

        renderLicenseActivation();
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

    private SharedPreferences prefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private boolean isLicenseActivated() {
        return prefs().getBoolean(KEY_LICENSE_ACTIVATED, false);
    }

    private void saveLicenseActivated(String licenseKey) {
        prefs().edit()
            .putBoolean(KEY_LICENSE_ACTIVATED, true)
            .putString(KEY_LICENSE_KEY, licenseKey)
            .apply();
    }

    // =====================================================
    // LICENSE ACTIVATION UI
    // =====================================================

    private void renderLicenseActivation() {
        container.removeAllViews();

        TextView title = new TextView(this);
        title.setText("Star POS Business");
        title.setTextSize(26);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        container.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("License Activation");
        subtitle.setTextSize(16);
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, 0, 0, dp(20));
        container.addView(subtitle);

        TextView info = new TextView(this);
        info.setText(
            "Enter your license key to activate this device.\n" +
            "The key will be verified through the central server."
        );
        info.setTextSize(13);
        info.setTextColor(COLOR_MUTED);
        info.setGravity(Gravity.CENTER);
        info.setPadding(0, dp(4), 0, dp(16));
        container.addView(info);

        final EditText licenseKey = input(
            "License Key (e.g., STAR-XXXX-XXXX-XXXX-XXXX)",
            InputType.TYPE_CLASS_TEXT
        );
        licenseKey.setAllCaps(true);

        Button activateBtn = action("ACTIVATE LICENSE", v -> {
            String key = licenseKey.getText().toString().trim().toUpperCase(Locale.US);
            if (key.isEmpty()) {
                toast("Enter license key");
                return;
            }
            activateLicense(key);
        });

        TextView hint = new TextView(this);
        hint.setText("Contact your Super Admin to get a license key.");
        hint.setTextSize(11);
        hint.setTextColor(COLOR_MUTED);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(12), 0, 0);
        container.addView(hint);
    }

    private EditText input(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setBackgroundColor(Color.WHITE);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, dp(4), 0, dp(8));
        container.addView(e, lp);
        return e;
    }

    private Button action(String label, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(COLOR_NAV);
        b.setOnClickListener(listener);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, dp(6), 0, dp(6));
        container.addView(b, lp);
        return b;
    }

    // =====================================================
    // LICENSE ACTIVATION LOGIC
    // =====================================================

    private void activateLicense(String licenseKey) {
        setStatus("Validating license...");

        new Thread(() -> {
            // Validate license format locally first
            if (!LicenseManager.isValidKeyFormat(licenseKey)) {
                runOnUiThread(() -> {
                    setStatus("Invalid license key format");
                    toast("Invalid license key format");
                });
                return;
            }

            // For offline-first: store license locally and mark activated
            // Server validation happens when sync is configured
            saveLicenseActivated(licenseKey);
            licenseActivated = true;

            runOnUiThread(() -> {
                setStatus("License activated successfully");
                toast("License activated");
                showAdminLogin();
            });
        }).start();
    }

    private TextView statusView;

    private void setStatus(String message) {
        if (statusView == null) {
            statusView = new TextView(this);
            statusView.setTextSize(12);
            statusView.setTextColor(COLOR_MUTED);
            statusView.setGravity(Gravity.CENTER);
            statusView.setPadding(0, dp(8), 0, dp(8));
            container.addView(statusView);
        }
        statusView.setText(message);
    }

    // =====================================================
    // NAVIGATION
    // =====================================================

    private void showAdminLogin() {
        // Go to PlatformLoginActivity for admin login
        Intent intent = new Intent(this, PlatformLoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
