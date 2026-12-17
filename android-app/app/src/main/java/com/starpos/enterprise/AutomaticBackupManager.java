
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
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class AutomaticBackupManager {

    public interface BackupCallback {
        void onSuccess(File backupFile);
        void onFailure(String error);
    }

    private static final Object LOCK = new Object();

    private static final ScheduledExecutorService executor =
            Executors.newSingleThreadScheduledExecutor();

    private static final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    private static final List<BackupCallback> callbacks =
            new ArrayList<>();

    private static ScheduledFuture<?> pendingTask;

    private static final long BACKUP_DELAY_SECONDS = 3;

    private AutomaticBackupManager() {
    }

    // Request automatic backup.
    // Multiple requests within 3 seconds are combined.

    public static void createBackup(
            Context context,
            BackupCallback callback
    ) {

        if (context == null) {
            notifyFailure(callback, "Context is null.");
            return;
        }

        Context appContext =
                context.getApplicationContext();

        synchronized (LOCK) {

            if (callback != null) {
                callbacks.add(callback);
            }

            if (pendingTask != null) {
                pendingTask.cancel(false);
            }

            pendingTask = executor.schedule(
                    () -> performBackup(appContext),
                    BACKUP_DELAY_SECONDS,
                    TimeUnit.SECONDS
            );
        }
    }

    private static void performBackup(Context context) {

        List<BackupCallback> currentCallbacks;

        synchronized (LOCK) {

            pendingTask = null;

            currentCallbacks =
                    new ArrayList<>(callbacks);

            callbacks.clear();
        }

        ProductDatabaseHelper helper = null;
        File backupFile = null;

        try {

            helper = new ProductDatabaseHelper(context);

            SQLiteDatabase db =
                    helper.getReadableDatabase();

            File documentsFolder =
                    context.getExternalFilesDir(
                            Environment.DIRECTORY_DOCUMENTS
                    );

            if (documentsFolder == null) {
                throw new IOException(
                        "Device storage is unavailable."
                );
            }

            File backupFolder = new File(
                    documentsFolder,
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
                            "yyyyMMdd_HHmmss_SSS",
                            Locale.US
                    ).format(new Date());

            String uniqueId =
                    UUID.randomUUID()
                            .toString()
                            .substring(0, 8);

            backupFile = new File(
                    backupFolder,
                    "STAR_POS_" + timestamp
                            + "_" + uniqueId + ".db"
            );

            String path = backupFile
                    .getAbsolutePath()
                    .replace("'", "''");

            // Create a consistent SQLite snapshot.

            db.execSQL(
                    "VACUUM INTO '" + path + "'"
            );

            if (!backupFile.exists()
                    || backupFile.length() <= 0) {

                throw new IOException(
                        "Backup file is empty."
                );
            }

            // Verify database integrity.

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
                        "Backup verification failed."
                );
            }

            if (helper != null) {
                helper.close();
                helper = null;
            }

            notifySuccess(
                    currentCallbacks,
                    backupFile
            );

        } catch (Exception e) {

            if (backupFile != null
                    && backupFile.exists()) {

                backupFile.delete();
            }

            String error = e.getMessage();

            if (error == null) {
                error = "Unknown backup error.";
            }

            notifyFailure(
                    currentCallbacks,
                    error
            );

        } finally {

            if (helper != null) {
                helper.close();
            }
        }
    }

    private static void notifySuccess(
            List<BackupCallback> list,
            File file
    ) {

        mainHandler.post(() -> {

            for (BackupCallback callback : list) {

                if (callback != null) {
                    callback.onSuccess(file);
                }
            }
        });
    }

    private static void notifyFailure(
            List<BackupCallback> list,
            String error
    ) {

        mainHandler.post(() -> {

            for (BackupCallback callback : list) {

                if (callback != null) {
                    callback.onFailure(error);
                }
            }
        });
    }

    private static void notifyFailure(
            BackupCallback callback,
            String error
    ) {

        if (callback == null) {
            return;
        }

        mainHandler.post(
                () -> callback.onFailure(error)
        );
    }
}
