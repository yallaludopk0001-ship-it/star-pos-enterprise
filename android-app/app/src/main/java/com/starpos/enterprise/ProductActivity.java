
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
        sku.setText(generateProductCode());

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
        loadProducts();
    }

    EditText addInput(LinearLayout layout, String hint) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);
        layout.addView(input);
        return input;
    }

    String generateProductCode() {
        Cursor cursor = database.getAllProducts();

        int max = 0;

        try {
            while (cursor.moveToNext()) {
                String code = cursor.getString(
                    cursor.getColumnIndexOrThrow("sku")
                );

                if (code != null && code.startsWith("PRD-")) {
                    try {
                        int number = Integer.parseInt(
                            code.substring(4)
                        );

                        if (number > max) {
                            max = number;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        } finally {
            cursor.close();
        }

        return String.format(
            java.util.Locale.US,
            "PRD-%04d",
            max + 1
        );
    }

    void saveProduct() {
        try {
            String code = sku.getText().toString().trim();
            String productName = name.getText().toString().trim();

            if (productName.isEmpty()
                || purchase.getText().toString().trim().isEmpty()
                || sale.getText().toString().trim().isEmpty()
                || quantity.getText().toString().trim().isEmpty()
                || minStock.getText().toString().trim().isEmpty()) {

                Toast.makeText(this, "Fill all fields",
                    Toast.LENGTH_SHORT).show();
                return;
            }

            long result = database.addProduct(
                code,
                productName,
                Double.parseDouble(purchase.getText().toString()),
                Double.parseDouble(sale.getText().toString()),
                Integer.parseInt(quantity.getText().toString()),
                Integer.parseInt(minStock.getText().toString())
            );

            if (result == -1) {
                Toast.makeText(this, "Product code already exists",
                    Toast.LENGTH_SHORT).show();
                return;
            }

            Toast.makeText(this, "Product saved: " + code,
                Toast.LENGTH_SHORT).show();

            name.setText("");
            purchase.setText("");
            sale.setText("");
            quantity.setText("");
            minStock.setText("");

            sku.setText(generateProductCode());

            loadProducts();

        } catch (NumberFormatException e) {
            Toast.makeText(this, "Enter valid prices and quantities",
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

                productList.addView(row);
            }
        } finally {
            cursor.close();
        }
    }
}
