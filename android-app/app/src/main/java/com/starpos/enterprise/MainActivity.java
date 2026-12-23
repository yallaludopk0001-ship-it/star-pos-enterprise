
package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.ScrollView;

import java.util.Locale;

public class MainActivity extends Activity {

    LinearLayout layout;

    ProductDatabaseHelper database;

    TextView salesValue;
    TextView profitValue;
    TextView productsValue;
    TextView lowStockValue;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        ScrollView scrollView = new ScrollView(this);

        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(20, 25, 20, 20);
        layout.setBackgroundColor(Color.rgb(242,245,250));

        TextView title = new TextView(this);
        title.setText("STAR POS");
        title.setTextSize(30);
        title.setTextColor(Color.rgb(20,50,90));
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        layout.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Enterprise Smart Distribution System");
        subtitle.setTextSize(14);
        subtitle.setGravity(Gravity.CENTER);
        layout.addView(subtitle);

        addCard("Today's Sales", "Rs. 0");
        salesValue = lastCardValue;

        addCard("Today's Profit", "Rs. 0");
        profitValue = lastCardValue;

        addCard("Total Products", "0");
        productsValue = lastCardValue;

        addCard("Low Stock Products", "0");
        lowStockValue = lastCardValue;

        addButton("NEW SALE", v -> {
            Intent intent = new Intent(
                MainActivity.this,
                BillingActivity.class
            );
            startActivity(intent);
        });

        addButton("PRODUCTS & INVENTORY", v -> {
            Intent intent = new Intent(
                MainActivity.this,
                ProductActivity.class
            );
            startActivity(intent);
        });

        // INVENTORY MANAGEMENT
        addButton("INVENTORY MANAGEMENT", v -> {
            Intent intent = new Intent(
                MainActivity.this,
                InventoryActivity.class
            );
            startActivity(intent);
        });

        addButton("SALES HISTORY", v -> {
            Intent intent = new Intent(
                MainActivity.this,
                SalesHistoryActivity.class
            );
            startActivity(intent);
        });

        addButton("PURCHASE MANAGEMENT", v -> {
            Intent intent = new Intent(
                MainActivity.this,
                PurchaseActivity.class
            );
            startActivity(intent);
        });

        addButton("CUSTOMERS & SUPPLIERS", v -> {
            Intent intent = new Intent(
                MainActivity.this,
                SupplierActivity.class
            );
            startActivity(intent);
        });

        // ACCOUNTS & REPORTS
        addButton("ACCOUNTS & REPORTS", v -> {
            Intent intent = new Intent(
                MainActivity.this,
                AccountsReportsActivity.class
            );
            startActivity(intent);
        });

        // DATABASE BACKUP
        addButton("DATABASE BACKUP", v -> {
            Intent intent = new Intent(
                MainActivity.this,
                DatabaseBackupActivity.class
            );
            startActivity(intent);
        });

        // PLATFORM ADMINISTRATION
        addButton("PLATFORM ADMIN", v -> {
            Intent intent = new Intent(
                MainActivity.this,
                PlatformLoginActivity.class
            );
            startActivity(intent);
        });

        // BRANCH & WAREHOUSE
        addButton("BRANCH & WAREHOUSE", v -> {
            Intent intent = new Intent(
                MainActivity.this,
                BranchWarehouseActivity.class
            );
            startActivity(intent);
        });

        scrollView.addView(layout);

        setContentView(scrollView);

        refreshDashboard();
    }

    TextView lastCardValue;

    // DASHBOARD CARD
    void addCard(String heading, String value) {

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(15, 12, 15, 12);
        card.setBackgroundColor(Color.WHITE);

        TextView name = new TextView(this);
        name.setText(heading);
        name.setTextSize(14);
        name.setTextColor(Color.DKGRAY);

        TextView amount = new TextView(this);
        amount.setText(value);
        amount.setTextSize(22);
        amount.setTypeface(null, Typeface.BOLD);
        amount.setTextColor(Color.rgb(20,50,90));

        card.addView(name);
        card.addView(amount);

        LinearLayout.LayoutParams params =
            new LinearLayout.LayoutParams(-1, -2);

        params.setMargins(0, 8, 0, 8);

        layout.addView(card, params);

        lastCardValue = amount;
    }

    // DASHBOARD LIVE DATA
    void refreshDashboard() {

        try {

            ProductDatabaseHelper.DashboardStats stats =
                database.getDashboardStats();

            salesValue.setText(
                String.format(
                    Locale.US,
                    "Rs. %.2f",
                    stats.todaySales
                )
            );

            profitValue.setText(
                String.format(
                    Locale.US,
                    "Rs. %.2f",
                    stats.todayProfit
                )
            );

            productsValue.setText(
                String.valueOf(stats.totalProducts)
            );

            lowStockValue.setText(
                String.valueOf(stats.lowStockProducts)
            );

        } catch (Exception e) {

            Toast.makeText(
                this,
                "Dashboard Error: " + e.getMessage(),
                Toast.LENGTH_LONG
            ).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (database != null &&
            salesValue != null) {

            refreshDashboard();
        }
    }

    // DASHBOARD BUTTON
    void addButton(
        String text,
        View.OnClickListener listener
    ) {

        TextView button = new TextView(this);

        button.setText(text);
        button.setTextSize(15);
        button.setTypeface(null, Typeface.BOLD);
        button.setTextColor(Color.WHITE);
        button.setGravity(Gravity.CENTER);
        button.setPadding(12, 16, 12, 16);
        button.setBackgroundColor(Color.rgb(20,65,110));

        button.setOnClickListener(listener);

        LinearLayout.LayoutParams params =
            new LinearLayout.LayoutParams(-1, -2);

        params.setMargins(0, 5, 0, 5);

        layout.addView(button, params);
    }

    // MODULE MESSAGE
    void showMessage(String module) {

        Toast.makeText(
            this,
            module + " module coming next",
            Toast.LENGTH_SHORT
        ).show();
    }
}
