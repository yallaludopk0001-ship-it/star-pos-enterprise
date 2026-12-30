package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.Locale;

/**
 * Employee Dashboard for Star POS Employee App.
 * Shows only features the employee is authorized to access.
 */
public class EmployeeDashboardActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_NAV = Color.rgb(20, 65, 110);
    private static final int COLOR_TEXT = Color.rgb(31, 41, 55);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private SessionManager.Session session;
    private LinearLayout root;
    private long businessId;
    private boolean reviewPullInProgress = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);
        session = auth.getCurrentSession(db());

        if (session == null
            || !SessionManager.PRINCIPAL_EMPLOYEE.equals(session.principalType)) {
            Toast.makeText(
                this, "Employee login required", Toast.LENGTH_LONG
            ).show();
            startActivity(new Intent(this, EmployeeLoginActivity.class));
            finish();
            return;
        }

        businessId = session.businessId;

        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(30));
        root.setBackgroundColor(Color.rgb(242, 245, 250));
        scroll.addView(root);
        setContentView(scroll);

        render();
        refreshLanCatalog();
        pushPendingLanEvents();
    }


    @Override
    protected void onResume() {
        super.onResume();
        if (session != null
            && SessionManager.PRINCIPAL_EMPLOYEE.equals(session.principalType)) {
            refreshLanReviewReceipts();
        }
    }

    /**
     * Fetch Business Admin decisions for this employee's own LAN events.
     * Seen event IDs are persisted locally so the same receipt is not shown
     * repeatedly. The endpoint returns only reviewed receipts for this
     * employee, device and business; no other employee data is exposed.
     */
    private void refreshLanReviewReceipts() {
        if (reviewPullInProgress) return;
        String lanToken = getSharedPreferences(
            "STAR_POS_LAN_SESSION", MODE_PRIVATE
        ).getString("lan_token", null);
        if (lanToken == null || lanToken.trim().isEmpty()) return;

        reviewPullInProgress = true;
        new LocalServerClient(this).syncPull(0L,
            new LocalServerClient.SyncPullCallback() {
                @Override
                public void onSuccess(org.json.JSONObject data) {
                    reviewPullInProgress = false;
                    if (data.optLong("business_id", 0L) != businessId) return;
                    org.json.JSONArray receipts = data.optJSONArray("receipts");
                    if (receipts == null || receipts.length() == 0) return;

                    android.content.SharedPreferences prefs = getSharedPreferences(
                        "STAR_POS_LAN_SESSION", MODE_PRIVATE
                    );
                    Set<String> seen = new HashSet<>(prefs.getStringSet(
                        "seen_review_receipts", new HashSet<>()
                    ));
                    StringBuilder message = new StringBuilder();
                    for (int i = 0; i < receipts.length(); i++) {
                        org.json.JSONObject receipt = receipts.optJSONObject(i);
                        if (receipt == null) continue;
                        String eventId = receipt.optString("event_id", "");
                        if (eventId.isEmpty() || !seen.add(eventId)) continue;

                        String status = receipt.optString("status", "REVIEWED");
                        message.append("APPLIED".equals(status)
                            ? "Approved and applied" : "Rejected")
                            .append(" · Event ")
                            .append(eventId.length() > 8
                                ? eventId.substring(0, 8) : eventId);
                        String note = receipt.optString("review_note", "");
                        if (!note.isEmpty()) message.append("\\n").append(note);
                        message.append("\\n\\n");
                    }

                    if (seen.size() > 1000) {
                        Iterator<String> iterator = seen.iterator();
                        while (seen.size() > 800 && iterator.hasNext()) {
                            iterator.next();
                            iterator.remove();
                        }
                    }
                    prefs.edit().putStringSet("seen_review_receipts", seen).apply();

                    if (message.length() > 0) {
                        String summary = message.toString().trim();
                        runOnUiThread(() -> {
                            if (!isFinishing() && !isDestroyed()) {
                                new AlertDialog.Builder(EmployeeDashboardActivity.this)
                                    .setTitle("BUSINESS ADMIN REVIEW")
                                    .setMessage(summary)
                                    .setPositiveButton("OK", null)
                                    .show();
                            }
                        });
                    }
                }

                @Override
                public void onError(String error) {
                    reviewPullInProgress = false;
                    android.util.Log.i("EmployeeDashboard",
                        "LAN review receipts unavailable: " + error);
                }
            });
    }


    /**
     * Refresh the local offline product cache from the authenticated Business
     * Admin phone. If LAN is unavailable, the existing local catalog remains
     * available and the dashboard continues normally.
     */
    private void refreshLanCatalog() {
        String lanToken = getSharedPreferences(
            "STAR_POS_LAN_SESSION", MODE_PRIVATE
        ).getString("lan_token", null);
        String lanUrl = getSharedPreferences(
            "STAR_POS_LAN_SESSION", MODE_PRIVATE
        ).getString("lan_server_url", null);
        if (lanToken == null || lanToken.trim().isEmpty()
            || lanUrl == null || lanUrl.trim().isEmpty()) {
            return;
        }

        LocalServerClient client = new LocalServerClient(this);
        client.getProducts(new LocalServerClient.ServerResponseCallback<org.json.JSONObject>() {
            @Override
            public void onSuccess(org.json.JSONObject data) {
                long remoteBusinessId = data.optLong("business_id", 0);
                org.json.JSONArray products = data.optJSONArray("products");
                if (remoteBusinessId != businessId || products == null) {
                    return;
                }
                try {
                    int count = database.applyLanProductCatalog(products);
                    runOnUiThread(() -> {
                        if (!isFinishing() && count > 0) {
                            toast("Product catalog updated: " + count);
                        }
                    });
                } catch (Exception e) {
                    android.util.Log.e("EmployeeDashboard", "LAN catalog cache failed", e);
                }
            }

            @Override
            public void onError(String error) {
                android.util.Log.i("EmployeeDashboard", "LAN catalog unavailable: " + error);
            }
        });
    }


    /**
     * Deliver Employee outbox events to the Business phone. LAN acknowledgement
     * is stored separately from central-server acknowledgement, so an event
     * remains queued for upstream SQL sync as well.
     */
    private void pushPendingLanEvents() {
        String lanToken = getSharedPreferences(
            "STAR_POS_LAN_SESSION", MODE_PRIVATE
        ).getString("lan_token", null);
        String lanUrl = getSharedPreferences(
            "STAR_POS_LAN_SESSION", MODE_PRIVATE
        ).getString("lan_server_url", null);
        if (lanToken == null || lanToken.trim().isEmpty()
            || lanUrl == null || lanUrl.trim().isEmpty()) {
            return;
        }

        try {
            SyncManager.OutboxBatch batch = SyncManager.nextLanBatch(db(), 100);
            if (batch.records.length() == 0 || batch.ids.isEmpty()) return;
            LocalServerClient client = new LocalServerClient(this);
            client.syncPush(batch.records, new LocalServerClient.SyncPushCallback() {
                @Override
                public void onSuccess(int code, org.json.JSONObject result) {
                    int accepted = result.optInt("accepted", 0);
                    int duplicates = result.optInt("duplicates", 0);
                    int rejected = result.optInt("rejected", batch.ids.size());
                    if (code == 200 && rejected == 0
                        && accepted + duplicates == batch.ids.size()) {
                        try {
                            SyncManager.markLanSynced(db(), batch.ids);
                            runOnUiThread(() -> {
                                if (!isFinishing()) {
                                    toast("LAN Sync: " + (accepted + duplicates) + " events received");
                                }
                            });
                        } catch (Exception e) {
                            android.util.Log.e("EmployeeDashboard", "LAN acknowledgement failed", e);
                        }
                    } else {
                        android.util.Log.w("EmployeeDashboard",
                            "LAN events require retry/review; rejected=" + rejected);
                    }
                }

                @Override
                public void onError(String error) {
                    android.util.Log.i("EmployeeDashboard", "LAN event push deferred: " + error);
                }
            });
        } catch (Exception e) {
            android.util.Log.e("EmployeeDashboard", "Could not prepare LAN events", e);
        }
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

    private void render() {
        root.removeAllViews();

        TextView title = new TextView(this);
        title.setText("Star POS - Employee");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(
            "Employee: #" + session.principalId +
            "   |   Business: " + businessId
        );
        subtitle.setTextSize(12);
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, dp(4), 0, dp(12));
        root.addView(subtitle);

        // Quick actions based on permissions
        root.addView(sectionTitle("QUICK ACTIONS"));

        if (auth.hasPermission(db(), session, "BILLING_CREATE")) {
            navButton("NEW SALE / BILLING", v ->
                startActivity(new Intent(this, EmployeeBillingActivity.class)));
        }

        if (auth.hasPermission(db(), session, "INVENTORY_VIEW")) {
            navButton("VIEW INVENTORY", v ->
                startActivity(new Intent(this, EmployeeInventoryActivity.class)));
        }

        if (auth.hasPermission(db(), session, "SALES_VIEW")) {
            navButton("SALES HISTORY", v ->
                startActivity(new Intent(this, EmployeeSalesActivity.class)));
        }

        if (auth.hasPermission(db(), session, "REPORTS_VIEW")) {
            navButton("REPORTS", v ->
                startActivity(new Intent(this, EmployeeReportsActivity.class)));
        }

        navButton("MY PROFILE", v ->
            startActivity(new Intent(this, EmployeeProfileActivity.class)));

        navButton("LOGOUT", v -> {
            auth.logout(db());
            startActivity(new Intent(this, EmployeeLoginActivity.class));
            finish();
        });
    }

    private TextView sectionTitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(16);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(COLOR_TITLE);
        t.setPadding(0, dp(14), 0, dp(8));
        return t;
    }

    private void navButton(String label, View.OnClickListener listener) {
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
        lp.setMargins(0, dp(5), 0, dp(5));
        root.addView(b, lp);
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
