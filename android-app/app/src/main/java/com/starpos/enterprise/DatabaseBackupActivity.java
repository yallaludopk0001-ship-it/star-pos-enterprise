
package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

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
    private Button verifyButton;

    private ProductDatabaseHelper helper;
    private File backupFolder;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        helper = new ProductDatabaseHelper(this);

        backupFolder = new File(
            getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
            "STAR_POS_BACKUPS"
        );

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
            "Create and verify your business database backups."
        );
        statusText.setTextSize(16);
        statusText.setPadding(10, 20, 10, 25);
        layout.addView(statusText);

        backupButton = new Button(this);
        backupButton.setText("CREATE BACKUP NOW");
        layout.addView(backupButton);

        verifyButton = new Button(this);
        verifyButton.setText("VERIFY ALL BACKUPS");
        layout.addView(verifyButton);

        backupButton.setOnClickListener(v -> createBackup());
        verifyButton.setOnClickListener(v -> verifyAllBackups());

        setContentView(layout);
    }

    private void createBackup() {

        backupButton.setEnabled(false);
        verifyButton.setEnabled(false);

        statusText.setText("Preparing database backup...");

        try {

            SQLiteDatabase db = helper.getWritableDatabase();

            Cursor checkpoint = db.rawQuery(
                "PRAGMA wal_checkpoint(FULL)",
                null
            );

            try {
                if (checkpoint.moveToFirst()) {
                    int busy = checkpoint.getInt(0);

                    if (busy != 0) {
                        throw new IOException(
                            "Database checkpoint is busy. Try again."
                        );
                    }
                }
            } finally {
                checkpoint.close();
            }

            File databaseFile = getDatabasePath("star_pos.db");

            if (!databaseFile.exists()) {
                throw new IOException("Database file not found.");
            }

            if (!backupFolder.exists() &&
                !backupFolder.mkdirs()) {
                throw new IOException(
                    "Could not create backup folder."
                );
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

            if (backupFile.length() == 0) {
                backupFile.delete();
                throw new IOException("Backup file is empty.");
            }

            String result = checkDatabase(backupFile);

            if (!"ok".equalsIgnoreCase(result)) {
                backupFile.delete();
                throw new IOException(
                    "Backup verification failed: " + result
                );
            }

            statusText.setText(
                "BACKUP SUCCESSFUL!\n\n" +
                "Verification: PASSED\n\n" +
                "File: " + backupFile.getName() +
                "\n\nSize: " + backupFile.length() +
                " bytes\n\nLocation:\n" +
                backupFile.getAbsolutePath()
            );

            Toast.makeText(
                this,
                "Backup created and verified!",
                Toast.LENGTH_LONG
            ).show();

        } catch (Exception e) {

            statusText.setText(
                "BACKUP FAILED!\n\n" + e.getMessage()
            );

            Toast.makeText(
                this,
                "Backup failed!",
                Toast.LENGTH_LONG
            ).show();

        } finally {
            backupButton.setEnabled(true);
            verifyButton.setEnabled(true);
        }
    }

    private void verifyAllBackups() {

        backupButton.setEnabled(false);
        verifyButton.setEnabled(false);

        try {

            if (!backupFolder.exists()) {
                statusText.setText(
                    "No backup folder found."
                );
                return;
            }

            File[] files = backupFolder.listFiles(
                (dir, name) ->
                    name.toLowerCase(Locale.US).endsWith(".db")
            );

            if (files == null || files.length == 0) {
                statusText.setText(
                    "No database backup files found."
                );
                return;
            }

            StringBuilder report = new StringBuilder();

            int passed = 0;
            int failed = 0;

            report.append("BACKUP VERIFICATION\n\n");
            report.append("Total files: ")
                .append(files.length)
                .append("\n\n");

            for (File file : files) {

                report.append("File: ")
                    .append(file.getName())
                    .append("\n");

                report.append("Size: ")
                    .append(file.length() / 1024)
                    .append(" KB\n");

                String result;

                try {
                    result = checkDatabase(file);
                } catch (Exception e) {
                    result = "ERROR: " + e.getMessage();
                }

                if ("ok".equalsIgnoreCase(result)) {
                    passed++;
                    report.append("Status: VALID\n");
                } else {
                    failed++;
                    report.append("Status: INVALID\n");
                    report.append("Reason: ")
                        .append(result)
                        .append("\n");
                }

                report.append("--------------------\n");
            }

            report.append("\nRESULT\n");
            report.append("Valid backups: ")
                .append(passed)
                .append("\n");

            report.append("Invalid backups: ")
                .append(failed)
                .append("\n");

            report.append("\nLocation:\n")
                .append(backupFolder.getAbsolutePath());

            statusText.setText(report.toString());

            Toast.makeText(
                this,
                "Verification completed!",
                Toast.LENGTH_LONG
            ).show();

        } catch (Exception e) {

            statusText.setText(
                "VERIFICATION FAILED!\n\n" + e.getMessage()
            );

        } finally {
            backupButton.setEnabled(true);
            verifyButton.setEnabled(true);
        }
    }

    private String checkDatabase(File file) {

        SQLiteDatabase database = null;
        Cursor cursor = null;

        try {

            database = SQLiteDatabase.openDatabase(
                file.getAbsolutePath(),
                null,
                SQLiteDatabase.OPEN_READONLY
            );

            cursor = database.rawQuery(
                "PRAGMA integrity_check",
                null
            );

            if (cursor.moveToFirst()) {
                return cursor.getString(0);
            }

            return "No integrity result";

        } finally {

            if (cursor != null) {
                cursor.close();
            }

            if (database != null) {
                database.close();
            }
        }
    }

    private void copyDatabase(
        File source,
        File destination
    ) throws IOException {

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
