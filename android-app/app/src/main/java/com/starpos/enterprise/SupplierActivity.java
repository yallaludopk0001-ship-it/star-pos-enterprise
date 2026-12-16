
package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.database.Cursor;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.View;
import android.widget.*;

public class SupplierActivity extends Activity {

    ProductDatabaseHelper database;

    EditText nameInput, phoneInput, whatsappInput, emailInput;
    EditText addressInput, cityInput, openingInput, notesInput, searchInput;

    Button saveButton;
    TextView titleText;
    LinearLayout rootLayout;
    ListView supplierList;

    int selectedSupplierId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        ScrollView scroll = new ScrollView(this);
        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setPadding(16, 16, 16, 16);

        scroll.addView(rootLayout);
        setContentView(scroll);

        titleText = new TextView(this);
        titleText.setText("SUPPLIER MANAGEMENT");
        titleText.setTextSize(23);
        titleText.setTypeface(null, Typeface.BOLD);
        rootLayout.addView(titleText);

        addLabel("Supplier Name *");
        nameInput = addInput("Enter supplier name");

        addLabel("Phone Number");
        phoneInput = addInput("Enter phone number");
        phoneInput.setInputType(InputType.TYPE_CLASS_PHONE);

        addLabel("WhatsApp Number");
        whatsappInput = addInput("Enter WhatsApp number");
        whatsappInput.setInputType(InputType.TYPE_CLASS_PHONE);

        addLabel("Email");
        emailInput = addInput("Enter email address");
        emailInput.setInputType(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);

        addLabel("Address");
        addressInput = addInput("Enter complete address");

        addLabel("City");
        cityInput = addInput("Enter city");

        addLabel("Opening Balance (Rs.)");
        openingInput = addInput("Enter opening balance");
        openingInput.setInputType(
            InputType.TYPE_CLASS_NUMBER |
            InputType.TYPE_NUMBER_FLAG_DECIMAL |
            InputType.TYPE_NUMBER_FLAG_SIGNED
        );

        addLabel("Notes");
        notesInput = addInput("Additional information");

        saveButton = new Button(this);
        saveButton.setText("SAVE SUPPLIER");
        rootLayout.addView(saveButton);

        Button cancelButton = new Button(this);
        cancelButton.setText("CANCEL / NEW SUPPLIER");
        rootLayout.addView(cancelButton);

        addLabel("SEARCH SUPPLIERS");
        searchInput = addInput("Search by name, phone or city");

        Button searchButton = new Button(this);
        searchButton.setText("SEARCH");
        rootLayout.addView(searchButton);

        Button showAllButton = new Button(this);
        showAllButton.setText("SHOW ALL SUPPLIERS");
        rootLayout.addView(showAllButton);

        addLabel("SUPPLIER RECORDS");

