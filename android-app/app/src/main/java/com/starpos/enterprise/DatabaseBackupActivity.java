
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
                            "\n\n" +
                            "Downloaded file:\n" +
                            downloadedFile.getAbsolutePath() +
                            "\n\n" +
                            "SQLite Integrity Check: OK\n\n" +
                            "Your current database has NOT been changed."
                    );

                    Toast.makeText(
                            DatabaseBackupActivity.this,
                            "Backup downloaded and verified!",
                            Toast.LENGTH_LONG
                    ).show();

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
