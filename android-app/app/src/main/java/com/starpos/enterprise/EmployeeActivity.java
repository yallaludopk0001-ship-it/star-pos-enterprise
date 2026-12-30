package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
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

/** Admin: manage employees of the Admin's own business. */
public class EmployeeActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_NAV = Color.rgb(20, 65, 110);
    private static final int COLOR_TEXT = Color.rgb(31, 41, 55);
    private static final int COLOR_DANGER = Color.rgb(198, 40, 40);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private SessionManager.Session session;
    private long businessId;

    private EditText searchInput;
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
        title.setText("EMPLOYEES");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("Employees of your business only.");
        hint.setTextSize(12);
        hint.setTextColor(COLOR_MUTED);
        root.addView(hint);

        searchInput = new EditText(this);
        searchInput.setHint("Search employees");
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
        add.setText("+ ADD EMPLOYEE");
        add.setAllCaps(false);
        add.setTypeface(null, Typeface.BOLD);
        add.setTextColor(Color.WHITE);
        add.setBackgroundColor(COLOR_NAV);
        add.setOnClickListener(v -> checkEmployeeCreationPermission());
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

        List<PlatformRepository.EmployeeRow> employees =
            PlatformRepository.getEmployees(
                db(), businessId, searchInput.getText().toString()
            );

        if (employees.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No employees yet.");
            empty.setTextColor(COLOR_MUTED);
            empty.setPadding(dp(4), dp(10), dp(4), dp(10));
            listContainer.addView(empty);
            return;
        }

        for (final PlatformRepository.EmployeeRow employee : employees) {
            String text =
                employee.username + "  (" + safe(employee.displayName) + ")\n" +
                "Branch: " + safe(employee.branchName) +
                "   |   Status: " + employee.status + "\n" +
                "Roles: " + safe(employee.roleNames) +
                "\nTap to manage";

            TextView row = new TextView(this);
            row.setText(text);
            row.setTextSize(14);
            row.setTextColor("ACTIVE".equals(employee.status)
                ? COLOR_TEXT : COLOR_DANGER);
            row.setBackgroundColor(Color.WHITE);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            );
            lp.setMargins(0, 0, 0, dp(8));
            row.setLayoutParams(lp);
            row.setOnClickListener(v -> showOptions(employee));
            listContainer.addView(row);
        }
    }

    private String safe(String value) {
        return value == null || value.trim().isEmpty() ? "-" : value;
    }

    private Spinner branchSpinner(LinearLayout form, long selectedBranchId) {
        List<PlatformRepository.BranchRow> branches =
            PlatformRepository.getBranches(db(), businessId);

        List<String> labels = new ArrayList<>();
        labels.add("No branch");

        int selected = 0;
        for (int i = 0; i < branches.size(); i++) {
            labels.add(branches.get(i).name);
            if (branches.get(i).id == selectedBranchId) {
                selected = i + 1;
            }
        }

        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
            this, android.R.layout.simple_spinner_item, labels
        );
        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        );
        spinner.setAdapter(adapter);
        spinner.setSelection(selected);
        spinner.setTag(branches);
        form.addView(spinner);
        return spinner;
    }

    private long selectedBranchId(Spinner spinner) {
        int position = spinner.getSelectedItemPosition();
        if (position <= 0) {
            return 0;
        }
        @SuppressWarnings("unchecked")
        List<PlatformRepository.BranchRow> branches =
            (List<PlatformRepository.BranchRow>) spinner.getTag();
        return branches.get(position - 1).id;
    }

    // =====================================================
    // CREATE
    // =====================================================

    /** Fail closed: the Admin must obtain the current Super Admin setting from the server. */
    private void checkEmployeeCreationPermission() {
        toast("Checking Super Admin Secret Settings...");
        new Thread(() -> {
            String url = SyncManager.getServerUrl(db());
            String token = SyncManager.getToken(this);
            PlatformApiClient.Result result = new PlatformApiClient(this).api(
                "GET", url, "/api/business/employee-creation", null, token);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!result.success || result.data == null) {
                    toast("Cannot verify Secret Settings. Connect to server; employee creation is blocked.");
                    return;
                }
                if (!result.data.optBoolean("unlocked", false)) {
                    toast("Employee ID creation is locked by Super Admin.");
                    return;
                }
                showCreateDialog();
            });
        }).start();
    }

    private void showCreateDialog() {
        LinearLayout form = dialogForm();

        branchSpinner(form, 0);

        final EditText username = field(form, "Username *",
            InputType.TYPE_CLASS_TEXT);
        final EditText displayName = field(form, "Display name",
            InputType.TYPE_CLASS_TEXT);
        final EditText phone = field(form, "Phone",
            InputType.TYPE_CLASS_PHONE);
        final EditText password = field(form, "Password (min 6) *",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        final Spinner spinner = (Spinner) form.getChildAt(0);

        new AlertDialog.Builder(this)
            .setTitle("ADD EMPLOYEE")
            .setView(form)
            .setPositiveButton("CREATE", (dialog, which) -> {
                long id = PlatformRepository.addEmployee(
                    db(), businessId,
                    selectedBranchId(spinner),
                    username.getText().toString(),
                    displayName.getText().toString().trim(),
                    phone.getText().toString().trim(),
                    password.getText().toString()
                );
                toast(id > 0
                    ? "Employee created. Assign roles below."
                    : "Could not create employee (check username/password)");
                reload();
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private LinearLayout dialogForm() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));
        return form;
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
    // OPTIONS
    // =====================================================

    private void showOptions(final PlatformRepository.EmployeeRow employee) {
        String[] options = {
            "Edit details",
            "Assign roles",
            "Reset password",
            "Activate",
            "Suspend",
            "Deactivate"
        };

        new AlertDialog.Builder(this)
            .setTitle(employee.username + " - " + employee.status)
            .setItems(options, (dialog, which) -> {
                switch (which) {
                    case 0: editEmployee(employee); break;
                    case 1: assignRoles(employee); break;
                    case 2: resetPassword(employee); break;
                    case 3: setStatus(employee, PlatformRepository.ACTIVE); break;
                    case 4: setStatus(employee, PlatformRepository.SUSPENDED); break;
                    case 5: setStatus(employee, PlatformRepository.DEACTIVATED); break;
                    default: break;
                }
            })
            .show();
    }

    private void editEmployee(final PlatformRepository.EmployeeRow employee) {
        LinearLayout form = dialogForm();
        final Spinner spinner = branchSpinner(form, employee.branchId);

        final EditText displayName = field(form, "Display name",
            InputType.TYPE_CLASS_TEXT);
        displayName.setText(employee.displayName);
        final EditText phone = field(form, "Phone",
            InputType.TYPE_CLASS_PHONE);
        phone.setText(employee.phone);

        new AlertDialog.Builder(this)
            .setTitle("EDIT EMPLOYEE")
            .setView(form)
            .setPositiveButton("SAVE", (dialog, which) -> {
                boolean ok = PlatformRepository.updateEmployee(
                    db(), businessId, employee.id,
                    selectedBranchId(spinner),
                    displayName.getText().toString().trim(),
                    phone.getText().toString().trim()
                );
                toast(ok ? "Employee updated" : "Update failed");
                reload();
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void assignRoles(final PlatformRepository.EmployeeRow employee) {
        List<PlatformRepository.RoleRow> roles =
            PlatformRepository.getRoles(db(), businessId);

        if (roles.isEmpty()) {
            toast("No roles in this business");
            return;
        }

        List<Long> assigned = PlatformRepository.getEmployeeRoleIds(
            db(), employee.id
        );

        final List<Long> roleIds = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        boolean[] checked = new boolean[roles.size()];

        for (int i = 0; i < roles.size(); i++) {
            PlatformRepository.RoleRow role = roles.get(i);
            roleIds.add(role.id);
            labels.add(role.name);
            checked[i] = assigned.contains(role.id);
        }

        final Set<Long> selected = new HashSet<>(assigned);

        new AlertDialog.Builder(this)
            .setTitle("ROLES - " + employee.username)
            .setMultiChoiceItems(
                labels.toArray(new String[0]),
                checked,
                (dialog, which, isChecked) -> {
                    if (isChecked) {
                        selected.add(roleIds.get(which));
                    } else {
                        selected.remove(roleIds.get(which));
                    }
                }
            )
            .setPositiveButton("SAVE", (dialog, which) -> {
                boolean ok = PlatformRepository.assignEmployeeRoles(
                    db(), businessId, employee.id, selected
                );
                toast(ok ? "Roles saved" : "Role assignment failed");
                reload();
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void resetPassword(final PlatformRepository.EmployeeRow employee) {
        LinearLayout form = dialogForm();
        final EditText password = field(form, "New password (min 6)",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);

        new AlertDialog.Builder(this)
            .setTitle("RESET PASSWORD - " + employee.username)
            .setView(form)
            .setPositiveButton("RESET", (dialog, which) -> {
                boolean ok = PlatformRepository.resetEmployeePassword(
                    db(), businessId, employee.id,
                    password.getText().toString()
                );
                toast(ok
                    ? "Password reset. Sessions revoked."
                    : "Password reset failed");
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void setStatus(
        final PlatformRepository.EmployeeRow employee,
        final String status
    ) {
        boolean ok = PlatformRepository.setEmployeeStatus(
            db(), businessId, employee.id, status
        );
        toast(ok ? "Employee " + status : "Update failed");
        reload();
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