        supplierList = new ListView(this);
        rootLayout.addView(supplierList,
            new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 600
            )
        );

        saveButton.setOnClickListener(v -> saveSupplier());

        cancelButton.setOnClickListener(v -> clearForm());

        searchButton.setOnClickListener(v ->
            loadSuppliers(searchInput.getText().toString().trim())
        );

        showAllButton.setOnClickListener(v -> {
            searchInput.setText("");
            loadSuppliers("");
        });

        supplierList.setOnItemClickListener((parent, view, position, id) -> {
            Object value = supplierList.getItemAtPosition(position);
            if (value instanceof SupplierRecord) {
                editSupplier((SupplierRecord) value);
            }
        });

        supplierList.setOnItemLongClickListener((parent, view, position, id) -> {
            Object value = supplierList.getItemAtPosition(position);
            if (value instanceof SupplierRecord) {
                confirmDelete((SupplierRecord) value);
            }
            return true;
        });

        loadSuppliers("");
    }

    private void addLabel(String text) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(15);
        label.setTypeface(null, Typeface.BOLD);
        label.setPadding(0, 12, 0, 4);
        rootLayout.addView(label);
    }

    private EditText addInput(String hint) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine(false);
        input.setPadding(12, 8, 12, 8);
        rootLayout.addView(input);
        return input;
    }

    private void saveSupplier() {

        String name = nameInput.getText().toString().trim();

        if (name.isEmpty()) {
            nameInput.setError("Supplier name is required");
            nameInput.requestFocus();
            return;
        }

        String phone = phoneInput.getText().toString().trim();
        String whatsapp = whatsappInput.getText().toString().trim();
        String email = emailInput.getText().toString().trim();
        String address = addressInput.getText().toString().trim();
        String city = cityInput.getText().toString().trim();
        String notes = notesInput.getText().toString().trim();

        double openingBalance = 0;

        try {
            String balanceText = openingInput.getText().toString().trim();
            if (!balanceText.isEmpty()) {
                openingBalance = Double.parseDouble(balanceText);
            }
        } catch (NumberFormatException e) {
            openingInput.setError("Invalid amount");
            return;
        }

        if (openingBalance < 0) {
            openingInput.setError("Balance cannot be negative");
            return;
        }

        if (selectedSupplierId == -1) {

            long result = database.addSupplier(
                name, phone, whatsapp, email,
                address, city, openingBalance, notes
            );

            if (result > 0) {
                showMessage("Supplier saved successfully");
                clearForm();
                loadSuppliers("");
            } else {
                showMessage("Supplier could not be saved");
            }

        } else {

            int result = database.updateSupplier(
                selectedSupplierId, name, phone,
                whatsapp, email, address, city, notes
            );

            if (result > 0) {
                showMessage("Supplier updated successfully");
                clearForm();
                loadSuppliers("");
            } else {
                showMessage("Supplier update failed");
            }
        }
    }

    private void loadSuppliers(String keyword) {

        Cursor cursor;

        if (keyword == null || keyword.trim().isEmpty()) {
            cursor = database.getAllSuppliers();
        } else {
            cursor = database.searchSuppliers(keyword);
        }

        ArrayAdapter<SupplierRecord> adapter =
            new ArrayAdapter<SupplierRecord>(
                this,
                android.R.layout.simple_list_item_1
            );

        if (cursor != null) {
            try {
                while (cursor.moveToNext()) {

                    SupplierRecord supplier = new SupplierRecord();

                    supplier.id = cursor.getInt(
                        cursor.getColumnIndexOrThrow("id")
                    );

                    supplier.code = cursor.getString(
                        cursor.getColumnIndexOrThrow("supplier_code")
                    );

                    supplier.name = cursor.getString(
                        cursor.getColumnIndexOrThrow("name")
                    );

                    supplier.phone = cursor.getString(
                        cursor.getColumnIndexOrThrow("phone")
                    );

                    supplier.whatsapp = cursor.getString(
                        cursor.getColumnIndexOrThrow("whatsapp")
                    );

                    supplier.email = cursor.getString(
                        cursor.getColumnIndexOrThrow("email")
                    );

                    supplier.address = cursor.getString(
                        cursor.getColumnIndexOrThrow("address")
                    );

                    supplier.city = cursor.getString(
                        cursor.getColumnIndexOrThrow("city")
                    );

                    supplier.openingBalance = cursor.getDouble(
                        cursor.getColumnIndexOrThrow("opening_balance")
                    );

                    supplier.currentBalance = cursor.getDouble(
                        cursor.getColumnIndexOrThrow("current_balance")
                    );

                    supplier.notes = cursor.getString(
                        cursor.getColumnIndexOrThrow("notes")
                    );

                    adapter.add(supplier);
                }
            } finally {
                cursor.close();
            }
        }

        supplierList.setAdapter(adapter);
    }

    private void editSupplier(SupplierRecord supplier) {

        selectedSupplierId = supplier.id;

        nameInput.setText(supplier.name);
        phoneInput.setText(supplier.phone);
        whatsappInput.setText(supplier.whatsapp);
        emailInput.setText(supplier.email);
        addressInput.setText(supplier.address);
        cityInput.setText(supplier.city);
        openingInput.setText(String.valueOf(supplier.openingBalance));
        notesInput.setText(supplier.notes);

        titleText.setText("EDIT SUPPLIER: " + supplier.code);
        saveButton.setText("UPDATE SUPPLIER");

        showMessage("Supplier loaded for editing");
    }

    private void confirmDelete(SupplierRecord supplier) {

        new AlertDialog.Builder(this)
            .setTitle("Delete Supplier")
            .setMessage(
                "Delete " + supplier.name + "?\n\n" +
                "Supplier with purchase history cannot be deleted."
            )
            .setPositiveButton("DELETE", (dialog, which) -> {

                int result = database.deleteSupplier(supplier.id);

                if (result > 0) {
                    showMessage("Supplier deleted");
                    loadSuppliers("");
                } else {
                    showMessage(
                        "Cannot delete: supplier may have purchase history"
                    );
                }
            })
            .setNegativeButton("CANCEL", null)
            .show();
    }

    private void clearForm() {

        selectedSupplierId = -1;

        nameInput.setText("");
        phoneInput.setText("");
        whatsappInput.setText("");
        emailInput.setText("");
        addressInput.setText("");
        cityInput.setText("");
        openingInput.setText("");
        notesInput.setText("");

        titleText.setText("SUPPLIER MANAGEMENT");
        saveButton.setText("SAVE SUPPLIER");
    }

    private void showMessage(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private static class SupplierRecord {

        int id;
        String code;
        String name;
        String phone;
        String whatsapp;
        String email;
        String address;
        String city;
        String notes;
        double openingBalance;
        double currentBalance;

        @Override
        public String toString() {
            return code + " | " + name +
                "\nPhone: " + phone +
                "\nCity: " + city +
                "\nOpening: Rs. " + openingBalance +
                " | Balance: Rs. " + currentBalance;
        }
    }
}
