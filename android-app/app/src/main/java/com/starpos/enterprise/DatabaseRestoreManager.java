
package com.starpos.enterprise;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Environment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public class DatabaseRestoreManager {

    private static final int REQUIRED_DB_VERSION = 5;

    private static final String DB_NAME =
            "star_pos.db";

    private static final String PENDING_NAME =
            "star_pos_restore_pending.db";

    private static final String MARKER_NAME =
            "star_pos_restore_pending.txt";

    private static final String ROLLBACK_NAME =
            "star_pos_pre_restore.db";

    private final Context appContext;

    public DatabaseRestoreManager(Context context) {
        appContext = context.getApplicationContext();
    }

    // DATABASE PATHS

    private File getDatabaseFolder() {
        return appContext.getDatabasePath(DB_NAME)
                .getParentFile();
    }

    private File getLiveDatabase() {
        return appContext.getDatabasePath(DB_NAME);
    }

    public File getPendingRestoreFile() {
        return new File(
                getDatabaseFolder(),
                PENDING_NAME
        );
    }

    private File getMarkerFile() {
        return new File(
                appContext.getFilesDir(),
                MARKER_NAME
        );
    }

    private File getRollbackFile() {
        return new File(
                getDatabaseFolder(),
                ROLLBACK_NAME
        );
    }

    public boolean hasPendingRestore() {
        return getMarkerFile().exists()
                && getPendingRestoreFile().exists();
    }

    // VERIFY DATABASE

    public boolean verifyRestoreDatabase(File file)
            throws Exception {

        if (file == null ||
                !file.exists() ||
                file.length() <= 0) {

            throw new IOException(
                    "Restore database is missing or empty."
            );
        }

        SQLiteDatabase db =
                SQLiteDatabase.openDatabase(
                        file.getAbsolutePath(),
                        null,
                        SQLiteDatabase.OPEN_READONLY
                );

        try {

            if (db.getVersion() != REQUIRED_DB_VERSION) {
                throw new IOException(
                        "Database Version 5 is required."
                );
            }

            Cursor cursor = db.rawQuery(
                    "PRAGMA integrity_check",
                    null
            );

            try {

                if (!cursor.moveToFirst() ||
                        !"ok".equalsIgnoreCase(
                                cursor.getString(0)
                        )) {

                    throw new IOException(
                            "SQLite integrity check failed."
                    );
                }

            } finally {
                cursor.close();
            }

            String[] requiredTables = {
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

            for (String table : requiredTables) {

                Cursor tableCursor = db.rawQuery(
                        "SELECT name FROM sqlite_master " +
                        "WHERE type='table' AND name=?",
                        new String[]{table}
                );

                try {

                    if (!tableCursor.moveToFirst()) {
                        throw new IOException(
                                "Required table missing: " + table
                        );
                    }

                } finally {
                    tableCursor.close();
                }
            }

            return true;

        } finally {
            db.close();
        }
    }

    // CHECKPOINT DATABASE

    private void checkpointDatabase(
            SQLiteDatabase db
    ) throws IOException {

        Cursor cursor = db.rawQuery(
                "PRAGMA wal_checkpoint(TRUNCATE)",
                null
        );

        try {

            if (!cursor.moveToFirst()) {
                throw new IOException(
                        "Database checkpoint returned no result."
                );
            }

            int busy = cursor.getInt(0);
            int log = cursor.getInt(1);
            int checkpointed = cursor.getInt(2);

            if (busy != 0 ||
                    (log >= 0 && checkpointed < log)) {

                throw new IOException(
                        "Database is busy. Close other screens and try again."
                );
            }

        } finally {
            cursor.close();
        }
    }

    // FILE COPY

    private void copyFile(
            File source,
            File destination
    ) throws IOException {

        File parent = destination.getParentFile();

        if (parent != null &&
                !parent.exists() &&
                !parent.mkdirs()) {

            throw new IOException(
                    "Destination folder could not be created."
            );
        }

        try (
                FileInputStream input =
                        new FileInputStream(source);

                FileOutputStream output =
                        new FileOutputStream(destination)
        ) {

            byte[] buffer = new byte[8192];

            int length;

            while ((length = input.read(buffer)) != -1) {
                output.write(buffer, 0, length);
            }

            output.flush();
            output.getFD().sync();
        }
    }

    // SAFE DELETE

    private void safeDelete(File file)
            throws IOException {

        if (file.exists() && !file.delete()) {
            throw new IOException(
                    "Could not delete file: " +
                    file.getName()
            );
        }
    }

    // CREATE SAFETY BACKUP

    private File createSafetyBackup()
            throws Exception {

        ProductDatabaseHelper helper =
                new ProductDatabaseHelper(appContext);

        File safetyFile;

        try {

            SQLiteDatabase db =
                    helper.getWritableDatabase();

            checkpointDatabase(db);

            File documents =
                    appContext.getExternalFilesDir(
                            Environment.DIRECTORY_DOCUMENTS
                    );

            if (documents == null) {
                throw new IOException(
                        "Device storage unavailable."
                );
            }

            File folder = new File(
                    documents,
                    "STAR_POS_BACKUPS"
            );

            if (!folder.exists() &&
                    !folder.mkdirs()) {

                throw new IOException(
                        "Safety backup folder unavailable."
                );
            }

            safetyFile = new File(
                    folder,
                    "STAR_POS_SAFETY_" +
                    System.currentTimeMillis() +
                    "_" +
                    UUID.randomUUID() +
                    ".db"
            );

        } finally {
            helper.close();
        }

        File liveDatabase = getLiveDatabase();

        if (!liveDatabase.exists()) {
            throw new IOException(
                    "Current database not found."
            );
        }

        copyFile(
                liveDatabase,
                safetyFile
        );

        verifyRestoreDatabase(safetyFile);

        return safetyFile;
    }

    // PREPARE RESTORE

    public File prepareRestore(File downloadedFile)
            throws Exception {

        if (getMarkerFile().exists() ||
                getPendingRestoreFile().exists() ||
                getRollbackFile().exists()) {

            throw new IOException(
                    "Previous restore files exist. Recovery is required first."
            );
        }

        verifyRestoreDatabase(downloadedFile);

        File safetyBackup =
                createSafetyBackup();

        File pendingFile =
                getPendingRestoreFile();

        File temporaryMarker =
                new File(
                        appContext.getFilesDir(),
                        MARKER_NAME + ".tmp"
                );

        try {

            safeDelete(pendingFile);
            safeDelete(temporaryMarker);

            copyFile(
                    downloadedFile,
                    pendingFile
            );

            verifyRestoreDatabase(pendingFile);

            try (
                    FileOutputStream output =
                            new FileOutputStream(temporaryMarker)
            ) {

                output.write(
                        safetyBackup.getAbsolutePath()
                                .getBytes(StandardCharsets.UTF_8)
                );

                output.flush();
                output.getFD().sync();
            }

            if (!temporaryMarker.renameTo(getMarkerFile())) {
                throw new IOException(
                        "Restore marker could not be created."
                );
            }

            return safetyBackup;

        } catch (Exception e) {

            safeDelete(pendingFile);
            safeDelete(temporaryMarker);

            throw e;
        }
    }

    // READ SAFETY BACKUP PATH

    private File readSafetyBackupPath()
            throws IOException {

        try (
                FileInputStream input =
                        new FileInputStream(getMarkerFile());

                BufferedReader reader =
                        new BufferedReader(
                                new InputStreamReader(
                                        input,
                                        StandardCharsets.UTF_8
                                )
                        )
        ) {

            String path = reader.readLine();

            if (path == null ||
                    path.trim().isEmpty()) {

                throw new IOException(
                        "Safety backup path is missing."
                );
            }

            return new File(path);
        }
    }

    // REMOVE DATABASE SIDE FILES

    private void deleteSidecar(String path)
            throws IOException {

        safeDelete(new File(path));
    }

    private void deleteLiveSidecars()
            throws IOException {

        String path =
                getLiveDatabase().getAbsolutePath();

        deleteSidecar(path + "-wal");
        deleteSidecar(path + "-shm");
        deleteSidecar(path + "-journal");
    }

    // RECOVER INTERRUPTED RESTORE

    public boolean recoverInterruptedRestore()
            throws Exception {

        File live = getLiveDatabase();
        File rollback = getRollbackFile();
        File pending = getPendingRestoreFile();
        File marker = getMarkerFile();

        if (!rollback.exists()) {
            return false;
        }

        // Always verify the original database first.

        verifyRestoreDatabase(rollback);

        // If installed database is valid,
        // finish the successful restore cleanup.

        if (live.exists()) {

            try {

                verifyRestoreDatabase(live);

                safeDelete(marker);
                safeDelete(pending);
                safeDelete(rollback);

                return true;

            } catch (Exception invalidDatabase) {

                // Continue with original database recovery.
            }
        }

        // Remove invalid or incomplete new database.

        safeDelete(live);

        deleteLiveSidecars();

        // Restore original database.

        if (!rollback.renameTo(live)) {
            throw new IOException(
                    "CRITICAL: Original database recovery failed."
            );
        }

        // Verify recovered database.

        verifyRestoreDatabase(live);

        // Cancel interrupted restore.

        safeDelete(marker);
        safeDelete(pending);

        return true;
    }

    // RESTORE DATABASE ON APP START

    public boolean applyPendingRestore()
            throws Exception {

        if (!getMarkerFile().exists()) {
            return false;
        }

        File pending = getPendingRestoreFile();
        File live = getLiveDatabase();
        File rollback = getRollbackFile();

        File safetyBackup =
                readSafetyBackupPath();

        verifyRestoreDatabase(safetyBackup);
        verifyRestoreDatabase(pending);

        if (!live.exists()) {
            throw new IOException(
                    "Current database is missing."
            );
        }

        if (rollback.exists()) {
            throw new IOException(
                    "Recovery file already exists."
            );
        }

        // Checkpoint current database.

        SQLiteDatabase currentDb =
                SQLiteDatabase.openDatabase(
                        live.getAbsolutePath(),
                        null,
                        SQLiteDatabase.OPEN_READWRITE
                );

        try {
            checkpointDatabase(currentDb);

        } finally {
            currentDb.close();
        }

        // Protect original database.

        if (!live.renameTo(rollback)) {
            throw new IOException(
                    "Could not protect the current database."
            );
        }

        try {

            deleteLiveSidecars();

            if (!pending.renameTo(live)) {
                throw new IOException(
                        "Could not install the restore database."
                );
            }

            verifyRestoreDatabase(live);

            // Remove marker first.
            // Keep rollback until marker is removed.

            safeDelete(getMarkerFile());

            // Restore is now committed.

            safeDelete(rollback);

            return true;

        } catch (Exception restoreError) {

            // Restore original database.

            try {

                safeDelete(live);

                deleteLiveSidecars();

                if (!rollback.renameTo(live)) {
                    throw new IOException(
                            "CRITICAL: Original database recovery failed."
                    );
                }

                verifyRestoreDatabase(live);

                // Cancel failed restore.

                safeDelete(getMarkerFile());
                safeDelete(pending);

            } catch (Exception recoveryError) {

                recoveryError.addSuppressed(
                        restoreError
                );

                throw recoveryError;
            }

            throw new IOException(
                    "Restore failed. Original database was restored.",
                    restoreError
            );
        }
    }
}
