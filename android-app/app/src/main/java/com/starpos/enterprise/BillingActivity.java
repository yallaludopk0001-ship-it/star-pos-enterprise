
package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.InputType;
import android.widget.*;

import android.database.Cursor;

import java.util.ArrayList;
import java.util.Locale;

public class BillingActivity extends Activity {

    private ProductDatabaseHelper database;

    private EditText productCode;
    private EditText productQty;

    private TextView totalText;
    private TextView cartTitle;
    private TextView selectedProductText;
    private TextView itemCountText;

    private LinearLayout mainLayout;
    private LinearLayout cartLayout;
    private LinearLayout searchResultsLayout;

    private ScrollView cartScroll;

    private Button addButton;
    private Button saveButton;
    private Button clearButton;

    private final ArrayList<ProductDatabaseHelper.SaleItem> cart =
            new ArrayList<>();

    private double grandTotal = 0.0;

    private String selectedSku = "";

    private boolean selectingProduct = false;
    private boolean savingBill = false;

    private static final int MAX_SEARCH_RESULTS = 30;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        buildScreen();
        setupListeners();
        refreshCart();
    }

    // -------------------------------------------------
    // BUILD SCREEN
    // -------------------------------------------------

    private void buildScreen() {

        mainLayout = new LinearLayout(this);
        mainLayout.setOrientation(LinearLayout.VERTICAL);
        mainLayout.setPadding(16, 12, 16, 12);
        mainLayout.setBackgroundColor(
                Color.rgb(245, 247, 250)
        );

        TextView heading = new TextView(this);
        heading.setText("STAR POS");
        heading.setTextSize(25);
        heading.setTextColor(Color.rgb(20, 50, 90));
        heading.setTypeface(null, Typeface.BOLD);
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(0, 5, 0, 3);

        mainLayout.addView(heading);

        TextView subHeading = new TextView(this);
        subHeading.setText("SALES & BILLING SYSTEM");
        subHeading.setTextSize(13);
        subHeading.setTextColor(Color.GRAY);
        subHeading.setGravity(Gravity.CENTER);
        subHeading.setPadding(0, 0, 0, 12);

        mainLayout.addView(subHeading);

        buildProductSearch();
        buildQuantitySection();
        buildCartSection();
        buildTotalSection();
        buildActionButtons();

        setContentView(mainLayout);
    }

    // -------------------------------------------------
    // PRODUCT SEARCH SECTION
    // -------------------------------------------------

    private void buildProductSearch() {

        TextView label = new TextView(this);
        label.setText("SEARCH PRODUCT");
        label.setTextSize(14);
        label.setTypeface(null, Typeface.BOLD);
        label.setTextColor(Color.DKGRAY);

        mainLayout.addView(label);

        productCode = new EditText(this);
        productCode.setSingleLine(true);
        productCode.setTextSize(16);
        productCode.setHint("Product Name or Product Code");
        productCode.setInputType(
                InputType.TYPE_CLASS_TEXT
        );

        mainLayout.addView(
                productCode,
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                )
        );

        selectedProductText = new TextView(this);
        selectedProductText.setText("No Product Selected");
        selectedProductText.setTextSize(13);
        selectedProductText.setTextColor(Color.DKGRAY);
        selectedProductText.setPadding(5, 8, 5, 8);

        mainLayout.addView(selectedProductText);

        ScrollView searchScroll = new ScrollView(this);

        searchResultsLayout = new LinearLayout(this);
        searchResultsLayout.setOrientation(
                LinearLayout.VERTICAL
        );

        searchScroll.addView(searchResultsLayout);

        mainLayout.addView(
                searchScroll,
                new LinearLayout.LayoutParams(
                        -1,
                        125
                )
        );
    }

    // -------------------------------------------------
    // QUANTITY SECTION
    // -------------------------------------------------

    private void buildQuantitySection() {

        TextView label = new TextView(this);
        label.setText("QUANTITY");
        label.setTextSize(14);
        label.setTypeface(null, Typeface.BOLD);
        label.setTextColor(Color.DKGRAY);
        label.setPadding(0, 8, 0, 2);

        mainLayout.addView(label);

        productQty = new EditText(this);
        productQty.setSingleLine(true);
        productQty.setHint("Enter Quantity");
        productQty.setInputType(
                InputType.TYPE_CLASS_NUMBER
        );

        mainLayout.addView(productQty);

        addButton = new Button(this);
        addButton.setText("ADD TO BILL");

        mainLayout.addView(addButton);
    }

    // -------------------------------------------------
    // CART SECTION
    // -------------------------------------------------

    private void buildCartSection() {

        cartTitle = new TextView(this);
        cartTitle.setText("BILL ITEMS");
        cartTitle.setTextSize(18);
        cartTitle.setTextColor(
                Color.rgb(20, 50, 90)
        );
        cartTitle.setTypeface(null, Typeface.BOLD);
        cartTitle.setPadding(0, 12, 0, 3);

        mainLayout.addView(cartTitle);

        itemCountText = new TextView(this);
        itemCountText.setText("Total Items: 0");
        itemCountText.setTextSize(12);
        itemCountText.setTextColor(Color.GRAY);

        mainLayout.addView(itemCountText);

        cartScroll = new ScrollView(this);

        cartLayout = new LinearLayout(this);
        cartLayout.setOrientation(
                LinearLayout.VERTICAL
        );

        cartScroll.addView(cartLayout);

        mainLayout.addView(
                cartScroll,
                new LinearLayout.LayoutParams(
                        -1,
                        0,
                        1
                )
        );
    }

    // -------------------------------------------------
    // TOTAL SECTION
    // -------------------------------------------------

    private void buildTotalSection() {

        totalText = new TextView(this);
        totalText.setText("Grand Total: Rs. 0.00");
        totalText.setTextSize(22);
        totalText.setTextColor(
                Color.rgb(10, 90, 50)
        );
        totalText.setTypeface(null, Typeface.BOLD);
        totalText.setPadding(0, 12, 0, 12);

        mainLayout.addView(totalText);
    }

    // -------------------------------------------------
    // ACTION BUTTONS
    // -------------------------------------------------

    private void buildActionButtons() {

        saveButton = new Button(this);
        saveButton.setText("SAVE BILL");

        mainLayout.addView(saveButton);

        clearButton = new Button(this);
        clearButton.setText("CLEAR CART");

        mainLayout.addView(clearButton);
    }

    // -------------------------------------------------
    // SETUP LISTENERS
    // -------------------------------------------------

    private void setupListeners() {

        productCode.addTextChangedListener(
                new TextWatcher() {

            @Override
            public void beforeTextChanged(
                    CharSequence s,
                    int start,
                    int count,
                    int after
            ) {
            }

            @Override
            public void onTextChanged(
                    CharSequence s,
                    int start,
                    int before,
                    int count
            ) {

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
            public void afterTextChanged(
                    Editable s
            ) {
            }
        });

        addButton.setOnClickListener(
                v -> addProduct()
        );

        saveButton.setOnClickListener(
                v -> confirmSaveBill()
        );

        clearButton.setOnClickListener(
                v -> confirmClearCart()
        );
    }

    // -------------------------------------------------
    // SEARCH PRODUCTS
    // -------------------------------------------------

    private void searchProducts(String query) {

        searchResultsLayout.removeAllViews();

        String search = query.trim();

        if (search.isEmpty()) {
            return;
        }

        Cursor cursor = null;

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
                    String.valueOf(MAX_SEARCH_RESULTS)
            );

            if (!cursor.moveToFirst()) {

                showSearchMessage("No Products Found");
                return;
            }

            do {

                String sku = cursor.getString(0);
                String name = cursor.getString(1);
                double price = cursor.getDouble(2);
                int stock = cursor.getInt(3);

                addSearchResult(
                        sku,
                        name,
                        price,
                        stock
                );

            } while (cursor.moveToNext());

        } catch (Exception e) {

            showMessage(
                    "Search Error: " + getErrorMessage(e)
            );

        } finally {

            if (cursor != null) {
                cursor.close();
            }
        }
    }

    // -------------------------------------------------
    // ADD SEARCH RESULT
    // -------------------------------------------------

    private void addSearchResult(
            String sku,
            String name,
            double price,
            int stock
    ) {

        TextView result = new TextView(this);

        result.setText(
                name +
                "\nCode: " + sku +
                "\nPrice: Rs. " +
                formatMoney(price) +
                " | Stock: " + stock
        );

        result.setTextSize(14);
        result.setTextColor(Color.BLACK);
        result.setPadding(12, 10, 12, 10);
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

            productCode.setSelection(
                    productCode.getText().length()
            );

            selectedProductText.setText(
                    "Selected: " + name +
                    " (" + sku + ")"
            );

            searchResultsLayout.removeAllViews();

            selectingProduct = false;

            productQty.requestFocus();
        });
    }

    // -------------------------------------------------
    // SEARCH MESSAGE
    // -------------------------------------------------

    private void showSearchMessage(String message) {

        TextView empty = new TextView(this);
        empty.setText(message);
        empty.setTextColor(Color.GRAY);
        empty.setPadding(10, 10, 10, 10);

        searchResultsLayout.addView(empty);
    }

    // -------------------------------------------------
    // ADD PRODUCT TO CART
    // -------------------------------------------------

    private void addProduct() {

        String code = selectedSku;

        if (code == null || code.trim().isEmpty()) {

            String entered = productCode.getText()
                    .toString()
                    .trim();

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

        } catch (NumberFormatException e) {

            showMessage("Invalid Quantity");
            return;
        }

        if (qty <= 0) {
            showMessage("Quantity Must Be Greater Than Zero");
            return;
        }

        if (qty > 1000000) {
            showMessage("Quantity Is Too Large");
            return;
        }

        Cursor cursor = null;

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

            String actualSku = cursor.getString(0);
            String productName = cursor.getString(1);

            int stock = cursor.getInt(3);

            int alreadyAdded = 0;

            ProductDatabaseHelper.SaleItem existing = null;

            for (ProductDatabaseHelper.SaleItem item : cart) {

                if (item.sku.equals(actualSku)) {

                    alreadyAdded += item.quantity;
                    existing = item;
                }
            }

            if (qty + alreadyAdded > stock) {

                showMessage(
                        "Insufficient Stock\nAvailable: " +
                        stock +
                        "\nAlready in Bill: " +
                        alreadyAdded
                );

                return;
            }

            if (existing != null) {

                existing.quantity += qty;

            } else {

                cart.add(
                        new ProductDatabaseHelper.SaleItem(
                                actualSku,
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

            hideKeyboard();

            refreshCart();

            showMessage(
                    productName + " Added Successfully"
            );

        } catch (Exception e) {

            showMessage(
                    "Add Product Error: " +
                    getErrorMessage(e)
            );

        } finally {

            if (cursor != null) {
                cursor.close();
            }
        }
    }

    // -------------------------------------------------
    // REFRESH CART
    // -------------------------------------------------

    private void refreshCart() {

        if (cartLayout == null) {
            return;
        }

        cartLayout.removeAllViews();

        grandTotal = 0.0;

        int totalQuantity = 0;

        for (ProductDatabaseHelper.SaleItem item : cart) {

            Cursor cursor = null;

            try {

                cursor = database.getReadableDatabase().query(
                        "products",
                        new String[]{
                                "name",
                                "sale_price",
                                "quantity"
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

                    int stock = cursor.getInt(2);

                    double amount = price * item.quantity;

                    grandTotal += amount;

                    totalQuantity += item.quantity;

                    addCartItemView(
                            name,
                            item.sku,
                            item.quantity,
                            price,
                            amount,
                            stock
                    );
                }

            } catch (Exception e) {

                showMessage(
                        "Cart Error: " +
                        getErrorMessage(e)
                );

            } finally {

                if (cursor != null) {
                    cursor.close();
                }
            }
        }

        totalText.setText(
                "Grand Total: Rs. " +
                formatMoney(grandTotal)
        );

        cartTitle.setText(
                "BILL ITEMS (" + cart.size() + ")"
        );

        itemCountText.setText(
                "Total Quantity: " + totalQuantity
        );

        saveButton.setEnabled(
                !cart.isEmpty() && !savingBill
        );
    }

    // -------------------------------------------------
    // CART ITEM VIEW
    // -------------------------------------------------

    private void addCartItemView(
            String name,
            String sku,
            int quantity,
            double price,
            double amount,
            int stock
    ) {

        LinearLayout itemBox = new LinearLayout(this);

        itemBox.setOrientation(
                LinearLayout.VERTICAL
        );

        itemBox.setPadding(12, 10, 12, 10);

        itemBox.setBackgroundColor(Color.WHITE);

        LinearLayout.LayoutParams boxParams =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        boxParams.setMargins(0, 4, 0, 4);

        cartLayout.addView(
                itemBox,
                boxParams
        );

        TextView nameView = new TextView(this);

        nameView.setText(name);
        nameView.setTextSize(16);
        nameView.setTextColor(Color.BLACK);
        nameView.setTypeface(null, Typeface.BOLD);

        itemBox.addView(nameView);

        TextView detailView = new TextView(this);

        detailView.setText(
                "Code: " + sku +
                "\nQuantity: " + quantity +
                "\nPrice: Rs. " + formatMoney(price) +
                "\nAmount: Rs. " + formatMoney(amount) +
                "\nCurrent Stock: " + stock
        );

        detailView.setTextSize(13);
        detailView.setTextColor(Color.DKGRAY);

        itemBox.addView(detailView);

        Button removeButton = new Button(this);

        removeButton.setText("REMOVE ITEM");

        itemBox.addView(removeButton);

        removeButton.setOnClickListener(v -> {

            new AlertDialog.Builder(this)
                    .setTitle("Remove Product")
                    .setMessage(
                            "Remove " + name +
                            " from this bill?"
                    )
                    .setPositiveButton(
                            "REMOVE",
                            (dialog, which) -> {

                                removeCartItem(sku);
                            }
                    )
                    .setNegativeButton("CANCEL", null)
                    .show();
        });
    }

    // -------------------------------------------------
    // REMOVE CART ITEM
    // -------------------------------------------------

    private void removeCartItem(String sku) {

        for (int i = 0; i < cart.size(); i++) {

            if (cart.get(i).sku.equals(sku)) {

                cart.remove(i);
                break;
            }
        }

        refreshCart();

        showMessage("Product Removed");
    }

    // -------------------------------------------------
    // CONFIRM SAVE BILL
    // -------------------------------------------------

    private void confirmSaveBill() {

        if (savingBill) {
            return;
        }

        if (cart.isEmpty()) {
            showMessage("Cart Is Empty");
            return;
        }

        refreshCart();

        new AlertDialog.Builder(this)
                .setTitle("Confirm Bill")
                .setMessage(
                        "Total Items: " + cart.size() +
                        "\nGrand Total: Rs. " +
                        formatMoney(grandTotal) +
                        "\n\nDo You Want To Continue?"
                )
                .setPositiveButton(
                        "CONTINUE",
                        (dialog, which) -> showPaymentDialog()
                )
                .setNegativeButton("CANCEL", null)
                .show();
    }

    // -------------------------------------------------
    // PAYMENT DIALOG
    // -------------------------------------------------

    private void showPaymentDialog() {

        if (cart.isEmpty()) {
            showMessage("Cart Is Empty");
            return;
        }

        EditText paidInput = new EditText(this);

        paidInput.setSingleLine(true);

        paidInput.setInputType(
                InputType.TYPE_CLASS_NUMBER |
                InputType.TYPE_NUMBER_FLAG_DECIMAL
        );

        paidInput.setHint("Amount Received");

        paidInput.setText(
                String.format(
                        Locale.US,
                        "%.2f",
                        grandTotal
                )
        );

        LinearLayout paymentLayout =
                new LinearLayout(this);

        paymentLayout.setOrientation(
                LinearLayout.VERTICAL
        );

        paymentLayout.setPadding(24, 12, 24, 4);

        TextView totalLabel = new TextView(this);

        totalLabel.setText(
                "Bill Total: Rs. " +
                formatMoney(grandTotal)
        );

        totalLabel.setTextSize(17);
        totalLabel.setTypeface(null, Typeface.BOLD);

        paymentLayout.addView(totalLabel);

        paymentLayout.addView(paidInput);

        new AlertDialog.Builder(this)
                .setTitle("Payment Details")
                .setView(paymentLayout)
                .setPositiveButton(
                        "SAVE BILL",
                        (dialog, which) -> {

                            String value = paidInput.getText()
                                    .toString()
                                    .trim();

                            saveBill(value);
                        }
                )
                .setNegativeButton("CANCEL", null)
                .show();
    }

    // -------------------------------------------------
    // SAVE BILL TO DATABASE
    // -------------------------------------------------

    private void saveBill(String paidText) {

        if (savingBill) {
            return;
        }

        if (cart.isEmpty()) {
            showMessage("Cart Is Empty");
            return;
        }

        double paidAmount;

        try {

            paidAmount = Double.parseDouble(paidText);

        } catch (Exception e) {

            showMessage("Invalid Received Amount");
            return;
        }

        if (Double.isNaN(paidAmount) ||
                Double.isInfinite(paidAmount) ||
                paidAmount < 0) {

            showMessage("Invalid Payment Amount");
            return;
        }

        savingBill = true;

        saveButton.setEnabled(false);
        addButton.setEnabled(false);
        clearButton.setEnabled(false);

        try {

            ProductDatabaseHelper.SaleResult result =
                    database.saveSale(
                            cart,
                            paidAmount
                    );

            if (result == null) {

                showMessage("Database Returned Empty Result");

                return;
            }

            if (result.success) {

                showSavedBillDialog(result);

            } else {

                showMessage(
                        result.message == null
                                ? "Bill Could Not Be Saved"
                                : result.message
                );
            }

        } catch (Exception e) {

            showMessage(
                    "Save Bill Error: " +
                    getErrorMessage(e)
            );

        } finally {

            savingBill = false;

            saveButton.setEnabled(!cart.isEmpty());
            addButton.setEnabled(true);
            clearButton.setEnabled(true);
        }
    }

    // -------------------------------------------------
    // SAVED BILL RESULT
    // -------------------------------------------------

    private void showSavedBillDialog(
            ProductDatabaseHelper.SaleResult result
    ) {

        String message =
                "Bill Saved Successfully\n\n" +
                "Invoice: " + result.invoiceNumber +
                "\nTotal: Rs. " +
                formatMoney(result.total) +
                "\nPaid: Rs. " +
                formatMoney(result.paid) +
                "\nDue: Rs. " +
                formatMoney(result.due);

        new AlertDialog.Builder(this)
                .setTitle("STAR POS")
                .setMessage(message)
                .setPositiveButton(
                        "OK",
                        (dialog, which) -> {

                            clearCartAfterSave();
                        }
                )
                .setCancelable(false)
                .show();
    }

    // -------------------------------------------------
    // CONFIRM CLEAR CART
    // -------------------------------------------------

    private void confirmClearCart() {

        if (cart.isEmpty()) {

            showMessage("Cart Is Already Empty");
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Clear Cart")
                .setMessage(
                        "Are You Sure You Want To Remove All Items?"
                )
                .setPositiveButton(
                        "YES",
                        (dialog, which) -> clearCart()
                )
                .setNegativeButton("NO", null)
                .show();
    }

    // -------------------------------------------------
    // CLEAR CART
    // -------------------------------------------------

    private void clearCart() {

        cart.clear();

        grandTotal = 0.0;

        selectedSku = "";

        productCode.setText("");
        productQty.setText("");

        selectedProductText.setText(
                "No Product Selected"
        );

        searchResultsLayout.removeAllViews();

        refreshCart();

        hideKeyboard();

        showMessage("Cart Cleared");
    }

    // -------------------------------------------------
    // CLEAR AFTER SUCCESSFUL SAVE
    // -------------------------------------------------

    private void clearCartAfterSave() {

        cart.clear();

        grandTotal = 0.0;

        selectedSku = "";

        productCode.setText("");
        productQty.setText("");

        selectedProductText.setText(
                "No Product Selected"
        );

        searchResultsLayout.removeAllViews();

        refreshCart();

        hideKeyboard();
    }

    // -------------------------------------------------
    // FORMAT MONEY
    // -------------------------------------------------

    private String formatMoney(double value) {

        return String.format(
                Locale.US,
                "%,.2f",
                value
        );
    }

    // -------------------------------------------------
    // ERROR MESSAGE
    // -------------------------------------------------

    private String getErrorMessage(Exception e) {

        if (e == null) {
            return "Unknown Error";
        }

        String message = e.getMessage();

        if (message == null || message.trim().isEmpty()) {
            return e.getClass().getSimpleName();
        }

        return message;
    }

    // -------------------------------------------------
    // HIDE KEYBOARD
    // -------------------------------------------------

    private void hideKeyboard() {

        try {

            InputMethodManager manager =
                    (InputMethodManager)
                            getSystemService(
                                    Context.INPUT_METHOD_SERVICE
                            );

            View view = getCurrentFocus();

            if (manager != null && view != null) {

                manager.hideSoftInputFromWindow(
                        view.getWindowToken(),
                        0
                );
            }

        } catch (Exception ignored) {
        }
    }

    // -------------------------------------------------
    // SHOW MESSAGE
    // -------------------------------------------------

    private void showMessage(String message) {

        Toast.makeText(
                this,
                message,
                Toast.LENGTH_LONG
        ).show();
    }

    // -------------------------------------------------
    // ACTIVITY DESTROY
    // -------------------------------------------------

    @Override
    protected void onDestroy() {

        super.onDestroy();

        if (database != null) {
            database.close();
        }
    }
}
