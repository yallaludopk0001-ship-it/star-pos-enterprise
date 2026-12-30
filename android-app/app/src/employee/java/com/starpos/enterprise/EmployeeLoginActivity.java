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
 * Employee Login Screen for Star POS Employee App.
 * Employees must login every launch; sessions are not restored.
 */
public class EmployeeLoginActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_NAV = Color.rgb(20, 65, 110);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private LinearLayout container;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);

        // Employees must sign in fresh every launch as well.
        auth.clearEmployeeSessions(
            database.getWritableDatabase()
        );
        SyncManager.clearToken(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(242, 245, 250));

        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(20), dp(30), dp(20), dp(30));
        scroll.addView(container);
        setContentView(scroll);

        renderLogin();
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

    private void renderLogin() {
        container.removeAllViews();

        TextView title = new TextView(this);
        title.setText("Star POS Employee");
        title.setTextSize(26);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        container.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Employee Login");
        subtitle.setTextSize(16);
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, 0, 0, dp(20));
        container.addView(subtitle);

        final EditText serverUrl = input(
            "Server URL (https://...)",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
        );
        String savedUrl = SyncManager.getServerUrl(db());
        if (savedUrl != null && !savedUrl.isEmpty()) {
            serverUrl.setText(savedUrl);
        }
        final EditText username = input(
            "Username or Employee ID",
            InputType.TYPE_CLASS_TEXT
        );
        final EditText password = input(
            "Password",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        action("LOGIN", v -> {
            final String url = serverUrl.getText().toString().trim();
            final String u = username.getText().toString().trim();
            final String p = password.getText().toString();
            if (url.isEmpty() || u.isEmpty() || p.isEmpty()) {
                toast("Enter server URL, username and password");
                return;
            }
            toast("Signing in...");
            new Thread(() -> {
                PlatformApiClient client = new PlatformApiClient(this);
                PlatformApiClient.Result login = client.login(
                    url, u, p, DeviceIdentity.deviceId(this), "employee"
                );
                if (!login.success || login.data == null) {
                    // If the central server is unreachable, try the Business
                    // Admin phone's built-in LAN server. This uses a separate
                    // token store and never overwrites the central sync token.
                    if (url.startsWith("http://")) {
                        try {
                            JSONObject lanBody = new JSONObject();
                            lanBody.put("username", u);
                            lanBody.put("password", p);
                            lanBody.put("device_id", DeviceIdentity.deviceId(this));
                            java.net.HttpURLConnection connection =
                                (java.net.HttpURLConnection) new java.net.URL(
                                    url.replaceAll("/+$", "") + "/lan/auth/login"
                                ).openConnection();
                            connection.setRequestMethod("POST");
                            connection.setConnectTimeout(4000);
                            connection.setReadTimeout(6000);
                            connection.setDoOutput(true);
                            connection.setRequestProperty(
                                "Content-Type", "application/json; charset=utf-8"
                            );
                            byte[] payload = lanBody.toString().getBytes(
                                java.nio.charset.StandardCharsets.UTF_8
                            );
                            connection.setFixedLengthStreamingMode(payload.length);
                            try (java.io.OutputStream output = connection.getOutputStream()) {
                                output.write(payload);
                            }
                            int code = connection.getResponseCode();
                            java.io.InputStream stream = code >= 200 && code < 400
                                ? connection.getInputStream() : connection.getErrorStream();
                            StringBuilder text = new StringBuilder();
                            if (stream != null) {
                                try (java.io.BufferedReader reader =
                                    new java.io.BufferedReader(new java.io.InputStreamReader(
                                        stream, java.nio.charset.StandardCharsets.UTF_8))) {
                                    String line;
                                    while ((line = reader.readLine()) != null) text.append(line);
                                }
                            }
                            connection.disconnect();
                            if (code == 200) {
                                JSONObject data = new JSONObject(text.toString());
                                String lanToken = data.optString("token", "");
                                long lanBusinessId = data.optLong("business_id", 0);
                                long employeeId = data.optLong("principal_id", 0);
                                if (!lanToken.isEmpty() && lanBusinessId > 0 && employeeId > 0) {
                                    runOnUiThread(() -> {
                                        if (isFinishing() || isDestroyed()) return;
                                        try {
                                            getSharedPreferences(
                                                "STAR_POS_LAN_SESSION", MODE_PRIVATE
                                            ).edit()
                                                .putString("lan_token", lanToken)
                                                .putString("lan_server_url", url.replaceAll("/+$", ""))
                                                .putLong("business_id", lanBusinessId)
                                                .putLong("employee_id", employeeId)
                                                .apply();
                                            SessionManager.Session localSession =
                                                auth.completeCentralSession(
                                                    db(), SessionManager.PRINCIPAL_EMPLOYEE,
                                                    employeeId, lanBusinessId
                                                );
                                            if (localSession != null) {
                                                Intent intent = new Intent(
                                                    this, EmployeeDashboardActivity.class
                                                );
                                                intent.setFlags(
                                                    Intent.FLAG_ACTIVITY_NEW_TASK
                                                    | Intent.FLAG_ACTIVITY_CLEAR_TASK
                                                );
                                                startActivity(intent);
                                                finish();
                                            } else {
                                                toast("LAN session could not be created");
                                            }
                                        } catch (Exception e) {
                                            toast("LAN login error: " + e.getMessage());
                                        }
                                    });
                                    return;
                                }
                            }
                        } catch (Exception lanError) {
                            android.util.Log.w(
                                "EmployeeLogin", "LAN login fallback failed", lanError
                            );
                        }
                    }
                    runOnUiThread(() -> toast(
                        login.message == null
                            ? "Central and local server login failed"
                            : "Central login failed; LAN login unavailable: " + login.message
                    ));
                    return;
                }
                String token = login.data.optString("token", "");
                String principal = login.data.optString("principal_type", "");
                String app = login.data.optString("app_type", "");
                long businessId = login.data.optLong("business_id", 0);
                if (token.isEmpty() || !"EMPLOYEE".equals(principal)
                    || !"employee".equals(app) || businessId <= 0) {
                    runOnUiThread(() -> toast(
                        "Employee account required in this app"
                    ));
                    return;
                }
                PlatformApiClient.Result boot = client.api(
                    "GET", url, "/api/employee/bootstrap", null, token
                );
                if (!boot.success || boot.data == null) {
                    runOnUiThread(() -> toast(
                        "Employee initialization failed: " + boot.message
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
                        SyncManager.setServerBusinessId(this, businessId);
                        SyncManager.setServerUsername(this, u);
                        RemoteBootstrapManager.ApplyResult applied =
                            RemoteBootstrapManager.applyEmployeeBootstrap(
                                db(), businessId, boot.data, u
                            );
                        auth.clearEmployeeSessions(db());
                        SessionManager.Session session =
                            auth.completeCentralSession(
                                db(),
                                SessionManager.PRINCIPAL_EMPLOYEE,
                                applied.principalId,
                                applied.businessId
                            );
                        if (session != null
                            && SessionManager.PRINCIPAL_EMPLOYEE.equals(
                                session.principalType)) {
                            SyncScheduler.scheduleEmployeeSync(this);
                            Intent intent = new Intent(
                                this, EmployeeDashboardActivity.class
                            );
                            intent.setFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_CLEAR_TASK
                            );
                            startActivity(intent);
                            finish();
                        } else {
                            toast("Employee login only.");
                            auth.logout(db());
                        }
                    } catch (Exception e) {
                        toast("Login error: " + e.getMessage());
                    }
                });
            }).start();
        });

        TextView hint = new TextView(this);
        hint.setText("Contact your Admin to create your employee account.");
        hint.setTextSize(11);
        hint.setTextColor(COLOR_MUTED);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(12), 0, 0);
        container.addView(hint);
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
