
package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class DatabaseBackupActivity extends Activity {

    private TextView statusText;
    private Button backupButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(24, 30, 24, 24);
        layout.setBackgroundColor(0xFFF2F5FA);

        TextView title = new TextView(this);
        title.setText("STAR POS BACKUP");
        title.setTextSize(25);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 10, 0, 25);
        layout.addView(title);

        statusText = new TextView(this);
        statusText.setText(
            "Database Backup System\n\n" +
            "Your business database can be backed up safely."
        );
        statusText.setTextSize(16);
        statusText.setPadding(10, 20, 10, 25);
        layout.addView(statusText);

        backupButton = new Button(this);
        backupButton.setText("CREATE BACKUP NOW");
        layout.addView(backupButton);

        backupButton.setOnClickListener(v -> createBackup());

        setContentView(layout);
    }

    private void createBackup() {

        backupButton.setEnabled(false);
        statusText.setText("Creating backup...");

        try {

            File databaseFile = getDatabasePath("star_pos.db");

            if (!databaseFile.exists()) {
                statusText.setText("Database file not found!");
                return;
            }

            File backupFolder = new File(
                getExternalFilesDir(
                    Environment.DIRECTORY_DOCUMENTS
                ),
                "STAR_POS_BACKUPS"
            );

            if (!backupFolder.exists() &&
                !backupFolder.mkdirs()) {
                statusText.setText(
                    "Could not create backup folder."
                );
                return;
            }

            String timestamp = new SimpleDateFormat(
                "yyyyMMdd_HHmmss",
                Locale.US
            ).format(new Date());

            File backupFile = new File(
                backupFolder,
                "STAR_POS_" + timestamp + ".db"
            );

            copyDatabase(databaseFile, backupFile);

            statusText.setText(
                "BACKUP SUCCESSFUL!\n\n" +
                "File: " + backupFile.getName() +
                "\n\nLocation:\n" +
                backupFile.getAbsolutePath()
            );

            Toast.makeText(
                this,
                "Backup created successfully!",
                Toast.LENGTH_LONG
            ).show();

        } catch (Exception e) {

            statusText.setText(
                "BACKUP FAILED!\n\n" + e.getMessage()
            );

        } finally {
            backupButton.setEnabled(true);
        }
    }

    private void copyDatabase(File source, File destination)
            throws IOException {

        try (
            FileInputStream input =
                new FileInputStream(source);

            FileOutputStream output =
                new FileOutputStream(destination)
        ) {

            byte[] buffer = new byte[8192];
            int length;

            while ((length = input.read(buffer)) > 0) {
                output.write(buffer, 0, length);
            }

            output.flush();
            output.getFD().sync();
        }
    }
}
