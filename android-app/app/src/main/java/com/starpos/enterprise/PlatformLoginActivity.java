package com.starpos.enterprise;

import android.app.Activity;
import android.content.Intent;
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

/**
 * Entry point for the platform administration layer.
 * First run: creates the single Super Admin (owner).
 * Afterwards: logs in Super Admin, Admin or Employee based on app flavor.
 *
 * App flavor restrictions:
 * - superadmin app: only Super Admin can login
 * - business app: only Admin can login
 * - employee app: uses EmployeeLoginActivity instead
 */
public class PlatformLoginActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_NAV = Color.rgb(20, 65, 110);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private LinearLayout container;
    private String appType;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);
        appType = getString(R.string.app_type);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(242, 245, 250));

        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(20), dp(30), dp(20), dp(30));
        scroll.addView(container);
        setContentView(scroll);

        render();
    }

    private SQLiteDatabase db() {
        return database.getWritableDatabase();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private void render() {
        container.removeAllViews();

        TextView title = new TextView(this);
        title.setText("STAR POS");
        title.setTextSize(30);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        container.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Platform Administration");
        subtitle.setTextSize(14);
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, 0, 0, dp(20));
        container.addView(subtitle);

        SessionManager.Session session = auth.getCurrentSession(db());

        if (session != null) {
            renderContinue(session);
        } else if (!auth.isSuperAdminConfigured(db())) {
            renderSetup();
        } else {
            renderLogin();
        }

        TextView device = new TextView(this);
        device.setText("Device ID: " + DeviceIdentity.deviceId(this));
        device.setTextSize(10);
        device.setTextColor(COLOR_MUTED);
        device.setGravity(Gravity.CENTER);
        device.setPadding(0, dp(24), 0, 0);
        container.addView(device);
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

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    // =====================================================
    // CONTINUE EXISTING SESSION
    // =====================================================

    private void renderContinue(final SessionManager.Session session) {
        String label = session.principalType.replace("_", " ") +
            " #" + session.principalId;

        TextView info = new TextView(this);
        info.setText("Signed in as " + label);
        info.setTextSize(16);
        info.setTextColor(COLOR_TITLE);
        info.setGravity(Gravity.CENTER);
        info.setPadding(0, dp(10), 0, dp(10));
        container.addView(info);

        action("OPEN PANEL", v -> openPanel(session));

        action("LOGOUT", v -> {
            auth.logout(db());
            render();
        });
    }

    // =====================================================
    // FIRST-RUN SUPER ADMIN SETUP
    // =====================================================

    private void renderSetup() {
        TextView info = new TextView(this);
        info.setText(
            "First run setup\n\nCreate the Super Admin (owner) account. " +
            "Exactly one Super Admin is allowed and it cannot be created " +
            "by any Admin or employee."
        );
        info.setTextSize(14);
        info.setTextColor(COLOR_MUTED);
        info.setPadding(0, dp(6), 0, dp(12));
        container.addView(info);

        final EditText username = input(
            "Super Admin username",
            InputType.TYPE_CLASS_TEXT
        );
        final EditText password = input(
            "Password (min 6 characters)",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );
        final EditText confirm = input(
            "Confirm password",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        action("CREATE SUPER ADMIN", v -> {
            String u = username.getText().toString().trim();
            String p = password.getText().toString();
            String c = confirm.getText().toString();

            if (!p.equals(c)) {
                toast("Passwords do not match");
                return;
            }

            String error = auth.setupSuperAdmin(db(), u, p);
            if (error != null) {
                toast(error);
                return;
            }

            toast("Super Admin created. Please login.");
            render();
        });
    }

    // =====================================================
    // LOGIN
    // =====================================================

    private void renderLogin() {
        final EditText username = input(
            "Username",
            InputType.TYPE_CLASS_TEXT
        );
        final EditText password = input(
            "Password",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        action("LOGIN", v -> {
            String u = username.getText().toString();
            String p = password.getText().toString();

            // Enforce app-type login restrictions
            if ("superadmin".equals(appType)) {
                // Super Admin app: only Super Admin can login
                if (!auth.isSuperAdminConfigured(db())) {
                    auth.setupSuperAdmin(db(), u, p);
                    toast("Super Admin created. Please login.");
                    render();
                    return;
                }
            } else if ("business".equals(appType)) {
                // Business app: only Admin can login
                // Login attempt will be validated by AuthManager
            }

            AuthManager.LoginResult result = auth.login(
                db(), u, p
            );

            toast(result.message);

            if (!result.success) {
                return;
            }

            SessionManager.Session session =
                auth.getCurrentSession(db());

            if (session != null) {
                // Additional flavor-based access check
                if (!isSessionAllowedForApp(session)) {
                    toast("This account type is not allowed in this app");
                    auth.logout(db());
                    return;
                }
                openPanel(session);
            }
        });
    }

    private boolean isSessionAllowedForApp(SessionManager.Session session) {
        if ("superadmin".equals(appType)) {
            return SessionManager.PRINCIPAL_SUPER_ADMIN
                .equals(session.principalType);
        } else if ("business".equals(appType)) {
            return SessionManager.PRINCIPAL_ADMIN
                .equals(session.principalType);
        }
        return false;
    }

    // =====================================================
    // ROUTING
    // =====================================================

    private void openPanel(SessionManager.Session session) {
        Intent intent;

        if ("superadmin".equals(appType)
            && SessionManager.PRINCIPAL_SUPER_ADMIN
            .equals(session.principalType)) {
            intent = new Intent(this, SuperAdminActivity.class);
        } else if ("business".equals(appType)
            && SessionManager.PRINCIPAL_ADMIN.equals(session.principalType)) {
            intent = new Intent(this, AdminPanelActivity.class);
        } else {
            toast("Access denied for this app type");
            return;
        }

        startActivity(intent);
        finish();
    }
}
