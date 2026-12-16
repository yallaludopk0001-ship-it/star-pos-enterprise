
package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import java.util.Locale;

public class SalesHistoryActivity extends Activity {

    ProductDatabaseHelper database;
    LinearLayout historyLayout;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(20, 20, 20, 20);
        main.setBackgroundColor(Color.rgb(245, 247, 250));

        TextView heading = new TextView(this);
        heading.setText("STAR POS - SALES HISTORY");
        heading.setTextSize(22);
        heading.setTextColor(Color.rgb(20, 50, 90));
        heading.setTypeface(null, Typeface.BOLD);
        heading.setGravity(Gravity.CENTER);
        main.addView(heading);

        ScrollView scroll = new ScrollView(this);

        historyLayout = new LinearLayout(this);
        historyLayout.setOrientation(LinearLayout.VERTICAL);

        scroll.addView(historyLayout);
        main.addView(
            scroll,
            new LinearLayout.LayoutParams(-1, 0, 1)
        );

        Button refreshButton = new Button(this);
        refreshButton.setText("REFRESH HISTORY");
        main.addView(refreshButton);

        refreshButton.setOnClickListener(v -> loadHistory());

        setContentView(main);
        loadHistory();
    }

    private void loadHistory() {
        historyLayout.removeAllViews();

        SQLiteDatabase db = database.getReadableDatabase();
        Cursor cursor = null;

        try {
            cursor = db.query(
                "sales",
                new String[]{"id", "bill_no", "total", "created_at"},
                null, null, null, null,
                "id DESC"
            );

            if (cursor.getCount() == 0) {
                showText("No Sales Records Found");
                return;
            }

            while (cursor.moveToNext()) {
                long saleId = cursor.getLong(0);
                String billNo = cursor.getString(1);
                double total = cursor.getDouble(2);
                String date = cursor.getString(3);

                TextView billView = new TextView(this);

                billView.setText(
                    "Invoice: " + billNo +
                    "\nDate: " + date +
                    "\nTotal: Rs. " +
                    String.format(Locale.US, "%.2f", total) +
                    "\nTAP TO VIEW DETAILS"
                );

                billView.setTextSize(16);
                billView.setTextColor(Color.BLACK);
                billView.setTypeface(null, Typeface.BOLD);
                billView.setPadding(15, 18, 15, 18);
                billView.setBackgroundColor(Color.WHITE);

                LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(-1, -2);

                params.setMargins(0, 12, 0, 0);
                historyLayout.addView(billView, params);

                billView.setOnClickListener(v ->
                    showBillDetails(saleId, billNo)
                );
            }

        } catch (Exception e) {
            showText("Error: " + e.getMessage());
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private void showBillDetails(long saleId, String billNo) {

        SQLiteDatabase db = database.getReadableDatabase();

        Cursor cursor = null;

        StringBuilder details = new StringBuilder();

        double total = 0;

        try {
            cursor = db.query(
                "sale_items",
                new String[]{
                    "name", "sku", "quantity",
                    "sale_price", "line_total"
                },
                "sale_id=?",
                new String[]{String.valueOf(saleId)},
                null, null, null
            );

            while (cursor.moveToNext()) {

                String name = cursor.getString(0);
                String sku = cursor.getString(1);
                int quantity = cursor.getInt(2);
                double price = cursor.getDouble(3);
                double amount = cursor.getDouble(4);

                total += amount;

                details.append(name)
                    .append("\nCode: ").append(sku)
                    .append("\n")
                    .append(quantity).append(" x Rs. ")
                    .append(price)
                    .append(" = Rs. ").append(amount)
                    .append("\n\n");
            }

        } catch (Exception e) {
            details.append("Error: ").append(e.getMessage());
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }

        new android.app.AlertDialog.Builder(this)
            .setTitle("Invoice: " + billNo)
            .setMessage(
                details.toString() +
                "--------------------\n" +
                "Total: Rs. " +
                String.format(Locale.US, "%.2f", total)
            )
            .setPositiveButton("CLOSE", null)
            .show();
    }

    private void showText(String message) {
        TextView text = new TextView(this);
        text.setText(message);
        text.setTextSize(18);
        text.setPadding(10, 25, 10, 25);
        historyLayout.addView(text);
    }
}
