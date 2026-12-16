
package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.*;

import java.util.ArrayList;
import java.util.Locale;

public class BillingActivity extends Activity {

    ProductDatabaseHelper database;

    EditText productCode, productQty;
    TextView totalText, cartTitle;
    LinearLayout cartLayout;

    ArrayList<ProductDatabaseHelper.SaleItem> cart =
        new ArrayList<>();

    double grandTotal = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(20, 20, 20, 20);
        main.setBackgroundColor(Color.rgb(245, 247, 250));

        TextView heading = new TextView(this);
        heading.setText("STAR POS - SALES & BILLING");
        heading.setTextSize(22);
        heading.setTextColor(Color.rgb(20, 50, 90));
        heading.setTypeface(null, Typeface.BOLD);
        heading.setGravity(Gravity.CENTER);
        main.addView(heading);

        productCode = new EditText(this);
        productCode.setSingleLine(true);
        productCode.setHint("Product Code (PRD-0001)");
        main.addView(productCode);

        productQty = new EditText(this);
        productQty.setSingleLine(true);
        productQty.setHint("Quantity");
        productQty.setInputType(2);
        main.addView(productQty);

        Button addButton = new Button(this);
        addButton.setText("ADD TO BILL");
        main.addView(addButton);

        cartTitle = new TextView(this);
        cartTitle.setText("BILL ITEMS");
        cartTitle.setTextSize(18);
        cartTitle.setTypeface(null, Typeface.BOLD);
        cartTitle.setPadding(0, 15, 0, 10);
        main.addView(cartTitle);

        ScrollView scroll = new ScrollView(this);

        cartLayout = new LinearLayout(this);
        cartLayout.setOrientation(LinearLayout.VERTICAL);

        scroll.addView(cartLayout);

        main.addView(
            scroll,
            new LinearLayout.LayoutParams(-1, 0, 1)
        );

        totalText = new TextView(this);
        totalText.setText("Grand Total: Rs. 0.00");
        totalText.setTextSize(22);
        totalText.setTypeface(null, Typeface.BOLD);
        totalText.setPadding(0, 15, 0, 15);
        main.addView(totalText);

        Button saveButton = new Button(this);
        saveButton.setText("SAVE BILL");
        main.addView(saveButton);

        Button clearButton = new Button(this);
        clearButton.setText("CLEAR CART");
        main.addView(clearButton);

        addButton.setOnClickListener(v -> addProduct());

        saveButton.setOnClickListener(v -> saveBill());

        clearButton.setOnClickListener(v -> clearCart());

        setContentView(main);
    }

    // ADD PRODUCT

    private void addProduct() {

        String code = productCode.getText().toString()
            .trim().toUpperCase(Locale.US);

        String qtyText = productQty.getText().toString().trim();

        if (code.isEmpty() || qtyText.isEmpty()) {
            showMessage("Enter Product Code and Quantity");
            return;
        }

        int qty;

        try {
            qty = Integer.parseInt(qtyText);
        } catch (Exception e) {
            showMessage("Invalid Quantity");
            return;
        }

        if (qty <= 0) {
            showMessage("Quantity must be greater than zero");
            return;
        }

        android.database.Cursor cursor = null;

        try {

            android.database.sqlite.SQLiteDatabase db =
                database.getReadableDatabase();

            cursor = db.query(
                "products",
                new String[]{
                    "sku",
                    "name",
                    "sale_price",
                    "quantity"
                },
                "sku=?",
                new String[]{code},
                null,
                null,
                null
            );

            if (!cursor.moveToFirst()) {
                showMessage("Product Not Found");
                return;
            }

            String name = cursor.getString(1);
            double price = cursor.getDouble(2);
            int stock = cursor.getInt(3);

            int alreadyAdded = 0;

            for (ProductDatabaseHelper.SaleItem item : cart) {
                if (item.sku.equals(code)) {
                    alreadyAdded += item.quantity;
                }
            }

            if (qty + alreadyAdded > stock) {
                showMessage("Insufficient Stock: " + stock);
                return;
            }

            ProductDatabaseHelper.SaleItem existing = null;

            for (ProductDatabaseHelper.SaleItem item : cart) {
                if (item.sku.equals(code)) {
                    existing = item;
                    break;
                }
            }

            if (existing != null) {
                existing.quantity += qty;
            } else {
                cart.add(
                    new ProductDatabaseHelper.SaleItem(code, qty)
                );
            }

            productCode.setText("");
            productQty.setText("");

            refreshCart();

            showMessage("Product Added");

        } catch (Exception e) {
            showMessage("Error: " + e.getMessage());
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    // REFRESH CART

    private void refreshCart() {

        cartLayout.removeAllViews();
        grandTotal = 0;

        for (ProductDatabaseHelper.SaleItem item : cart) {

            android.database.Cursor cursor = null;

            try {

                cursor = database.getReadableDatabase().query(
                    "products",
                    new String[]{"name", "sale_price"},
                    "sku=?",
                    new String[]{item.sku},
                    null,
                    null,
                    null
                );

                if (cursor.moveToFirst()) {

                    String name = cursor.getString(0);
                    double price = cursor.getDouble(1);

                    double amount = price * item.quantity;
                    grandTotal += amount;

                    TextView itemView = new TextView(this);

                    itemView.setText(
                        name + "\n" +
                        item.sku + "\n" +
                        item.quantity + " x Rs. " +
                        price + " = Rs. " + amount
                    );

                    itemView.setTextSize(16);
                    itemView.setPadding(10, 12, 10, 12);

                    cartLayout.addView(itemView);
                }

            } finally {
                if (cursor != null) {
                    cursor.close();
                }
            }
        }

        totalText.setText(
            String.format(
                Locale.US,
                "Grand Total: Rs. %.2f",
                grandTotal
            )
        );

        cartTitle.setText("BILL ITEMS (" + cart.size() + ")");
    }

    // SAVE BILL

    private void saveBill() {

        if (cart.isEmpty()) {
            showMessage("Cart is Empty");
            return;
        }

        ProductDatabaseHelper.SaleResult result =
            database.saveSale(cart);

        if (result.success) {

            String message =
                "Bill Saved Successfully\n" +
                "Invoice: " + result.billNumber + "\n" +
                "Total: Rs. " + result.total;

            new android.app.AlertDialog.Builder(this)
                .setTitle("STAR POS")
                .setMessage(message)
                .setPositiveButton("OK", (dialog, which) -> {
                    clearCart();
                })
                .setCancelable(false)
                .show();

        } else {

            showMessage(result.message);
        }
    }

    // CLEAR CART

    private void clearCart() {

        cart.clear();
        grandTotal = 0;

        refreshCart();

        productCode.setText("");
        productQty.setText("");

        showMessage("Cart Cleared");
    }

    // MESSAGE

    private void showMessage(String message) {

        Toast.makeText(
            this,
            message,
            Toast.LENGTH_LONG
        ).show();
    }
}
