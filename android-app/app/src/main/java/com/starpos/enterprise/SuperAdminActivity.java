package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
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

import java.util.List;

/**
 * Super Admin dashboard: full platform control.
 * Only reachable with a SUPER_ADMIN session.
 */
public class SuperAdminActivity extends Activity {

    // Dark navy professional admin theme
    private static final int COLOR_BG = Color.rgb(11, 31, 58);
    private static final int COLOR_CARD = Color.rgb(18, 43, 74);
    private static final int COLOR_TITLE = Color.WHITE;
    private static final int COLOR_MUTED = Color.rgb(148, 163, 184);
    private static final int COLOR_NAV = Color.rgb(37, 99, 235);
    private static final int COLOR_TEXT = Color.rgb(226, 232, 240);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private SessionManager.Session session;
    private LinearLayout root;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);
        session = auth.getCurrentSession(db());

        if (session == null
            || !SessionManager.PRINCIPAL_SUPER_ADMIN
            .equals(session.principalType)) {
            Toast.makeText(
                this, "Super Admin login required", Toast.LENGTH_LONG
            ).show();
            startActivity(new Intent(this, PlatformLoginActivity.class));
            finish();
            return;
        }

        ScrollView scroll = new ScrollView(this);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(30));
        root.setBackgroundColor(COLOR_BG);
        scroll.addView(root);
        setContentView(scroll);

        render();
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
    // RENDER
    // =====================================================

    private void render() {
        root.removeAllViews();

        PlatformRepository.SuperAdminRow superAdmin =
            PlatformRepository.getSuperAdmin(db());

        TextView title = new TextView(this);
        title.setText("STAR POS SUPER ADMIN");
        title.setTextSize(26);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(
            "Owner: " + (superAdmin == null
                ? "-" : superAdmin.username) +
            "\nFull control of all Admins, businesses, branches, " +
            "employees, licenses and devices."
        );
        subtitle.setTextSize(12);
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, dp(4), 0, dp(12));
        root.addView(subtitle);

        PlatformRepository.DashboardCounts counts =
            PlatformRepository.getDashboardCounts(db());

        statCard("Total Businesses", String.valueOf(counts.totalBusinesses));
        statCard("Total Admins", counts.totalAdmins +
            "  (active " + counts.activeAdmins + ")");
        statCard("Total Employees", String.valueOf(counts.totalUsers));
        statCard("Active Licenses", String.valueOf(counts.activeLicenses));
        statCard("Expired Licenses", String.valueOf(counts.expiredLicenses));
        statCard("Registered Devices",
            String.valueOf(counts.totalApplications));
        statCard("Suspended Accounts",
            String.valueOf(counts.suspendedAdmins));

        navButton("MANAGE BUSINESS ADMINS", v ->
            startActivity(new Intent(this, AdminManagementActivity.class)));

        navButton("LICENSES & DEVICES", v ->
            startActivity(new Intent(this, LicenseActivity.class)));

        navButton("PLATFORM REPORTS", v -> showPlatformReport());

        navButton("ACTIVITY LOGS", v -> showActivityLogs());

        navButton("GLOBAL SETTINGS", v -> showGlobalSettings());

        navButton("CHANGE MY PASSWORD", v -> showChangePassword());

        navButton("LOGOUT", v -> {
            auth.logout(db());
            startActivity(new Intent(this, PlatformLoginActivity.class));
            finish();
        });

        root.addView(sectionTitle("RECENT ACTIVITY LOGS"));

        List<PlatformRepository.ActivityRow> activities =
            PlatformRepository.getActivities(db(), 0, 15);

        if (activities.isEmpty()) {
            root.addView(mutedText("No activity yet."));
        } else {
            for (PlatformRepository.ActivityRow a : activities) {
                String text = a.action + "  |  " + a.actorType +
                    "\n" + (a.businessName == null || a.businessName.isEmpty()
                        ? "" : a.businessName + "  |  ") +
                    a.createdAt +
                    (a.details == null || a.details.isEmpty()
                        ? "" : "\n" + a.details);
                root.addView(card(text, COLOR_TEXT));
            }
        }
    }

    private void statCard(String label, String value) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackgroundColor(COLOR_CARD);
        card.setPadding(dp(14), dp(10), dp(14), dp(10));

        TextView name = new TextView(this);
        name.setText(label);
        name.setTextSize(13);
        name.setTextColor(COLOR_MUTED);
        name.setLayoutParams(new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
        ));

        TextView amount = new TextView(this);
        amount.setText(value);
        amount.setTextSize(15);
        amount.setTypeface(null, Typeface.BOLD);
        amount.setTextColor(COLOR_TITLE);

        card.addView(name);
        card.addView(amount);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, dp(4), 0, dp(4));
        root.addView(card, lp);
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

    private TextView sectionTitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(17);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(COLOR_TITLE);
        t.setPadding(0, dp(14), 0, dp(8));
        return t;
    }

    private TextView mutedText(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(COLOR_MUTED);
        t.setPadding(dp(4), dp(4), dp(4), dp(8));
        return t;
    }

    private TextView card(String text, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(color);
        t.setBackgroundColor(COLOR_CARD);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, 0, 0, dp(6));
        t.setLayoutParams(lp);
        return t;
    }

    // =====================================================
    // PLATFORM REPORT
    // =====================================================

    private void showPlatformReport() {
        PlatformRepository.DashboardCounts counts =
            PlatformRepository.getDashboardCounts(db());
        List<PlatformRepository.BusinessRow> businesses =
            PlatformRepository.getBusinesses(db());

        StringBuilder sb = new StringBuilder();
        sb.append("Admins: ").append(counts.totalAdmins)
            .append(" (active ").append(counts.activeAdmins)
            .append(", suspended ").append(counts.suspendedAdmins)
            .append(")\n");
        sb.append("Employees: ").append(counts.totalUsers).append("\n");
        sb.append("Businesses: ").append(counts.totalBusinesses)
            .append("  |  Branches: ").append(counts.totalBranches)
            .append("\n");
        sb.append("Applications (devices): ")
            .append(counts.totalApplications).append("\n");
        sb.append("Active licenses: ").append(counts.activeLicenses)
            .append("  |  Expired: ").append(counts.expiredLicenses)
            .append("\n\nBUSINESSES\n");

        for (PlatformRepository.BusinessRow b : businesses) {
            sb.append(b.code).append(" - ").append(b.name)
                .append("  (").append(b.status).append(")\n")
                .append("   Branches: ").append(b.branchCount)
                .append("  |  Employees: ").append(b.employeeCount)
                .append("\n");
        }

        new AlertDialog.Builder(this)
            .setTitle("PLATFORM REPORT")
            .setMessage(sb.toString())
            .setPositiveButton("CLOSE", null)
            .show();
    }

    private void showActivityLogs() {
        List<PlatformRepository.ActivityRow> rows =
            PlatformRepository.getActivities(db(), 0, 100);

        if (rows.isEmpty()) {
            new AlertDialog.Builder(this)
                .setTitle("ACTIVITY LOGS")
                .setMessage("No activity recorded yet.")
                .setPositiveButton("CLOSE", null)
                .show();
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (PlatformRepository.ActivityRow a : rows) {
            sb.append(a.createdAt).append("  |  ").append(a.action)
                .append("\n").append(a.actorType);
            if (a.businessName != null && !a.businessName.isEmpty()) {
                sb.append("  |  ").append(a.businessName);
            }
            if (a.details != null && !a.details.isEmpty()) {
                sb.append("\n").append(a.details);
            }
            sb.append("\n\n");
        }

        new AlertDialog.Builder(this)
            .setTitle("ACTIVITY LOGS")
            .setMessage(sb.toString())
            .setPositiveButton("CLOSE", null)
            .show();
    }

    // =====================================================
    // GLOBAL SETTINGS
    // =====================================================

    private void showGlobalSettings() {
        final boolean enforcement =
            LicenseManager.isEnforcementEnabled(db());

        new AlertDialog.Builder(this)
            .setTitle("GLOBAL SETTINGS")
            .setMultiChoiceItems(
                new String[]{
                    "Enforce license for Admin login " +
                    "(unlicensed Admins cannot sign in)"
                },
                new boolean[]{enforcement},
                (dialog, which, checked) -> {
                    LicenseManager.setEnforcementEnabled(db(), checked);
                    toast(checked
                        ? "License enforcement enabled"
                        : "License enforcement disabled");
                }
            )
            .setPositiveButton("CLOSE", null)
            .show();
    }

    private void showChangePassword() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));

        final EditText oldPassword = new EditText(this);
        oldPassword.setHint("Current password");
        oldPassword.setInputType(
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );
        form.addView(oldPassword);

        final EditText newPassword = new EditText(this);
        newPassword.setHint("New password (min 6)");
        newPassword.setInputType(
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );
        form.addView(newPassword);

        final EditText confirm = new EditText(this);
        confirm.setHint("Confirm new password");
        confirm.setInputType(
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );
        form.addView(confirm);

        new AlertDialog.Builder(this)
            .setTitle("CHANGE SUPER ADMIN PASSWORD")
            .setView(form)
            .setPositiveButton("CHANGE", (dialog, which) -> {
                String newValue = newPassword.getText().toString();
                if (!newValue.equals(confirm.getText().toString())) {
                    toast("Passwords do not match");
                    return;
                }
                if (newValue.length() < 6) {
                    toast("Password must be at least 6 characters");
                    return;
                }
                boolean changed = PlatformRepository
                    .changeSuperAdminPassword(
                        db(), oldPassword.getText().toString(), newValue
                    );
                toast(changed
                    ? "Password changed. Please login again."
                    : "Current password is incorrect");

                if (changed) {
                    startActivity(new Intent(
                        this, PlatformLoginActivity.class
                    ));
                    finish();
                }
            })
            .setNegativeButton("CANCEL", null)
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
