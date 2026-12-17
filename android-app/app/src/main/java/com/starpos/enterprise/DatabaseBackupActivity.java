
package com.starpos.enterprise;

import android.app.Activity;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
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

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 20, 20, 20);
        root.setBackgroundColor(0xFFF2F5FA);

        TextView title = new TextView(this);
        title.setText("STAR POS BACKUP MANAGER");
        title.setTextSize(23);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 15, 0, 20);
        root.addView(title);

        backupButton = new Button(this);
        backupButton.setText("CREATE BACKUP NOW");
        root.addView(backupButton);

        verifyButton = new Button(this);
        verifyButton.setText("VERIFY ALL BACKUPS");
        root.addView(verifyButton);

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);

        statusText = new TextView(this);
        statusText.setTextSize(15);
        statusText.setTextColor(0xFF172033);
        statusText.setPadding(12, 20, 12, 30);

        scrollView.addView(statusText);

        LinearLayout.LayoutParams scrollParams =
            new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1
            );

        scrollParams.topMargin = 12;
        root.addView(scrollView, scrollParams);

        setContentView(root);

        backupButton.setOnClickListener(v -> createBackup());
        verifyButton.setOnClickListener(v -> verifyAllBackups());

        showBackupList();
    }

    private void createBackup() {

        setButtons(false);
        statusText.setText("Creating backup...");

        try {

            SQLiteDatabase db = helper.getWritableDatabase();

            Cursor checkpoint = db.rawQuery(
                "PRAGMA wal_checkpoint(FULL)", null
            );

            try {
                if (checkpoint.moveToFirst() &&
                    checkpoint.getInt(0) != 0) {
                    throw new IOException("Database is busy.");
                }
            } finally {
                checkpoint.close();
            }

            File databaseFile = getDatabasePath("star_pos.db");

            if (!databaseFile.exists()) {
                throw new IOException("Database not found.");
            }

            if (!backupFolder.exists() &&
                !backupFolder.mkdirs()) {
                throw new IOException("Cannot create backup folder.");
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

            String result = checkDatabase(backupFile);

            if (!"ok".equalsIgnoreCase(result)) {
                backupFile.delete();
                throw new IOException("Backup verification failed: " + result);
            }

            statusText.setText(
                "BACKUP CREATED SUCCESSFULLY!\n" +
                "Verification: VALID\n\n" +
                "File: " + backupFile.getName()
            );

            Toast.makeText(
                this,
                "Backup created successfully!",
                Toast.LENGTH_LONG
            ).show();

            showBackupList();

        } catch (Exception e) {

            statusText.setText(
                "BACKUP FAILED!\n\n" + e.getMessage()
            );

        } finally {
            setButtons(true);
        }
    }

    private void verifyAllBackups() {

        setButtons(false);
        statusText.setText("Checking backups...");

        try {

            File[] files = getBackupFiles();

            if (files.length == 0) {
                statusText.setText("No backup files found.");
                return;
            }

            StringBuilder report = new StringBuilder();

            int valid = 0;
            int invalid = 0;

            report.append("BACKUP VERIFICATION REPORT\n\n");
            report.append("Total files: ")
                .append(files.length)
                .append("\n\n");

            SimpleDateFormat dateFormat =
                new SimpleDateFormat("dd-MM-yyyy HH:mm:ss", Locale.US);

            for (File file : files) {

                report.append("FILE: ")
                    .append(file.getName())
                    .append("\n");

                report.append("DATE: ")
                    .append(dateFormat.format(
                        new Date(file.lastModified())
                    ))
                    .append("\n");

                report.append("SIZE: ")
                    .append(String.format(
                        Locale.US, "%.2f KB",
                        file.length() / 1024.0
                    ))
                    .append("\n");

                try {

                    String result = checkDatabase(file);

                    if ("ok".equalsIgnoreCase(result)) {
                        valid++;
                        report.append("STATUS: VALID\n");
                    } else {
                        invalid++;
                        report.append("STATUS: INVALID\n");
                        report.append("Reason: ")
                            .append(result)
                            .append("\n");
                    }

                } catch (Exception e) {
                    invalid++;
                    report.append("STATUS: ERROR\n");
                    report.append(e.getMessage()).append("\n");
                }

                report.append("----------------------------\n");
            }

            report.append("\nSUMMARY\n");
            report.append("Valid: ").append(valid).append("\n");
            report.append("Invalid: ").append(invalid).append("\n");

            statusText.setText(report.toString());

        } catch (Exception e) {

            statusText.setText(
                "VERIFICATION ERROR\n\n" + e.getMessage()
            );

        } finally {
            setButtons(true);
        }
    }

    private void showBackupList() {

        File[] files = getBackupFiles();

        StringBuilder report = new StringBuilder();

        report.append("BACKUP HISTORY\n\n");
        report.append("Total backups: ")
            .append(files.length)
            .append("\n\n");

        SimpleDateFormat dateFormat =
            new SimpleDateFormat("dd-MM-yyyy HH:mm:ss", Locale.US);

        for (File file : files) {

            report.append("FILE: ")
                .append(file.getName())
                .append("\n");

            report.append("DATE: ")
                .append(dateFormat.format(
                    new Date(file.lastModified())
                ))
                .append("\n");

            report.append("SIZE: ")
                .append(String.format(
                    Locale.US, "%.2f KB",
                    file.length() / 1024.0
                ))
                .append("\n\n");
        }

        statusText.setText(report.toString());
    }

    private File[] getBackupFiles() {

        if (!backupFolder.exists()) {
            return new File[0];
        }

        File[] files = backupFolder.listFiles(
            (dir, name) ->
                name.toLowerCase(Locale.US).endsWith(".db")
        );

        if (files == null) {
            return new File[0];
        }

        Arrays.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(
                    b.lastModified(),
                    a.lastModified()
                );
            }
        });

        return files;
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
                "PRAGMA integrity_check", null
            );

            if (cursor.moveToFirst()) {
                return cursor.getString(0);
            }

            return "No result";

        } finally {

            if (cursor != null) cursor.close();
            if (database != null) database.close();
        }
    }

    private void copyDatabase(
        File source,
        File destination
    ) throws IOException {

        try (
            FileInputStream input = new FileInputStream(source);
            FileOutputStream output = new FileOutputStream(destination)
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

    private void setButtons(boolean enabled) {
        backupButton.setEnabled(enabled);
        verifyButton.setEnabled(enabled);
    }
}
