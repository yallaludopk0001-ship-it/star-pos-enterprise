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

import org.json.JSONObject;

/**
 * Separate login entry point for the two administration apps.
 *
 * - STAR POS SUPER ADMIN (flavor superadmin):
 *   title "STAR POS SUPER ADMIN", dark navy admin theme, only SUPER_ADMIN.
 * - STAR POS BUSINESS (flavor business):
 *   title "STAR POS BUSINESS", retail/POS theme, only Business Admin.
 *   Any previous Admin session is revoked on launch, so the Business Admin
 *   must sign in on every app launch. License activation is kept separately
 *   in app-private SharedPreferences and is never cleared here.
 * - Employee app uses EmployeeLoginActivity instead.
 */
public class PlatformLoginActivity extends Activity {

    private static final int SUPER_BG = Color.rgb(11, 31, 58);
    private static final int SUPER_CARD = Color.rgb(18, 43, 74);
    private static final int SUPER_TITLE = Color.WHITE;
    private static final int SUPER_SUBTITLE = Color.rgb(147, 197, 253);
    private static final int SUPER_BUTTON = Color.rgb(37, 99, 235);
    private static final int SUPER_INPUT_TEXT = Color.WHITE;
    private static final int SUPER_HINT = Color.rgb(148, 163, 184);
    private static final int SUPER_MUTED = Color.rgb(148, 163, 184);

