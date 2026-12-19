package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.text.TextWatcher;
import android.text.Editable;

import java.util.ArrayList;
import java.util.Locale;

public class BillingActivity extends Activity {

    ProductDatabaseHelper database;

    EditText productCode, productQty;
    TextView totalText, cartTitle, selectedProductText;
    LinearLayout cartLayout, searchResultsLayout;

    ArrayList<ProductDatabaseHelper.SaleItem> cart =
            new ArrayList<>();

    double grandTotal = 0;

    String selectedSku = "";
    boolean selectingProduct = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(16, 12, 16, 12);
        main.setBackgroundColor(Color.rgb(245, 247, 250));

        TextView heading = new TextView(this);
        heading.setText("STAR POS - SALES & BILLING");
        heading.setTextSize(22);
        heading.setTextColor(Color.rgb(20, 50, 90));
        heading.setTypeface(null, Typeface.BOLD);
        heading.setGravity(Gravity.CENTER);
        main.addView(heading);

        // PRODUCT SEARCH

        productCode = new EditText(this);
        productCode.setSingleLine(true);
        productCode.setHint("Search Product Name or Code");
        main.addView(productCode);

        selectedProductText = new TextView(this);
        selectedProductText.setText("No Product Selected");
        selectedProductText.setTextSize(14);
        selectedProductText.setTextColor(Color.DKGRAY);
        selectedProductText.setPadding(5, 5, 5, 5);
        main.addView(selectedProductText);

        // SEARCH RESULTS

        ScrollView searchScroll = new ScrollView(this);

        searchResultsLayout = new LinearLayout(this);
        searchResultsLayout.setOrientation(
                LinearLayout.VERTICAL
        );

        searchScroll.addView(searchResultsLayout);

        main.addView(
                searchScroll,
                new LinearLayout.LayoutParams(
                        -1,
                        130
                )
        );

        // QUANTITY

        productQty = new EditText(this);
        productQty.setSingleLine(true);
        productQty.setHint("Quantity");
        productQty.setInputType(2);
        main.addView(productQty);

        Button addButton = new Button(this);
        addButton.setText("ADD TO BILL");
        main.addView(addButton);

        // CART TITLE

        cartTitle = new TextView(this);
        cartTitle.setText("BILL ITEMS");
        cartTitle.setTextSize(18);
        cartTitle.setTypeface(null, Typeface.BOLD);
        cartTitle.setPadding(0, 12, 0, 10);
        main.addView(cartTitle);

        ScrollView cartScroll = new ScrollView(this);

        cartLayout = new LinearLayout(this);
        cartLayout.setOrientation(LinearLayout.VERTICAL);

        cartScroll.addView(cartLayout);

        main.addView(
                cartScroll,
                new LinearLayout.LayoutParams(
                        -1,
                        0,
                        1
                )
        );

        // TOTAL

        totalText = new TextView(this);
        totalText.setText("Grand Total: Rs. 0.00");
        totalText.setTextSize(22);
        totalText.setTypeface(null, Typeface.BOLD);
        totalText.setPadding(0, 12, 0, 12);
        main.addView(totalText);

        Button saveButton = new Button(this);
        saveButton.setText("SAVE BILL");
        main.addView(saveButton);

        Button clearButton = new Button(this);
        clearButton.setText("CLEAR CART");
        main.addView(clearButton);

        // SEARCH LISTENER

