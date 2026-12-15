
package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.*;
import android.database.Cursor;
import android.text.TextWatcher;
import android.text.Editable;

public class ProductActivity extends Activity {

    ProductDatabaseHelper database;

    EditText sku, name, purchase, sale, quantity, minStock, search;
    LinearLayout productList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        ScrollView scroll = new ScrollView(this);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(20, 20, 20, 20);
        layout.setBackgroundColor(Color.rgb(242,245,250));

        scroll.addView(layout);

        TextView title = new TextView(this);
        title.setText("STAR POS - Products");
        title.setTextSize(25);
        title.setTextColor(Color.rgb(20,50,90));
        title.setGravity(Gravity.CENTER);
        layout.addView(title);

        // SEARCH PRODUCT

        TextView searchTitle = new TextView(this);
        searchTitle.setText("SEARCH PRODUCTS");
        searchTitle.setTextSize(18);
        searchTitle.setTextColor(Color.rgb(20,50,90));
        searchTitle.setPadding(0,20,0,5);
        layout.addView(searchTitle);

        search = addInput(layout, "Search by Name or Product Code");

        search.addTextChangedListener(new TextWatcher() {

            @Override
            public void beforeTextChanged(
                CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(
                CharSequence s, int start, int before, int count) {

                loadProducts(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        // PRODUCT FORM

        sku = addInput(layout, "Auto Product Code");
        sku.setFocusable(false);
        sku.setClickable(false);

        name = addInput(layout, "Product Name");
        purchase = addInput(layout, "Purchase Price");
        sale = addInput(layout, "Sale Price");
        quantity = addInput(layout, "Opening Stock");
        minStock = addInput(layout, "Minimum Stock Alert");

        Button add = new Button(this);
        add.setText("ADD PRODUCT");
        layout.addView(add);

        TextView heading = new TextView(this);
        heading.setText("PRODUCT LIST");
        heading.setTextSize(21);
        heading.setTextColor(Color.rgb(20,50,90));
        heading.setPadding(0,25,0,10);
        layout.addView(heading);

        productList = new LinearLayout(this);
        productList.setOrientation(LinearLayout.VERTICAL);
        layout.addView(productList);

        add.setOnClickListener(v -> saveProduct());

        setContentView(scroll);

        updateNextCode();
        loadProducts();
    }

    EditText addInput(LinearLayout layout, String hint) {

        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);

        layout.addView(input);

        return input;
    }

    void updateNextCode() {
        sku.setText(database.getNextProductCode());
    }

    void saveProduct() {

        try {

            String productName = name.getText().toString().trim();
            String purchaseText = purchase.getText().toString().trim();
            String saleText = sale.getText().toString().trim();
            String quantityText = quantity.getText().toString().trim();
            String minStockText = minStock.getText().toString().trim();

            if (productName.isEmpty()
                || purchaseText.isEmpty()
                || saleText.isEmpty()
                || quantityText.isEmpty()
                || minStockText.isEmpty()) {

                Toast.makeText(this, "Fill all fields",
                    Toast.LENGTH_SHORT).show();
                return;
            }

            double purchasePrice = Double.parseDouble(purchaseText);
            double salePrice = Double.parseDouble(saleText);
            int stock = Integer.parseInt(quantityText);
            int minimum = Integer.parseInt(minStockText);

            if (purchasePrice < 0 || salePrice < 0
                || stock < 0 || minimum < 0) {

                Toast.makeText(this, "Values cannot be negative",
                    Toast.LENGTH_SHORT).show();
                return;
            }

            String code = database.addProductAuto(
                productName,
                purchasePrice,
                salePrice,
                stock,
                minimum
            );

            if (code == null) {

                Toast.makeText(this, "Product save failed",
                    Toast.LENGTH_SHORT).show();
                updateNextCode();
                return;
            }

            Toast.makeText(this, "Product saved: " + code,
                Toast.LENGTH_SHORT).show();

            name.setText("");
            purchase.setText("");
            sale.setText("");
            quantity.setText("");
            minStock.setText("");

            updateNextCode();
            search.setText("");

            loadProducts();

        } catch (NumberFormatException e) {

            Toast.makeText(this, "Enter valid prices and quantities",
                Toast.LENGTH_SHORT).show();
        }
    }

    void loadProducts() {
        loadProducts("");
    }

    void loadProducts(String keyword) {

        productList.removeAllViews();

        Cursor cursor = database.getAllProducts();

        int found = 0;

        try {

            while (cursor.moveToNext()) {

                String code = cursor.getString(
                    cursor.getColumnIndexOrThrow("sku")
                );

                String productName = cursor.getString(
                    cursor.getColumnIndexOrThrow("name")
                );

                String query = keyword.trim().toLowerCase();

                if (!code.toLowerCase().contains(query)
                    && !productName.toLowerCase().contains(query)) {
                    continue;
                }

                found++;

                String item =
                    code + " - " + productName
                    + "\nStock: "
                    + cursor.getInt(
                        cursor.getColumnIndexOrThrow("quantity")
                    )
                    + " | Sale Price: Rs. "
                    + cursor.getDouble(
                        cursor.getColumnIndexOrThrow("sale_price")
                    );

                TextView row = new TextView(this);

                row.setText(item);
                row.setTextSize(16);
                row.setTextColor(Color.DKGRAY);
                row.setPadding(12,15,12,15);
                row.setBackgroundColor(Color.WHITE);

                LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    );

                params.setMargins(0,5,0,5);

                productList.addView(row, params);
            }

        } finally {
            cursor.close();
        }

        if (found == 0) {

            TextView empty = new TextView(this);
            empty.setText("No Products Found");
            empty.setTextSize(16);
            empty.setTextColor(Color.GRAY);
            empty.setPadding(12,20,12,20);

            productList.addView(empty);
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
