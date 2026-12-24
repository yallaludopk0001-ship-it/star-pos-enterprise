package com.starpos.enterprise;

import android.app.Activity;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Employee Login Screen for Star POS Employee App.
 * Employees must login every launch; sessions are not restored.
 */
public class EmployeeLoginActivity extends Activity {

    private static final int COLOR_TITLE = Color.rgb(20, 50, 90);
    private static final int COLOR_MUTED = Color.rgb(107, 114, 128);
    private static final int COLOR_NAV = Color.rgb(20, 65, 110);

    private ProductDatabaseHelper database;
    private AuthManager auth;
    private LinearLayout container;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        database = new ProductDatabaseHelper(this);
        auth = new AuthManager(this);

        // Employees must sign in fresh every launch as well.
        auth.clearEmployeeSessions(
            database.getWritableDatabase()
        );

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(242, 245, 250));

        container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(20), dp(30), dp(20), dp(30));
        scroll.addView(container);
        setContentView(scroll);

        renderLogin();
    }

    private SQLiteDatabase db() {
        return database.getWritableDatabase();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private EditText input(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setInputType(type);
        e.setBackgroundColor(Color.WHITE);
        e.setPadding(dp(12), dp(10), dp(12), dp(10));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, dp(4), 0, dp(8));
        container.addView(e, lp);
        return e;
    }

    private Button action(String label, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(COLOR_NAV);
        b.setOnClickListener(listener);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(0, dp(6), 0, dp(6));
        container.addView(b, lp);
        return b;
    }

    private void renderLogin() {
        container.removeAllViews();

        TextView title = new TextView(this);
        title.setText("Star POS Employee");
        title.setTextSize(26);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(COLOR_TITLE);
        title.setGravity(Gravity.CENTER);
        container.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Employee Login");
        subtitle.setTextSize(16);
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, 0, 0, dp(20));
        container.addView(subtitle);

        final EditText username = input(
            "Username or Employee ID",
            InputType.TYPE_CLASS_TEXT
        );
        final EditText password = input(
            "Password",
            InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
        );

        action("LOGIN", v -> {
            AuthManager.LoginResult result = auth.login(
                db(),
                username.getText().toString(),
                password.getText().toString(),
                "employee"
            );

            toast(result.message);

            if (!result.success) {
                return;
            }

            SessionManager.Session session = auth.getCurrentSession(db());

            if (session != null
                && SessionManager.PRINCIPAL_EMPLOYEE.equals(session.principalType)) {
                // Employee login successful - go to employee dashboard
                Intent intent = new Intent(this, EmployeeDashboardActivity.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
                finish();
            } else {
                toast("Employee login only. Admins use Star POS Business app.");
                auth.logout(db());
            }
        });

        TextView hint = new TextView(this);
        hint.setText("Contact your Admin to create your employee account.");
        hint.setTextSize(11);
        hint.setTextColor(COLOR_MUTED);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(12), 0, 0);
        container.addView(hint);
    }

    @Override
    protected void onDestroy() {
        if (database != null) {
            database.close();
        }
        super.onDestroy();
    }
}
