package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Typeface;
import android.view.View;
import android.widget.*;

import java.util.ArrayList;

public class BillingActivity extends Activity {

    ProductDatabaseHelper database;

    EditText productCode, productQty;
    TextView cartText, totalText;
    LinearLayout cartLayout;

    ArrayList<String> cartItems = new ArrayList<>();
    double grandTotal = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(20, 20, 20, 20);

        TextView heading = new TextView(this);
        heading.setText("STAR POS - SALES & BILLING");
        heading.setTextSize(22);
        heading.setTypeface(null, Typeface.BOLD);
        main.addView(heading);

        productCode = new EditText(this);
        productCode.setHint("Product Code (مثلاً PRD-0001)");
        main.addView(productCode);

        productQty = new EditText(this);
        productQty.setHint("Quantity");
        productQty.setInputType(2);
        main.addView(productQty);

        Button addButton = new Button(this);
        addButton.setText("ADD TO BILL");
        main.addView(addButton);

        cartText = new TextView(this);
        cartText.setText("BILL ITEMS");
        cartText.setTextSize(18);
        cartText.setTypeface(null, Typeface.BOLD);
        main.addView(cartText);

        ScrollView scroll = new ScrollView(this);
        cartLayout = new LinearLayout(this);
        cartLayout.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(cartLayout);
        main.addView(scroll, new LinearLayout.LayoutParams(
                -1, 0, 1
        ));

        totalText = new TextView(this);
        totalText.setText("Grand Total: Rs. 0");
        totalText.setTextSize(22);
        totalText.setTypeface(null, Typeface.BOLD);
        main.addView(totalText);

        addButton.setOnClickListener(v -> addProduct());

        setContentView(main);
    }

    private void addProduct() {

        String code = productCode.getText().toString().trim();
        String qtyText = productQty.getText().toString().trim();

        if (code.isEmpty() || qtyText.isEmpty()) {
            Toast.makeText(this, "Enter Product Code and Quantity",
                    Toast.LENGTH_SHORT).show();
            return;
        }

        int qty;

        try {
            qty = Integer.parseInt(qtyText);
        } catch (Exception e) {
            Toast.makeText(this, "Invalid Quantity",
                    Toast.LENGTH_SHORT).show();
            return;
        }

        if (qty <= 0) {
            Toast.makeText(this, "Quantity must be greater than zero",
                    Toast.LENGTH_SHORT).show();
            return;
        }

        SQLiteDatabase db = database.getReadableDatabase();

        Cursor cursor = db.query(
                "products",
                new String[]{"sku", "name", "sale_price", "quantity"},
                "sku = ?",
                new String[]{code},
                null, null, null
        );

        if (cursor.moveToFirst()) {

            String name = cursor.getString(1);
            double price = cursor.getDouble(2);
            int stock = cursor.getInt(3);

            if (qty > stock) {
                Toast.makeText(this, "Insufficient Stock: " + stock,
                        Toast.LENGTH_SHORT).show();
                cursor.close();
                return;
            }

            double amount = price * qty;

            String item = name + " | " + qty +
                    " x Rs." + price + " = Rs." + amount;

            cartItems.add(item);
            grandTotal += amount;

            TextView itemView = new TextView(this);
            itemView.setText(item);
            itemView.setTextSize(16);
            itemView.setPadding(5, 12, 5, 12);
            cartLayout.addView(itemView);

            totalText.setText("Grand Total: Rs. " + grandTotal);

            productCode.setText("");
            productQty.setText("");

            Toast.makeText(this, "Product Added",
                    Toast.LENGTH_SHORT).show();

        } else {
            Toast.makeText(this, "Product Not Found",
                    Toast.LENGTH_SHORT).show();
        }

        cursor.close();
    }
}