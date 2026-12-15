package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.*;
import android.database.Cursor;
import android.text.InputType;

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
        title.setText("STAR POS - PRODUCTS");
        title.setTextSize(25);
        title.setTextColor(Color.rgb(20,50,90));
        title.setGravity(Gravity.CENTER);
        layout.addView(title);

        sku = addInput(layout, "Product Code / SKU", false);
        name = addInput(layout, "Product Name", false);
        purchase = addInput(layout, "Purchase Price", true);
        sale = addInput(layout, "Sale Price", true);
        quantity = addInput(layout, "Opening Stock", true);
        minStock = addInput(layout, "Minimum Stock Alert", true);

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
        loadProducts();
    }

    EditText addInput(LinearLayout layout,
                      String hint, boolean numeric) {

        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);

        if (numeric) {
            input.setInputType(
                InputType.TYPE_CLASS_NUMBER |
                InputType.TYPE_NUMBER_FLAG_DECIMAL
            );
        }

        layout.addView(input);
        return input;
    }

    void saveProduct() {
        try {
            String code = sku.getText().toString().trim();
            String productName = name.getText().toString().trim();

            if (code.isEmpty() || productName.isEmpty()
                || purchase.getText().toString().trim().isEmpty()
                || sale.getText().toString().trim().isEmpty()
                || quantity.getText().toString().trim().isEmpty()
                || minStock.getText().toString().trim().isEmpty()) {

                Toast.makeText(this, "Fill all fields",
                    Toast.LENGTH_SHORT).show();
                return;
            }

            double purchasePrice =
                Double.parseDouble(purchase.getText().toString());

            double salePrice =
                Double.parseDouble(sale.getText().toString());

            int stock =
                Integer.parseInt(quantity.getText().toString());

            int minimum =
                Integer.parseInt(minStock.getText().toString());

            if (purchasePrice < 0 || salePrice < 0
                || stock < 0 || minimum < 0) {
                Toast.makeText(this, "Negative values not allowed",
                    Toast.LENGTH_SHORT).show();
                return;
            }

            long result = database.addProduct(
                code, productName, purchasePrice,
                salePrice, stock, minimum
            );

            if (result == -1) {
                Toast.makeText(this,
                    "Product code already exists",
                    Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Product saved",
                    Toast.LENGTH_SHORT).show();

                sku.setText("");
                name.setText("");
                purchase.setText("");
                sale.setText("");
                quantity.setText("");
                minStock.setText("");

                loadProducts();
            }

        } catch (NumberFormatException e) {
            Toast.makeText(this, "Enter valid numbers",
                Toast.LENGTH_SHORT).show();
        }
    }

    void loadProducts() {
        productList.removeAllViews();

        Cursor cursor = database.getAllProducts();

        try {
            while (cursor.moveToNext()) {

                String item =
                    cursor.getString(cursor.getColumnIndexOrThrow("sku"))
                    + " - "
                    + cursor.getString(cursor.getColumnIndexOrThrow("name"))
                    + "\nStock: "
                    + cursor.getInt(cursor.getColumnIndexOrThrow("quantity"))
                    + " | Sale Price: Rs. "
                    + cursor.getDouble(cursor.getColumnIndexOrThrow("sale_price"));

                TextView row = new TextView(this);
                row.setText(item);
                row.setTextSize(16);
                row.setTextColor(Color.DKGRAY);
                row.setPadding(12,15,12,15);
                row.setBackgroundColor(Color.WHITE);

                productList.addView(row);
            }
        } finally {
            cursor.close();
        }
    }
}