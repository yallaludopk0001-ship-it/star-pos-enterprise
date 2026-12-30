package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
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
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Super Admin: provision and control businesses and Business Admin accounts
 * on the central server. Every mutation goes through authenticated server
 * APIs; nothing is reported as successful unless the server accepted it.
 */
public class AdminManagementActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_NAV = Color.rgb(20, 65, 110);
    private static final int COLOR_TEXT = Color.rgb(31, 41, 55);
    private static final int COLOR_DANGER = Color.rgb(198, 40, 40);
    private static final int COLOR_OK = Color.rgb(22, 163, 74);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private SessionManager.Session session;
    private LinearLayout adminList;
    private LinearLayout businessList;
    private TextView statusView;
    private boolean busy;

    private interface ApiCallback {
        void done(boolean success, PlatformApiClient.Result result);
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
        title.setText("BUSINESSES & ADMINS");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        root.addView(title);

        statusView = new TextView(this);
        statusView.setText("Central server provisioning");
        statusView.setTextSize(12);
        statusView.setTextColor(COLOR_MUTED);
        root.addView(statusView);

        Button createAdmin = new Button(this);
        createAdmin.setText("+ CREATE BUSINESS + BUSINESS ADMIN");
        createAdmin.setAllCaps(false);
        createAdmin.setTypeface(null, Typeface.BOLD);
        createAdmin.setTextColor(Color.WHITE);
        createAdmin.setBackgroundColor(COLOR_NAV);
        createAdmin.setOnClickListener(v -> showCreateAdminDialog());
        root.addView(createAdmin);

        Button createBusiness = new Button(this);
        createBusiness.setText("+ CREATE BUSINESS ONLY");
        createBusiness.setAllCaps(false);
        createBusiness.setTypeface(null, Typeface.BOLD);
        createBusiness.setTextColor(Color.WHITE);
        createBusiness.setBackgroundColor(COLOR_NAV);
        createBusiness.setOnClickListener(v -> showCreateBusinessDialog());
        root.addView(createBusiness);

        Button refresh = new Button(this);
        refresh.setText("REFRESH FROM SERVER");
        refresh.setAllCaps(false);
        refresh.setTextColor(COLOR_NAV);
        refresh.setOnClickListener(v -> loadFromServer());
        root.addView(refresh);

        TextView adminHeading = new TextView(this);
        adminHeading.setText("BUSINESS ADMIN ACCOUNTS");
        adminHeading.setTextSize(16);
        adminHeading.setTypeface(null, Typeface.BOLD);
        adminHeading.setTextColor(COLOR_TITLE);
        adminHeading.setPadding(0, dp(12), 0, dp(4));
        root.addView(adminHeading);

        adminList = new LinearLayout(this);
        adminList.setOrientation(LinearLayout.VERTICAL);
        root.addView(adminList);

        TextView businessHeading = new TextView(this);
        businessHeading.setText("BUSINESSES");
        businessHeading.setTextSize(16);
        businessHeading.setTypeface(null, Typeface.BOLD);
        businessHeading.setTextColor(COLOR_TITLE);
        businessHeading.setPadding(0, dp(14), 0, dp(4));
        root.addView(businessHeading);

        businessList = new LinearLayout(this);
        businessList.setOrientation(LinearLayout.VERTICAL);
        root.addView(businessList);

        loadFromServer();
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
        if (url == null || url.isEmpty() || token == null) {
            toast("Super Admin server session missing. Login again.");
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

    private void loadFromServer() {
        if (busy) {
            return;
        }
        busy = true;
        statusView.setText("Loading from central server...");
        adminList.removeAllViews();
        businessList.removeAllViews();

        api("GET", "/api/admins", null, (ok, result) -> {
            if (!ok) {
                busy = false;
                statusView.setText("Load admins failed: " + result.message);
                return;
            }
            renderAdmins(result.dataArray);
            api("GET", "/api/superadmin/businesses", null, (ok2, res2) -> {
                busy = false;
                if (!ok2) {
                    statusView.setText(
                        "Load businesses failed: " + res2.message
                    );
                    return;
                }
                renderBusinesses(res2.dataArray);
                statusView.setText("Synced with central server");
            });
        });
    }

    private void renderAdmins(JSONArray admins) {
        adminList.removeAllViews();
        if (admins == null || admins.length() == 0) {
            adminList.addView(text("No Business Admin accounts yet.",
                COLOR_MUTED, 13));
            return;
        }
        for (int i = 0; i < admins.length(); i++) {
            final JSONObject admin = admins.optJSONObject(i);
            if (admin == null) {
                continue;
            }
            String license = admin.optString("license_key", "");
            String text =
                admin.optString("username") + "  (" +
                admin.optString("display_name", "") + ")\n" +
                "Business: " + admin.optString("business_name", "-") +
                "  [" + admin.optString("business_status", "-") + "]\n" +
                "Admin status: " + admin.optString("status", "-") +
                "  |  Role: " + admin.optString("role", "BUSINESS_ADMIN") +
                "\nLicense: " + (license.isEmpty() ? "none" : license) +
                "  |  Expiry: " + admin.optString("expiry_date", "-") +
                "  |  Max devices: " + admin.optInt("max_devices", 1) +
                "\nEmployee ID creation: " +
                (admin.optInt("employee_creation_unlocked", 0) == 1 ? "UNLOCKED" : "LOCKED") +
                "\nTap to manage";
            TextView row = text(text, COLOR_TEXT, 13);
            row.setBackgroundColor(Color.WHITE);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setClickable(true);
            row.setOnClickListener(v -> showAdminOptions(admin));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.setMargins(0, 0, 0, dp(8));
            adminList.addView(row, lp);
        }
    }

    private void renderBusinesses(JSONArray businesses) {
        businessList.removeAllViews();
        if (businesses == null || businesses.length() == 0) {
            businessList.addView(text("No businesses yet.", COLOR_MUTED, 13));
            return;
        }
        for (int i = 0; i < businesses.length(); i++) {
            final JSONObject business = businesses.optJSONObject(i);
            if (business == null) {
                continue;
            }
            String summary =
                business.optString("business_code", "") + " - " +
                business.optString("name", "") +
                "\nStatus: " + business.optString("status", "-") +
                "  |  Branches: " + business.optInt("branch_count", 0) +
                "  |  Warehouses: " + business.optInt("warehouse_count", 0) +
                "  |  Employees: " + business.optInt("employee_count", 0) +
                "\nTap to edit / activate / suspend";
            TextView row = text(summary, COLOR_TEXT, 13);
            row.setBackgroundColor(Color.WHITE);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setClickable(true);
            row.setOnClickListener(v -> showBusinessOptions(business));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.setMargins(0, 0, 0, dp(8));
            businessList.addView(row, lp);
        }
    }

    private TextView text(String value, int color, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        view.setPadding(dp(4), dp(6), dp(4), dp(6));
        return view;
    }

    private LinearLayout dialogForm() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        return form;
    }

    private EditText field(
        LinearLayout form,
        String hint,
        int type,
        String value
    ) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setInputType(type);
        if (value != null) {
            input.setText(value);
        }
        form.addView(input);
        return input;
    }

    private ScrollView scrollWrap(LinearLayout form) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        return scroll;
    }

    // =====================================================
    // CREATE BUSINESS + ADMIN
    // =====================================================

    private void showCreateAdminDialog() {
        LinearLayout form = dialogForm();
        final EditText username = field(form, "Admin username *",
            InputType.TYPE_CLASS_TEXT, null);
        final EditText displayName = field(form, "Admin full name *",
            InputType.TYPE_CLASS_TEXT, null);
        final EditText phone = field(form, "Admin phone",
            InputType.TYPE_CLASS_PHONE, null);
        final EditText email = field(form, "Admin email",
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, null);
        final EditText password = field(form, "Admin password (min 6) *",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
            null);
        final EditText businessName = field(form, "Business name *",
            InputType.TYPE_CLASS_TEXT, null);
        final EditText businessAddress = field(form, "Business address",
            InputType.TYPE_CLASS_TEXT, null);
        final EditText businessCity = field(form, "Business city",
            InputType.TYPE_CLASS_TEXT, null);
        final EditText expiry = field(form,
            "License expiry (yyyy-MM-dd, e.g. 2027-12-31) *",
            InputType.TYPE_CLASS_TEXT, "2027-12-31");
        final EditText maxDevices = field(form, "Max devices *",
            InputType.TYPE_CLASS_NUMBER, "1");

        new AlertDialog.Builder(this)
            .setTitle("CREATE BUSINESS + ADMIN")
            .setView(scrollWrap(form))
            .setPositiveButton("CREATE", (dialog, which) -> {
                try {
                    JSONObject body = new JSONObject();
                    body.put("username", username.getText().toString().trim());
                    body.put("display_name",
                        displayName.getText().toString().trim());
                    body.put("phone", phone.getText().toString().trim());
                    body.put("email", email.getText().toString().trim());
                    body.put("password", password.getText().toString());
                    body.put("business_name",
                        businessName.getText().toString().trim());
                    body.put("business_address",
                        businessAddress.getText().toString().trim());
                    body.put("business_city",
                        businessCity.getText().toString().trim());
                    String expiryValue =
                        expiry.getText().toString().trim();
                    if (!expiryValue.isEmpty()) {
                        body.put("expiry_date", expiryValue);
                    }
                    int devices = parseInt(
                        maxDevices.getText().toString(), 1
                    );
                    body.put("max_devices", Math.max(1, devices));
                    body.put("create_license", true);
                    body.put("business_status", "ACTIVE");

                    if (body.optString("username").length() < 3
                        || body.optString("password").length() < 6
                        || body.optString("business_name").isEmpty()) {
                        toast("Enter username, password (6+) and business");
                        return;
                    }
                    statusView.setText("Creating business and admin...");
                    api("POST", "/api/admins", body, (ok, result) -> {
                        if (ok && result.data != null) {
                            toast("Business and Admin created on server");
                            statusView.setText(
                                "Created " + result.data.optString("username")
                                + " / " + result.data.optString(
                                    "business_name", ""
                                )
                            );
                            loadFromServer();
                        } else {
                            toast("Create failed: " + result.message);
                            statusView.setText(
                                "Create failed: " + result.message
                            );
                        }
                    });
                } catch (Exception e) {
                    toast("Create error: " + e.getMessage());
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void showCreateBusinessDialog() {
        LinearLayout form = dialogForm();
        final EditText name = field(form, "Business name *",
            InputType.TYPE_CLASS_TEXT, null);
        final EditText address = field(form, "Address",
            InputType.TYPE_CLASS_TEXT, null);
        final EditText city = field(form, "City",
            InputType.TYPE_CLASS_TEXT, null);
        final EditText phone = field(form, "Phone",
            InputType.TYPE_CLASS_PHONE, null);

        new AlertDialog.Builder(this)
            .setTitle("CREATE BUSINESS")
            .setView(scrollWrap(form))
            .setPositiveButton("CREATE", (dialog, which) -> {
                try {
                    JSONObject body = new JSONObject();
                    body.put("name", name.getText().toString().trim());
                    body.put("address", address.getText().toString().trim());
                    body.put("city", city.getText().toString().trim());
                    body.put("phone", phone.getText().toString().trim());
                    if (body.optString("name").isEmpty()) {
                        toast("Enter business name");
                        return;
                    }
                    api("POST", "/api/superadmin/businesses", body,
                        (ok, result) -> {
                            toast(ok ? "Business created"
                                : "Failed: " + result.message);
                            loadFromServer();
                        });
                } catch (Exception e) {
                    toast("Error: " + e.getMessage());
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    // =====================================================
    // ADMIN MANAGEMENT
    // =====================================================

    private void showAdminOptions(final JSONObject admin) {
        final long adminId = admin.optLong("id", 0);
        if (adminId <= 0) {
            return;
        }
        String[] options = {
            "Edit admin",
            "Reset password",
            "Activate admin",
            "Suspend admin",
            "Deactivate admin",
            "Assign new license",
            "Remove license",
            "Edit business",
            "Suspend business",
            "Activate business",
            "Lock / Unlock Employee ID Creation"
        };
        new AlertDialog.Builder(this)
            .setTitle(admin.optString("username") + " - "
                + admin.optString("status"))
            .setItems(options, (dialog, which) -> {
                switch (which) {
                    case 0: editAdmin(admin); break;
                    case 1: resetAdminPassword(adminId); break;
                    case 2: setAdminStatus(adminId, "ACTIVE"); break;
                    case 3: setAdminStatus(adminId, "SUSPENDED"); break;
                    case 4: setAdminStatus(adminId, "DEACTIVATED"); break;
                    case 5: assignNewLicense(adminId); break;
                    case 6: removeLicense(adminId); break;
                    case 7: editBusinessById(admin.optLong("business_id", 0),
                        admin.optString("business_name", ""),
                        admin.optString("business_status", "ACTIVE"),
                        null); break;
                    case 8: setBusinessStatus(
                        admin.optLong("business_id", 0), "SUSPENDED"); break;
                    case 9: setBusinessStatus(
                        admin.optLong("business_id", 0), "ACTIVE"); break;
                    case 10: setEmployeeCreationLock(adminId,
                        admin.optInt("employee_creation_unlocked", 0) != 1); break;
                    default: break;
                }
            })
            .show();
    }

    private void editAdmin(final JSONObject admin) {
        final long adminId = admin.optLong("id", 0);
        LinearLayout form = dialogForm();
        final EditText username = field(form, "Username",
            InputType.TYPE_CLASS_TEXT, admin.optString("username"));
        final EditText displayName = field(form, "Full name",
            InputType.TYPE_CLASS_TEXT, admin.optString("display_name"));
        final EditText email = field(form, "Email",
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            admin.optString("email"));
        final EditText phone = field(form, "Phone",
            InputType.TYPE_CLASS_PHONE, admin.optString("phone"));
        final EditText expiry = field(form, "License expiry (yyyy-MM-dd)",
            InputType.TYPE_CLASS_TEXT, admin.optString("expiry_date"));

        new AlertDialog.Builder(this)
            .setTitle("EDIT ADMIN")
            .setView(scrollWrap(form))
            .setPositiveButton("SAVE", (dialog, which) -> {
                try {
                    JSONObject body = new JSONObject();
                    body.put("username", username.getText().toString().trim());
                    body.put("display_name",
                        displayName.getText().toString().trim());
                    body.put("email", email.getText().toString().trim());
                    body.put("phone", phone.getText().toString().trim());
                    body.put("expiry_date",
                        expiry.getText().toString().trim());
                    api("PATCH", "/api/admins/" + adminId, body,
                        (ok, result) -> {
                            toast(ok ? "Admin updated"
                                : "Update failed: " + result.message);
                            loadFromServer();
                        });
                } catch (Exception e) {
                    toast("Error: " + e.getMessage());
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void resetAdminPassword(final long adminId) {
        LinearLayout form = dialogForm();
        final EditText password = field(form,
            "New password (min 6)",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
            null);
        new AlertDialog.Builder(this)
            .setTitle("RESET ADMIN PASSWORD")
            .setView(scrollWrap(form))
            .setPositiveButton("RESET", (dialog, which) -> {
                String p = password.getText().toString();
                if (p.length() < 6) {
                    toast("Password must be at least 6 characters");
                    return;
                }
                try {
                    JSONObject body = new JSONObject();
                    body.put("password", p);
                    api("POST", "/api/admins/" + adminId + "/reset-password",
                        body, (ok, result) -> toast(ok
                            ? "Password reset. Existing sessions revoked."
                            : "Reset failed: " + result.message));
                } catch (Exception e) {
                    toast("Error: " + e.getMessage());
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void setEmployeeCreationLock(final long adminId, final boolean unlock) {
        try {
            JSONObject body = new JSONObject();
            body.put("status", unlock ? "UNLOCKED" : "LOCKED");
            api("PUT", "/api/superadmin/admins/" + adminId + "/employee-creation",
                body, (ok, result) -> {
                    toast(ok ? (unlock ? "Employee ID creation unlocked" : "Employee ID creation locked")
                        : "Setting update failed: " + result.message);
                    loadFromServer();
                });
        } catch (Exception e) {
            toast("Error: " + e.getMessage());
        }
    }

    private void setAdminStatus(final long adminId, final String status) {
        try {
            JSONObject body = new JSONObject();
            body.put("status", status);
            api("POST", "/api/admins/" + adminId + "/status", body,
                (ok, result) -> {
                    toast(ok ? "Admin " + status
                        : "Failed: " + result.message);
                    loadFromServer();
                });
        } catch (Exception e) {
            toast("Error: " + e.getMessage());
        }
    }

    private void assignNewLicense(final long adminId) {
        LinearLayout form = dialogForm();
        final EditText expiry = field(form,
            "License expiry (yyyy-MM-dd)",
            InputType.TYPE_CLASS_TEXT, "2027-12-31");
        final EditText maxDevices = field(form, "Max devices",
            InputType.TYPE_CLASS_NUMBER, "1");
        new AlertDialog.Builder(this)
            .setTitle("ASSIGN NEW LICENSE")
            .setView(scrollWrap(form))
            .setPositiveButton("ASSIGN", (dialog, which) -> {
                try {
                    String expiryValue = expiry.getText().toString().trim();
                    int devices = Math.max(1, parseInt(
                        maxDevices.getText().toString(), 1
                    ));
                    JSONObject licenseBody = new JSONObject();
                    if (!expiryValue.isEmpty()) {
                        licenseBody.put("expiry_date", expiryValue);
                    }
                    licenseBody.put("max_devices", devices);
                    api("POST", "/api/licenses", licenseBody, (ok, result) -> {
                        if (!ok || result.data == null) {
                            toast("License create failed: " + result.message);
                            return;
                        }
                        try {
                            JSONObject assign = new JSONObject();
                            assign.put("license_id", result.data.optLong("id"));
                            if (!expiryValue.isEmpty()) {
                                assign.put("expiry_date", expiryValue);
                            }
                            assign.put("max_devices", devices);
                            api("POST", "/api/admins/" + adminId + "/license",
                                assign, (ok2, res2) -> {
                                    toast(ok2
                                        ? "License assigned to business"
                                        : "Assign failed: " + res2.message);
                                    loadFromServer();
                                });
                        } catch (Exception e) {
                            toast("Error: " + e.getMessage());
                        }
                    });
                } catch (Exception e) {
                    toast("Error: " + e.getMessage());
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void removeLicense(final long adminId) {
        api("DELETE", "/api/admins/" + adminId + "/license", null,
            (ok, result) -> {
                toast(ok ? "License removed" : "Failed: " + result.message);
                loadFromServer();
            });
    }

    // =====================================================
    // BUSINESS MANAGEMENT
    // =====================================================

    private void showBusinessOptions(final JSONObject business) {
        final long businessId = business.optLong("id", 0);
        if (businessId <= 0) {
            return;
        }
        String[] options = {
            "Edit business profile",
            "Activate business",
            "Suspend business",
            "Deactivate business"
        };
        new AlertDialog.Builder(this)
            .setTitle(business.optString("name") + " - "
                + business.optString("status"))
            .setItems(options, (dialog, which) -> {
                switch (which) {
                    case 0:
                        editBusinessById(
                            businessId,
                            business.optString("name", ""),
                            business.optString("status", "ACTIVE"),
                            business
                        );
                        break;
                    case 1: setBusinessStatus(businessId, "ACTIVE"); break;
                    case 2: setBusinessStatus(businessId, "SUSPENDED"); break;
                    case 3: setBusinessStatus(businessId, "DEACTIVATED"); break;
                    default: break;
                }
            })
            .show();
    }

    private void editBusinessById(
        final long businessId,
        String currentName,
        String currentStatus,
        final JSONObject existing
    ) {
        if (businessId <= 0) {
            return;
        }
        LinearLayout form = dialogForm();
        final EditText name = field(form, "Business name *",
            InputType.TYPE_CLASS_TEXT, currentName);
        final EditText address = field(form, "Address",
            InputType.TYPE_CLASS_TEXT,
            existing == null ? "" : existing.optString("address", ""));
        final EditText city = field(form, "City",
            InputType.TYPE_CLASS_TEXT,
            existing == null ? "" : existing.optString("city", ""));
        final EditText phone = field(form, "Phone",
            InputType.TYPE_CLASS_PHONE,
            existing == null ? "" : existing.optString("phone", ""));

        new AlertDialog.Builder(this)
            .setTitle("EDIT BUSINESS")
            .setView(scrollWrap(form))
            .setPositiveButton("SAVE", (dialog, which) -> {
                try {
                    JSONObject body = new JSONObject();
                    body.put("name", name.getText().toString().trim());
                    body.put("address", address.getText().toString().trim());
                    body.put("city", city.getText().toString().trim());
                    body.put("phone", phone.getText().toString().trim());
                    api("PATCH", "/api/superadmin/businesses/" + businessId,
                        body, (ok, result) -> {
                            toast(ok ? "Business updated"
                                : "Update failed: " + result.message);
                            loadFromServer();
                        });
                } catch (Exception e) {
                    toast("Error: " + e.getMessage());
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void setBusinessStatus(
        final long businessId,
        final String status
    ) {
        if (businessId <= 0) {
            toast("Business not found");
            return;
        }
        try {
            JSONObject body = new JSONObject();
            body.put("status", status);
            api("POST", "/api/superadmin/businesses/" + businessId + "/status",
                body, (ok, result) -> {
                    toast(ok ? "Business " + status
                        : "Failed: " + result.message);
                    loadFromServer();
                });
        } catch (Exception e) {
            toast("Error: " + e.getMessage());
        }
    }

    private int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
