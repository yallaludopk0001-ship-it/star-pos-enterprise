
package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public class AccountsReportsActivity extends Activity {

    ProductDatabaseHelper database;
    LinearLayout container;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);

        ScrollView scroll = new ScrollView(this);

        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(20, 20, 20, 30);

        scroll.addView(container);
        setContentView(scroll);

        showReports();
    }

    private String dateFormat(Date date) {
        return new SimpleDateFormat(
            "yyyy-MM-dd", Locale.US
        ).format(date);
    }

    private void addTitle(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(21);
        view.setTypeface(null, Typeface.BOLD);
        view.setPadding(0, 20, 0, 12);
        container.addView(view);
    }

    private void addReport(String title, String value) {
        TextView view = new TextView(this);
        view.setText(title + ": Rs. " +
            String.format(Locale.US, "%.2f",
            Double.parseDouble(value)));
        view.setTextSize(16);
        view.setPadding(8, 10, 8, 10);
        container.addView(view);
    }

    private void showPeriod(String title,
                            String start,
                            String end) {

        ProductDatabaseHelper.ReportStats stats =
            database.getReportStats(start, end);

        addTitle(title);

        addReport("Total Sales (Invoices)",
            String.valueOf(stats.totalSales));

        addReport("Total Profit",
            String.valueOf(stats.totalProfit));

        addReport("Total Purchases",
            String.valueOf(stats.totalPurchases));

        addReport("Paid to Suppliers",
            String.valueOf(stats.totalPurchasePaid));

        addReport("Purchase Due",
            String.valueOf(stats.totalPurchaseDue));
    }

    private void showReports() {

        container.removeAllViews();

        Calendar calendar = Calendar.getInstance();

        String today = dateFormat(calendar.getTime());

        showPeriod("TODAY REPORT", today, today);

        calendar.set(Calendar.DAY_OF_MONTH, 1);
        String monthStart = dateFormat(calendar.getTime());

        String monthEnd = today;

        showPeriod(
            "MONTHLY REPORT",
            monthStart,
            monthEnd
        );

        showPeriod(
            "OVERALL BUSINESS REPORT",
            "2000-01-01",
            today
        );

        ProductDatabaseHelper.ReportStats overall =
            database.getReportStats("2000-01-01", today);

        addTitle("SUPPLIER BALANCE");

        addReport(
            "Total Supplier Outstanding",
            String.valueOf(overall.supplierOutstanding)
        );

        TextView note = new TextView(this);
        note.setText(
            "\nNote: Sales figures show invoice totals, " +
            "not actual cash received. Customer payment " +
            "and cash-flow tracking will be added later."
        );
        note.setTextSize(14);
        note.setPadding(8, 20, 8, 20);
        container.addView(note);
    }
}
