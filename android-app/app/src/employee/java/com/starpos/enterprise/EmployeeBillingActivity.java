package com.starpos.enterprise;

import android.app.Activity;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Employee Billing - simplified billing for employees with permission.
 */
public class EmployeeBillingActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private SessionManager.Session session;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);
        session = auth.getCurrentSession(db());

        if (session == null
            || !SessionManager.PRINCIPAL_EMPLOYEE.equals(session.principalType)) {
            finish();
            return;
        }

        if (!auth.hasPermission(db(), session, "BILLING_CREATE")) {
            showNotAuthorized();
            return;
        }

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(30));
        root.setBackgroundColor(Color.rgb(242, 245, 250));
        scroll.addView(root);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("New Sale / Billing");
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("Open the main Billing screen from Star POS Business app for full billing.");
        hint.setTextSize(13);
        hint.setTextColor(COLOR_MUTED);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(12), 0, dp(20));
        root.addView(hint);
    }

    private SQLiteDatabase db() {
        return database.getWritableDatabase();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private void showNotAuthorized() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(40), dp(20), dp(40));
        root.setGravity(Gravity.CENTER);
        setContentView(root);

        TextView msg = new TextView(this);
        msg.setText("Not Authorized");
        msg.setTextSize(20);
        msg.setTypeface(null, Typeface.BOLD);
        msg.setTextColor(Color.rgb(198, 40, 40));
        msg.setGravity(Gravity.CENTER);
        root.addView(msg);

        TextView sub = new TextView(this);
        sub.setText("You do not have billing permission.");
        sub.setTextSize(14);
        sub.setTextColor(Color.rgb(107, 114, 128));
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(8), 0, 0);
        root.addView(sub);
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
