package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.*;
import android.database.Cursor;

public class ProductActivity extends Activity {

    ProductDatabaseHelper database;

    EditText sku, name, purchase, sale, quantity, minStock;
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

            String productName =
                name.getText().toString().trim();

            String purchaseText =
                purchase.getText().toString().trim();

            String saleText =
                sale.getText().toString().trim();

            String quantityText =
                quantity.getText().toString().trim();

            String minStockText =
                minStock.getText().toString().trim();

            if (productName.isEmpty()
                || purchaseText.isEmpty()
                || saleText.isEmpty()
                || quantityText.isEmpty()
                || minStockText.isEmpty()) {

                Toast.makeText(this,
                    "Fill all fields",
                    Toast.LENGTH_SHORT).show();

                return;
            }

            double purchasePrice =
                Double.parseDouble(purchaseText);

            double salePrice =
                Double.parseDouble(saleText);

            int stock =
                Integer.parseInt(quantityText);

            int minimum =
                Integer.parseInt(minStockText);

            if (purchasePrice < 0 || salePrice < 0
                || stock < 0 || minimum < 0) {

                Toast.makeText(this,
                    "Values cannot be negative",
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

                Toast.makeText(this,
                    "Product save failed",
                    Toast.LENGTH_SHORT).show();

                updateNextCode();
                return;
            }

            Toast.makeText(this,
                "Product saved: " + code,
                Toast.LENGTH_SHORT).show();

            name.setText("");
            purchase.setText("");
            sale.setText("");
            quantity.setText("");
            minStock.setText("");

            updateNextCode();

            loadProducts();

        } catch (NumberFormatException e) {

            Toast.makeText(this,
                "Enter valid prices and quantities",
                Toast.LENGTH_SHORT).show();
        }
    }

    void loadProducts() {

        productList.removeAllViews();

        Cursor cursor = database.getAllProducts();

        try {

            while (cursor.moveToNext()) {

                String item =
                    cursor.getString(
                        cursor.getColumnIndexOrThrow("sku")
                    )
                    + " - "
                    + cursor.getString(
                        cursor.getColumnIndexOrThrow("name")
                    )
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

                productList.addView(row);
            }

        } finally {

            cursor.close();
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
