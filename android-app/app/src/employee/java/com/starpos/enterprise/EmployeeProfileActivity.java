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
 * Employee Profile - view own profile information.
 */
public class EmployeeProfileActivity extends Activity {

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

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(20), dp(16), dp(30));
        root.setBackgroundColor(Color.rgb(242, 245, 250));
        scroll.addView(root);
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("My Profile");
        title.setTextSize(22);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView info = new TextView(this);
        info.setText(
            "Employee ID: #" + session.principalId + "\n" +
            "Business ID: " + session.businessId + "\n" +
            "Account Type: Employee"
        );
        info.setTextSize(15);
        info.setTextColor(Color.rgb(31, 41, 55));
        info.setGravity(Gravity.CENTER);
        info.setPadding(0, dp(16), 0, dp(20));
        root.addView(info);

        TextView hint = new TextView(this);
        hint.setText("Contact your Admin to update your profile or permissions.");
        hint.setTextSize(12);
        hint.setTextColor(COLOR_MUTED);
        hint.setGravity(Gravity.CENTER);
        root.addView(hint);
    }

    private SQLiteDatabase db() {
        return database.getWritableDatabase();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