    private static final int BUSINESS_BG = Color.rgb(255, 247, 237);
    private static final int BUSINESS_TITLE = Color.rgb(124, 45, 18);
    private static final int BUSINESS_SUBTITLE = Color.rgb(194, 65, 12);
    private static final int BUSINESS_BUTTON = Color.rgb(234, 88, 12);
    private static final int BUSINESS_INPUT_TEXT = Color.rgb(17, 24, 39);
    private static final int BUSINESS_HINT = Color.rgb(156, 163, 175);
    private static final int BUSINESS_MUTED = Color.rgb(120, 113, 108);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private LinearLayout container;
    private String appType;
    private boolean isSuperAdminApp;
    private int bgColor;
    private int titleColor;
    private int subtitleColor;
    private int buttonColor;
    private int inputTextColor;
    private int hintColor;
    private int mutedColor;
    private boolean forceLogin;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);
        appType = getString(R.string.app_type);
        isSuperAdminApp = "superadmin".equals(appType);

        if (isSuperAdminApp) {
            bgColor = SUPER_BG;
            titleColor = SUPER_TITLE;
            subtitleColor = SUPER_SUBTITLE;
            buttonColor = SUPER_BUTTON;
            inputTextColor = SUPER_INPUT_TEXT;
            hintColor = SUPER_HINT;
            mutedColor = SUPER_MUTED;
        } else {
            bgColor = BUSINESS_BG;
            titleColor = BUSINESS_TITLE;
            subtitleColor = BUSINESS_SUBTITLE;
            buttonColor = BUSINESS_BUTTON;
            inputTextColor = BUSINESS_INPUT_TEXT;
            hintColor = BUSINESS_HINT;
            mutedColor = BUSINESS_MUTED;
        }

        // Business app: never restore an Admin login between launches.
        // Only the Admin session is revoked; license activation is stored
        // in a different SharedPreferences file and remains saved.
        if ("business".equals(appType)) {
            auth.clearBusinessAdminSessions(db());
            // Never reuse a previous server session: fresh central login.
            SyncManager.clearToken(this);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bgColor);
        scroll.setFillViewport(true);

        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(22), dp(34), dp(22), dp(30));
        container.setGravity(Gravity.CENTER_HORIZONTAL);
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

    private EditText input(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(hintColor);
        e.setTextColor(inputTextColor);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setBackgroundColor(
            isSuperAdminApp ? SUPER_CARD : Color.WHITE
        );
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
        b.setBackgroundColor(buttonColor);
        b.setOnClickListener(listener);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, dp(8), 0, dp(8));
        container.addView(b, lp);
        return b;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    // =====================================================
    // RENDER
    // =====================================================

    private void render() {
        container.removeAllViews();

        TextView badge = new TextView(this);
        badge.setText(isSuperAdminApp ? "PLATFORM OWNER" : "RETAIL & POS");
        badge.setTextSize(11);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setTextColor(subtitleColor);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(0, 0, 0, dp(6));
        container.addView(badge);

        TextView title = new TextView(this);
        title.setText(
            isSuperAdminApp ? "STAR POS SUPER ADMIN" : "STAR POS BUSINESS"
        );
        title.setTextSize(isSuperAdminApp ? 28 : 30);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(titleColor);
        title.setGravity(Gravity.CENTER);
        container.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(
            isSuperAdminApp
                ? "Platform Owner Administration"
                : "Business Administration"
        );
        subtitle.setTextSize(15);
        subtitle.setTextColor(subtitleColor);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, dp(4), 0, dp(24));
        container.addView(subtitle);

        if (isSuperAdminApp && !auth.isSuperAdminConfigured(db())
            && !forceLogin) {
            renderSetup();
        } else if (isSuperAdminApp && auth.isSuperAdminConfigured(db())
            && !forceLogin) {
            renderChangeCredentials();
        } else {
            renderLogin();
        }

        TextView device = new TextView(this);
        device.setText("Device ID: " + DeviceIdentity.deviceId(this));
        device.setTextSize(10);
        device.setTextColor(mutedColor);
        device.setGravity(Gravity.CENTER);
        device.setPadding(0, dp(24), 0, 0);
        container.addView(device);
    }

    // =====================================================
    // FIRST-RUN SUPER ADMIN SETUP (Super Admin app only)
    // =====================================================

    private void renderSetup() {
        forceLogin = false;

        TextView info = new TextView(this);
        info.setText(
            "First run setup\n\nCreate the single Super Admin (owner) " +
            "account on the central server. It cannot be created from the " +
            "Business or Employee apps."
        );
        info.setTextSize(13);
        info.setTextColor(subtitleColor);
        info.setGravity(Gravity.CENTER);
        info.setPadding(0, dp(6), 0, dp(14));
        container.addView(info);

        final EditText serverUrl = input(
            "Server URL (https://...)",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
        );
        String savedUrl = SyncManager.getServerUrl(db());
        if (savedUrl != null && !savedUrl.isEmpty()) {
            serverUrl.setText(savedUrl);
        }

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

        action("CREATE SUPER ADMIN ON SERVER", v -> {
            String url = serverUrl.getText().toString().trim();
            String u = username.getText().toString().trim();
            String p = password.getText().toString();
            String c = confirm.getText().toString();

            if (url.isEmpty()) {
                toast("Enter server URL");
                return;
            }
            if (!p.equals(c)) {
                toast("Passwords do not match");
                return;
            }
            if (u.length() < 3 || p.length() < 6) {
                toast("Username min 3, password min 6 characters");
                return;
            }

            new Thread(() -> {
                try {
                    JSONObject body = new JSONObject();
                    body.put("username", u);
                    body.put("password", p);
                    PlatformApiClient.Result result =
                        new PlatformApiClient(this).api(
                            "POST", url, "/api/setup", body, null
                        );
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        if (!result.success) {
                            toast("Setup failed: " + result.message);
                            return;
                        }
                        SyncManager.setServerUrl(db(), url);
                        if (!auth.isSuperAdminConfigured(db())) {
                            String error = auth.setupSuperAdmin(db(), u, p);
                            if (error != null) {
                                auth.upsertLocalSuperAdmin(db(), u, p);
                            }
                        }
                        toast("Super Admin created. Please login.");
                        forceLogin = true;
                        render();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> toast(
                        "Setup error: " + e.getMessage()
                    ));
                }
            }).start();
        });

        action("I ALREADY HAVE A SUPER ADMIN - LOGIN", v -> {
            forceLogin = true;
            render();
        });
    }

    // =====================================================
    // CHANGE OWNER CREDENTIALS
    // =====================================================

    private void renderChangeCredentials() {
        forceLogin = false;

        TextView info = new TextView(this);
        info.setText(
            "Change Owner Credentials\n\n" +
            "Change your username and password. " +
            "You must enter your current password to make changes."
        );
        info.setTextSize(13);
        info.setTextColor(subtitleColor);
        info.setGravity(Gravity.CENTER);
        info.setPadding(0, dp(6), 0, dp(14));
        container.addView(info);

        final EditText serverUrl = input(
            "Server URL (https://...)",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
        );
        String savedUrl = SyncManager.getServerUrl(db());
        if (savedUrl != null && !savedUrl.isEmpty()) {
            serverUrl.setText(savedUrl);
        }

        final EditText currentPassword = input(
            "Current password",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        final EditText newUsername = input(
            "New username (or keep current)",
            InputType.TYPE_CLASS_TEXT
        );

        final EditText newPassword = input(
            "New password (min 6 characters)",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        action("CHANGE CREDENTIALS", v -> {
            String url = serverUrl.getText().toString().trim();
            String currPwd = currentPassword.getText().toString().trim();
            String newU = newUsername.getText().toString().trim();
            String newP = newPassword.getText().toString().trim();

            if (url.isEmpty()) {
                toast("Enter server URL");
                return;
            }
            if (currPwd.isEmpty()) {
                toast("Enter current password");
                return;
            }
            if (newP.isEmpty() && newU.isEmpty()) {
                toast("Enter at least a new username or password");
                return;
            }
            if (newP != null && newP.length() < 6) {
                toast("Password must be at least 6 characters");
                return;
            }

            String token = SyncManager.getToken(this);
            new Thread(() -> {
                try {
                    PlatformApiClient.Result result =
                        new PlatformApiClient(this).changePassword(
                            url, currPwd,
                            newU.isEmpty() ? null : newU,
                            newP.isEmpty() ? null : newP, token
                        );
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        if (!result.success) {
                            toast("Change failed: " + result.message);
                            return;
                        }
                        toast("Credentials changed successfully. Please login again.");
                        forceLogin = true;
                        SyncManager.clearToken(this);
                        render();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> toast(
                        "Change error: " + e.getMessage()
                    ));
                }
            }).start();
        });

        action("BACK TO LOGIN", v -> {
            forceLogin = true;
            render();
        });
    }

    private void renderLogin() {
        TextView hint = new TextView(this);
        hint.setText(
            isSuperAdminApp
                ? "Super Admin access only"
                : "Business Admin access only \u2022 Fresh central login required"
        );
        hint.setTextSize(12);
        hint.setTextColor(subtitleColor);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, 0, 0, dp(10));
        container.addView(hint);

        final EditText serverUrl = input(
            "Server URL (https://...)",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
        );
        String savedUrl = SyncManager.getServerUrl(db());
        if (savedUrl != null && !savedUrl.isEmpty()) {
            serverUrl.setText(savedUrl);
        }
        final EditText username = input(
            "Username",
            InputType.TYPE_CLASS_TEXT
        );
        final EditText password = input(
            "Password",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        action("LOGIN", v -> {
            String url = serverUrl.getText().toString().trim();
            String u = username.getText().toString();
            String p = password.getText().toString();

            if (url.isEmpty()) {
                toast("Enter server URL");
                return;
            }
            if (u.trim().isEmpty() || p.isEmpty()) {
                toast("Enter username and password");
                return;
            }
            centralLogin(url, u.trim(), p);
        });

        if (isSuperAdminApp) {
            action("SET UP A NEW SERVER (FIRST RUN)", v -> {
                forceLogin = false;
                render();
            });
        }
    }

    private void centralLogin(
        final String url,
        final String username,
        final String password
    ) {
        toast("Signing in...");
        new Thread(() -> {
            PlatformApiClient client = new PlatformApiClient(this);
            PlatformApiClient.Result login = client.login(
                url, username, password,
                DeviceIdentity.deviceId(this), appType
            );

            if (!login.success || login.data == null) {
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        toast(login.message == null
                            ? "Login failed" : login.message);
                    }
                });
                return;
            }

            final String token = login.data.optString("token", "");
            final long serverBusinessId =
                login.data.optLong("business_id", 0);
            final String principalType =
                login.data.optString("principal_type", "");
            final String returnedAppType =
                login.data.optString("app_type", "");

            if (token.isEmpty() || !appType.equals(returnedAppType)) {
                runOnUiThread(() -> toast(
                    "Login rejected: this account cannot sign in here"
                ));
                return;
            }

            if ("business".equals(appType)) {
                if (!"BUSINESS_ADMIN".equals(principalType)
                    || serverBusinessId <= 0) {
                    runOnUiThread(() -> toast(
                        "Login rejected: Business Admin account required"
                    ));
                    return;
                }

                PlatformApiClient.Result boot = client.api(
                    "GET", url, "/api/business/bootstrap", null, token
                );
                if (!boot.success || boot.data == null) {
                    runOnUiThread(() -> toast(
                        "Business initialization failed: " + boot.message
                    ));
                    return;
                }

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    try {
                        SyncManager.setServerUrl(db(), url);
                        SyncManager.setToken(this, token);
                        SyncManager.setServerBusinessId(this, serverBusinessId);
                        SyncManager.setServerUsername(this, username);

                        RemoteBootstrapManager.ApplyResult applied =
                            RemoteBootstrapManager.applyBusinessBootstrap(
                                db(), serverBusinessId, boot.data, username
                            );
                        auth.clearBusinessAdminSessions(db());
                        SessionManager.Session session =
                            auth.completeCentralSession(
                                db(),
                                SessionManager.PRINCIPAL_ADMIN,
                                applied.principalId,
                                applied.businessId
                            );
                        if (session == null
                            || !isSessionAllowedForApp(session)) {
                            toast("Session could not be created");
                            return;
                        }
                        if ("business".equals(appType)) {
                            SyncScheduler.scheduleBusinessSync(this);
                        }
                        openPanel(session);
                    } catch (Exception e) {
                        toast("Could not initialize business data: "
                            + e.getMessage());
                    }
                });
                return;
            }

            if ("superadmin".equals(appType)) {
                if (!"SUPER_ADMIN".equals(principalType)) {
                    runOnUiThread(() -> toast(
                        "Login rejected: Super Admin account required"
                    ));
                    return;
                }
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    SyncManager.setServerUrl(db(), url);
                    SyncManager.setToken(this, token);
                    SyncManager.setServerUsername(this, username);
                    SyncManager.setServerBusinessId(this, 0);
                    auth.upsertLocalSuperAdmin(db(), username, password);
                    auth.clearSessionsForRole(
                        db(), SessionManager.PRINCIPAL_SUPER_ADMIN
                    );
                    SessionManager.Session session =
                        auth.completeCentralSession(
                            db(),
                            SessionManager.PRINCIPAL_SUPER_ADMIN,
                            1,
                            0
                        );
                    if (session == null
                        || !isSessionAllowedForApp(session)) {
                        toast("Session could not be created");
                        return;
                    }
                    openPanel(session);
                });
                return;
            }

            runOnUiThread(() -> toast("Unsupported app type"));
        }).start();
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
