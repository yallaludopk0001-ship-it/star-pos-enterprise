
package com.starpos.enterprise;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AutomaticBackupManager {

    public interface BackupCallback {
        void onSuccess(File backupFile);
        void onFailure(String error);
    }

    private static final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    public static void createBackup(
            Context context,
            BackupCallback callback
    ) {

        Context appContext = context.getApplicationContext();

        executor.execute(() -> {

            ProductDatabaseHelper helper = null;
            File backupFile = null;

            try {

                helper = new ProductDatabaseHelper(appContext);

                SQLiteDatabase db =
                        helper.getReadableDatabase();

                File backupFolder = new File(
                        appContext.getExternalFilesDir(
                                Environment.DIRECTORY_DOCUMENTS
                        ),
                        "STAR_POS_BACKUPS"
                );

                if (!backupFolder.exists()
                        && !backupFolder.mkdirs()) {

                    throw new IOException(
                            "Backup folder could not be created."
                    );
                }

                String timestamp =
                        new SimpleDateFormat(
                                "yyyyMMdd_HHmmss",
                                Locale.US
                        ).format(new Date());

                backupFile = new File(
                        backupFolder,
                        "STAR_POS_" + timestamp + ".db"
                );

                if (backupFile.exists()) {
                    throw new IOException(
                            "Backup file already exists."
                    );
                }

                String path = backupFile
                        .getAbsolutePath()
                        .replace("'", "''");

                // Create a consistent SQLite snapshot.
                db.execSQL(
                        "VACUUM INTO '" + path + "'"
                );

                if (!backupFile.exists()
                        || backupFile.length() == 0) {

                    throw new IOException(
                            "Backup file is empty."
                    );
                }

                // Verify backup database integrity.
                SQLiteDatabase checkDb =
                        SQLiteDatabase.openDatabase(
                                backupFile.getAbsolutePath(),
                                null,
                                SQLiteDatabase.OPEN_READONLY
                        );

                boolean valid = false;

                try {

                    Cursor cursor = checkDb.rawQuery(
                            "PRAGMA integrity_check",
                            null
                    );

                    try {

                        if (cursor.moveToFirst()) {

                            valid = "ok".equalsIgnoreCase(
                                    cursor.getString(0)
                            );
                        }

                    } finally {
                        cursor.close();
                    }

                } finally {
                    checkDb.close();
                }

                if (!valid) {
                    throw new IOException(
                            "Backup integrity verification failed."
                    );
                }

                File finalBackupFile = backupFile;

                new Handler(Looper.getMainLooper()).post(() -> {

                    if (callback != null) {
                        callback.onSuccess(finalBackupFile);
                    }

                });

            } catch (Exception e) {

                if (backupFile != null
                        && backupFile.exists()) {

                    backupFile.delete();
                }

                String error = e.getMessage();

                if (error == null) {
                    error = "Unknown backup error.";
                }

                String finalError = error;

                new Handler(Looper.getMainLooper()).post(() -> {

                    if (callback != null) {
                        callback.onFailure(finalError);
                    }

                });

            } finally {

                if (helper != null) {
                    helper.close();
                }

            }

        });
    }
}
