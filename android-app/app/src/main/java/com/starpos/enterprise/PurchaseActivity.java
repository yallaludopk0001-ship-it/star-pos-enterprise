
package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.graphics.Typeface;
import android.widget.*;

import android.database.Cursor;
import android.text.InputType;

import java.util.ArrayList;
import java.util.Locale;

public class PurchaseActivity extends Activity {

    ProductDatabaseHelper database;

    Spinner supplierSpinner;
    EditText skuInput, quantityInput, priceInput, paidInput;

    TextView cartText, totalText, dueText;
    LinearLayout layout;
    ListView historyList;

    ArrayList<Integer> supplierIds = new ArrayList<>();
    ArrayList<String> supplierNames = new ArrayList<>();

    ArrayList<ProductDatabaseHelper.PurchaseItem> cart =
        new ArrayList<>();

    double cartTotal = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        ScrollView scroll = new ScrollView(this);

        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(16, 16, 16, 16);

        scroll.addView(layout);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("STAR POS - PURCHASE MANAGEMENT");
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        layout.addView(title);

        addLabel("SELECT SUPPLIER");

        supplierSpinner = new Spinner(this);
        layout.addView(supplierSpinner);

        Button refreshSuppliers = new Button(this);
        refreshSuppliers.setText("REFRESH SUPPLIERS");
        layout.addView(refreshSuppliers);

        refreshSuppliers.setOnClickListener(v -> loadSuppliers());

        addLabel("PRODUCT CODE / SKU");

        skuInput = addInput("Example: PRD-0001");

        Button selectProduct = new Button(this);
        selectProduct.setText("SELECT PRODUCT");
        layout.addView(selectProduct);

        selectProduct.setOnClickListener(v -> showProducts());

        addLabel("PURCHASE QUANTITY");

        quantityInput = addInput("Enter quantity");
        quantityInput.setInputType(InputType.TYPE_CLASS_NUMBER);

        addLabel("PURCHASE PRICE PER UNIT");

        priceInput = addInput("Enter purchase price");
        priceInput.setInputType(
            InputType.TYPE_CLASS_NUMBER |
            InputType.TYPE_NUMBER_FLAG_DECIMAL
        );

        Button addItem = new Button(this);
        addItem.setText("ADD TO PURCHASE CART");
        layout.addView(addItem);

        addItem.setOnClickListener(v -> addToCart());

        addLabel("PURCHASE CART");

        cartText = new TextView(this);
        cartText.setText("No products added");
        cartText.setTextSize(15);
        layout.addView(cartText);

        Button clearCartButton = new Button(this);
        clearCartButton.setText("CLEAR CART");
        layout.addView(clearCartButton);

        clearCartButton.setOnClickListener(v -> clearCart());

        addLabel("PURCHASE TOTAL");

        totalText = new TextView(this);
        totalText.setTextSize(20);
        totalText.setTypeface(null, Typeface.BOLD);
        layout.addView(totalText);

        addLabel("PAID AMOUNT");

        paidInput = addInput("Enter paid amount");
        paidInput.setInputType(
            InputType.TYPE_CLASS_NUMBER |
            InputType.TYPE_NUMBER_FLAG_DECIMAL
        );

        addLabel("REMAINING DUE");

        dueText = new TextView(this);
        dueText.setTextSize(20);
        dueText.setTypeface(null, Typeface.BOLD);
        layout.addView(dueText);

        paidInput.addTextChangedListener(
            new android.text.TextWatcher() {

                public void beforeTextChanged(
                    CharSequence s, int start, int count, int after) {}

                public void onTextChanged(
                    CharSequence s, int start, int before, int count) {
                    updateTotals();
                }

                public void afterTextChanged(
                    android.text.Editable s) {}
            }
        );

        Button savePurchase = new Button(this);
        savePurchase.setText("SAVE PURCHASE");
        layout.addView(savePurchase);

        savePurchase.setOnClickListener(v -> savePurchase());

        addLabel("PURCHASE HISTORY");

        Button historyButton = new Button(this);
        historyButton.setText("REFRESH PURCHASE HISTORY");
        layout.addView(historyButton);

        historyList = new ListView(this);

        layout.addView(
            historyList,
            new LinearLayout.LayoutParams(-1, 450)
        );

        historyButton.setOnClickListener(v -> loadHistory());

