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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Admin: roles and permissions of the Admin's own business. */
public class RoleActivity extends Activity {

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
        title.setText("ROLES & PERMISSIONS");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText(
            "Default roles: Manager, Cashier, Accountant, " +
            "Inventory Manager, Salesperson, Custom Role."
        );
        hint.setTextSize(12);
        hint.setTextColor(COLOR_MUTED);
        hint.setPadding(0, dp(4), 0, dp(8));
        root.addView(hint);

        Button add = new Button(this);
        add.setText("+ CREATE CUSTOM ROLE");
        add.setAllCaps(false);
        add.setTypeface(null, Typeface.BOLD);
        add.setTextColor(Color.WHITE);
        add.setBackgroundColor(COLOR_NAV);
        add.setOnClickListener(v -> showCreateRoleDialog());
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

        List<PlatformRepository.RoleRow> roles =
            PlatformRepository.getRoles(db(), businessId);

        if (roles.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No roles found.");
            empty.setTextColor(COLOR_MUTED);
            listContainer.addView(empty);
            return;
        }

        for (final PlatformRepository.RoleRow role : roles) {
            String text =
                role.name + (role.system ? "  (default)" : "  (custom)") + "\n" +
                "Employees: " + role.userCount +
                "   |   Permissions: " + role.permissionCount + "\n" +
                (role.description == null ? "" : role.description + "\n") +
                "Tap to edit permissions";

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

            row.setOnClickListener(v -> showRoleOptions(role));
            listContainer.addView(row);
        }
    }

    private void showCreateRoleDialog() {
        LinearLayout form = dialogForm();
        final EditText name = field(form, "Role name");
        final EditText description = field(form, "Description");

        new AlertDialog.Builder(this)
            .setTitle("CREATE CUSTOM ROLE")
            .setView(form)
            .setPositiveButton("CREATE", (dialog, which) -> {
                long id = PlatformRepository.createCustomRole(
                    db(), businessId,
                    name.getText().toString(),
                    description.getText().toString().trim()
                );
                toast(id > 0
                    ? "Role created. Tap it to set permissions."
                    : "Could not create role (name required / duplicate)");
                reload();
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void showRoleOptions(final PlatformRepository.RoleRow role) {
        List<String> options = new ArrayList<>();
        options.add("Edit permissions");
        if (!role.system) {
            options.add("Delete role");
        }

        new AlertDialog.Builder(this)
            .setTitle(role.name)
            .setItems(options.toArray(new String[0]), (dialog, which) -> {
                if (which == 0) {
                    editPermissions(role);
                } else {
                    deleteRole(role);
                }
            })
            .show();
    }

    private void editPermissions(final PlatformRepository.RoleRow role) {
        final List<String> codes =
            PlatformRepository.getAllPermissionCodes(db());
        Set<String> current = new HashSet<>(
            PlatformRepository.getRolePermissionCodes(db(), role.id)
        );

        boolean[] checked = new boolean[codes.size()];
        for (int i = 0; i < codes.size(); i++) {
            checked[i] = current.contains(codes.get(i));
        }

        final Set<String> selected = new HashSet<>(current);

        new AlertDialog.Builder(this)
            .setTitle("PERMISSIONS - " + role.name)
            .setMultiChoiceItems(
                codes.toArray(new String[0]),
                checked,
                (dialog, which, isChecked) -> {
                    if (isChecked) {
                        selected.add(codes.get(which));
                    } else {
                        selected.remove(codes.get(which));
                    }
                }
            )
            .setPositiveButton("SAVE", (dialog, which) -> {
                boolean ok = PlatformRepository.setRolePermissions(
                    db(), businessId, role.id, selected
                );
                toast(ok ? "Permissions saved" : "Save failed");
                reload();
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void deleteRole(final PlatformRepository.RoleRow role) {
        String error = PlatformRepository.deleteRole(
            db(), businessId, role.id
        );
        toast(error == null ? "Role deleted" : error);
        reload();
    }

    private LinearLayout dialogForm() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        return form;
    }

    private EditText field(LinearLayout form, String hint) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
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
