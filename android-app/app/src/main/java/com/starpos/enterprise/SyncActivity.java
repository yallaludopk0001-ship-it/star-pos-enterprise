package com.starpos.enterprise;

import android.app.Activity;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/** Admin: sync the local POS with the central server (HTTPS only). */
public class SyncActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_NAV = Color.rgb(20, 65, 110);
    private static final int COLOR_TEXT = Color.rgb(31, 41, 55);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private SessionManager.Session session;

    private EditText urlInput;
    private EditText usernameInput;
    private EditText passwordInput;
    private TextView statusView;
    private TextView pendingView;
    private TextView outboxView;

    private boolean busy;
    private boolean syncNowRequested;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);
        session = auth.getCurrentSession(db());

        if (session == null || session.businessId <= 0) {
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
        title.setText("SERVER SYNC");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText(
            "Offline-first sync. POS keeps working without internet; " +
            "changes are queued and pushed when you sync.\n" +
            "Server URL must use HTTPS."
        );
        hint.setTextSize(12);
        hint.setTextColor(COLOR_MUTED);
        hint.setPadding(0, dp(4), 0, dp(8));
        root.addView(hint);

        urlInput = input(root, "Server URL (https://...)",
            InputType.TYPE_TEXT_VARIATION_URI);
        urlInput.setText(SyncManager.getServerUrl(db()));

        usernameInput = input(root, "Server username",
            InputType.TYPE_CLASS_TEXT);
        usernameInput.setText(SyncManager.getServerUsername(this));

        passwordInput = input(root, "Server password",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        statusView = text(root, "", COLOR_TEXT, 13);
        pendingView = text(root, "", COLOR_MUTED, 12);

        buttonRow(root, "SAVE URL", v -> saveUrl());
        buttonRow(root, "LOGIN", v -> login());
        buttonRow(root, "PUSH", v -> push());
        buttonRow(root, "PULL", v -> pull());
        buttonRow(root, "SYNC NOW", v -> syncNow());

        TextView historyTitle = new TextView(this);
        historyTitle.setText("RECENT SYNC QUEUE");
        historyTitle.setTextSize(16);
        historyTitle.setTypeface(null, Typeface.BOLD);
        historyTitle.setTextColor(COLOR_TITLE);
        historyTitle.setPadding(0, dp(14), 0, dp(4));
        root.addView(historyTitle);

        outboxView = text(root, "", COLOR_TEXT, 12);

        refreshStatus();
    }

    private SQLiteDatabase db() {
        return database.getWritableDatabase();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private EditText input(LinearLayout parent, String hint, int type) {
        EditText editText = new EditText(this);
        editText.setHint(hint);
        editText.setSingleLine(true);
        editText.setInputType(type);
        parent.addView(editText);
        return editText;
    }

    private TextView text(
        LinearLayout parent,
        String value,
        int color,
        int size
    ) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        view.setPadding(dp(4), dp(4), dp(4), dp(6));
        parent.addView(view);
        return view;
    }

    private void buttonRow(LinearLayout parent, String label,
                           View.OnClickListener listener) {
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
        lp.setMargins(0, dp(3), 0, dp(3));
        parent.addView(b, lp);
    }

    private void setStatus(String message) {
        statusView.setText(message);
    }

    private void refreshStatus() {
        int pending = SyncManager.pendingCount(db());

        pendingView.setText(
            "Pending changes: " + pending +
            "\nLast sync: " + (SyncManager.getLastSync(db()).isEmpty()
                ? "-" : SyncManager.getLastSync(db())) +
            "\nServer session: " + (SyncManager.getToken(this) == null
                ? "not logged in" : "logged in")
        );

        List<String> rows = SyncManager.recentOutbox(db(), 15);
        StringBuilder sb = new StringBuilder();
        for (String row : rows) {
            sb.append(row).append("\n\n");
        }
        outboxView.setText(rows.isEmpty()
            ? "No queued records." : sb.toString());
    }

    private void saveUrl() {
        String url = urlInput.getText().toString().trim();
        if (!url.isEmpty()
            && !url.startsWith("https://")
            && !url.startsWith("http://localhost")
            && !url.startsWith("http://10.0.2.2")) {
            setStatus("Server URL must start with https://");
            return;
        }
        SyncManager.setServerUrl(db(), url);
        setStatus(url.isEmpty()
            ? "Server URL cleared. Sync disabled."
            : "Server URL saved. Sync enabled for POS operations.");
        refreshStatus();
    }

    private void guardBusy() {
        if (busy) {
            setStatus("Please wait, operation running...");
            throw new IllegalStateException("busy");
        }
    }

    private void login() {
        try {
            guardBusy();
        } catch (IllegalStateException e) {
            return;
        }

        final String url = urlInput.getText().toString().trim();
        final String username = usernameInput.getText().toString().trim();
        final String password = passwordInput.getText().toString();
        final String appType = getString(R.string.app_type);

        SyncManager.setServerUrl(db(), url);
        busy = true;
        setStatus("Logging in...");

        new Thread(() -> {
            PlatformApiClient.Result result = new PlatformApiClient(this)
                .login(url, username, password,
                    DeviceIdentity.deviceId(this), appType);

            runOnUiThread(() -> {
                busy = false;
                if (result.success && result.data != null) {
                    SyncManager.setToken(this,
                        result.data.optString("token"));
                    SyncManager.setServerBusinessId(this,
                        result.data.optLong("business_id"));
                    SyncManager.setServerUsername(this, username);
                    setStatus("Logged in as " + username);
                } else {
                    setStatus("Login failed: " + result.message);
                }
                refreshStatus();
            });
        }).start();
    }

    private void push() {
        try {
            guardBusy();
        } catch (IllegalStateException e) {
            return;
        }

        final String url = SyncManager.getServerUrl(db());
        final String token = SyncManager.getToken(this);

        if (token == null) {
            setStatus("Login to the server first");
            return;
        }

        final SyncManager.OutboxBatch batch = SyncManager.nextBatch(db(), 100);

        if (batch.ids.isEmpty()) {
            if (syncNowRequested) {
                syncNowRequested = false;
                setStatus("No pending changes. Pulling server updates...");
                pull();
            } else {
                setStatus("Nothing to push");
            }
            return;
        }

        busy = true;
        setStatus("Pushing " + batch.ids.size() + " change(s)...");

        new Thread(() -> {
            PlatformApiClient.Result result = new PlatformApiClient(this)
                .push(url, token, batch.records);

            runOnUiThread(() -> {
                busy = false;
                if (result.success) {
                    SyncManager.markSynced(db(), batch.ids);
                    SyncManager.setLastSync(db(), ActivityLogger.now());
                    setStatus("Pushed " + batch.ids.size() + " change(s)");
                    refreshStatus();
                    if (syncNowRequested) {
                        syncNowRequested = false;
                        pull();
                    }
                } else {
                    syncNowRequested = false;
                    setStatus("Push failed: " + result.message);
                    refreshStatus();
                }
            });
        }).start();
    }

    private void pull() {
        try {
            guardBusy();
        } catch (IllegalStateException e) {
            return;
        }

        final String url = SyncManager.getServerUrl(db());
        final String token = SyncManager.getToken(this);

        if (token == null) {
            setStatus("Login to the server first");
            return;
        }

        busy = true;
        setStatus("Pulling server changes...");

        new Thread(() -> {
            PlatformApiClient.Result result = new PlatformApiClient(this)
                .pull(url, token, SyncManager.getLastSync(db()));

            runOnUiThread(() -> {
                busy = false;
                if (result.success && result.data != null) {
                    int stored = SyncManager.storePulled(
                        db(),
                        SyncManager.getServerBusinessId(this),
                        result.data.optJSONArray("records")
                    );
                    SyncManager.setLastSync(db(),
                        result.data.optString("server_time",
                            ActivityLogger.now()));
                    setStatus("Sync completed. Pushed changes and pulled " +
                        stored + " server record(s).");
                } else {
                    setStatus("Pull failed: " + result.message);
                }
                refreshStatus();
            });
        }).start();
    }

    private void syncNow() {
        if (busy) {
            setStatus("Please wait, operation running...");
            return;
        }
        syncNowRequested = true;
        push();
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
