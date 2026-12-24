package com.starpos.enterprise;

import android.app.Activity;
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
 * First launch flow: License Key + Server URL -> Central Server Verification
 * -> Device Registration -> Save Activation -> Business Admin Login.
 * License activation is saved in app-private SharedPreferences; the Admin
 * must still login fresh on every app launch.
 */
public class LicenseActivationActivity extends Activity {

    private static final int COLOR_BG = Color.rgb(255, 247, 237);
    private static final int COLOR_TITLE = Color.rgb(124, 45, 18);
    private static final int COLOR_MUTED = Color.rgb(120, 113, 108);
    private static final int COLOR_ACCENT = Color.rgb(234, 88, 12);
    private static final int COLOR_SUBTITLE = Color.rgb(194, 65, 12);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private LinearLayout container;
    private TextView statusView;

    private static final String PREFS = "STAR_POS_LICENSE";
    private static final String KEY_LICENSE_ACTIVATED = "license_activated";
    private static final String KEY_LICENSE_KEY = "license_key";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COLOR_BG);
        scroll.setFillViewport(true);

        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(22), dp(34), dp(22), dp(30));
        scroll.addView(container);
        setContentView(scroll);

        // Saved activation goes straight to Business Admin login, which
        // always clears any previous Admin session before showing login.
        if (isLicenseActivated()) {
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

        TextView badge = new TextView(this);
        badge.setText("RETAIL & POS");
        badge.setTextSize(11);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setTextColor(COLOR_SUBTITLE);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(0, 0, 0, dp(6));
        container.addView(badge);

        TextView title = new TextView(this);
        title.setText("STAR POS BUSINESS");
        title.setTextSize(28);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        container.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("License Activation");
        subtitle.setTextSize(16);
        subtitle.setTextColor(COLOR_SUBTITLE);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, dp(2), 0, dp(18));
        container.addView(subtitle);

        TextView info = new TextView(this);
        info.setText(
            "Enter your license key and server URL to activate this device.\n" +
            "The key is verified on the central server and this device is " +
            "registered automatically."
        );
        info.setTextSize(13);
        info.setTextColor(COLOR_MUTED);
        info.setGravity(Gravity.CENTER);
        info.setPadding(0, dp(4), 0, dp(16));
        container.addView(info);

        final EditText serverUrl = input(
            "Server URL (https://...)",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
        );
        String savedUrl = SyncManager.getServerUrl(db());
        if (savedUrl != null && !savedUrl.isEmpty()) {
            serverUrl.setText(savedUrl);
        }

        final EditText licenseKey = input(
            "License Key (STAR-XXXX-XXXX-XXXX-XXXX)",
            InputType.TYPE_CLASS_TEXT
        );
        licenseKey.setAllCaps(true);

        action("ACTIVATE LICENSE", v -> {
            String key = licenseKey.getText().toString().trim()
                .toUpperCase(Locale.US);
            String url = serverUrl.getText().toString().trim();

            if (url.isEmpty()) {
                toast("Enter the central server URL");
                return;
            }
            if (key.isEmpty()) {
                toast("Enter license key");
                return;
            }
            if (!LicenseManager.isValidKeyFormat(key)) {
                setStatus("Invalid license key format");
                toast("Invalid license key format");
                return;
            }

            activateLicense(url, key);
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
        e.setTextColor(Color.rgb(17, 24, 39));
        e.setPadding(dp(14), dp(12), dp(14), dp(12));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, dp(5), 0, dp(9));
        container.addView(e, lp);
        return e;
    }

    private Button action(String label, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(COLOR_ACCENT);
        b.setOnClickListener(listener);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, dp(8), 0, dp(8));
        container.addView(b, lp);
        return b;
    }

    // =====================================================
    // LICENSE ACTIVATION LOGIC (central server verify + register)
    // =====================================================

    private void activateLicense(final String serverUrl, final String key) {
        setStatus("Verifying license with central server...");
        SyncManager.setServerUrl(db(), serverUrl);

        final String deviceId = DeviceIdentity.deviceId(this);
        final String deviceName = DeviceIdentity.deviceName();
        final String appVersion = DeviceIdentity.appVersion(this);

        new Thread(() -> {
            final PlatformApiClient.Result result =
                new PlatformApiClient(this).activateLicense(
                    serverUrl, key, deviceId, deviceName, appVersion
                );

            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (result.success) {
                    saveLicenseActivated(key);
                    setStatus("License verified and device registered");
                    toast("License activated");
                    showAdminLogin();
                } else {
                    String message = result.message == null
                        || result.message.isEmpty()
                        ? "License activation failed"
                        : result.message;
                    setStatus("Activation failed: " + message);
                    toast(message);
                }
            });
        }).start();
    }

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
        // Go to PlatformLoginActivity for Business Admin login. It clears
        // any previous Admin session on launch; license activation remains.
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