        loadSuppliers();
        updateTotals();
        loadHistory();
    }

    private void addLabel(String text) {

        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(15);
        label.setTypeface(null, Typeface.BOLD);
        label.setPadding(0, 12, 0, 5);

        layout.addView(label);
    }

    private EditText addInput(String hint) {

        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(true);

        layout.addView(input);

        return input;
    }

    // LOAD SUPPLIERS

    private void loadSuppliers() {

        supplierIds.clear();
        supplierNames.clear();

        Cursor cursor = database.getAllSuppliers();

        try {

            while (cursor.moveToNext()) {

                supplierIds.add(
                    cursor.getInt(
                        cursor.getColumnIndexOrThrow("id")
                    )
                );

                supplierNames.add(
                    cursor.getString(
                        cursor.getColumnIndexOrThrow("name")
                    ) + " (" +
                    cursor.getString(
                        cursor.getColumnIndexOrThrow("supplier_code")
                    ) + ")"
                );
            }

        } finally {
            cursor.close();
        }

        if (supplierNames.isEmpty()) {
            supplierNames.add("No supplier available");
        }

        ArrayAdapter<String> adapter =
            new ArrayAdapter<>(
                this,
                android.R.layout.simple_spinner_item,
                supplierNames
            );

        adapter.setDropDownViewResource(
            android.R.layout.simple_spinner_dropdown_item
        );

        supplierSpinner.setAdapter(adapter);
    }

    // SHOW PRODUCTS

    private void showProducts() {

        ArrayList<String> names = new ArrayList<>();
        ArrayList<String> codes = new ArrayList<>();

        Cursor cursor = database.getAllProducts();

        try {

            while (cursor.moveToNext()) {

                String sku = cursor.getString(
                    cursor.getColumnIndexOrThrow("sku")
                );

                String name = cursor.getString(
                    cursor.getColumnIndexOrThrow("name")
                );

                int quantity = cursor.getInt(
                    cursor.getColumnIndexOrThrow("quantity")
                );

                codes.add(sku);

                names.add(
                    sku + " | " + name +
                    " | Stock: " + quantity
                );
            }

        } finally {
            cursor.close();
        }

        if (names.isEmpty()) {
            showMessage("No products available");
            return;
        }

        new AlertDialog.Builder(this)
            .setTitle("SELECT PRODUCT")
            .setItems(
                names.toArray(new String[0]),
                (dialog, which) -> {
                    skuInput.setText(codes.get(which));
                }
            )
            .setNegativeButton("CANCEL", null)
            .show();
    }

    // ADD PRODUCT TO CART

    private void addToCart() {

        if (skuInput.getText().toString().trim().isEmpty()) {
            skuInput.setError("Enter or select product");
            return;
        }

        int quantity;
        double price;

        try {

            quantity = Integer.parseInt(
                quantityInput.getText().toString().trim()
            );

            price = Double.parseDouble(
                priceInput.getText().toString().trim()
            );

        } catch (Exception e) {
            showMessage("Enter valid quantity and price");
            return;
        }

        if (quantity <= 0 || price < 0) {
            showMessage("Invalid quantity or price");
            return;
        }

        String sku = skuInput.getText().toString().trim();

        Cursor cursor = database.searchProducts(sku);

        boolean found = false;
        String actualSku = null;

        try {

            while (cursor.moveToNext()) {

                String productSku = cursor.getString(
                    cursor.getColumnIndexOrThrow("sku")
                );

                if (productSku.equalsIgnoreCase(sku)) {
                    actualSku = productSku;
                    found = true;
                    break;
                }
            }

        } finally {
            cursor.close();
        }

        if (!found) {
            showMessage("Product not found");
            return;
        }

        cart.add(
            new ProductDatabaseHelper.PurchaseItem(
                actualSku, quantity, price
            )
        );

        skuInput.setText("");
        quantityInput.setText("");
        priceInput.setText("");

        updateCart();
    }

    // UPDATE CART

    private void updateCart() {

        StringBuilder text = new StringBuilder();

        cartTotal = 0;

        for (int i = 0; i < cart.size(); i++) {

            ProductDatabaseHelper.PurchaseItem item =
                cart.get(i);

            double lineTotal =
                item.quantity * item.purchasePrice;

            cartTotal += lineTotal;

            text.append(i + 1)
                .append(". ")
                .append(item.sku)
                .append("\nQty: ")
                .append(item.quantity)
                .append(" | Price: Rs. ")
                .append(item.purchasePrice)
                .append(" | Total: Rs. ")
                .append(lineTotal)
                .append("\n\n");
        }

        if (cart.isEmpty()) {
            text.append("No products added");
        }

        cartText.setText(text.toString());

        updateTotals();
    }

    // UPDATE TOTAL AND DUE

    private void updateTotals() {

        totalText.setText(
            String.format(
                Locale.US,
                "Rs. %.2f",
                cartTotal
            )
        );

        double paid = 0;

        try {

            String value = paidInput.getText().toString().trim();

            if (!value.isEmpty()) {
                paid = Double.parseDouble(value);
            }

        } catch (Exception ignored) {
        }

        dueText.setText(
            String.format(
                Locale.US,
                "Rs. %.2f",
                cartTotal - paid
            )
        );
    }

    // CLEAR CART

    private void clearCart() {

        cart.clear();
        cartTotal = 0;

        paidInput.setText("");

        updateCart();
    }

    // SAVE PURCHASE

    private void savePurchase() {

        if (supplierIds.isEmpty()) {
            showMessage("Please add a supplier first");
            return;
        }

        int selected =
            supplierSpinner.getSelectedItemPosition();

        if (selected < 0 || selected >= supplierIds.size()) {
            showMessage("Select a valid supplier");
            return;
        }

        if (cart.isEmpty()) {
            showMessage("Purchase cart is empty");
            return;
        }

        double paid = 0;

        try {

            String value = paidInput.getText().toString().trim();

            if (!value.isEmpty()) {
                paid = Double.parseDouble(value);
            }

        } catch (Exception e) {
            showMessage("Invalid paid amount");
            return;
        }

        if (paid < 0 || paid > cartTotal) {
            showMessage("Paid amount must be between zero and total");
            return;
        }

        // FINAL VALUE FOR LAMBDA
        final double paidAmount = paid;

        new AlertDialog.Builder(this)
            .setTitle("CONFIRM PURCHASE")
            .setMessage(
                "Supplier: " +
                supplierNames.get(selected) +
                "\nTotal: Rs. " + cartTotal +
                "\nPaid: Rs. " + paidAmount +
                "\nDue: Rs. " + (cartTotal - paidAmount) +
                "\n\nSave this purchase?"
            )
            .setPositiveButton("SAVE", (dialog, which) -> {

                ProductDatabaseHelper.PurchaseResult result =
                    database.savePurchase(
                        supplierIds.get(selected),
                        cart,
                        paidAmount
                    );

                if (result.success) {

                    showMessage(
                        "Purchase saved: " +
                        result.purchaseNumber +
                        "\nTotal: Rs. " + result.total +
                        "\nDue: Rs. " + result.due
                    );

                    clearCart();
                    loadHistory();

                } else {

                    showMessage(result.message);
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    // PURCHASE HISTORY

    private void loadHistory() {

        Cursor cursor = database.getPurchaseHistory();

        ArrayList<String> history = new ArrayList<>();
        ArrayList<Long> purchaseIds = new ArrayList<>();

        try {

            while (cursor.moveToNext()) {

                long id = cursor.getLong(
                    cursor.getColumnIndexOrThrow("id")
                );

                String number = cursor.getString(
                    cursor.getColumnIndexOrThrow("purchase_no")
                );

                String supplier = cursor.getString(
                    cursor.getColumnIndexOrThrow("supplier_name")
                );

                double total = cursor.getDouble(
                    cursor.getColumnIndexOrThrow("total")
                );

                double paid = cursor.getDouble(
                    cursor.getColumnIndexOrThrow("paid_amount")
                );

                double due = cursor.getDouble(
                    cursor.getColumnIndexOrThrow("due_amount")
                );

                String date = cursor.getString(
                    cursor.getColumnIndexOrThrow("created_at")
                );

                purchaseIds.add(id);

                history.add(
                    number + "\n" +
                    supplier + "\n" +
                    "Date: " + date + "\n" +
                    "Total: Rs. " + total +
                    " | Paid: Rs. " + paid +
                    " | Due: Rs. " + due
                );
            }

        } finally {
            cursor.close();
        }

        ArrayAdapter<String> adapter =
            new ArrayAdapter<>(
                this,
                android.R.layout.simple_list_item_1,
                history
            );

        historyList.setAdapter(adapter);

        historyList.setOnItemClickListener(
            (parent, view, position, id) -> {
                showPurchaseDetails(purchaseIds.get(position));
            }
        );
    }

    // PURCHASE DETAILS

    private void showPurchaseDetails(long purchaseId) {

        Cursor cursor = database.getPurchaseItems(purchaseId);

        StringBuilder details = new StringBuilder();

        try {

            while (cursor.moveToNext()) {

                String name = cursor.getString(
                    cursor.getColumnIndexOrThrow("name")
                );

                String sku = cursor.getString(
                    cursor.getColumnIndexOrThrow("sku")
                );

                int quantity = cursor.getInt(
                    cursor.getColumnIndexOrThrow("quantity")
                );

                double price = cursor.getDouble(
                    cursor.getColumnIndexOrThrow("purchase_price")
                );

                double total = cursor.getDouble(
                    cursor.getColumnIndexOrThrow("line_total")
                );

                details.append(name)
                    .append(" (")
                    .append(sku)
                    .append(")\n")
                    .append("Quantity: ")
                    .append(quantity)
                    .append("\nPrice: Rs. ")
                    .append(price)
                    .append("\nTotal: Rs. ")
                    .append(total)
                    .append("\n\n");
            }

        } finally {
            cursor.close();
        }

        new AlertDialog.Builder(this)
            .setTitle("PURCHASE DETAILS")
            .setMessage(details.toString())
            .setPositiveButton("CLOSE", null)
            .show();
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
