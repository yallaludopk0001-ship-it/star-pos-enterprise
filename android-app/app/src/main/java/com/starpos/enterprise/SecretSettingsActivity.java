package com.starpos.enterprise;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;

/** Admin view of the Secret Settings controlled by the Super Admin. */
public class SecretSettingsActivity extends Activity {
    private ProductDatabaseHelper database;
    private TextView status;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        database = new ProductDatabaseHelper(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 40, 32, 32);
        root.setBackgroundColor(Color.rgb(255, 247, 237));
        setContentView(root);

        TextView title = new TextView(this);
        title.setText("SECRET SETTINGS");
        title.setTextSize(24);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Color.rgb(124, 45, 18));
        root.addView(title);

        TextView note = new TextView(this);
        note.setText("Employee ID creation is controlled by Super Admin. Admin can create employee IDs only while this setting is unlocked.");
        note.setTextSize(14);
        note.setPadding(0, 18, 0, 18);
        root.addView(note);

        status = new TextView(this);
        status.setText("Checking central setting...");
        status.setTextSize(18);
        status.setTypeface(null, Typeface.BOLD);
        status.setPadding(0, 18, 0, 18);
        root.addView(status);

        Button refresh = new Button(this);
        refresh.setText("REFRESH STATUS");
        refresh.setOnClickListener(v -> loadStatus());
        root.addView(refresh);
        loadStatus();
    }

    private void loadStatus() {
        status.setText("Checking central setting...");
        new Thread(() -> {
            String url = SyncManager.getServerUrl(database.getReadableDatabase());
            String token = SyncManager.getToken(this);
            PlatformApiClient.Result result = new PlatformApiClient(this).api(
                "GET", url, "/api/business/employee-creation", null, token);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (!result.success || result.data == null) {
                    status.setText("STATUS UNKNOWN - server connection required\n" + result.message);
                    status.setTextColor(Color.rgb(198, 40, 40));
                    return;
                }
                boolean unlocked = result.data.optBoolean("unlocked", false);
                status.setText(unlocked
                    ? "UNLOCKED - Admin can create Employee IDs"
                    : "LOCKED - Admin cannot create new Employee IDs");
                status.setTextColor(unlocked ? Color.rgb(22, 130, 70) : Color.rgb(198, 40, 40));
            });
        }).start();
    }

    @Override protected void onDestroy() {
        if (database != null) database.close();
        super.onDestroy();
    }
}
