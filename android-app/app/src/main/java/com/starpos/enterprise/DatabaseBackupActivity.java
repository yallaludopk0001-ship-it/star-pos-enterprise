
package com.starpos.enterprise;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class DatabaseBackupActivity extends Activity {

    private static final String TAG = "STAR_POS_BACKUP";

    private static final int REQUIRED_DB_VERSION = 5;

    private static final String DB_NAME = "star_pos.db";

    private static final String PREFS =
            "STAR_POS_DRIVE_SETTINGS";

    private static final String KEY_CONNECTED =
            "drive_connected";

    private static final String UPLOADED_PREFIX =
            "uploaded_";

    private static final String AUTO_BACKUP_WORK_NAME =
            "STAR_POS_AUTO_BACKUP";

    private static final String[] REQUIRED_TABLES = {
            "products",
            "product_code_counter",
            "sales",
            "sale_items",
            "bill_counter",
            "suppliers",
            "purchases",
            "purchase_items",
            "purchase_counter",
            "customers",
            "customer_transactions"
    };

    private TextView statusText;

    private Button backupButton;
    private Button verifyButton;
    private Button connectDriveButton;
    private Button syncDriveButton;
    private Button viewDriveBackupsButton;
    private Button diagnosticButton;

    private ProductDatabaseHelper helper;

    private File backupFolder;

    private GoogleDriveAuthManager driveAuthManager;

    private volatile boolean operationRunning = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        helper = new ProductDatabaseHelper(this);

        driveAuthManager =
                new GoogleDriveAuthManager(this);

        File documents = getExternalFilesDir(
                Environment.DIRECTORY_DOCUMENTS
        );

        if (documents == null) {
            Toast.makeText(
                    this,
                    "Backup storage is unavailable.",
                    Toast.LENGTH_LONG
            ).show();

            finish();
            return;
        }

        backupFolder = new File(
                documents,
                "STAR_POS_BACKUPS"
        );

        createInterface();

        updateDriveButton();

        showBackupList();
    }

    // -------------------------------------------------
    // USER INTERFACE
    // -------------------------------------------------

    private void createInterface() {

        LinearLayout root = new LinearLayout(this);

        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(20, 20, 20, 20);
        root.setBackgroundColor(0xFFF2F5FA);

        TextView title = new TextView(this);

        title.setText("STAR POS BACKUP MANAGER");
        title.setTextSize(23);
        title.setTextColor(0xFF172033);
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

        // Automatic backup diagnostic button.

        diagnosticButton = new Button(this);
        diagnosticButton.setText(
                "CHECK AUTOMATIC BACKUP STATUS"
        );
        root.addView(diagnosticButton);

        ScrollView scrollView = new ScrollView(this);

        scrollView.setFillViewport(true);

        statusText = new TextView(this);

        statusText.setTextSize(15);
        statusText.setTextColor(0xFF172033);
        statusText.setPadding(12, 20, 12, 30);

        scrollView.addView(statusText);

        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        0,
                        1
                );

        params.topMargin = 12;

        root.addView(scrollView, params);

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

        diagnosticButton.setOnClickListener(
                v -> checkAutomaticBackupStatus()
        );
    }

    private void setButtons(boolean enabled) {

        backupButton.setEnabled(enabled);
        verifyButton.setEnabled(enabled);
        connectDriveButton.setEnabled(enabled);
        syncDriveButton.setEnabled(enabled);
        viewDriveBackupsButton.setEnabled(enabled);
        diagnosticButton.setEnabled(enabled);
    }

    private boolean beginOperation() {

        if (operationRunning) {
            return false;
        }

        operationRunning = true;

        setButtons(false);

        return true;
    }

    private void endOperation() {

        operationRunning = false;

        if (!isFinishing() && !isDestroyed()) {
            setButtons(true);
        }
    }

    private void showStatus(String message) {

        if (!isFinishing() && !isDestroyed()) {
            statusText.setText(message);
        }
    }

    private void showToast(String message) {

        if (!isFinishing() && !isDestroyed()) {
            Toast.makeText(
                    this,
                    message,
                    Toast.LENGTH_LONG
            ).show();
        }
    }

    private String getError(Exception e) {

        String message = e.getMessage();

        return message == null
                ? e.getClass().getSimpleName()
                : message;
    }

    // -------------------------------------------------
    // AUTOMATIC BACKUP DIAGNOSTICS
    // -------------------------------------------------

    private void checkAutomaticBackupStatus() {

        if (!beginOperation()) {
            return;
        }

        showStatus(
                "Checking automatic backup system...\n\n" +
                "Please wait."
        );

        new Thread(() -> {

            StringBuilder report =
                    new StringBuilder();

            try {

                BackupQueueDatabase queue =
                        BackupQueueDatabase.getInstance(
                                getApplicationContext()
                        );

                report.append(
                        "STAR POS AUTOMATIC BACKUP DIAGNOSTICS\n\n"
                );

                // Queue database health.

                report.append("QUEUE DATABASE: ");

                boolean healthy =
                        queue.isDatabaseAccessible();

                report.append(
                        healthy ? "HEALTHY" : "ERROR"
                );

                report.append("\n\n");

                // Pending jobs.

                report.append("PENDING JOBS: ")
                        .append(queue.getPendingCount())
                        .append("\n\n");

                // Recent jobs.

                List<BackupQueueDatabase.BackupJob> jobs =
                        queue.getRecentJobs(20);

                report.append("RECENT BACKUP JOBS\n");
                report.append(
                        "============================\n\n"
                );

                if (jobs == null || jobs.isEmpty()) {

                    report.append(
                            "NO BACKUP JOB FOUND.\n\n"
                    );

                } else {

                    SimpleDateFormat dateFormat =
                            new SimpleDateFormat(
                                    "dd-MM-yyyy HH:mm:ss",
                                    Locale.US
                            );

                    for (
                            BackupQueueDatabase.BackupJob job
                            : jobs
                    ) {

                        report.append("JOB ID: ")
                                .append(job.id)
                                .append("\n");

                        report.append("REASON: ")
                                .append(job.reason)
                                .append("\n");

                        report.append("STATUS: ")
                                .append(job.status)
                                .append("\n");

                        report.append("ATTEMPTS: ")
                                .append(job.attempts)
                                .append("\n");

                        report.append("LAST UPDATE: ")
                                .append(
                                        dateFormat.format(
                                                new Date(job.updatedAt)
                                        )
                                )
                                .append("\n");

                        report.append("BACKUP FILE: ")
                                .append(
                                        job.backupFile == null
                                                ? "NOT CREATED"
                                                : job.backupFile
                                )
                                .append("\n");

                        report.append("CLOUD STATUS: ")
                                .append(job.cloudStatus)
                                .append("\n");

                        report.append("LAST ERROR: ")
                                .append(
                                        job.lastError == null
                                                ? "NONE"
                                                : job.lastError
                                )
                                .append("\n");

                        report.append(
                                "----------------------------\n"
                        );
                    }
                }

                // WorkManager status.

                report.append("\nWORKMANAGER STATUS\n");

                report.append(
                        "============================\n"
                );

                try {

                    androidx.work.WorkManager workManager =
                            androidx.work.WorkManager.getInstance(
                                    getApplicationContext()
                            );

                    List<androidx.work.WorkInfo> workInfos =
                            workManager
                                    .getWorkInfosForUniqueWork(
                                            AUTO_BACKUP_WORK_NAME
                                    )
                                    .get(
                                            15,
                                            java.util.concurrent.TimeUnit.SECONDS
                                    );

                    if (
                            workInfos == null ||
                            workInfos.isEmpty()
                    ) {

                        report.append(
                                "AUTO BACKUP WORK: NOT FOUND\n"
                        );

                    } else {

                        for (
                                androidx.work.WorkInfo info
                                : workInfos
                        ) {

                            report.append("WORK STATE: ")
                                    .append(info.getState())
                                    .append("\n");

                            report.append("WORK ID: ")
                                    .append(info.getId())
                                    .append("\n");

                            report.append("RUN ATTEMPTS: ")
                                    .append(
                                            info.getRunAttemptCount()
                                    )
                                    .append("\n\n");
                        }
                    }

                } catch (Exception e) {

                    report.append(
                            "WORKMANAGER CHECK ERROR: "
                    );

                    report.append(getError(e))
                            .append("\n");
                }

                // Local backup folder.

                report.append("\nBACKUP FOLDER\n");

                report.append(
                        "============================\n"
                );

                File[] files = getBackupFiles();

                report.append("LOCAL BACKUP FILES: ")
                        .append(files.length)
                        .append("\n\n");

                for (File file : files) {

                    report.append(file.getName())
                            .append("\n");

                    report.append(
                            formatSize(file.length())
                    );

                    report.append("\n\n");
                }

            } catch (Exception e) {

                report.append("\nDIAGNOSTIC ERROR:\n");

                report.append(
                        getError(e)
                );
            }

            String finalReport =
                    report.toString();

            runOnUiThread(() -> {

                endOperation();

                showStatus(finalReport);
            });

        }).start();
    }

    // -------------------------------------------------
    // GOOGLE DRIVE AUTHORIZATION
    // -------------------------------------------------

    private void connectGoogleDrive() {

        if (!beginOperation()) {
            return;
        }

        statusText.setText(
                "Requesting Google Drive permission..."
        );

        driveAuthManager.requestDriveAccess(
                new GoogleDriveAuthManager.AuthCallback() {

                    @Override
                    public void onSuccess(String accessToken) {

                        getSharedPreferences(
                                PREFS,
                                MODE_PRIVATE
                        ).edit()
                                .putBoolean(
                                        KEY_CONNECTED,
                                        true
                                )
                                .apply();

                        endOperation();

                        updateDriveButton();

                        showStatus(
                                "GOOGLE DRIVE PERMISSION GRANTED!\n\n" +
                                "You can now synchronize backups."
                        );

                        showToast(
                                "Google Drive permission granted."
                        );
                    }

                    @Override
                    public void onFailure(String error) {

                        endOperation();

                        showStatus(
                                "GOOGLE DRIVE AUTHORIZATION FAILED\n\n" +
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
                prefs.getBoolean(
                        KEY_CONNECTED,
                        false
                );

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

    // -------------------------------------------------
    // LOCAL BACKUP CREATION
    // -------------------------------------------------

    private void createBackup() {

        if (!beginOperation()) {
            return;
        }

        statusText.setText(
                "Creating a consistent SQLite backup...\n\n" +
                "Please wait."
        );

        new Thread(() -> {

            File temporaryFile = null;
            File finalFile = null;

            try {

                if (!backupFolder.exists() &&
                        !backupFolder.mkdirs()) {

                    throw new IOException(
                            "Cannot create backup directory."
                    );
                }

                SQLiteDatabase db =
                        helper.getWritableDatabase();

                String timestamp =
                        new SimpleDateFormat(
                                "yyyyMMdd_HHmmss_SSS",
                                Locale.US
                        ).format(new Date());

                String unique =
                        UUID.randomUUID()
                                .toString()
                                .substring(0, 8);

                String fileName =
                        "STAR_POS_" +
                        timestamp +
                        "_" +
                        unique +
                        ".db";

                finalFile = new File(
                        backupFolder,
                        fileName
                );

                temporaryFile = new File(
                        backupFolder,
                        fileName + ".tmp"
                );

                if (temporaryFile.exists() &&
                        !temporaryFile.delete()) {

                    throw new IOException(
                            "Cannot clear temporary backup."
                    );
                }

                if (finalFile.exists()) {

                    throw new IOException(
                            "Backup filename already exists."
                    );
                }

                String path =
                        temporaryFile.getAbsolutePath()
                                .replace("'", "''");

                db.execSQL(
                        "VACUUM INTO '" + path + "'"
                );

                if (!temporaryFile.exists() ||
                        temporaryFile.length() <= 0) {

                    throw new IOException(
                            "SQLite did not create a valid backup file."
                    );
                }

                verifyDatabaseOrThrow(temporaryFile);

                if (!temporaryFile.renameTo(finalFile)) {

                    throw new IOException(
                            "Cannot finalize backup file."
                    );
                }

                verifyDatabaseOrThrow(finalFile);

                File completedFile = finalFile;

                runOnUiThread(() -> {

                    endOperation();

                    showStatus(
                            "BACKUP CREATED SUCCESSFULLY!\n\n" +
                            "File: " + completedFile.getName() +
                            "\n\nSize: " +
                            formatSize(completedFile.length()) +
                            "\n\nSQLite Integrity: OK\n" +
                            "Database Version: 5\n" +
                            "Required Tables: VERIFIED"
                    );

                    showToast(
                            "Backup created and verified successfully."
                    );

                    showBackupList();
                });

            } catch (Exception e) {

                if (temporaryFile != null &&
                        temporaryFile.exists()) {
                    temporaryFile.delete();
                }

                if (finalFile != null &&
                        finalFile.exists()) {
                    finalFile.delete();
                }

                String error = getError(e);

                runOnUiThread(() -> {

                    endOperation();

                    showStatus(
                            "BACKUP FAILED!\n\n" + error
                    );
                });
            }

        }).start();
    }

    // -------------------------------------------------
    // DATABASE VALIDATION
    // -------------------------------------------------

    private void verifyDatabaseOrThrow(File file)
            throws Exception {

        String result = checkDatabase(file);

        if (!"ok".equalsIgnoreCase(result)) {

            throw new IOException(
                    "Database verification failed: " + result
            );
        }
    }

    private String checkDatabase(File file) {

        SQLiteDatabase database = null;
        Cursor cursor = null;

        try {

            if (file == null ||
                    !file.exists() ||
                    file.length() <= 0) {

                return "File missing or empty.";
            }

            database = SQLiteDatabase.openDatabase(
                    file.getAbsolutePath(),
                    null,
                    SQLiteDatabase.OPEN_READONLY
            );

            cursor = database.rawQuery(
                    "PRAGMA integrity_check",
                    null
            );

            if (!cursor.moveToFirst()) {
                return "Integrity check returned no result.";
            }

            String integrity =
                    cursor.getString(0);

            cursor.close();
            cursor = null;

            if (!"ok".equalsIgnoreCase(integrity)) {
                return "SQLite integrity: " + integrity;
            }

            cursor = database.rawQuery(
                    "PRAGMA user_version",
                    null
            );

            if (!cursor.moveToFirst()) {
                return "Database version unavailable.";
            }

            int version = cursor.getInt(0);

            cursor.close();
            cursor = null;

            if (version < REQUIRED_DB_VERSION || version > 12) {

                return "Wrong database version. Required: " +
                        REQUIRED_DB_VERSION + " to 12" +
                        ", Found: " + version;
            }

            for (String table : REQUIRED_TABLES) {

                cursor = database.rawQuery(
                        "SELECT name FROM sqlite_master " +
                        "WHERE type='table' AND name=?",
                        new String[]{table}
                );

                boolean exists = cursor.moveToFirst();

                cursor.close();
                cursor = null;

                if (!exists) {

                    return "Required table missing: " + table;
                }
            }

            return "ok";

        } catch (Exception e) {

            return "Verification error: " + getError(e);

        } finally {

            if (cursor != null) {
                cursor.close();
            }

            if (database != null) {
                database.close();
            }
        }
    }

    // -------------------------------------------------
    // VERIFY ALL LOCAL BACKUPS
    // -------------------------------------------------

    private void verifyAllBackups() {

        if (!beginOperation()) {
            return;
        }

        statusText.setText(
                "Verifying all local backups..."
        );

        new Thread(() -> {

            try {

                File[] files = getBackupFiles();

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
                            .append(formatSize(file.length()))
                            .append("\n");

                    String result =
                            checkDatabase(file);

                    if ("ok".equalsIgnoreCase(result)) {

                        valid++;

                        report.append("STATUS: VALID\n");

                    } else {

                        invalid++;

                        report.append("STATUS: INVALID\n");

                        report.append("REASON: ")
                                .append(result)
                                .append("\n");
                    }

                    report.append(
                            "--------------------------------\n"
                    );
                }

                report.append("\nSUMMARY\n");

                report.append("Valid: ")
                        .append(valid)
                        .append("\n");

                report.append("Invalid: ")
                        .append(invalid)
                        .append("\n");

                String finalReport = report.toString();

                runOnUiThread(() -> {

                    endOperation();

                    showStatus(finalReport);
                });

            } catch (Exception e) {

                String error = getError(e);

                runOnUiThread(() -> {

                    endOperation();

                    showStatus(
                            "VERIFICATION FAILED\n\n" + error
                    );
                });
            }

        }).start();
    }

    // -------------------------------------------------
    // LOCAL BACKUP HISTORY
    // -------------------------------------------------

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
                    .append(formatSize(file.length()))
                    .append("\n\n");
        }

        statusText.setText(report.toString());
    }

    private File[] getBackupFiles() {

        if (backupFolder == null ||
                !backupFolder.exists()) {

            return new File[0];
        }

        File[] files = backupFolder.listFiles(
                (dir, name) -> {

                    String lower =
                            name.toLowerCase(Locale.US);

                    return lower.endsWith(".db") &&
                            !lower.endsWith(".tmp.db");
                }
        );

        if (files == null) {
            return new File[0];
        }

        Arrays.sort(
                files,
                (a, b) -> Long.compare(
                        b.lastModified(),
                        a.lastModified()
                )
        );

        return files;
    }

    private String formatSize(long bytes) {

        return String.format(
                Locale.US,
                "%.2f KB",
                bytes / 1024.0
        );
    }

    // -------------------------------------------------
    // GOOGLE DRIVE BACKUP LIST
    // -------------------------------------------------

    private void loadGoogleDriveBackups() {

        if (!beginOperation()) {
            return;
        }

        statusText.setText(
                "Requesting Google Drive authorization..."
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

                                    endOperation();

                                    showGoogleDriveBackupDialog(
                                            backups,
                                            accessToken
                                    );
                                });

                            } catch (Exception e) {

                                String error = getError(e);

                                runOnUiThread(() -> {

                                    endOperation();

                                    showStatus(
                                            "GOOGLE DRIVE LIST FAILED\n\n" +
                                            error
                                    );
                                });
                            }

                        }).start();
                    }

                    @Override
                    public void onFailure(String error) {

                        endOperation();

                        showStatus(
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

            showStatus(
                    "NO GOOGLE DRIVE BACKUPS FOUND."
            );

            showToast(
                    "No STAR POS backups found."
            );

            return;
        }

        String[] names = new String[backups.size()];

        for (int i = 0; i < backups.size(); i++) {

            DriveBackupInfo backup = backups.get(i);

            names[i] =
                    backup.getFileName() +
                    "\nModified: " +
                    backup.getModifiedTime();
        }

        new AlertDialog.Builder(this)
                .setTitle("GOOGLE DRIVE BACKUPS")
                .setItems(names, (dialog, which) -> {

                    DriveBackupInfo selected =
                            backups.get(which);

                    downloadSelectedBackup(
                            selected,
                            accessToken
                    );
                })
                .setNegativeButton("CANCEL", null)
                .show();
    }

    // -------------------------------------------------
    // DOWNLOAD AND VERIFY
    // -------------------------------------------------

    private void downloadSelectedBackup(
            DriveBackupInfo selected,
            String accessToken
    ) {

        if (!beginOperation()) {
            return;
        }

        statusText.setText(
                "Downloading backup...\n\n" +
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

                verifyDatabaseOrThrow(downloadedFile);

                runOnUiThread(() -> {

                    endOperation();

                    statusText.setText(
                            "GOOGLE DRIVE BACKUP VERIFIED!\n\n" +
                            "File: " + selected.getFileName() +
                            "\n\nSQLite Integrity: OK\n" +
                            "Database Version: 5\n" +
                            "Required Tables: VERIFIED\n\n" +
                            "Current database is unchanged."
                    );

                    new AlertDialog.Builder(
                            DatabaseBackupActivity.this
                    )
                            .setTitle("BACKUP VERIFIED")
                            .setMessage(
                                    "Backup verification successful.\n\n" +
                                    "RESTORE: Prepare a safety backup " +
                                    "and then restore this database.\n\n" +
                                    "DOWNLOAD ONLY: Keep the current " +
                                    "database unchanged."
                            )
                            .setPositiveButton(
                                    "RESTORE THIS BACKUP",
                                    (dialog, which) ->
                                            confirmRestore(downloadedFile)
                            )
                            .setNegativeButton(
                                    "DOWNLOAD ONLY",
                                    (dialog, which) -> {

                                        showStatus(
                                                "BACKUP DOWNLOADED AND VERIFIED!\n\n" +
                                                downloadedFile.getAbsolutePath() +
                                                "\n\nCurrent database is unchanged."
                                        );

                                        showToast(
                                                "Download completed. No restore performed."
                                        );
                                    }
                            )
                            .show();
                });

            } catch (Exception e) {

                String error = getError(e);

                runOnUiThread(() -> {

                    endOperation();

                    showStatus(
                            "DOWNLOAD OR VERIFICATION FAILED\n\n" +
                            error
                    );
                });
            }

        }).start();
    }

    // -------------------------------------------------
    // RESTORE CONFIRMATION
    // -------------------------------------------------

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
                .setNegativeButton(
                        "CANCEL",
                        null
                )
                .show();
    }

    private void prepareRestore(File downloadedFile) {

        if (!beginOperation()) {
            return;
        }

        statusText.setText(
                "Preparing safe database restore...\n\n" +
                "Creating safety backup. Please wait."
        );

        new Thread(() -> {

            try {

                verifyDatabaseOrThrow(downloadedFile);

                DatabaseRestoreManager restoreManager =
                        new DatabaseRestoreManager(
                                getApplicationContext()
                        );

                File safetyBackup =
                        restoreManager.prepareRestore(
                                downloadedFile
                        );

                runOnUiThread(() -> {

                    endOperation();

                    statusText.setText(
                            "RESTORE PREPARED SUCCESSFULLY!\n\n" +
                            "Safety Backup:\n" +
                            safetyBackup.getAbsolutePath() +
                            "\n\nCurrent database has not been replaced yet."
                    );

                    new AlertDialog.Builder(
                            DatabaseBackupActivity.this
                    )
                            .setTitle("RESTORE READY")
                            .setMessage(
                                    "Safety Backup successfully created.\n\n" +
                                    "STAR POS must now close completely.\n\n" +
                                    "Press CLOSE APP, then manually open " +
                                    "STAR POS again.\n\n" +
                                    "The pending restore will run at startup."
                            )
                            .setCancelable(false)
                            .setPositiveButton(
                                    "CLOSE APP",
                                    (dialog, which) -> closeApplicationForRestore()
                            )
                            .show();
                });

            } catch (Exception e) {

                String error = getError(e);

                runOnUiThread(() -> {

                    endOperation();

                    showStatus(
                            "RESTORE PREPARATION FAILED!\n\n" +
                            "Current database has not been intentionally replaced.\n\n" +
                            error
                    );
                });
            }

        }).start();
    }

    private void closeApplicationForRestore() {

        try {

            if (helper != null) {
                helper.close();
                helper = null;
            }

        } catch (Exception ignored) {
        }

        finishAffinity();

        android.os.Process.killProcess(
                android.os.Process.myPid()
        );
    }

    // -------------------------------------------------
    // GOOGLE DRIVE UPLOAD
    // -------------------------------------------------

    private void syncToGoogleDrive() {

        if (!beginOperation()) {
            return;
        }

        File[] files = getBackupFiles();

        if (files.length == 0) {

            endOperation();

            showStatus(
                    "No local backup files found."
            );

            return;
        }

        statusText.setText(
                "Requesting Google Drive permission..."
        );

        driveAuthManager.requestDriveAccess(
                new GoogleDriveAuthManager.AuthCallback() {

                    @Override
                    public void onSuccess(String accessToken) {

                        statusText.setText(
                                "Google permission received.\n\n" +
                                "Preparing backup uploads..."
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

                        endOperation();

                        showStatus(
                                "GOOGLE DRIVE AUTHORIZATION FAILED\n\n" +
                                error
                        );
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
        int failed = 0;

        List<String> errors =
                new ArrayList<>();

        for (File file : files) {

            if (isFinishing() || isDestroyed()) {
                return;
            }

            if (!file.exists() || file.length() <= 0) {
                failed++;
                errors.add(
                        file.getName() + ": Missing or empty file."
                );
                continue;
            }

            String preferenceKey =
                    UPLOADED_PREFIX + file.getName();

            String existingId =
                    prefs.getString(
                            preferenceKey,
                            null
                    );

            if (existingId != null &&
                    !existingId.trim().isEmpty()) {

                alreadyUploaded++;
                continue;
            }

            try {

                verifyDatabaseOrThrow(file);

                String response =
                        DriveBackupUploader.uploadBackup(
                                file,
                                accessToken
                        );

                JSONObject json =
                        new JSONObject(response);

                String driveFileId =
                        json.optString("id", "");

                if (driveFileId.trim().isEmpty()) {

                    throw new IOException(
                            "Google Drive did not return a file ID."
                    );
                }

                boolean saved =
                        prefs.edit()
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

                failed++;

                errors.add(
                        file.getName() + ": " + getError(e)
                );
            }
        }

        final int finalUploaded = uploaded;
        final int finalAlreadyUploaded = alreadyUploaded;
        final int finalFailed = failed;

        final StringBuilder errorReport =
                new StringBuilder();

        for (String error : errors) {

            errorReport.append("\n")
                    .append(error)
                    .append("\n");
        }

        runOnUiThread(() -> {

            endOperation();

            StringBuilder report =
                    new StringBuilder();

            report.append(
                    "GOOGLE DRIVE SYNC REPORT\n\n"
            );

            report.append("New uploads: ")
                    .append(finalUploaded)
                    .append("\n");

            report.append("Already uploaded: ")
                    .append(finalAlreadyUploaded)
                    .append("\n");

            report.append("Failed: ")
                    .append(finalFailed)
                    .append("\n\n");

            report.append(
                    "Local backups were NOT deleted."
            );

            if (finalFailed > 0) {

                report.append(
                        "\n\nERROR DETAILS:\n"
                );

                report.append(errorReport);

                report.append(
                        "\nYou can retry the failed backups later."
                );

            } else {

                report.append(
                        "\n\nSYNC COMPLETED SUCCESSFULLY!"
                );
            }

            showStatus(report.toString());

            showToast(
                    finalFailed == 0
                            ? "Drive sync completed."
                            : "Some uploads failed. Check report."
            );
        });
    }

    // -------------------------------------------------
    // ACTIVITY LIFECYCLE
    // -------------------------------------------------

    @Override
    protected void onDestroy() {

        if (helper != null) {

            try {
                helper.close();
            } catch (Exception ignored) {
            }

            helper = null;
        }

        super.onDestroy();
    }
}