        productCode.addTextChangedListener(new TextWatcher() {

            @Override
            public void beforeTextChanged(
                    CharSequence s,
                    int start,
                    int count,
                    int after) {
            }

            @Override
            public void onTextChanged(
                    CharSequence s,
                    int start,
                    int before,
                    int count) {

                if (selectingProduct) {
                    return;
                }

                selectedSku = "";
                selectedProductText.setText(
                        "No Product Selected"
                );

                searchProducts(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        addButton.setOnClickListener(v -> addProduct());

        saveButton.setOnClickListener(v -> saveBill());

        clearButton.setOnClickListener(v -> clearCart());

        setContentView(main);
    }

    // SEARCH PRODUCTS BY NAME OR SKU

    private void searchProducts(String query) {

        searchResultsLayout.removeAllViews();

        String search = query.trim();

        if (search.isEmpty()) {
            return;
        }

        android.database.Cursor cursor = null;

        try {

            cursor = database.getReadableDatabase().query(
                    "products",
                    new String[]{
                            "sku",
                            "name",
                            "sale_price",
                            "quantity"
                    },
                    "name LIKE ? OR sku LIKE ?",
                    new String[]{
                            "%" + search + "%",
                            "%" + search + "%"
                    },
                    null,
                    null,
                    "name ASC",
                    "20"
            );

            if (!cursor.moveToFirst()) {

                TextView empty = new TextView(this);
                empty.setText("No Products Found");
                empty.setPadding(10, 10, 10, 10);

                searchResultsLayout.addView(empty);
                return;
            }

            do {

                String sku = cursor.getString(0);
                String name = cursor.getString(1);
                double price = cursor.getDouble(2);
                int stock = cursor.getInt(3);

                TextView result = new TextView(this);

                result.setText(
                        name +
                        "\nCode: " + sku +
                        " | Price: Rs. " +
                        String.format(Locale.US, "%.2f", price) +
                        " | Stock: " + stock
                );

                result.setTextSize(15);
                result.setTextColor(Color.BLACK);
                result.setPadding(12, 12, 12, 12);
                result.setBackgroundColor(
                        Color.rgb(230, 238, 248)
                );

                LinearLayout.LayoutParams params =
                        new LinearLayout.LayoutParams(
                                -1,
                                -2
                        );

                params.setMargins(0, 3, 0, 3);

                searchResultsLayout.addView(
                        result,
                        params
                );

                result.setOnClickListener(v -> {

                    selectingProduct = true;

                    selectedSku = sku;

                    productCode.setText(name);

                    selectedProductText.setText(
                            "Selected: " + name +
                            " (" + sku + ")"
                    );

                    searchResultsLayout.removeAllViews();

                    selectingProduct = false;

                    productQty.requestFocus();
                });

            } while (cursor.moveToNext());

        } catch (Exception e) {

            showMessage(
                    "Search Error: " + e.getMessage()
            );

        } finally {

            if (cursor != null) {
                cursor.close();
            }
        }
    }

    // ADD PRODUCT

    private void addProduct() {

        String code = selectedSku;

        if (code.isEmpty()) {

            String entered = productCode.getText()
                    .toString()
                    .trim()
                    .toUpperCase(Locale.US);

            if (entered.isEmpty()) {
                showMessage("Select a Product First");
                return;
            }

            code = entered;
        }

        String qtyText = productQty.getText()
                .toString()
                .trim();

        if (qtyText.isEmpty()) {
            showMessage("Enter Quantity");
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

            cursor = database.getReadableDatabase().query(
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

            int stock = cursor.getInt(3);

            int alreadyAdded = 0;

            for (ProductDatabaseHelper.SaleItem item : cart) {

                if (item.sku.equals(code)) {
                    alreadyAdded += item.quantity;
                }
            }

            if (qty + alreadyAdded > stock) {

                showMessage(
                        "Insufficient Stock: " + stock
                );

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
                        new ProductDatabaseHelper.SaleItem(
                                code,
                                qty
                        )
                );
            }

            selectedSku = "";

            productCode.setText("");
            productQty.setText("");

            selectedProductText.setText(
                    "No Product Selected"
            );

            searchResultsLayout.removeAllViews();

            refreshCart();

            showMessage("Product Added");

        } catch (Exception e) {

            showMessage(
                    "Error: " + e.getMessage()
            );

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
                        new String[]{
                                "name",
                                "sale_price"
                        },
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

        cartTitle.setText(
                "BILL ITEMS (" + cart.size() + ")"
        );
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
        selectedSku = "";

        refreshCart();

        productCode.setText("");
        productQty.setText("");

        selectedProductText.setText(
                "No Product Selected"
        );

        searchResultsLayout.removeAllViews();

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