package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Panel for Admin and Employee sessions.
 * Admin manages their own business; employees only see the sections their
 * permissions allow.
 */
public class AdminPanelActivity extends Activity {

    // Retail / POS theme for STAR POS BUSINESS
    private static final int COLOR_BG = Color.rgb(255, 247, 237);
    private static final int COLOR_TITLE = Color.rgb(124, 45, 18);
    private static final int COLOR_MUTED = Color.rgb(120, 113, 108);
    private static final int COLOR_NAV = Color.rgb(234, 88, 12);
    private static final int COLOR_TEXT = Color.rgb(31, 41, 55);
    private static final int COLOR_OK = Color.rgb(22, 163, 74);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private SessionManager.Session session;
    private long businessId;
    private LinearLayout root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);
        session = auth.getCurrentSession(db());

        if (session == null || session.businessId <= 0) {
            Toast.makeText(
                this, "Login required", Toast.LENGTH_LONG
            ).show();
            startActivity(new Intent(this, PlatformLoginActivity.class));
            finish();
            return;
        }

        businessId = session.businessId;

        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(30));
        root.setBackgroundColor(COLOR_BG);
        scroll.addView(root);
        setContentView(scroll);

        render();

        // The Business Admin app itself hosts the wireless LAN server.
        // Start it in the background so the dashboard remains responsive.
        if (isAdmin() && LocalServerConfig.isServerEnabled(this)) {
            new Thread(() -> {
                boolean started = LocalServerController.start(
                    getApplicationContext()
                );
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        Toast.makeText(
                            this,
                            started
                                ? "Wireless Server ready: " +
                                    LocalServerController.getServerUrl(this)
                                : "Wireless Server is not ready. Check business activation and server settings.",
                            Toast.LENGTH_LONG
                        ).show();
                    }
                });
            }, "StarPosWirelessServerStart").start();
        }
    }

    private SQLiteDatabase db() {
        return database.getWritableDatabase();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private boolean isAdmin() {
        return SessionManager.PRINCIPAL_ADMIN.equals(session.principalType);
    }

    private boolean allowed(String permission) {
        if (isAdmin()) {
            return auth.hasPermission(db(), session, permission);
        }
        return auth.hasPermission(db(), session, permission);
    }

    // =====================================================
    // RENDER
    // =====================================================

    private void render() {
        root.removeAllViews();

        String businessName = "-";
        Cursor c = db().rawQuery(
            "SELECT name FROM businesses WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(businessId)}
        );
        try {
            if (c.moveToFirst()) {
                businessName = c.getString(0);
            }
        } finally {
            c.close();
        }

        TextView title = new TextView(this);
        title.setText(isAdmin() ? "STAR POS BUSINESS" : "EMPLOYEE PANEL");
        title.setTextSize(26);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(
            (isAdmin() ? "Business Administration" : "Employee Access") +
            "\nBusiness: " + businessName + "\n" +
            "Signed in as " + session.principalType.replace("_", " ") +
            " #" + session.principalId
        );
        subtitle.setTextSize(12);
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, dp(4), 0, dp(12));
        root.addView(subtitle);

        addShortcuts();

        if (isAdmin() || allowed("BRANCHES_MANAGE")) {
            navButton("BRANCHES", v ->
                startActivity(new Intent(this, BusinessBranchActivity.class)));
        }

        if (isAdmin()) {
            navButton("SECRET SETTINGS", v ->
                startActivity(new Intent(this, SecretSettingsActivity.class)));
        }

        if (isAdmin() || allowed("EMPLOYEES_MANAGE")) {
            navButton("EMPLOYEES", v ->
                startActivity(new Intent(this, EmployeeActivity.class)));
        }

        if (isAdmin() || allowed("ROLES_MANAGE")) {
            navButton("ROLES & PERMISSIONS", v ->
                startActivity(new Intent(this, RoleActivity.class)));
        }

        if (isAdmin() || allowed("REPORTS_VIEW")) {
            navButton("BUSINESS REPORT", v -> showBusinessReport());
        }

        if (isAdmin() || allowed("SYNC_MANAGE")) {
            navButton("SERVER SYNC", v ->
                startActivity(new Intent(this, SyncActivity.class)));
        }

        if (isAdmin()) {
            navButton("WIRELESS SERVER (PHONE HOTSPOT / WI-FI)", v ->
                showWirelessServer());
        }

        if (isAdmin() || allowed("SYNC_MANAGE")) {
            navButton("EMPLOYEE LAN INBOX", v -> showLanInbox());
        }

        if (isAdmin() || allowed("LICENSE_VIEW")) {
            navButton("LICENSE INFO", v -> showLicenseInfo());
        }

        if (!isAdmin()) {
            navButton("MY PERMISSIONS", v -> showMyPermissions());
        }

        navButton("LOGOUT", v -> {
            auth.logout(db());
            startActivity(new Intent(this, PlatformLoginActivity.class));
            finish();
        });
    }

    private void addShortcuts() {
        String[][] shortcuts = {
            {"BILLING_CREATE", "BILLING / NEW SALE", "billing"},
            {"SALES_VIEW", "SALES", "sales"},
            {"PRODUCTS_VIEW", "PRODUCTS", "products"},
            {"INVENTORY_VIEW", "INVENTORY", "inventory"},
            {"PURCHASES_VIEW", "PURCHASES", "purchases"},
            {"CUSTOMERS_MANAGE", "CUSTOMERS & SUPPLIERS", "suppliers"},
            {"REPORTS_VIEW", "ACCOUNTS & REPORTS", "accounts"},
            {"WAREHOUSE_MANAGE", "BRANCHES & WAREHOUSES", "warehouse"},
            {"BACKUP_MANAGE", "BACKUP & RESTORE", "backup"}
        };

        boolean headerAdded = false;

        for (String[] shortcut : shortcuts) {
            if (!allowed(shortcut[0])) {
                continue;
            }

            if (!headerAdded) {
                TextView header = new TextView(this);
                header.setText("POS ACCESS");
                header.setTextSize(15);
                header.setTypeface(null, Typeface.BOLD);
                header.setTextColor(COLOR_TITLE);
                header.setPadding(0, dp(10), 0, dp(4));
                root.addView(header);
                headerAdded = true;
            }

            final String target = shortcut[2];
            navButton(shortcut[1], v -> openPosScreen(target));
        }
    }

    private void openPosScreen(String target) {
        Class<?> activity;

        switch (target) {
            case "billing": activity = BillingActivity.class; break;
            case "sales": activity = SalesHistoryActivity.class; break;
            case "products": activity = ProductActivity.class; break;
            case "inventory": activity = InventoryActivity.class; break;
            case "purchases": activity = PurchaseActivity.class; break;
            case "suppliers": activity = SupplierActivity.class; break;
            case "accounts": activity = AccountsReportsActivity.class; break;
            case "warehouse": activity = BranchWarehouseActivity.class; break;
            case "backup": activity = DatabaseBackupActivity.class; break;
            default: return;
        }

        startActivity(new Intent(this, activity));
    }

    private void navButton(String label, android.view.View.OnClickListener listener) {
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
        lp.setMargins(0, dp(4), 0, dp(4));
        root.addView(b, lp);
    }

    // =====================================================
    // BUILT-IN WIRELESS SERVER
    // =====================================================

    private void showWirelessServer() {
        boolean running = LocalServerController.isRunning(this);
        String url = LocalServerController.getServerUrl(this);
        String message = running
            ? "Status: RUNNING\\nAddress: " + (url == null ? "Finding address..." : url)
                + "\\nPort: 8080\\n\\nConnect Employee phones to the same Wi-Fi or this phone's hotspot."
            : "Status: STOPPED\\n\\nStart the built-in server to let Employee phones connect over the same Wi-Fi or this phone's hotspot. No Termux or separate server app is required.";

        new AlertDialog.Builder(this)
            .setTitle("STAR POS WIRELESS SERVER")
            .setMessage(message)
            .setPositiveButton(running ? "REFRESH" : "START SERVER", (dialog, which) -> {
                if (running) {
                    showWirelessServer();
                    return;
                }
                Toast.makeText(this, "Starting Wireless Server...", Toast.LENGTH_SHORT).show();
                new Thread(() -> {
                    boolean started = LocalServerController.start(getApplicationContext());
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            Toast.makeText(this,
                                started ? "Wireless Server started" : "Could not start. Verify license activation.",
                                Toast.LENGTH_LONG).show();
                            showWirelessServer();
                        }
                    });
                }, "StarPosWirelessServerControl").start();
            })
            .setNegativeButton(running ? "STOP SERVER" : "CLOSE", (dialog, which) -> {
                if (!running) return;
                new Thread(() -> {
                    boolean stopped = LocalServerController.stop(getApplicationContext());
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            Toast.makeText(this, stopped ? "Wireless Server stopped" : "Stop request sent",
                                Toast.LENGTH_SHORT).show();
                            showWirelessServer();
                        }
                    });
                }, "StarPosWirelessServerStop").start();
            })
            .setNeutralButton("CLOSE", null)
            .show();
    }

    /**
     * Read-only review of events received from Employee devices.
     * Events are not applied to operational tables automatically.
     */
    private void showLanInbox() {
        java.util.ArrayList<Long> ids = new java.util.ArrayList<>();
        java.util.ArrayList<String> labels = new java.util.ArrayList<>();
        Cursor cursor = db().rawQuery(
            "SELECT id, entity, entity_id, operation, employee_id, received_at, status " +
            "FROM lan_sync_inbox WHERE business_id = ? " +
            "AND status = 'PENDING_REVIEW' ORDER BY id DESC LIMIT 40",
            new String[]{String.valueOf(businessId)}
        );
        try {
            while (cursor.moveToNext()) {
                long id = cursor.getLong(0);
                ids.add(id);
                labels.add(cursor.getString(1).toUpperCase(Locale.US) + " / " +
                    cursor.getString(3) + " / Record " + cursor.getString(2) +
                    " / Employee " + cursor.getLong(4) + " / " + cursor.getString(5));
            }
        } finally {
            cursor.close();
        }

        if (ids.isEmpty()) {
            new AlertDialog.Builder(this)
                .setTitle("EMPLOYEE LAN INBOX")
                .setMessage("No pending Employee events.")
                .setPositiveButton("REFRESH", (d, w) -> showLanInbox())
                .setNegativeButton("CLOSE", null)
                .show();
            return;
        }
        String[] choices = labels.toArray(new String[0]);
        new AlertDialog.Builder(this)
            .setTitle("PENDING EMPLOYEE EVENTS (" + ids.size() + ")")
            .setItems(choices, (dialog, which) -> showLanInboxEvent(ids.get(which)))
            .setNegativeButton("CLOSE", null)
            .setNeutralButton("REFRESH", (d, w) -> showLanInbox())
            .show();
    }

    private void showLanInboxEvent(long inboxId) {
        Cursor cursor = db().rawQuery(
            "SELECT event_uuid, entity, operation, payload, status " +
            "FROM lan_sync_inbox WHERE id = ? AND business_id = ? LIMIT 1",
            new String[]{String.valueOf(inboxId), String.valueOf(businessId)}
        );
        String eventUuid, entity, operation, payload, status;
        try {
            if (!cursor.moveToFirst()) {
                Toast.makeText(this, "Event not found", Toast.LENGTH_SHORT).show();
                return;
            }
            eventUuid = cursor.getString(0);
            entity = cursor.getString(1);
            operation = cursor.getString(2);
            payload = cursor.getString(3);
            status = cursor.getString(4);
        } finally {
            cursor.close();
        }

        String detail = "Type: " + entity + "\nOperation: " + operation +
            "\nStatus: " + status + "\n\nPayload:\n" + payload;
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
            .setTitle("EMPLOYEE EVENT")
            .setMessage(detail)
            .setNegativeButton("BACK", (d, w) -> showLanInbox());
        if (("sale".equalsIgnoreCase(entity)
                || "stock_adjustment".equalsIgnoreCase(entity))
            && "PENDING_REVIEW".equals(status)) {
            String action = "sale".equalsIgnoreCase(entity)
                ? "APPLY SALE" : "APPLY STOCK CHANGE";
            dialog.setPositiveButton(action, (d, w) ->
                applyLanEventFromInbox(inboxId, eventUuid, entity, payload));
        } else {
            dialog.setPositiveButton("CLOSE", null);
        }
        if ("PENDING_REVIEW".equals(status)) {
            dialog.setNeutralButton("REJECT EVENT", (d, w) ->
                confirmRejectLanEvent(inboxId, eventUuid));
        }
        dialog.show();
    }

    /** Rejects an unsupported or unwanted Employee event without changing POS data. */
    private void confirmRejectLanEvent(long inboxId, String eventUuid) {
        new AlertDialog.Builder(this)
            .setTitle("REJECT EMPLOYEE EVENT?")
            .setMessage("This event will be marked REJECTED and will not change Business records.")
            .setNegativeButton("CANCEL", null)
            .setPositiveButton("REJECT", (d, w) -> {
                android.content.ContentValues values = new android.content.ContentValues();
                values.put("status", "REJECTED");
                values.put("reviewed_at", String.valueOf(System.currentTimeMillis()));
                values.put("review_note", "Rejected by Business Admin");
                int changed = db().update("lan_sync_inbox", values,
                    "id = ? AND business_id = ? AND event_uuid = ? AND status = 'PENDING_REVIEW'",
                    new String[]{String.valueOf(inboxId), String.valueOf(businessId), eventUuid});
                if (changed == 1) {
                    Toast.makeText(this, "Employee event rejected; Business data unchanged.",
                        Toast.LENGTH_LONG).show();
                    showLanInbox();
                } else {
                    Toast.makeText(this, "Event already reviewed or no longer available.",
                        Toast.LENGTH_LONG).show();
                }
            })
            .show();
    }

    private void applyLanEventFromInbox(
        long inboxId, String eventUuid, String entity, String payload
    ) {
        try {
            org.json.JSONObject event = new org.json.JSONObject(payload);
            String result;
            if ("sale".equalsIgnoreCase(entity)) {
                result = database.applyLanSaleEvent(eventUuid, event);
            } else if ("stock_adjustment".equalsIgnoreCase(entity)) {
                result = database.applyLanStockAdjustmentEvent(eventUuid, event);
            } else {
                result = "This event type is not supported for automatic application";
            }

            if (result == null || "DUPLICATE".equals(result)) {
                android.content.ContentValues values = new android.content.ContentValues();
                values.put("status", "APPLIED");
                values.put("reviewed_at", String.valueOf(System.currentTimeMillis()));
                values.put("review_note", "Applied by Business Admin");
                db().update("lan_sync_inbox", values,
                    "id = ? AND business_id = ? AND event_uuid = ?",
                    new String[]{String.valueOf(inboxId), String.valueOf(businessId), eventUuid});
                String label = "sale".equalsIgnoreCase(entity) ? "Employee sale" : "Stock adjustment";
                Toast.makeText(this, label + " applied to Business records" +
                    ("DUPLICATE".equals(result) ? " (already applied)" : ""),
                    Toast.LENGTH_LONG).show();
                showLanInbox();
            } else {
                new AlertDialog.Builder(this)
                    .setTitle("EVENT NOT APPLIED")
                    .setMessage(result + "\n\nBusiness records were not changed.")
                    .setPositiveButton("OK", null)
                    .show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Event review failed: " + e.getMessage(),
                Toast.LENGTH_LONG).show();
        }
    }

    // =====================================================
    // REPORT / LICENSE / PERMISSIONS
    // =====================================================

    private void showBusinessReport() {
        PlatformRepository.BusinessReport report =
            PlatformRepository.getBusinessReport(db(), businessId);

        String message =
            "Branches: " + report.branches + "\n" +
            "Employees: " + report.employees + "\n" +
            "Roles: " + report.roles + "\n" +
            "Registered devices: " + report.devices + "\n\n" +
            "Sales: " + report.salesCount + "  (Rs. " +
            String.format(Locale.US, "%.2f", report.salesTotal) + ")\n" +
            "Purchases: " + report.purchasesCount + "  (Rs. " +
            String.format(Locale.US, "%.2f", report.purchasesTotal) + ")\n\n" +
            "License: " + report.licenseStatus +
            (report.licenseExpiry == null
                || report.licenseExpiry.isEmpty()
                    ? "" : "  (expiry " + report.licenseExpiry + ")");

        new AlertDialog.Builder(this)
            .setTitle("BUSINESS REPORT")
            .setMessage(message)
            .setPositiveButton("CLOSE", null)
            .show();
    }

    private void showLicenseInfo() {
        Cursor c = db().rawQuery(
            "SELECT l.license_key, l.status, l.expiry_date, " +
            "l.max_devices, IFNULL(a.status, '') " +
            "FROM admins a LEFT JOIN licenses l ON l.id = a.license_id " +
            "WHERE a.business_id = ? LIMIT 1",
            new String[]{String.valueOf(businessId)}
        );

        String message;
        try {
            if (c.moveToFirst() && c.getString(0) != null) {
                message =
                    "License: " + c.getString(0) + "\n" +
                    "Status: " + c.getString(1) + "\n" +
                    "Expiry: " + (c.getString(2) == null
                        ? "-" : c.getString(2)) + "\n" +
                    "Max devices: " + c.getInt(3);
            } else {
                message = "No license assigned to this business yet.";
            }
        } finally {
            c.close();
        }

        new AlertDialog.Builder(this)
            .setTitle("LICENSE INFO")
            .setMessage(message)
            .setPositiveButton("CLOSE", null)
            .show();
    }

    private void showMyPermissions() {
        StringBuilder sb = new StringBuilder();
        boolean any = false;

        for (String[] permission : PlatformSchema.PERMISSIONS) {
            if (allowed(permission[0])) {
                sb.append("- ").append(permission[0]).append("\n");
                any = true;
            }
        }

        new AlertDialog.Builder(this)
            .setTitle("MY PERMISSIONS")
            .setMessage(any ? sb.toString() : "No permissions assigned.")
            .setPositiveButton("CLOSE", null)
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
