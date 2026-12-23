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
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

public class InventoryActivity extends Activity {

    private static final int COLOR_NAV = Color.rgb(20, 65, 110);
    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_TEXT = Color.rgb(31, 41, 55);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_DANGER = Color.rgb(198, 40, 40);
    private static final int COLOR_WARNING = Color.rgb(180, 95, 6);
    private static final int COLOR_OK = Color.rgb(46, 125, 50);

    private ProductDatabaseHelper database;
    private LinearLayout content;
    private EditText searchInput;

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
        title.setText("INVENTORY MANAGEMENT");
        title.setTextSize(23);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        searchInput = new EditText(this);
        searchInput.setHint("Search by name, SKU or barcode");
        searchInput.setSingleLine(true);
        searchInput.setInputType(InputType.TYPE_CLASS_TEXT);
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        searchParams.setMargins(0, dp(10), 0, dp(6));
        root.addView(searchInput, searchParams);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(
                CharSequence s, int start, int count, int after
            ) {
            }

            @Override
            public void onTextChanged(
                CharSequence s, int start, int before, int count
            ) {
                showProducts(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        root.addView(buttonRow(new RowItem[]{
            new RowItem("ALL PRODUCTS", v -> showProducts(
                searchInput.getText().toString())),
            new RowItem("LOW STOCK", v -> showLowStock()),
            new RowItem("OUT OF STOCK", v -> showOutOfStock())
        }));

        root.addView(buttonRow(new RowItem[]{
            new RowItem("ADJUST STOCK", v -> showAdjustSearch()),
            new RowItem("MOVEMENTS", v -> showMovements(0, "STOCK MOVEMENTS")),
            new RowItem("VALUATION", v -> showValuation())
        }));

        root.addView(buttonRow(new RowItem[]{
            new RowItem("STOCK REPORT", v -> showReport()),
            new RowItem("ALERTS", v -> showAlerts())
        }));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(12), 0, 0);
        root.addView(content);

        scroll.addView(root);
        setContentView(scroll);

        showProducts("");
    }

    // =====================================================
    // UI HELPERS
    // =====================================================

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private SQLiteDatabase db() {
        return database.getWritableDatabase();
    }

    private static class RowItem {
        final String label;
        final View.OnClickListener listener;

        RowItem(String label, View.OnClickListener listener) {
            this.label = label;
            this.listener = listener;
        }
    }

