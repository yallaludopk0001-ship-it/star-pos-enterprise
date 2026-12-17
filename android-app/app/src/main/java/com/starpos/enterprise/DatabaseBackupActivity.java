
package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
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

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class DatabaseBackupActivity extends Activity {

    private TextView statusText;

    private Button backupButton;
    private Button verifyButton;
    private Button connectDriveButton;
    private Button syncDriveButton;
    private Button viewDriveBackupsButton;

    private ProductDatabaseHelper helper;
    private File backupFolder;

    private GoogleDriveAuthManager driveAuthManager;

    private static final String PREFS =
            "STAR_POS_DRIVE_SETTINGS";

    private static final String KEY_CONNECTED =
            "drive_connected";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        helper = new ProductDatabaseHelper(this);

        driveAuthManager =
                new GoogleDriveAuthManager(this);

        backupFolder = new File(
                getExternalFilesDir(
                        Environment.DIRECTORY_DOCUMENTS
                ),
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

        connectDriveButton = new Button(this);
        connectDriveButton.setText("CONNECT GOOGLE DRIVE");
        root.addView(connectDriveButton);

        syncDriveButton = new Button(this);
        syncDriveButton.setText("SYNC TO GOOGLE DRIVE");
        root.addView(syncDriveButton);

        viewDriveBackupsButton = new Button(this);
        viewDriveBackupsButton.setText(
                "VIEW GOOGLE DRIVE BACKUPS"
        );
        root.addView(viewDriveBackupsButton);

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

        backupButton.setOnClickListener(
                v -> createBackup()
        );

        verifyButton.setOnClickListener(
                v -> verifyAllBackups()
        );

        connectDriveButton.setOnClickListener(
                v -> connectGoogleDrive()
        );

        syncDriveButton.setOnClickListener(
                v -> syncToGoogleDrive()
        );

        viewDriveBackupsButton.setOnClickListener(
                v -> loadGoogleDriveBackups()
        );

        updateDriveButton();
        showBackupList();
    }

    private void connectGoogleDrive() {

        connectDriveButton.setEnabled(false);

        statusText.setText(
                "Connecting to Google Drive..."
        );

        driveAuthManager.requestDriveAccess(
                new GoogleDriveAuthManager.AuthCallback() {

                    @Override
                    public void onSuccess(String accessToken) {

                        SharedPreferences prefs =
                                getSharedPreferences(
                                        PREFS,
                                        MODE_PRIVATE
                                );

                        prefs.edit()
                                .putBoolean(KEY_CONNECTED, true)
                                .apply();

                        updateDriveButton();

                        statusText.setText(
                                "GOOGLE DRIVE PERMISSION GRANTED!\n\n" +
                                "You can now use SYNC TO GOOGLE DRIVE."
                        );

                        Toast.makeText(
                                DatabaseBackupActivity.this,
                                "Google Drive permission granted!",
                                Toast.LENGTH_LONG
                        ).show();
                    }

                    @Override
                    public void onFailure(String error) {

                        connectDriveButton.setEnabled(true);

                        statusText.setText(
                                "GOOGLE DRIVE CONNECTION FAILED\n\n" +
                                error
                        );
                    }
                }
        );
    }

    private void updateDriveButton() {

        SharedPreferences prefs =
                getSharedPreferences(
                        PREFS,
                        MODE_PRIVATE
                );

        boolean connected =
                prefs.getBoolean(KEY_CONNECTED, false);

        connectDriveButton.setText(
                connected
                        ? "GOOGLE DRIVE PERMISSION GRANTED"
                        : "CONNECT GOOGLE DRIVE"
        );

        connectDriveButton.setEnabled(true);
    }

    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data
    ) {

        super.onActivityResult(
                requestCode,
                resultCode,
                data
        );

        driveAuthManager.handleActivityResult(
                requestCode,
                resultCode,
                data
        );
    }

    // GOOGLE DRIVE BACKUP LIST

    private void loadGoogleDriveBackups() {

        setButtons(false);

        statusText.setText(
                "Requesting Google Drive permission..."
        );

        driveAuthManager.requestDriveAccess(
                new GoogleDriveAuthManager.AuthCallback() {

                    @Override
                    public void onSuccess(String accessToken) {

                        statusText.setText(
                                "Loading Google Drive backups..."
                        );

                        new Thread(() -> {

                            try {

                                List<DriveBackupInfo> backups =
                                        DriveBackupListManager.getBackups(
                                                accessToken
                                        );

                                runOnUiThread(() -> {

                                    setButtons(true);

                                    showGoogleDriveBackupDialog(
                                            backups,
                                            accessToken
                                    );
                                });

                            } catch (Exception e) {

                                String error = e.getMessage();

                                runOnUiThread(() -> {

                                    setButtons(true);

                                    statusText.setText(
                                            "GOOGLE DRIVE LIST FAILED\n\n" +
                                            (error == null
                                                    ? "Unknown error."
                                                    : error)
                                    );
                                });
                            }

                        }).start();
                    }

                    @Override
                    public void onFailure(String error) {

                        setButtons(true);

                        statusText.setText(
                                "GOOGLE DRIVE AUTHORIZATION FAILED\n\n" +
                                error
                        );
                    }
                }
        );
    }

    private void showGoogleDriveBackupDialog(
            List<DriveBackupInfo> backups,
            String accessToken
    ) {

        if (backups == null || backups.isEmpty()) {

            statusText.setText(
                    "NO GOOGLE DRIVE BACKUPS FOUND."
            );

            Toast.makeText(
                    this,
                    "No STAR POS backups found.",
                    Toast.LENGTH_LONG
            ).show();

            return;
        }

        String[] names = new String[backups.size()];

        for (int i = 0; i < backups.size(); i++) {

            DriveBackupInfo backup = backups.get(i);

            names[i] =
                    backup.getFileName()
                    + "\nModified: "
                    + backup.getModifiedTime();
        }

        AlertDialog dialog =
                new AlertDialog.Builder(this)
                .setTitle("GOOGLE DRIVE BACKUPS")
                .setItems(names, (d, which) -> {

                    DriveBackupInfo selected =
                            backups.get(which);

                    downloadSelectedBackup(
                            selected,
                            accessToken
                    );
                })
                .setNegativeButton("CANCEL", null)
                .create();

        dialog.show();
    }

    // DOWNLOAD AND VERIFY SELECTED BACKUP

    private void downloadSelectedBackup(
            DriveBackupInfo selected,
            String accessToken
    ) {

        setButtons(false);

        statusText.setText(
                "Downloading selected backup...\n\n" +
                selected.getFileName()
        );

        new Thread(() -> {

            try {

                File downloadedFile =
                        DriveBackupRestorer.downloadAndVerify(
                                getApplicationContext(),
                                selected.getFileId(),
                                accessToken
                        );

                runOnUiThread(() -> {

                    setButtons(true);

                    statusText.setText(
                            "GOOGLE DRIVE BACKUP VERIFIED!\n\n" +
                            "File: " + selected.getFileName() +
                            "\n\nSQLite Integrity Check: OK\n\n" +
                            "Current database has NOT been changed."
                    );

                    new AlertDialog.Builder(
                            DatabaseBackupActivity.this
                    )
                    .setTitle("BACKUP VERIFIED")
                    .setMessage(
                            "Backup verification successful!\n\n" +
                            "RESTORE: Create a safety backup first, then prepare restore.\n\n" +
                            "DOWNLOAD ONLY: Keep current database unchanged."
                    )
                    .setPositiveButton(
                            "RESTORE THIS BACKUP",
                            (dialog, which) ->
                                    confirmRestore(downloadedFile)
                    )
                    .setNegativeButton(
                            "DOWNLOAD ONLY",
                            (dialog, which) -> {

                                statusText.setText(
                                        "BACKUP DOWNLOADED AND VERIFIED!\n\n" +
                                        downloadedFile.getAbsolutePath() +
                                        "\n\nCurrent database is unchanged."
                                );

                                Toast.makeText(
                                        DatabaseBackupActivity.this,
                                        "Download completed. No restore performed.",
                                        Toast.LENGTH_LONG
                                ).show();
                            }
                    )
                    .show();

                });

            } catch (Exception e) {

                String error = e.getMessage();

                runOnUiThread(() -> {

                    setButtons(true);

                    statusText.setText(
                            "BACKUP DOWNLOAD OR VERIFICATION FAILED\n\n" +
                            (error == null
                                    ? "Unknown error."
                                    : error)
                    );
                });
            }

        }).start();
    }

    // RESTORE CONFIRMATION

    private void confirmRestore(File downloadedFile) {

        new AlertDialog.Builder(this)
                .setTitle("WARNING: DATABASE RESTORE")
                .setMessage(
                        "آپ STAR POS کا موجودہ ڈیٹا تبدیل کرنے والے ہیں۔\n\n" +
                        "Restore سے پہلے موجودہ ڈیٹا کا Safety Backup بنایا جائے گا۔\n\n" +
                        "کیا آپ واقعی Restore کرنا چاہتے ہیں؟"
                )
                .setPositiveButton(
                        "YES, PREPARE RESTORE",
                        (dialog, which) ->
                                prepareRestore(downloadedFile)
                )
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private void prepareRestore(File downloadedFile) {

        setButtons(false);

        statusText.setText(
                "Preparing safe database restore...\n\n" +
                "Creating safety backup. Please wait."
        );

        new Thread(() -> {

            try {

                DatabaseRestoreManager restoreManager =
                        new DatabaseRestoreManager(
                                getApplicationContext()
                        );

                File safetyBackup =
                        restoreManager.prepareRestore(downloadedFile);

                runOnUiThread(() -> {

                    statusText.setText(
                            "RESTORE PREPARED SUCCESSFULLY!\n\n" +
                            "Safety backup:\n" +
                            safetyBackup.getAbsolutePath() +
                            "\n\nYour current database has NOT been replaced yet."
                    );

                    new AlertDialog.Builder(
                            DatabaseBackupActivity.this
                    )
                    .setTitle("RESTORE READY")
                    .setMessage(
                            "Safety Backup successfully created.\n\n" +
                            "Now STAR POS must close completely.\n\n" +
                            "Press CLOSE APP. Then manually open STAR POS again.\n\n" +
                            "The pending restore will run automatically."
                    )
                    .setCancelable(false)
                    .setPositiveButton(
                            "CLOSE APP",
                            (dialog, which) -> {

                                if (helper != null) {
                                    helper.close();
                                    helper = null;
                                }

                                finishAffinity();

                                android.os.Process.killProcess(
                                        android.os.Process.myPid()
                                );
                            }
                    )
                    .show();

                });

            } catch (Exception e) {

                String error = e.getMessage();

                runOnUiThread(() -> {

                    setButtons(true);

                    statusText.setText(
                            "RESTORE PREPARATION FAILED!\n\n" +
                            "Your current database has not been replaced.\n\n" +
                            (error == null
                                    ? "Unknown error."
                                    : error)
                    );
                });
            }

        }).start();
    }

    // GOOGLE DRIVE UPLOAD

    private void syncToGoogleDrive() {

        File[] files = getBackupFiles();

        if (files.length == 0) {
            statusText.setText(
                    "No local backup files found."
            );
            return;
        }

        setButtons(false);

        statusText.setText(
                "Requesting Google Drive permission..."
        );

        driveAuthManager.requestDriveAccess(
                new GoogleDriveAuthManager.AuthCallback() {

                    @Override
                    public void onSuccess(String accessToken) {

                        statusText.setText(
                                "Google permission received.\n\n" +
                                "Preparing backup upload..."
                        );

                        new Thread(() ->
                                uploadPendingBackups(
                                        files,
                                        accessToken
                                )
                        ).start();
                    }

                    @Override
                    public void onFailure(String error) {

                        runOnUiThread(() -> {

                            setButtons(true);

                            statusText.setText(
                                    "GOOGLE DRIVE AUTHORIZATION FAILED\n\n" +
                                    error
                            );
                        });
                    }
                }
        );
    }

    private void uploadPendingBackups(
            File[] files,
            String accessToken
    ) {

        SharedPreferences prefs =
                getSharedPreferences(
                        PREFS,
                        MODE_PRIVATE
                );

        int uploaded = 0;
        int alreadyUploaded = 0;

        String failure = null;

        for (File file : files) {

            if (isFinishing()) {
                return;
            }

            String preferenceKey =
                    "uploaded_" + file.getName();

            String existingId =
                    prefs.getString(preferenceKey, null);

            if (existingId != null &&
                    !existingId.trim().isEmpty()) {

                alreadyUploaded++;
                continue;
            }

            try {

                String response =
                        DriveBackupUploader.uploadBackup(
                                file,
                                accessToken
                        );

                JSONObject json =
                        new JSONObject(response);

                String driveFileId =
                        json.getString("id");

                if (driveFileId == null ||
                        driveFileId.trim().isEmpty()) {

                    throw new IOException(
                            "Google Drive file ID missing."
                    );
                }

                boolean saved = prefs.edit()
                        .putString(
                                preferenceKey,
                                driveFileId
                        )
                        .commit();

                if (!saved) {
                    throw new IOException(
                            "Upload record could not be saved."
                    );
                }

                uploaded++;

            } catch (Exception e) {

                failure = e.getMessage();

                if (failure == null) {
                    failure = "Unknown upload error.";
                }

                break;
            }
        }

        final int finalUploaded = uploaded;
        final int finalAlreadyUploaded = alreadyUploaded;
        final String finalFailure = failure;

        runOnUiThread(() -> {

            setButtons(true);

            StringBuilder report =
                    new StringBuilder();

            report.append("GOOGLE DRIVE SYNC REPORT\n\n");

            report.append("New uploads: ")
                    .append(finalUploaded)
                    .append("\n");

            report.append("Already uploaded: ")
                    .append(finalAlreadyUploaded)
                    .append("\n");

            report.append("\nLocal backup files were kept safely.");

            if (finalFailure != null) {

                report.append("\n\nUPLOAD FAILED:\n")
                        .append(finalFailure);

            } else {

                report.append("\n\nSYNC COMPLETED!");
            }

            statusText.setText(report.toString());

            Toast.makeText(
                    DatabaseBackupActivity.this,
                    finalFailure == null
                            ? "Drive sync completed!"
                            : "Drive sync stopped. Check report.",
                    Toast.LENGTH_LONG
            ).show();
        });
    }

    // CREATE LOCAL BACKUP

    private void createBackup() {

        setButtons(false);

        statusText.setText("Creating backup...");

        try {

            SQLiteDatabase db =
                    helper.getWritableDatabase();

            Cursor checkpoint = db.rawQuery(
                    "PRAGMA wal_checkpoint(FULL)",
                    null
            );

            try {

                if (checkpoint.moveToFirst() &&
                        checkpoint.getInt(0) != 0) {

                    throw new IOException(
                            "Database is busy."
                    );
                }

            } finally {
                checkpoint.close();
            }

            File databaseFile =
                    getDatabasePath("star_pos.db");

            if (!databaseFile.exists()) {
                throw new IOException(
                        "Database not found."
                );
            }

            if (!backupFolder.exists() &&
                    !backupFolder.mkdirs()) {

                throw new IOException(
                        "Cannot create backup folder."
                );
            }

            String timestamp =
                    new SimpleDateFormat(
                            "yyyyMMdd_HHmmss_SSS",
                            Locale.US
                    ).format(new Date());

            File backupFile = new File(
                    backupFolder,
                    "STAR_POS_" + timestamp + ".db"
            );

            copyDatabase(
                    databaseFile,
                    backupFile
            );

            String result =
                    checkDatabase(backupFile);

            if (!"ok".equalsIgnoreCase(result)) {

                backupFile.delete();

                throw new IOException(
                        "Backup verification failed: " + result
                );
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
                    "BACKUP FAILED!\n\n" +
                    e.getMessage()
            );

        } finally {
            setButtons(true);
        }
    }

    // VERIFY LOCAL BACKUPS

    private void verifyAllBackups() {

        setButtons(false);

        statusText.setText("Checking backups...");

        try {

            File[] files = getBackupFiles();

            if (files.length == 0) {

                statusText.setText(
                        "No backup files found."
                );

                return;
            }

            StringBuilder report =
                    new StringBuilder();

            int valid = 0;
            int invalid = 0;

            report.append(
                    "BACKUP VERIFICATION REPORT\n\n"
            );

            report.append("Total files: ")
                    .append(files.length)
                    .append("\n\n");

            SimpleDateFormat dateFormat =
                    new SimpleDateFormat(
                            "dd-MM-yyyy HH:mm:ss",
                            Locale.US
                    );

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
                                Locale.US,
                                "%.2f KB",
                                file.length() / 1024.0
                        ))
                        .append("\n");

                try {

                    String result =
                            checkDatabase(file);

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

                    report.append(e.getMessage())
                            .append("\n");
                }

                report.append(
                        "----------------------------\n"
                );
            }

            report.append("\nSUMMARY\n");

            report.append("Valid: ")
                    .append(valid)
                    .append("\n");

            report.append("Invalid: ")
                    .append(invalid)
                    .append("\n");

            statusText.setText(report.toString());

        } catch (Exception e) {

            statusText.setText(
                    "VERIFICATION ERROR\n\n" +
                    e.getMessage()
            );

        } finally {
            setButtons(true);
        }
    }

    // LOCAL BACKUP HISTORY

    private void showBackupList() {

        File[] files = getBackupFiles();

        StringBuilder report =
                new StringBuilder();

        report.append("BACKUP HISTORY\n\n");

        report.append("Total backups: ")
                .append(files.length)
                .append("\n\n");

        SimpleDateFormat dateFormat =
                new SimpleDateFormat(
                        "dd-MM-yyyy HH:mm:ss",
                        Locale.US
                );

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
                            Locale.US,
                            "%.2f KB",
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
                        name.toLowerCase(Locale.US)
                                .endsWith(".db")
        );

        if (files == null) {
            return new File[0];
        }

        Arrays.sort(
                files,
                new Comparator<File>() {

                    @Override
                    public int compare(File a, File b) {

                        return Long.compare(
                                b.lastModified(),
                                a.lastModified()
                        );
                    }
                }
        );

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
                    "PRAGMA integrity_check",
                    null
            );

            if (cursor.moveToFirst()) {
                return cursor.getString(0);
            }

            return "No result";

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

    private void setButtons(boolean enabled) {

        backupButton.setEnabled(enabled);
        verifyButton.setEnabled(enabled);
        connectDriveButton.setEnabled(enabled);
        syncDriveButton.setEnabled(enabled);
        viewDriveBackupsButton.setEnabled(enabled);
    }

    @Override
    protected void onDestroy() {

        if (helper != null) {
            helper.close();
        }

        super.onDestroy();
    }
}
