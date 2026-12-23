package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Super Admin: create and control Admin accounts. */
public class AdminManagementActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_NAV = Color.rgb(20, 65, 110);
    private static final int COLOR_TEXT = Color.rgb(31, 41, 55);
    private static final int COLOR_DANGER = Color.rgb(198, 40, 40);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private SessionManager.Session session;

    private EditText searchInput;
    private LinearLayout listContainer;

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
        title.setText("ADMIN MANAGEMENT");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        root.addView(title);

        searchInput = new EditText(this);
        searchInput.setHint("Search admins by username or business");
        searchInput.setSingleLine(true);
        root.addView(searchInput);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(
                CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(
                CharSequence s, int start, int before, int count) {
                reload();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        Button add = new Button(this);
        add.setText("+ CREATE ADMIN ACCOUNT");
        add.setAllCaps(false);
        add.setTypeface(null, Typeface.BOLD);
        add.setTextColor(Color.WHITE);
        add.setBackgroundColor(COLOR_NAV);
        add.setOnClickListener(v -> showCreateAdminDialog());
        root.addView(add);

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(0, dp(10), 0, 0);
        root.addView(listContainer);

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

    // =====================================================
    // LIST
    // =====================================================

    private void reload() {
        listContainer.removeAllViews();

        List<PlatformRepository.AdminRow> admins =
            PlatformRepository.getAdmins(
                db(), searchInput.getText().toString()
            );

        if (admins.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No Admin accounts yet.");
            empty.setTextColor(COLOR_MUTED);
            empty.setPadding(dp(4), dp(10), dp(4), dp(10));
            listContainer.addView(empty);
            return;
        }

        for (final PlatformRepository.AdminRow admin : admins) {
            StringBuilder sb = new StringBuilder();
            sb.append(admin.username);
            if (admin.displayName != null && !admin.displayName.isEmpty()) {
                sb.append("  (").append(admin.displayName).append(")");
            }
            sb.append("\nBusiness: ")
                .append(admin.businessName == null || admin.businessName.isEmpty()
                    ? "-" : admin.businessName);
            sb.append("\nStatus: ").append(admin.status);
            sb.append("   |   License: ")
                .append(admin.licenseKey == null || admin.licenseKey.isEmpty()
                    ? "none" : admin.licenseKey);
            if (admin.expiryDate != null && !admin.expiryDate.isEmpty()) {
                sb.append("\nExpiry: ").append(admin.expiryDate);
            }
            sb.append("\nTap to manage");

            TextView row = new TextView(this);
            row.setText(sb.toString());
            row.setTextSize(14);
            row.setTextColor("ACTIVE".equals(admin.status)
                ? COLOR_TEXT : COLOR_DANGER);
            row.setBackgroundColor(Color.WHITE);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.setMargins(0, 0, 0, dp(8));
            row.setLayoutParams(lp);

            row.setOnClickListener(v -> showAdminOptions(admin));
            listContainer.addView(row);
        }
    }

    // =====================================================
    // CREATE ADMIN
    // =====================================================

    private void showCreateAdminDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));

        final EditText username = field(form, "Admin username *",
            InputType.TYPE_CLASS_TEXT);
        final EditText displayName = field(form, "Display name",
            InputType.TYPE_CLASS_TEXT);
        final EditText email = field(form, "Email",
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        final EditText phone = field(form, "Phone",
            InputType.TYPE_CLASS_PHONE);
        final EditText password = field(form, "Password (min 6) *",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText businessName = field(form, "Business name *",
            InputType.TYPE_CLASS_TEXT);
        final EditText businessAddress = field(form, "Business address",
            InputType.TYPE_CLASS_TEXT);
        final EditText businessCity = field(form, "City",
            InputType.TYPE_CLASS_TEXT);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);

        new AlertDialog.Builder(this)
            .setTitle("CREATE ADMIN")
            .setView(scroll)
            .setPositiveButton("CREATE", (dialog, which) -> {
                String u = username.getText().toString().trim();

                if (u.isEmpty()) {
                    toast("Enter username");
                    return;
                }

                long id = PlatformRepository.createAdmin(
                    db(), u,
                    displayName.getText().toString().trim(),
                    email.getText().toString().trim(),
                    phone.getText().toString().trim(),
                    password.getText().toString(),
                    businessName.getText().toString().trim(),
                    businessAddress.getText().toString().trim(),
                    businessCity.getText().toString().trim()
                );

                if (id > 0) {
                    toast("Admin created with business and default roles");
                    reload();
                } else {
                    toast("Could not create Admin (check username, password, business)");
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private EditText field(LinearLayout form, String hint, int type) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setInputType(type);
        form.addView(input);
        return input;
    }

    // =====================================================
    // MANAGE ADMIN
    // =====================================================

    private void showAdminOptions(final PlatformRepository.AdminRow admin) {
        String[] options = {
            "Edit details",
            "Reset password",
            "Permissions",
            "Assign license",
            "Set expiry date",
            "Activate",
            "Suspend",
            "Deactivate",
            "View activity"
        };

        new AlertDialog.Builder(this)
            .setTitle(admin.username + " - " + admin.status)
            .setItems(options, (dialog, which) -> {
                switch (which) {
                    case 0: editAdmin(admin); break;
                    case 1: resetPassword(admin); break;
                    case 2: managePermissions(admin); break;
                    case 3: assignLicense(admin); break;
                    case 4: setExpiry(admin); break;
                    case 5: setStatus(admin, PlatformRepository.ACTIVE); break;
                    case 6: setStatus(admin, PlatformRepository.SUSPENDED); break;
                    case 7: setStatus(admin, PlatformRepository.DEACTIVATED); break;
                    case 8: viewActivity(admin); break;
                    default: break;
                }
            })
            .show();
    }

    private void editAdmin(final PlatformRepository.AdminRow admin) {
        LinearLayout form = dialogForm();
        final EditText displayName = field(form, "Display name",
            InputType.TYPE_CLASS_TEXT);
        displayName.setText(admin.displayName);
        final EditText email = field(form, "Email",
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setText(admin.email);
        final EditText phone = field(form, "Phone",
            InputType.TYPE_CLASS_PHONE);
        phone.setText(admin.phone);

        new AlertDialog.Builder(this)
            .setTitle("EDIT ADMIN")
            .setView(form)
            .setPositiveButton("SAVE", (dialog, which) -> {
                boolean ok = PlatformRepository.updateAdmin(
                    db(), admin.id,
                    displayName.getText().toString().trim(),
                    email.getText().toString().trim(),
                    phone.getText().toString().trim()
                );
                toast(ok ? "Admin updated" : "Update failed");
                reload();
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void resetPassword(final PlatformRepository.AdminRow admin) {
        LinearLayout form = dialogForm();
        final EditText password = field(form, "New password (min 6)",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText confirm = field(form, "Confirm password",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        new AlertDialog.Builder(this)
            .setTitle("RESET PASSWORD - " + admin.username)
            .setView(form)
            .setPositiveButton("RESET", (dialog, which) -> {
                String p = password.getText().toString();
                if (!p.equals(confirm.getText().toString())) {
                    toast("Passwords do not match");
                    return;
                }
                boolean ok = PlatformRepository.resetAdminPassword(
                    db(), admin.id, p
                );
                toast(ok
                    ? "Password reset. Admin sessions revoked."
                    : "Password reset failed");
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void managePermissions(final PlatformRepository.AdminRow admin) {
        final List<String> codes = PlatformRepository
            .getAllPermissionCodes(db());

        final Set<String> current = new HashSet<>();
        if (admin.permissions == null || admin.permissions.trim().isEmpty()) {
            current.addAll(codes);
        } else {
            for (String code : admin.permissions.split(",")) {
                current.add(code.trim());
            }
        }

        boolean[] checked = new boolean[codes.size()];
        for (int i = 0; i < codes.size(); i++) {
            checked[i] = current.contains(codes.get(i));
        }

        new AlertDialog.Builder(this)
            .setTitle("ADMIN PERMISSIONS")
            .setMultiChoiceItems(
                codes.toArray(new String[0]),
                checked,
                (dialog, which, isChecked) -> {
                    if (isChecked) {
                        current.add(codes.get(which));
                    } else {
                        current.remove(codes.get(which));
                    }
                }
            )
            .setPositiveButton("SAVE", (dialog, which) -> {
                boolean full = current.size() == codes.size();
                boolean ok = PlatformRepository.setAdminPermissions(
                    db(), admin.id, full ? null : current
                );
                toast(ok
                    ? (full ? "Admin has full access" : "Permissions saved")
                    : "Permission update failed");
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void assignLicense(final PlatformRepository.AdminRow admin) {
        List<LicenseManager.LicenseRow> licenses =
            LicenseManager.getLicenses(db());

        final List<LicenseManager.LicenseRow> available = new ArrayList<>();
        final List<String> labels = new ArrayList<>();

        for (LicenseManager.LicenseRow license : licenses) {
            if (license.adminId == 0 || license.adminId == admin.id) {
                available.add(license);
                labels.add(
                    license.key + "  [" + license.status + "]  "
                    + (license.expiryDate == null ? "" : license.expiryDate)
                );
            }
        }

        LinearLayout form = dialogForm();
        final EditText expiry = field(form, "Expiry date (yyyy-MM-dd)",
            InputType.TYPE_CLASS_TEXT);
        if (admin.expiryDate != null) {
            expiry.setText(admin.expiryDate);
        }

        if (available.isEmpty()) {
            form.addView(noteText(
                "No unassigned license. Generate one in LICENSES & DEVICES."
            ));
        }

        final Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
            this, android.R.layout.simple_spinner_item, labels
        );
        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        );
        spinner.setAdapter(adapter);
        form.addView(spinner);

        new AlertDialog.Builder(this)
            .setTitle("ASSIGN LICENSE")
            .setView(form)
            .setPositiveButton("ASSIGN", (dialog, which) -> {
                if (available.isEmpty()) {
                    toast("No license available");
                    return;
                }
                LicenseManager.LicenseRow chosen = available.get(
                    spinner.getSelectedItemPosition()
                );
                boolean ok = LicenseManager.assignLicense(
                    db(), chosen.id, admin.id, admin.businessId,
                    expiry.getText().toString().trim()
                );
                toast(ok ? "License assigned" : "Assignment failed");
                reload();
            })
            .setNegativeButton("CANCEL", null)
            .setNeutralButton("REMOVE LICENSE", (dialog, which) -> {
                boolean ok = LicenseManager.unassignLicense(db(), admin.id);
                toast(ok ? "License removed" : "Remove failed");
                reload();
            })
            .show();
    }

    private void setExpiry(final PlatformRepository.AdminRow admin) {
        LinearLayout form = dialogForm();
        final EditText expiry = field(form, "Expiry date (yyyy-MM-dd)",
            InputType.TYPE_CLASS_TEXT);
        if (admin.expiryDate != null) {
            expiry.setText(admin.expiryDate);
        }

        new AlertDialog.Builder(this)
            .setTitle("SET EXPIRY DATE")
            .setView(form)
            .setPositiveButton("SAVE", (dialog, which) -> {
                String value = expiry.getText().toString().trim();
                db().execSQL(
                    "UPDATE admins SET expiry_date = ?, updated_at = ? " +
                    "WHERE id = ?",
                    new Object[]{
                        value.isEmpty() ? null : value,
                        ActivityLogger.now(),
                        admin.id
                    }
                );
                if (admin.licenseId > 0 && !value.isEmpty()) {
                    db().execSQL(
                        "UPDATE licenses SET expiry_date = ? WHERE id = ?",
                        new Object[]{value, admin.licenseId}
                    );
                }
                toast("Expiry date saved");
                reload();
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void setStatus(
        final PlatformRepository.AdminRow admin,
        final String status
    ) {
        new AlertDialog.Builder(this)
            .setTitle(status + " ADMIN?")
            .setMessage(admin.username + " will be " + status.toLowerCase()
                + " and all sessions revoked.")
            .setPositiveButton("YES", (dialog, which) -> {
                boolean ok = PlatformRepository.setAdminStatus(
                    db(), admin.id, status
                );
                toast(ok ? "Admin " + status : "Update failed");
                reload();
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void viewActivity(final PlatformRepository.AdminRow admin) {
        List<PlatformRepository.ActivityRow> rows =
            PlatformRepository.getActivities(db(), admin.businessId, 50);

        StringBuilder sb = new StringBuilder();
        for (PlatformRepository.ActivityRow row : rows) {
            sb.append(row.createdAt).append("  ").append(row.action);
            if (row.details != null && !row.details.isEmpty()) {
                sb.append("\n   ").append(row.details);
            }
            sb.append("\n");
        }

        new AlertDialog.Builder(this)
            .setTitle("ACTIVITY - " + admin.username)
            .setMessage(rows.isEmpty()
                ? "No activity for this business yet."
                : sb.toString())
            .setPositiveButton("CLOSE", null)
            .show();
    }

    private LinearLayout dialogForm() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        return form;
    }

    private TextView noteText(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(COLOR_MUTED);
        t.setPadding(dp(4), dp(2), dp(4), dp(8));
        return t;
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