    private LinearLayout buttonRow(RowItem[] items) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);

        for (RowItem item : items) {
            Button b = new Button(this);
            b.setText(item.label);
            b.setAllCaps(false);
            b.setTextSize(11);
            b.setTypeface(null, Typeface.BOLD);
            b.setTextColor(Color.WHITE);
            b.setBackgroundColor(COLOR_NAV);
            b.setPadding(0, 0, 0, 0);
            b.setOnClickListener(item.listener);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, dp(46), 1f
            );
            lp.setMargins(dp(2), dp(2), dp(2), dp(2));
            row.addView(b, lp);
        }

        return row;
    }

    private TextView sectionTitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(18);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(COLOR_TITLE);
        t.setPadding(0, dp(8), 0, dp(6));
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

    private TextView card(String text, int color) {
        TextView row = new TextView(this);
        row.setText(text);
        row.setTextSize(14);
        row.setTextColor(color);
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

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private String show(String value) {
        return (value == null || value.trim().isEmpty()) ? "-" : value;
    }

    // =====================================================
    // SUMMARY
    // =====================================================

    private void addSummary(LinearLayout container) {
        InventoryManager.Valuation v =
            InventoryManager.getValuation(db());
        int low = InventoryManager.getLowStockCount(db());
        int out = InventoryManager.getOutOfStockCount(db());

        container.addView(card(
            "Products: " + v.productCount +
            "   |   Units: " + InventoryManager.formatQty(v.totalUnits) +
            "\nStock Value (cost): " + InventoryManager.formatMoney(v.costValue) +
            "\nRetail Value: " + InventoryManager.formatMoney(v.retailValue) +
            "\nLow stock: " + low + "   |   Out of stock: " + out,
            COLOR_TEXT
        ));

        if (out > 0) {
            container.addView(card(
                "OUT OF STOCK ALERT: " + out +
                " product(s) have no stock.",
                COLOR_DANGER
            ));
        }

        if (low > 0) {
            container.addView(card(
                "LOW STOCK ALERT: " + low +
                " product(s) reached minimum stock.",
                COLOR_WARNING
            ));
        }
    }

    // =====================================================
    // PRODUCT LIST
    // =====================================================

    private void showProducts(String query) {
        content.removeAllViews();
        addSummary(content);
        content.addView(sectionTitle("PRODUCTS"));
        content.addView(hint(
            "Tap a product to adjust stock, view movement history " +
            "or identify it by barcode."
        ));

        List<InventoryManager.ProductRow> products =
            InventoryManager.searchProductRows(db(), query, 300);

        if (products.isEmpty()) {
            content.addView(hint("No products found."));
            return;
        }

        for (final InventoryManager.ProductRow p : products) {
            String text =
                p.sku + " - " + p.name + "\n" +
                "Barcode: " + show(p.barcode) +
                "   |   Pack: " + InventoryManager.formatQty(p.packSize) + "\n" +
                "Stock: " + InventoryManager.describeStock(
                    p.quantity, p.packSize) + "\n" +
                "Min: " + InventoryManager.formatQty(p.minStock) +
                "   |   Cost: " + InventoryManager.formatMoney(p.purchasePrice) +
                "   |   Sale: " + InventoryManager.formatMoney(p.salePrice);

            int color = COLOR_TEXT;
            if (p.quantity <= 0) {
                color = COLOR_DANGER;
            } else if (p.quantity <= p.minStock) {
                color = COLOR_WARNING;
            }

            TextView row = card(text, color);
            row.setOnClickListener(v -> showProductDialog(p));
            content.addView(row);
        }
    }

    private void showLowStock() {
        content.removeAllViews();
        addSummary(content);
        content.addView(sectionTitle("LOW STOCK PRODUCTS"));

        List<InventoryManager.ProductRow> products =
            InventoryManager.getLowStockProducts(db());

        if (products.isEmpty()) {
            content.addView(hint("No low stock products."));
            return;
        }

        for (final InventoryManager.ProductRow p : products) {
            TextView row = card(
                p.sku + " - " + p.name + "\n" +
                "Stock: " + InventoryManager.formatQty(p.quantity) +
                "   |   Min: " + InventoryManager.formatQty(p.minStock) +
                "   |   Barcode: " + show(p.barcode),
                COLOR_WARNING
            );
            row.setOnClickListener(v -> showProductDialog(p));
            content.addView(row);
        }
    }

    private void showOutOfStock() {
        content.removeAllViews();
        addSummary(content);
        content.addView(sectionTitle("OUT OF STOCK PRODUCTS"));

        List<InventoryManager.ProductRow> products =
            InventoryManager.getOutOfStockProducts(db());

        if (products.isEmpty()) {
            content.addView(hint("No out of stock products."));
            return;
        }

        for (final InventoryManager.ProductRow p : products) {
            TextView row = card(
                p.sku + " - " + p.name + "\n" +
                "Stock: " + InventoryManager.formatQty(p.quantity) +
                "   |   Min: " + InventoryManager.formatQty(p.minStock) +
                "   |   Barcode: " + show(p.barcode),
                COLOR_DANGER
            );
            row.setOnClickListener(v -> showProductDialog(p));
            content.addView(row);
        }
    }

    private void showAlerts() {
        content.removeAllViews();
        addSummary(content);
        showLowStockListInline();
        showOutOfStockListInline();
    }

    private void showLowStockListInline() {
        content.addView(sectionTitle("LOW STOCK"));
        List<InventoryManager.ProductRow> low =
            InventoryManager.getLowStockProducts(db());
        if (low.isEmpty()) {
            content.addView(hint("No low stock products."));
        } else {
            for (InventoryManager.ProductRow p : low) {
                content.addView(card(
                    p.sku + " - " + p.name + "   (stock "
                    + InventoryManager.formatQty(p.quantity) + ")",
                    COLOR_WARNING
                ));
            }
        }
    }

    private void showOutOfStockListInline() {
        content.addView(sectionTitle("OUT OF STOCK"));
        List<InventoryManager.ProductRow> out =
            InventoryManager.getOutOfStockProducts(db());
        if (out.isEmpty()) {
            content.addView(hint("No out of stock products."));
        } else {
            for (InventoryManager.ProductRow p : out) {
                content.addView(card(
                    p.sku + " - " + p.name,
                    COLOR_DANGER
                ));
            }
        }
    }

    // =====================================================
    // PRODUCT DIALOG
    // =====================================================

    private void showProductDialog(final InventoryManager.ProductRow p) {
        String message =
            "SKU: " + p.sku + "\n" +
            "Barcode: " + show(p.barcode) + "\n" +
            "Pack size: " + InventoryManager.formatQty(p.packSize) + "\n" +
            "Stock: " + InventoryManager.describeStock(
                p.quantity, p.packSize) + "\n" +
            "Minimum stock: " + InventoryManager.formatQty(p.minStock) + "\n" +
            "Purchase price: " + InventoryManager.formatMoney(p.purchasePrice) + "\n" +
            "Sale price: " + InventoryManager.formatMoney(p.salePrice) + "\n" +
            "Stock value: " + InventoryManager.formatMoney(p.costValue());

        new AlertDialog.Builder(this)
            .setTitle(p.name)
            .setMessage(message)
            .setPositiveButton("ADJUST", (d, w) -> showAdjustDialog(p))
            .setNeutralButton("HISTORY", (d, w) ->
                showMovements(p.id, "MOVEMENTS - " + p.name))
            .setNegativeButton("CLOSE", null)
            .show();
    }

    // =====================================================
    // STOCK ADJUSTMENT
    // =====================================================

    private void showAdjustSearch() {
        content.removeAllViews();
        addSummary(content);
        content.addView(sectionTitle("ADJUST STOCK"));
        content.addView(hint(
            "Find a product by SKU or barcode, then correct its stock " +
            "with a reason. Every adjustment is recorded in history."
        ));

        final EditText codeInput = new EditText(this);
        codeInput.setHint("Enter SKU or barcode");
        codeInput.setSingleLine(true);
        content.addView(codeInput);

        Button find = new Button(this);
        find.setText("FIND PRODUCT");
        find.setAllCaps(false);
        content.addView(find);

        find.setOnClickListener(v -> {
            InventoryManager.ProductRow p = InventoryManager.findProduct(
                db(), codeInput.getText().toString()
            );
            if (p == null) {
                toast("Product not found");
                return;
            }
            showAdjustDialog(p);
        });
    }

    private void showAdjustDialog(final InventoryManager.ProductRow p) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(10));

        TextView info = new TextView(this);
        info.setText(
            p.sku + " - " + p.name + "\nCurrent stock: " +
            InventoryManager.describeStock(p.quantity, p.packSize)
        );
        info.setTextSize(14);
        info.setTextColor(COLOR_TEXT);
        form.addView(info);

        final EditText qtyInput = new EditText(this);
        qtyInput.setHint("New stock quantity");
        qtyInput.setSingleLine(true);
        qtyInput.setText(String.valueOf(p.quantity));
        qtyInput.setInputType(
            InputType.TYPE_CLASS_NUMBER |
            InputType.TYPE_NUMBER_FLAG_DECIMAL
        );
        form.addView(qtyInput);

        ArrayAdapter<String> reasonAdapter = new ArrayAdapter<>(
            this,
            android.R.layout.simple_spinner_item,
            InventoryManager.ADJUSTMENT_REASONS
        );
        reasonAdapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        );

        final Spinner reasonSpinner = new Spinner(this);
        reasonSpinner.setAdapter(reasonAdapter);
        form.addView(reasonSpinner);

        final EditText noteInput = new EditText(this);
        noteInput.setHint("Note (optional)");
        noteInput.setSingleLine(true);
        form.addView(noteInput);

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("STOCK ADJUSTMENT")
            .setView(form)
            .setPositiveButton("SAVE", null)
            .setNegativeButton("CANCEL", null)
            .create();

        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    double newQty;
                    try {
                        newQty = Double.parseDouble(
                            qtyInput.getText().toString().trim()
                        );
                    } catch (NumberFormatException e) {
                        toast("Enter a valid quantity");
                        return;
                    }

                    String reason = (String)
                        reasonSpinner.getSelectedItem();

                    InventoryManager.AdjustmentResult result =
                        InventoryManager.adjustStock(
                            db(), p.id, newQty, reason,
                            noteInput.getText().toString()
                        );

                    toast(result.message);

                    if (result.success) {
                        dialog.dismiss();
                        showProducts(
                            searchInput.getText().toString()
                        );
                    }
                });
        });

        dialog.show();
    }

    // =====================================================
    // MOVEMENT HISTORY
    // =====================================================

    private void showMovements(long productId, String title) {
        content.removeAllViews();
        content.addView(sectionTitle(title));
        content.addView(hint(
            "Latest 200 stock movements (sales, purchases, " +
            "adjustments and edits)."
        ));

        List<InventoryManager.Movement> movements =
            InventoryManager.getMovements(db(), productId, 200);

        if (movements.isEmpty()) {
            content.addView(hint("No stock movements recorded."));
            return;
        }

        for (InventoryManager.Movement m : movements) {
            String sign = m.quantityChange >= 0 ? "+" : "";
            String text =
                InventoryManager.typeLabel(m.movementType) +
                "   " + sign + InventoryManager.formatQty(m.quantityChange) +
                "   (" + InventoryManager.formatQty(m.stockBefore) +
                " -> " + InventoryManager.formatQty(m.stockAfter) + ")\n" +
                m.sku + " - " + m.productName + "\n" +
                "Ref: " + show(m.referenceNo) +
                "   |   " + show(m.reason) + "\n" +
                show(m.createdAt) +
                (m.note == null || m.note.trim().isEmpty()
                    ? "" : "\nNote: " + m.note);

            int color = m.quantityChange < 0 ? COLOR_DANGER : COLOR_OK;
            if ("ADJUSTMENT".equals(m.movementType)
                || "EDIT".equals(m.movementType)) {
                color = COLOR_WARNING;
            }

            content.addView(card(text, color));
        }
    }

    // =====================================================
    // VALUATION
    // =====================================================

    private void showValuation() {
        content.removeAllViews();
        InventoryManager.Valuation v =
            InventoryManager.getValuation(db());

        content.addView(sectionTitle("INVENTORY VALUATION"));
        content.addView(hint(
            "Value of all stock on hand, based on the current " +
            "purchase and sale prices."
        ));

        content.addView(card(
            "Products: " + v.productCount +
            "\nTotal units: " + InventoryManager.formatQty(v.totalUnits) +
            "\nCost value: " + InventoryManager.formatMoney(v.costValue) +
            "\nRetail value: " + InventoryManager.formatMoney(v.retailValue) +
            "\nPotential profit: " +
            InventoryManager.formatMoney(v.potentialProfit()),
            COLOR_TEXT
        ));

        content.addView(sectionTitle("VALUE BY CATEGORY"));

        List<InventoryManager.CategoryValue> categories =
            InventoryManager.getValuationByCategory(db());

        if (categories.isEmpty()) {
            content.addView(hint("No products yet."));
            return;
        }

        for (InventoryManager.CategoryValue cv : categories) {
            content.addView(card(
                cv.category + "   (" + cv.productCount + " products)\n" +
                "Units: " + InventoryManager.formatQty(cv.units) +
                "   |   Cost: " + InventoryManager.formatMoney(cv.costValue) +
                "\nRetail: " + InventoryManager.formatMoney(cv.retailValue),
                COLOR_TEXT
            ));
        }
    }

    // =====================================================
    // STOCK REPORT
    // =====================================================

    private void showReport() {
        content.removeAllViews();

        content.addView(sectionTitle("STOCK REPORT"));
        content.addView(hint(
            "Movement summary by period. Opening balances from the " +
            "first setup are included in ALL TIME."
        ));

        String today = date(0);
        String weekAgo = date(-7);
        String monthAgo = date(-30);

        addPeriodReport("TODAY", today, today);
        addPeriodReport("LAST 7 DAYS", weekAgo, today);
        addPeriodReport("LAST 30 DAYS", monthAgo, today);
        addPeriodReport("ALL TIME", "2000-01-01", "2999-12-31");
    }

    private String date(int daysFromToday) {
        Calendar calendar = Calendar.getInstance();
        calendar.add(Calendar.DAY_OF_MONTH, daysFromToday);
        return new SimpleDateFormat(
            "yyyy-MM-dd", Locale.US
        ).format(calendar.getTime());
    }

    private void addPeriodReport(
        String title,
        String startDate,
        String endDate
    ) {
        content.addView(sectionTitle(title));

        int count = InventoryManager.getMovementCount(
            db(), startDate, endDate
        );

        if (count == 0) {
            content.addView(hint("No movements in this period."));
            return;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Movements: ").append(count);

        List<InventoryManager.MovementSummary> summary =
            InventoryManager.getMovementSummary(
                db(), startDate, endDate
            );

        for (InventoryManager.MovementSummary s : summary) {
            String sign = s.netQuantity >= 0 ? "+" : "";
            sb.append("\n").append(InventoryManager.typeLabel(s.movementType))
                .append(": ").append(s.movementCount)
                .append(" records, net ")
                .append(sign)
                .append(InventoryManager.formatQty(s.netQuantity));
        }

        content.addView(card(sb.toString(), COLOR_TEXT));
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
