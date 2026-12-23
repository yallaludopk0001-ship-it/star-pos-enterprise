
package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.database.Cursor;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.Editable;

public class ProductActivity extends Activity {

    ProductDatabaseHelper database;

    EditText sku, name, purchase, sale, quantity, minStock, search;
    EditText barcode, packSize;
    LinearLayout productList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        ScrollView scroll = new ScrollView(this);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(20,20,20,20);
        layout.setBackgroundColor(Color.rgb(242,245,250));

        scroll.addView(layout);

        TextView title = new TextView(this);
        title.setText("STAR POS - Products");
        title.setTextSize(25);
        title.setTextColor(Color.rgb(20,50,90));
        title.setGravity(Gravity.CENTER);
        layout.addView(title);

        TextView searchTitle = new TextView(this);
        searchTitle.setText("SEARCH PRODUCTS");
        searchTitle.setTextSize(18);
        searchTitle.setTextColor(Color.rgb(20,50,90));
        layout.addView(searchTitle);

        search = addInput(layout, "Search by Name or Code");

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(
                CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(
                CharSequence s, int start, int before, int count) {
                loadProducts(s.toString());
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        sku = addInput(layout, "Auto Product Code");
        sku.setFocusable(false);
        sku.setClickable(false);

        name = addInput(layout, "Product Name");
        purchase = addInput(layout, "Purchase Price");
        sale = addInput(layout, "Sale Price");
        quantity = addInput(layout, "Opening Stock");
        minStock = addInput(layout, "Minimum Stock Alert");
        barcode = addInput(layout, "Barcode (optional)");
        barcode.setInputType(InputType.TYPE_CLASS_NUMBER);
        packSize = addInput(layout, "Pack Size (default 1)");
        packSize.setInputType(
            InputType.TYPE_CLASS_NUMBER |
            InputType.TYPE_NUMBER_FLAG_DECIMAL
        );

        Button add = new Button(this);
        add.setText("ADD PRODUCT");
        layout.addView(add);

        TextView heading = new TextView(this);
        heading.setText("PRODUCT LIST - TAP TO MANAGE");
        heading.setTextSize(20);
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
            String p = purchase.getText().toString().trim();
            String s = sale.getText().toString().trim();
            String q = quantity.getText().toString().trim();
            String m = minStock.getText().toString().trim();

            if (productName.isEmpty() || p.isEmpty()
                || s.isEmpty() || q.isEmpty() || m.isEmpty()) {
                Toast.makeText(this, "Fill all fields",
                    Toast.LENGTH_SHORT).show();
                return;
            }

            double pp = Double.parseDouble(p);
            double sp = Double.parseDouble(s);
            int stock = Integer.parseInt(q);
            int minimum = Integer.parseInt(m);

            if (pp < 0 || sp < 0 || stock < 0 || minimum < 0) {
                Toast.makeText(this, "Negative values not allowed",
                    Toast.LENGTH_SHORT).show();
                return;
            }

            String barcodeValue = barcode.getText().toString().trim();

            double pack = 1;
            String packText = packSize.getText().toString().trim();
            if (!packText.isEmpty()) {
                pack = Double.parseDouble(packText);
            }
            if (pack <= 0) {
                Toast.makeText(this, "Pack size must be greater than 0",
                    Toast.LENGTH_SHORT).show();
                return;
            }

            String code = database.addProductAuto(
                productName, pp, sp, stock, minimum,
                barcodeValue, pack
            );

            if (code == null) {
                Toast.makeText(this, "Product save failed",
                    Toast.LENGTH_SHORT).show();
                updateNextCode();
                return;
            }

            Toast.makeText(this, "Saved: " + code,
                Toast.LENGTH_SHORT).show();

            name.setText("");
            purchase.setText("");
            sale.setText("");
            quantity.setText("");
            minStock.setText("");
            barcode.setText("");
            packSize.setText("");

            updateNextCode();
            loadProducts(search.getText().toString());

        } catch (NumberFormatException e) {
            Toast.makeText(this, "Enter valid values",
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

                int id = cursor.getInt(
                    cursor.getColumnIndexOrThrow("id")
                );

                String code = cursor.getString(
                    cursor.getColumnIndexOrThrow("sku")
                );

                String productName = cursor.getString(
                    cursor.getColumnIndexOrThrow("name")
                );

                int stock = cursor.getInt(
                    cursor.getColumnIndexOrThrow("quantity")
                );

                double price = cursor.getDouble(
                    cursor.getColumnIndexOrThrow("sale_price")
                );

                String barcodeValue = cursor.getString(
                    cursor.getColumnIndexOrThrow("barcode")
                );

                double packValue = cursor.getDouble(
                    cursor.getColumnIndexOrThrow("pack_size")
                );

                String query = keyword.trim().toLowerCase();

                if (!code.toLowerCase().contains(query)
                    && !productName.toLowerCase().contains(query)
                    && (barcodeValue == null
                        || !barcodeValue.toLowerCase().contains(query))) {
                    continue;
                }

                found++;

                TextView row = new TextView(this);

                row.setText(
                    code + " - " + productName
                    + "\nStock: " + stock
                    + " | Sale Price: Rs. " + price
                    + "\nBarcode: "
                    + (barcodeValue == null || barcodeValue.isEmpty()
                        ? "-" : barcodeValue)
                    + " | Pack: "
                    + (packValue <= 0 ? 1 : packValue)
                    + "\nTap to Manage"
                );

                row.setTextSize(16);
                row.setTextColor(Color.DKGRAY);
                row.setPadding(15,18,15,18);
                row.setBackgroundColor(Color.WHITE);

                LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    );

                params.setMargins(0,5,0,5);
                productList.addView(row, params);

                row.setOnClickListener(v ->
                    editProduct(id, code)
                );
            }

        } finally {
            cursor.close();
        }

