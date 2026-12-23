package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class BranchWarehouseActivity extends Activity {

    private static final int COLOR_NAV = Color.rgb(20, 65, 110);
    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_TEXT = Color.rgb(31, 41, 55);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_DANGER = Color.rgb(198, 40, 40);

    private ProductDatabaseHelper database;
    private LinearLayout content;
    private TextView summaryText;

    private List<WarehouseManager.Warehouse> transferWarehouses =
        new ArrayList<>();
    private List<WarehouseManager.WarehouseStock> transferStockItems =
        new ArrayList<>();
    private Spinner transferProductSpinner;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(242, 245, 250));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(30));
        root.setBackgroundColor(Color.rgb(242, 245, 250));

        TextView title = new TextView(this);
        title.setText("BRANCH & WAREHOUSE");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        summaryText = new TextView(this);
        summaryText.setTextSize(12);
        summaryText.setTextColor(COLOR_MUTED);
        summaryText.setGravity(Gravity.CENTER);
        summaryText.setPadding(0, dp(6), 0, dp(12));
        root.addView(summaryText);

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.addView(navButton("BRANCHES", v -> showBranches()), weight());
        row1.addView(navButton("WAREHOUSES", v -> showWarehouses()), weight());
        row1.addView(navButton("STOCK", v -> showStock()), weight());
        root.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.addView(navButton("TRANSFER", v -> showTransfer()), weight());
        row2.addView(navButton("HISTORY", v -> showTransfers()), weight());
        root.addView(row2);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(14), 0, 0);
        root.addView(content);

        scroll.addView(root);
        setContentView(scroll);

        refreshSummary();
        showBranches();
    }

    // =====================================================
    // UI HELPERS
    // =====================================================

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, dp(46), 1f);
    }

    private Button navButton(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(11);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(COLOR_NAV);
        b.setPadding(0, 0, 0, 0);
        b.setOnClickListener(listener);
        return b;
    }

    private TextView sectionTitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(18);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(COLOR_TITLE);
        t.setPadding(0, dp(4), 0, dp(8));
        return t;
    }

    private TextView hint(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(COLOR_MUTED);
        t.setPadding(0, 0, 0, dp(8));
        return t;
    }

    private Button actionButton(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(COLOR_NAV);
        b.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, dp(2), 0, dp(10));
        b.setLayoutParams(lp);
        return b;
    }

    private TextView cardRow(String text) {
        TextView row = new TextView(this);
        row.setText(text);
        row.setTextSize(14);
        row.setTextColor(COLOR_TEXT);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));
        row.setBackgroundColor(Color.WHITE);
        row.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, 0, 0, dp(8));
        row.setLayoutParams(lp);
        return row;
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
        String value,
        int inputType
    ) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setText(value == null ? "" : value);
        input.setSingleLine(true);
        input.setInputType(inputType);
        form.addView(input);
        return input;
    }

    private Spinner spinner(List<String> labels, LinearLayout parent) {
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
            this,
            android.R.layout.simple_spinner_item,
            labels
        );
        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        );
        spinner.setAdapter(adapter);
        parent.addView(spinner);
        return spinner;
    }

    private String value(EditText input) {
        return input.getText().toString().trim();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private SQLiteDatabase db() {
        return database.getWritableDatabase();
    }

    private void refreshSummary() {
        List<WarehouseManager.Branch> branches =
            WarehouseManager.getBranches(db());
        List<WarehouseManager.Warehouse> warehouses =
            WarehouseManager.getWarehouses(db());
        double units = 0;
        for (WarehouseManager.Warehouse w : warehouses) {
            units += w.stockUnits;
        }
        summaryText.setText(
            "Branches: " + branches.size()
            + "  |  Warehouses: " + warehouses.size()
            + "  |  Stock units: " + WarehouseManager.formatQty(units)
        );
    }

    // =====================================================
    // BRANCHES
    // =====================================================

    private void showBranches() {
        refreshSummary();
        content.removeAllViews();
        content.addView(sectionTitle("BRANCHES"));
        content.addView(hint(
            "Tap a branch to edit it. Each branch can contain multiple warehouses."
        ));
        content.addView(actionButton("+ ADD BRANCH", v -> {
            showBranchDialog(null);
        }));

        List<WarehouseManager.Branch> branches =
            WarehouseManager.getBranches(db());

        if (branches.isEmpty()) {
            content.addView(hint("No branches found."));
            return;
        }

        for (final WarehouseManager.Branch b : branches) {
            StringBuilder sb = new StringBuilder();
            sb.append(b.code).append(" - ").append(b.name).append("\n");
            sb.append("Manager: ").append(show(b.manager))
                .append("  |  Phone: ").append(show(b.phone)).append("\n");
            sb.append("Address: ").append(show(b.address)).append("\n");
            sb.append("Warehouses: ").append(b.warehouseCount);

            TextView row = cardRow(sb.toString());
            row.setOnClickListener(v -> showBranchDialog(b));
            content.addView(row);
        }
    }

    private String show(String value) {
        return (value == null || value.trim().isEmpty()) ? "-" : value;
    }

    private void showBranchDialog(final WarehouseManager.Branch existing) {
        final LinearLayout form = dialogForm();
        final EditText name = field(
            form, "Branch name *",
            existing == null ? "" : existing.name,
            InputType.TYPE_CLASS_TEXT
        );
        final EditText address = field(
            form, "Address",
            existing == null ? "" : existing.address,
            InputType.TYPE_CLASS_TEXT
        );
        final EditText phone = field(
            form, "Phone",
            existing == null ? "" : existing.phone,
            InputType.TYPE_CLASS_PHONE
        );
        final EditText manager = field(
            form, "Manager name",
            existing == null ? "" : existing.manager,
            InputType.TYPE_CLASS_TEXT
        );

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setTitle(existing == null ? "ADD BRANCH" : "EDIT BRANCH")
            .setView(form)
            .setPositiveButton("SAVE", null)
            .setNegativeButton("CANCEL", null);

        if (existing != null) {
            builder.setNeutralButton("DELETE", null);
        }

        final AlertDialog dialog = builder.create();

        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String branchName = value(name);
                    if (branchName.isEmpty()) {
                        toast("Enter branch name");
                        return;
                    }

                    boolean ok;
                    if (existing == null) {
                        ok = WarehouseManager.addBranch(
                            db(), branchName, value(address),
                            value(phone), value(manager)
                        ) > 0;
                    } else {
                        ok = WarehouseManager.updateBranch(
                            db(), existing.id, branchName, value(address),
                            value(phone), value(manager)
                        );
                    }

                    if (ok) {
                        toast("Branch saved");
                        dialog.dismiss();
                        showBranches();
                    } else {
                        toast("Could not save branch");
                    }
                });

            if (existing != null) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                    .setOnClickListener(v -> confirmDeleteBranch(
                        existing, dialog
                    ));
            }
        });

        dialog.show();
    }

    private void confirmDeleteBranch(
        final WarehouseManager.Branch existing,
        final AlertDialog parent
    ) {
        new AlertDialog.Builder(this)
            .setTitle("DELETE BRANCH?")
            .setMessage(
                "Delete " + existing.code + " - " + existing.name + "?"
            )
            .setPositiveButton("DELETE", (d, which) -> {
                boolean ok = WarehouseManager.deleteBranch(
                    db(), existing.id
                );
                if (ok) {
                    toast("Branch deleted");
                    parent.dismiss();
                    showBranches();
                } else {
                    toast("Cannot delete branch with warehouses");
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    // =====================================================
    // WAREHOUSES
    // =====================================================

    private void showWarehouses() {
        refreshSummary();
        content.removeAllViews();
        content.addView(sectionTitle("WAREHOUSES"));
        content.addView(hint(
            "Warehouses hold stock and belong to a branch."
        ));
        content.addView(actionButton("+ ADD WAREHOUSE", v -> {
            showWarehouseDialog(null);
        }));

        List<WarehouseManager.Warehouse> warehouses =
            WarehouseManager.getWarehouses(db());

        if (warehouses.isEmpty()) {
            content.addView(hint("No warehouses found."));
            return;
        }

        for (final WarehouseManager.Warehouse w : warehouses) {
            StringBuilder sb = new StringBuilder();
            sb.append(w.code).append(" - ").append(w.name).append("\n");
            sb.append("Branch: ").append(show(w.branchName)).append("\n");
            sb.append("Location: ").append(show(w.location))
                .append("  |  Manager: ").append(show(w.manager)).append("\n");
            sb.append("Phone: ").append(show(w.phone))
                .append("  |  Stock: ")
                .append(WarehouseManager.formatQty(w.stockUnits))
                .append(" units");

            TextView row = cardRow(sb.toString());
            row.setOnClickListener(v -> showWarehouseDialog(w));
            content.addView(row);
        }
    }

    private void showWarehouseDialog(
        final WarehouseManager.Warehouse existing
    ) {
        final List<WarehouseManager.Branch> branches =
            WarehouseManager.getBranches(db());

        if (branches.isEmpty()) {
            toast("Add a branch first");
            return;
        }

        final LinearLayout form = dialogForm();

        form.addView(hint("Branch *"));
        List<String> branchLabels = new ArrayList<>();
        int selectedBranch = 0;
        for (int i = 0; i < branches.size(); i++) {
            WarehouseManager.Branch b = branches.get(i);
            branchLabels.add(b.code + " - " + b.name);
            if (existing != null && existing.branchId == b.id) {
                selectedBranch = i;
            }
        }
        final Spinner branchSpinner = spinner(branchLabels, form);
        branchSpinner.setSelection(selectedBranch);

        final EditText name = field(
            form, "Warehouse name *",
            existing == null ? "" : existing.name,
            InputType.TYPE_CLASS_TEXT
        );
        final EditText location = field(
            form, "Location / address",
            existing == null ? "" : existing.location,
            InputType.TYPE_CLASS_TEXT
        );
        final EditText manager = field(
            form, "Manager name",
            existing == null ? "" : existing.manager,
            InputType.TYPE_CLASS_TEXT
        );
        final EditText phone = field(
            form, "Phone",
            existing == null ? "" : existing.phone,
            InputType.TYPE_CLASS_PHONE
        );

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setTitle(existing == null ? "ADD WAREHOUSE" : "EDIT WAREHOUSE")
            .setView(form)
            .setPositiveButton("SAVE", null)
            .setNegativeButton("CANCEL", null);

        if (existing != null) {
            builder.setNeutralButton("DELETE", null);
        }

        final AlertDialog dialog = builder.create();

        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String warehouseName = value(name);
                    if (warehouseName.isEmpty()) {
                        toast("Enter warehouse name");
                        return;
                    }

                    int branchPos = branchSpinner.getSelectedItemPosition();
                    if (branchPos < 0 || branchPos >= branches.size()) {
                        toast("Select a branch");
                        return;
                    }

                    long branchId = branches.get(branchPos).id;
                    boolean ok;
                    if (existing == null) {
                        ok = WarehouseManager.addWarehouse(
                            db(), warehouseName, branchId,
                            value(location), value(manager), value(phone)
                        ) > 0;
                    } else {
                        ok = WarehouseManager.updateWarehouse(
                            db(), existing.id, warehouseName, branchId,
                            value(location), value(manager), value(phone)
                        );
                    }

                    if (ok) {
                        toast("Warehouse saved");
                        dialog.dismiss();
                        showWarehouses();
                    } else {
                        toast("Could not save warehouse");
                    }
                });

            if (existing != null) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                    .setOnClickListener(v -> confirmDeleteWarehouse(
                        existing, dialog
                    ));
            }
        });

        dialog.show();
    }

    private void confirmDeleteWarehouse(
        final WarehouseManager.Warehouse existing,
        final AlertDialog parent
    ) {
        new AlertDialog.Builder(this)
            .setTitle("DELETE WAREHOUSE?")
            .setMessage(
                "Delete " + existing.code + " - " + existing.name + "?\n\n" +
                "Only empty non-default warehouses with no transfer " +
                "history can be deleted."
            )
            .setPositiveButton("DELETE", (d, which) -> {
                boolean ok = WarehouseManager.deleteWarehouse(
                    db(), existing.id
                );
                if (ok) {
                    toast("Warehouse deleted");
                    parent.dismiss();
                    showWarehouses();
                } else {
                    toast(
                        "Cannot delete: warehouse has stock, is default, " +
                        "or has transfer history"
                    );
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    // =====================================================
    // WAREHOUSE STOCK
    // =====================================================

    private void showStock() {
        refreshSummary();
        content.removeAllViews();
        content.addView(sectionTitle("WAREHOUSE STOCK"));

        final List<WarehouseManager.Warehouse> warehouses =
            WarehouseManager.getWarehouses(db());

        if (warehouses.isEmpty()) {
            content.addView(hint("No warehouses found."));
            return;
        }

        content.addView(hint("Select a warehouse to view its stock."));

        List<String> labels = new ArrayList<>();
        for (WarehouseManager.Warehouse w : warehouses) {
            labels.add(w.code + " - " + w.name);
        }

        final Spinner spinner = spinner(labels, content);
        final LinearLayout stockContainer = new LinearLayout(this);
        stockContainer.setOrientation(LinearLayout.VERTICAL);
        stockContainer.setPadding(0, dp(10), 0, 0);
        content.addView(stockContainer);

        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(
                AdapterView<?> parent, View view, int position, long id
            ) {
                if (position >= 0 && position < warehouses.size()) {
                    renderStock(
                        stockContainer,
                        warehouses.get(position)
                    );
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        renderStock(stockContainer, warehouses.get(0));
    }

    private void renderStock(
        LinearLayout stockContainer,
        WarehouseManager.Warehouse warehouse
    ) {
        stockContainer.removeAllViews();

        List<WarehouseManager.WarehouseStock> stock =
            WarehouseManager.getWarehouseStock(db(), warehouse.id);

        if (stock.isEmpty()) {
            stockContainer.addView(hint(
                "No stock records for " + warehouse.name + "."
            ));
            return;
        }

        double total = 0;
        for (WarehouseManager.WarehouseStock s : stock) {
            total += s.quantity;
        }

        stockContainer.addView(hint(
            "Total units: " + WarehouseManager.formatQty(total)
        ));

        for (WarehouseManager.WarehouseStock s : stock) {
            String text =
                s.sku + " - " + s.name + "\n" +
                "Quantity: " + WarehouseManager.formatQty(s.quantity) +
                "  |  Min stock: " +
                WarehouseManager.formatQty(s.minStock) + "\n" +
                "Sale price: " +
                String.format(Locale.US, "Rs. %.2f", s.salePrice);

            TextView row = cardRow(text);
            if (s.quantity <= s.minStock) {
                row.setTextColor(COLOR_DANGER);
            }
            stockContainer.addView(row);
        }
    }

    // =====================================================
    // STOCK TRANSFER
    // =====================================================

    private void showTransfer() {
        refreshSummary();
        content.removeAllViews();
        content.addView(sectionTitle("STOCK TRANSFER"));

        List<WarehouseManager.Warehouse> warehouses =
            WarehouseManager.getWarehouses(db());
        transferWarehouses = warehouses;
        transferStockItems = new ArrayList<>();

        if (warehouses.size() < 2) {
            content.addView(hint(
                "Create at least two warehouses before transferring stock."
            ));
            return;
        }

        content.addView(hint(
            "Move stock from one warehouse to another. Total shop stock " +
            "stays the same."
        ));

        List<String> warehouseLabels = new ArrayList<>();
        for (WarehouseManager.Warehouse w : warehouses) {
            warehouseLabels.add(w.code + " - " + w.name);
        }

        content.addView(hint("From warehouse"));
        final Spinner fromSpinner = spinner(warehouseLabels, content);
        fromSpinner.setSelection(0);

        content.addView(hint("To warehouse"));
        final Spinner toSpinner = spinner(warehouseLabels, content);
        toSpinner.setSelection(1);

        content.addView(hint("Product (only products with stock shown)"));
        transferProductSpinner = spinner(
            new ArrayList<String>(), content
        );

        content.addView(hint("Quantity"));
        final EditText quantityInput = new EditText(this);
        quantityInput.setHint("Quantity to transfer");
        quantityInput.setSingleLine(true);
        quantityInput.setInputType(
            InputType.TYPE_CLASS_NUMBER |
            InputType.TYPE_NUMBER_FLAG_DECIMAL
        );
        content.addView(quantityInput);

        content.addView(hint("Note (optional)"));
        final EditText noteInput = new EditText(this);
        noteInput.setHint("Reason or reference");
        noteInput.setSingleLine(true);
        content.addView(noteInput);

        fromSpinner.setOnItemSelectedListener(
            new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(
                    AdapterView<?> parent, View view, int position, long id
                ) {
                    refreshTransferProducts(position);
                }

                @Override
                public void onNothingSelected(AdapterView<?> parent) {
                }
            }
        );

        Button transferButton = actionButton(
            "TRANSFER STOCK", v -> {
                int fromPos = fromSpinner.getSelectedItemPosition();
                int toPos = toSpinner.getSelectedItemPosition();

                if (fromPos < 0 || toPos < 0) {
                    toast("Select source and destination warehouses");
                    return;
                }

                WarehouseManager.Warehouse from =
                    transferWarehouses.get(fromPos);
                WarehouseManager.Warehouse to =
                    transferWarehouses.get(toPos);

                if (from.id == to.id) {
                    toast("Source and destination must be different");
                    return;
                }

                int productPos =
                    transferProductSpinner.getSelectedItemPosition();
                if (productPos < 0
                    || productPos >= transferStockItems.size()) {
                    toast("No product with stock in source warehouse");
                    return;
                }

                double qty;
                try {
                    qty = Double.parseDouble(value(quantityInput));
                } catch (NumberFormatException e) {
                    toast("Enter a valid quantity");
                    return;
                }

                WarehouseManager.WarehouseStock item =
                    transferStockItems.get(productPos);

                WarehouseManager.TransferResult result =
                    WarehouseManager.transferStock(
                        db(), from.id, to.id, item.productId,
                        qty, value(noteInput)
                    );

                toast(result.message);

                if (result.success) {
                    quantityInput.setText("");
                    noteInput.setText("");
                    refreshTransferProducts(
                        fromSpinner.getSelectedItemPosition()
                    );
                    refreshSummary();
                }
            }
        );
        content.addView(transferButton);

        refreshTransferProducts(0);
    }

    private void refreshTransferProducts(int fromPosition) {
        if (transferProductSpinner == null
            || fromPosition < 0
            || fromPosition >= transferWarehouses.size()) {
            return;
        }

        long warehouseId = transferWarehouses.get(fromPosition).id;
        List<WarehouseManager.WarehouseStock> all =
            WarehouseManager.getWarehouseStock(db(), warehouseId);

        List<WarehouseManager.WarehouseStock> available =
            new ArrayList<>();
        List<String> labels = new ArrayList<>();

        for (WarehouseManager.WarehouseStock s : all) {
            if (s.quantity > 0.000001) {
                available.add(s);
                labels.add(
                    s.name + "  (available: "
                    + WarehouseManager.formatQty(s.quantity) + ")"
                );
            }
        }

        transferStockItems = available;

        ArrayAdapter<String> adapter = new ArrayAdapter<>(
            this,
            android.R.layout.simple_spinner_item,
            labels
        );
        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        );
        transferProductSpinner.setAdapter(adapter);

        if (labels.isEmpty()) {
            labels.add("No stock in this warehouse");
            ArrayAdapter<String> emptyAdapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_item,
                labels
            );
            emptyAdapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item
            );
            transferProductSpinner.setAdapter(emptyAdapter);
        }
    }

    // =====================================================
    // TRANSFER HISTORY
    // =====================================================

    private void showTransfers() {
        refreshSummary();
        content.removeAllViews();
        content.addView(sectionTitle("TRANSFER HISTORY"));
        content.addView(hint(
            "Latest 100 stock transfers between warehouses."
        ));

        List<WarehouseManager.Transfer> transfers =
            WarehouseManager.getTransfers(db());

        if (transfers.isEmpty()) {
            content.addView(hint("No stock transfers yet."));
            return;
        }

        for (WarehouseManager.Transfer t : transfers) {
            StringBuilder sb = new StringBuilder();
            sb.append(t.transferNo).append("  |  ")
                .append(show(t.createdAt)).append("\n");
            sb.append(show(t.fromWarehouseName)).append(" -> ")
                .append(show(t.toWarehouseName)).append("\n");
            sb.append(t.productSku).append(" - ")
                .append(t.productName).append("\n");
            sb.append("Quantity: ")
                .append(WarehouseManager.formatQty(t.quantity));
            if (t.note != null && !t.note.trim().isEmpty()) {
                sb.append("\nNote: ").append(t.note);
            }
            content.addView(cardRow(sb.toString()));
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
