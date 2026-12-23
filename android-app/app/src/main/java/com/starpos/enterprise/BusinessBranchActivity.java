package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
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

import java.util.List;

/**
 * Admin: branches of the Admin's own business.
 * Reuses the existing branches table (no duplicate table) and always
 * filters by the session business id.
 */
public class BusinessBranchActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_NAV = Color.rgb(20, 65, 110);
    private static final int COLOR_TEXT = Color.rgb(31, 41, 55);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private SessionManager.Session session;
    private long businessId;
    private LinearLayout listContainer;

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
        businessId = session.businessId;

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(30));
        root.setBackgroundColor(Color.rgb(242, 245, 250));
        scroll.addView(root);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("BUSINESS BRANCHES");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText(
            "Branches of your business only. Warehouses are managed in " +
            "the Branch & Warehouse screen."
        );
        hint.setTextSize(12);
        hint.setTextColor(COLOR_MUTED);
        hint.setPadding(0, dp(4), 0, dp(8));
        root.addView(hint);

        Button add = new Button(this);
        add.setText("+ ADD BRANCH");
        add.setAllCaps(false);
        add.setTypeface(null, Typeface.BOLD);
        add.setTextColor(Color.WHITE);
        add.setBackgroundColor(COLOR_NAV);
        add.setOnClickListener(v -> showDialog(null));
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

    private void reload() {
        listContainer.removeAllViews();

        List<PlatformRepository.BranchRow> branches =
            PlatformRepository.getBranches(db(), businessId);

        if (branches.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No branches yet.");
            empty.setTextColor(COLOR_MUTED);
            listContainer.addView(empty);
            return;
        }

        for (final PlatformRepository.BranchRow branch : branches) {
            String text =
                branch.code + " - " + branch.name + "\n" +
                "Manager: " + safe(branch.manager) +
                "   |   Phone: " + safe(branch.phone) + "\n" +
                "Address: " + safe(branch.address) + "\n" +
                "Warehouses: " + branch.warehouseCount +
                "   |   Employees: " + branch.employeeCount +
                "\nTap to manage";

            TextView row = new TextView(this);
            row.setText(text);
            row.setTextSize(14);
            row.setTextColor(COLOR_TEXT);
            row.setBackgroundColor(Color.WHITE);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.setMargins(0, 0, 0, dp(8));
            row.setLayoutParams(lp);

            row.setOnClickListener(v -> showOptions(branch));
            listContainer.addView(row);
        }
    }

    private String safe(String value) {
        return value == null || value.trim().isEmpty() ? "-" : value;
    }

    private void showOptions(final PlatformRepository.BranchRow branch) {
        new AlertDialog.Builder(this)
            .setTitle(branch.code)
            .setItems(new String[]{"Edit branch", "Delete branch"},
                (dialog, which) -> {
                    if (which == 0) {
                        showDialog(branch);
                    } else {
                        confirmDelete(branch);
                    }
                })
            .show();
    }

    private void confirmDelete(final PlatformRepository.BranchRow branch) {
        new AlertDialog.Builder(this)
            .setTitle("DELETE BRANCH?")
            .setMessage(branch.name)
            .setPositiveButton("DELETE", (dialog, which) -> {
                String error = PlatformRepository.deleteBranch(
                    db(), businessId, branch.id
                );
                toast(error == null ? "Branch deleted" : error);
                reload();
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void showDialog(final PlatformRepository.BranchRow existing) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));

        final EditText name = field(form, "Branch name *",
            InputType.TYPE_CLASS_TEXT);
        final EditText address = field(form, "Address",
            InputType.TYPE_CLASS_TEXT);
        final EditText phone = field(form, "Phone",
            InputType.TYPE_CLASS_PHONE);
        final EditText manager = field(form, "Manager name",
            InputType.TYPE_CLASS_TEXT);

        if (existing != null) {
            name.setText(existing.name);
            address.setText(existing.address);
            phone.setText(existing.phone);
            manager.setText(existing.manager);
        }

        new AlertDialog.Builder(this)
            .setTitle(existing == null ? "ADD BRANCH" : "EDIT BRANCH")
            .setView(form)
            .setPositiveButton("SAVE", (dialog, which) -> {
                String value = name.getText().toString().trim();
                if (value.isEmpty()) {
                    toast("Enter branch name");
                    return;
                }

                boolean ok;
                if (existing == null) {
                    ok = PlatformRepository.addBranch(
                        db(), businessId, value,
                        address.getText().toString().trim(),
                        phone.getText().toString().trim(),
                        manager.getText().toString().trim()
                    ) > 0;
                } else {
                    ok = PlatformRepository.updateBranch(
                        db(), businessId, existing.id, value,
                        address.getText().toString().trim(),
                        phone.getText().toString().trim(),
                        manager.getText().toString().trim()
                    );
                }

                toast(ok ? "Branch saved" : "Could not save branch");
                reload();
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

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