        if (found == 0) {
            TextView empty = new TextView(this);
            empty.setText("No Products Found");
            empty.setTextSize(16);
            empty.setPadding(12,20,12,20);
            productList.addView(empty);
        }
    }

    void editProduct(int id, String code) {

        Cursor cursor = database.getReadableDatabase().query(
            "products",
            null,
            "id=?",
            new String[]{String.valueOf(id)},
            null, null, null
        );

        if (!cursor.moveToFirst()) {
            cursor.close();
            return;
        }

        String oldName = cursor.getString(
            cursor.getColumnIndexOrThrow("name")
        );

        double oldPurchase = cursor.getDouble(
            cursor.getColumnIndexOrThrow("purchase_price")
        );

        double oldSale = cursor.getDouble(
            cursor.getColumnIndexOrThrow("sale_price")
        );

        int oldStock = cursor.getInt(
            cursor.getColumnIndexOrThrow("quantity")
        );

        int oldMinimum = cursor.getInt(
            cursor.getColumnIndexOrThrow("min_stock")
        );

        String oldBarcode = cursor.getString(
            cursor.getColumnIndexOrThrow("barcode")
        );

        double oldPackSize = cursor.getDouble(
            cursor.getColumnIndexOrThrow("pack_size")
        );

        if (oldPackSize <= 0) {
            oldPackSize = 1;
        }

        cursor.close();

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(20,10,20,10);

        TextView codeView = new TextView(this);
        codeView.setText("Product Code: " + code);
        codeView.setTextSize(17);
        form.addView(codeView);

        EditText editName = addInput(form, "Product Name");
        editName.setText(oldName);

        EditText editPurchase = addInput(form, "Purchase Price");
        editPurchase.setText(String.valueOf(oldPurchase));

        EditText editSale = addInput(form, "Sale Price");
        editSale.setText(String.valueOf(oldSale));

        EditText editStock = addInput(form, "Stock Quantity");
        editStock.setText(String.valueOf(oldStock));

        EditText editMinimum = addInput(form, "Minimum Stock");
        editMinimum.setText(String.valueOf(oldMinimum));

        EditText editBarcode = addInput(form, "Barcode (optional)");
        editBarcode.setText(oldBarcode == null ? "" : oldBarcode);

        EditText editPackSize = addInput(form, "Pack Size");
        editPackSize.setText(String.valueOf(oldPackSize));

        ScrollView dialogScroll = new ScrollView(this);
        dialogScroll.addView(form);

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("EDIT PRODUCT")
            .setView(dialogScroll)
            .setPositiveButton("UPDATE", null)
            .setNegativeButton("CANCEL", null)
            .setNeutralButton("DELETE", null)
            .create();

        dialog.setOnShowListener(d -> {

            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {

                try {
                    String n = editName.getText().toString().trim();
                    String p = editPurchase.getText().toString().trim();
                    String s = editSale.getText().toString().trim();
                    String q = editStock.getText().toString().trim();
                    String m = editMinimum.getText().toString().trim();

                    if (n.isEmpty() || p.isEmpty() || s.isEmpty()
                        || q.isEmpty() || m.isEmpty()) {
                        Toast.makeText(this, "Fill all fields",
                            Toast.LENGTH_SHORT).show();
                        return;
                    }

                    double pp = Double.parseDouble(p);
                    double sp = Double.parseDouble(s);
                    int stock = Integer.parseInt(q);
                    int minimum = Integer.parseInt(m);

                    if (pp < 0 || sp < 0 || stock < 0 || minimum < 0) {
                        Toast.makeText(this, "Negative values not allowed",
                            Toast.LENGTH_SHORT).show();
                        return;
                    }

                    int result = database.updateProduct(
                        id, n, pp, sp, stock, minimum
                    );

                    if (result > 0) {

                        double pack = 1;
                        String packText = editPackSize.getText()
                            .toString().trim();

                        if (!packText.isEmpty()) {
                            try {
                                pack = Double.parseDouble(packText);
                            } catch (NumberFormatException e) {
                                pack = 0;
                            }
                        }

                        if (pack <= 0) {
                            Toast.makeText(this,
                                "Pack size must be greater than 0",
                                Toast.LENGTH_SHORT).show();
                            return;
                        }

                        database.updateProductDetails(
                            id,
                            editBarcode.getText().toString(),
                            pack
                        );

                        Toast.makeText(this, "Product Updated",
                            Toast.LENGTH_SHORT).show();

                        dialog.dismiss();
                        loadProducts(search.getText().toString());

                    } else {
                        Toast.makeText(this, "Update Failed",
                            Toast.LENGTH_SHORT).show();
                    }

                } catch (NumberFormatException e) {
                    Toast.makeText(this, "Enter valid values",
                        Toast.LENGTH_SHORT).show();
                }
            });

            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                .setOnClickListener(v -> {

                new AlertDialog.Builder(this)
                    .setTitle("DELETE PRODUCT?")
                    .setMessage(
                        "Are you sure you want to delete:\n"
                        + code + " - " + oldName
                        + "\n\nThis action cannot be undone."
                    )
                    .setPositiveButton("YES, DELETE", (confirm, which) -> {

                        int result = database.deleteProduct(id);

                        if (result > 0) {
                            Toast.makeText(this, "Product Deleted",
                                Toast.LENGTH_SHORT).show();

                            dialog.dismiss();
                            loadProducts(search.getText().toString());

                        } else {
                            Toast.makeText(this, "Delete Failed",
                                Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("CANCEL", null)
                    .show();
            });
        });

        dialog.show();
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
