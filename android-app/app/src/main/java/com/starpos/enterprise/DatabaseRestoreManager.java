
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

import java.security.MessageDigest;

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

    private static final String MARKER_MAGIC =
            "STAR_POS_RESTORE_V2";

    private final Context appContext;

    public DatabaseRestoreManager(Context context) {
        appContext = context.getApplicationContext();
    }

    // ==========================================
    // DATABASE PATHS
    // ==========================================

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

    private File getTemporaryMarker() {
        return new File(
                appContext.getFilesDir(),
                MARKER_NAME + ".tmp"
        );
    }

    private File getRollbackFile() {
        return new File(
                getDatabaseFolder(),
                ROLLBACK_NAME
        );
    }

    private File getPendingTemporaryFile() {
        return new File(
                getDatabaseFolder(),
                PENDING_NAME + ".tmp"
        );
    }

    public boolean hasPendingRestore() {
        return getMarkerFile().exists();
    }

    // ==========================================
    // MARKER INFORMATION
    // ==========================================

    private static class RestoreMarker {

        String safetyPath;
        String pendingHash;
        String safetyHash;
        boolean modernFormat;
    }

    private RestoreMarker readMarker()
            throws IOException {

        File markerFile = getMarkerFile();

        if (!markerFile.exists()) {
            throw new IOException(
                    "Restore marker not found."
            );
        }

        try (
                FileInputStream input =
                        new FileInputStream(markerFile);

                BufferedReader reader =
                        new BufferedReader(
                                new InputStreamReader(
                                        input,
                                        StandardCharsets.UTF_8
                                )
                        )
        ) {

            String first = reader.readLine();

            if (first == null || first.trim().isEmpty()) {
                throw new IOException(
                        "Restore marker is empty."
                );
            }

            RestoreMarker marker =
                    new RestoreMarker();

            if (MARKER_MAGIC.equals(first)) {

                marker.modernFormat = true;

                marker.safetyPath = reader.readLine();
                marker.pendingHash = reader.readLine();
                marker.safetyHash = reader.readLine();

            } else {

                // Compatibility with the old marker format.

                marker.modernFormat = false;
                marker.safetyPath = first;
                marker.pendingHash = "";
                marker.safetyHash = "";
            }

            if (marker.safetyPath == null ||
                    marker.safetyPath.trim().isEmpty()) {

                throw new IOException(
                        "Safety backup path is missing."
                );
            }

            return marker;
        }
    }

    // ==========================================
    // FILE UTILITIES
    // ==========================================

    private void safeDelete(File file)
            throws IOException {

        if (file != null &&
                file.exists() &&
                !file.delete()) {

            throw new IOException(
                    "Could not delete file: " +
                    file.getAbsolutePath()
            );
        }
    }

    private void copyFile(
            File source,
            File destination
    ) throws IOException {

        if (source == null ||
                !source.exists() ||
                source.length() <= 0) {

            throw new IOException(
                    "Source file is missing or empty."
            );
        }

        File parent = destination.getParentFile();

        if (parent != null &&
                !parent.exists() &&
                !parent.mkdirs()) {

            throw new IOException(
                    "Destination folder unavailable."
            );
        }

        try (
                FileInputStream input =
                        new FileInputStream(source);

                FileOutputStream output =
                        new FileOutputStream(destination)
        ) {

            byte[] buffer = new byte[16384];

            int length;

            while ((length = input.read(buffer)) != -1) {
                output.write(buffer, 0, length);
            }

            output.flush();
            output.getFD().sync();
        }
    }

    private void renameFile(
            File source,
            File destination
    ) throws IOException {

        if (source == null || !source.exists()) {
            throw new IOException(
                    "Rename source does not exist."
            );
        }

        File parent = destination.getParentFile();

        if (parent != null &&
                !parent.exists() &&
                !parent.mkdirs()) {

            throw new IOException(
                    "Rename destination folder unavailable."
            );
        }

        if (destination.exists()) {
            throw new IOException(
                    "Rename destination already exists."
            );
        }

        if (!source.renameTo(destination)) {
            throw new IOException(
                    "Could not rename " +
                    source.getName()
            );
        }
    }

    // ==========================================
    // SHA-256
    // ==========================================

    private String calculateSHA256(File file)
            throws Exception {

        if (file == null || !file.exists()) {
            throw new IOException(
                    "Cannot calculate hash. File missing."
            );
        }

        MessageDigest digest =
                MessageDigest.getInstance("SHA-256");

        try (FileInputStream input =
                     new FileInputStream(file)) {

            byte[] buffer = new byte[16384];

            int length;

            while ((length = input.read(buffer)) != -1) {
                digest.update(buffer, 0, length);
            }
        }

        byte[] hash = digest.digest();

        StringBuilder result = new StringBuilder();

        for (byte value : hash) {
            result.append(
                    String.format(
                            java.util.Locale.US,
                            "%02x",
                            value & 0xff
                    )
            );
        }

        return result.toString();
    }

    private boolean hashMatches(
            File file,
            String expectedHash
    ) throws Exception {

        if (expectedHash == null ||
                expectedHash.trim().isEmpty()) {
            return true;
        }

        return calculateSHA256(file)
                .equalsIgnoreCase(expectedHash.trim());
    }

    // ==========================================
    // DATABASE VERIFICATION
    // ==========================================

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

            if (db.getVersion() < REQUIRED_DB_VERSION ||
                    db.getVersion() > 12) {
                throw new IOException(
                        "Database Version 5 to 12 is required."
                );
            }

            Cursor integrity = db.rawQuery(
                    "PRAGMA integrity_check",
                    null
            );

            try {

                if (!integrity.moveToFirst() ||
                        !"ok".equalsIgnoreCase(
                                integrity.getString(0)
                        )) {

                    throw new IOException(
                            "SQLite integrity check failed."
                    );
                }

            } finally {
                integrity.close();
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

                Cursor cursor = db.rawQuery(
                        "SELECT name FROM sqlite_master " +
                        "WHERE type='table' AND name=?",
                        new String[]{table}
                );

                try {

                    if (!cursor.moveToFirst()) {
                        throw new IOException(
                                "Required table missing: " +
                                table
                        );
                    }

                } finally {
                    cursor.close();
                }
            }

            return true;

        } finally {
            db.close();
        }
    }

    // ==========================================
    // DATABASE CHECKPOINT
    // ==========================================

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
                        "Database checkpoint failed."
                );
            }

            int busy = cursor.getInt(0);
            int log = cursor.getInt(1);
            int checkpointed = cursor.getInt(2);

            if (busy != 0 ||
                    (log >= 0 && checkpointed < log)) {

                throw new IOException(
                        "Database is busy. Close other screens."
                );
            }

        } finally {
            cursor.close();
        }
    }

    // ==========================================
    // SQLITE SIDE FILES
    // ==========================================

    private void deleteLiveSidecars()
            throws IOException {

        String path =
                getLiveDatabase().getAbsolutePath();

        safeDelete(new File(path + "-wal"));
        safeDelete(new File(path + "-shm"));
        safeDelete(new File(path + "-journal"));
    }

    // ==========================================
    // CREATE SAFETY BACKUP
    // ==========================================

    private File createSafetyBackup()
            throws Exception {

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

        File safetyFile = new File(
                folder,
                "STAR_POS_SAFETY_" +
                System.currentTimeMillis() +
                "_" +
                UUID.randomUUID() +
                ".db"
        );

        ProductDatabaseHelper helper =
                new ProductDatabaseHelper(appContext);

        try {

            SQLiteDatabase db =
                    helper.getWritableDatabase();

            if (safetyFile.exists()) {
                throw new IOException(
                        "Safety backup filename collision."
                );
            }

            String path =
                    safetyFile.getAbsolutePath()
                            .replace("'", "''");

            // VACUUM INTO creates a consistent SQLite snapshot.
            // It includes committed data from the WAL.

            db.execSQL(
                    "VACUUM INTO '" + path + "'"
            );

        } finally {
            helper.close();
        }

        verifyRestoreDatabase(safetyFile);

        return safetyFile;
    }

    // ==========================================
    // PREPARE RESTORE
    // ==========================================

    public File prepareRestore(File downloadedFile)
            throws Exception {

        if (getMarkerFile().exists() ||
                getPendingRestoreFile().exists() ||
                getRollbackFile().exists()) {

            throw new IOException(
                    "Previous restore files exist. " +
                    "Recovery is required first."
            );
        }

        verifyRestoreDatabase(downloadedFile);

        // Keep a permanent safety copy.

        File safetyBackup =
                createSafetyBackup();

        File pending =
                getPendingRestoreFile();

        File temporaryPending =
                getPendingTemporaryFile();

        File temporaryMarker =
                getTemporaryMarker();

        try {

            safeDelete(temporaryPending);
            safeDelete(temporaryMarker);

            copyFile(
                    downloadedFile,
                    temporaryPending
            );

            verifyRestoreDatabase(temporaryPending);

            renameFile(
                    temporaryPending,
                    pending
            );

            String pendingHash =
                    calculateSHA256(pending);

            String safetyHash =
                    calculateSHA256(safetyBackup);

            try (
                    FileOutputStream output =
                            new FileOutputStream(temporaryMarker)
            ) {

                String markerContent =
                        MARKER_MAGIC + "\n" +
                        safetyBackup.getAbsolutePath() + "\n" +
                        pendingHash + "\n" +
                        safetyHash + "\n";

                output.write(
                        markerContent.getBytes(
                                StandardCharsets.UTF_8
                        )
                );

                output.flush();
                output.getFD().sync();
            }

            renameFile(
                    temporaryMarker,
                    getMarkerFile()
            );

            return safetyBackup;

        } catch (Exception e) {

            safeDelete(temporaryPending);
            safeDelete(temporaryMarker);
            safeDelete(pending);

            // Safety backup is intentionally retained.

            throw e;
        }
    }

    // ==========================================
    // RESTORE ROLLBACK
    // ==========================================

    private void restoreRollbackDatabase()
            throws Exception {

        File live = getLiveDatabase();
        File rollback = getRollbackFile();

        verifyRestoreDatabase(rollback);

        safeDelete(live);

        deleteLiveSidecars();

        renameFile(
                rollback,
                live
        );

        verifyRestoreDatabase(live);
    }

    // ==========================================
    // RECOVERY CLEANUP
    // ==========================================

    private void cleanupCommittedRestore()
            throws IOException {

        // The live database has already been verified.
        // Rollback deletion is cleanup, not the commit itself.

        safeDelete(getMarkerFile());
        safeDelete(getPendingRestoreFile());
        safeDelete(getPendingTemporaryFile());
        safeDelete(getTemporaryMarker());

        try {
            safeDelete(getRollbackFile());
        } catch (IOException ignored) {
            // Retain rollback for next startup recovery.
        }
    }

    private void cancelPendingRestore()
            throws IOException {

        safeDelete(getMarkerFile());
        safeDelete(getPendingRestoreFile());
        safeDelete(getPendingTemporaryFile());
        safeDelete(getTemporaryMarker());

        // Never delete the permanent safety backup.
    }

    // ==========================================
    // RECOVER INTERRUPTED RESTORE
    // ==========================================

    public boolean recoverInterruptedRestore()
            throws Exception {

        File live = getLiveDatabase();
        File rollback = getRollbackFile();
        File pending = getPendingRestoreFile();
        File markerFile = getMarkerFile();

        // CASE 1:
        // A rollback database exists.
        // Determine whether the new database was committed.

        if (rollback.exists()) {

            verifyRestoreDatabase(rollback);

            boolean liveValid = false;

            if (live.exists()) {

                try {
                    verifyRestoreDatabase(live);
                    liveValid = true;
                } catch (Exception ignored) {
                    liveValid = false;
                }
            }

            if (liveValid) {

                // No marker means commit was already completed.
                if (!markerFile.exists()) {

                    cleanupCommittedRestore();
                    return true;
                }

                RestoreMarker marker = readMarker();

                boolean newDatabaseInstalled = false;

                if (marker.pendingHash != null &&
                        !marker.pendingHash.trim().isEmpty()) {

                    newDatabaseInstalled =
                            hashMatches(
                                    live,
                                    marker.pendingHash
                            );
                }

                if (newDatabaseInstalled) {

                    cleanupCommittedRestore();
                    return true;
                }
            }

            // New database is missing, invalid, or incomplete.
            // Restore the original database.

            restoreRollbackDatabase();

            cancelPendingRestore();

            return true;
        }

        // CASE 2:
        // Marker exists but no rollback database exists.

        if (markerFile.exists()) {

            RestoreMarker marker = readMarker();

            File safety = new File(
                    marker.safetyPath
            );

            if (!safety.exists()) {
                throw new IOException(
                        "Safety backup is missing. " +
                        "Manual recovery is required."
                );
            }

            verifyRestoreDatabase(safety);

            if (!hashMatches(
                    safety,
                    marker.safetyHash
            )) {

                throw new IOException(
                        "Safety backup hash mismatch."
                );
            }

            boolean liveValid = false;

            if (live.exists()) {

                try {
                    verifyRestoreDatabase(live);
                    liveValid = true;
                } catch (Exception ignored) {
                    liveValid = false;
                }
            }

            if (!liveValid) {

                // Recover the safety snapshot.

                File recoveryTemp = new File(
                        getDatabaseFolder(),
                        DB_NAME + ".recovery.tmp"
                );

                safeDelete(recoveryTemp);

                copyFile(
                        safety,
                        recoveryTemp
                );

                verifyRestoreDatabase(recoveryTemp);

                safeDelete(live);

                deleteLiveSidecars();

                renameFile(
                        recoveryTemp,
                        live
                );

                verifyRestoreDatabase(live);

                cancelPendingRestore();

                return true;
            }

            // If pending is missing or invalid,
            // cancel the incomplete restore.

            boolean pendingValid = false;

            if (pending.exists()) {

                try {

                    verifyRestoreDatabase(pending);

                    pendingValid = hashMatches(
                            pending,
                            marker.pendingHash
                    );

                } catch (Exception ignored) {
                    pendingValid = false;
                }
            }

            if (!pendingValid) {

                cancelPendingRestore();

                return true;
            }

            // Everything is ready for normal startup apply.

            return false;
        }

        // CASE 3:
        // No marker and no rollback.
        // Any temporary pending file is incomplete.

        if (getPendingTemporaryFile().exists()) {
            safeDelete(getPendingTemporaryFile());
            return true;
        }

        return false;
    }

    // ==========================================
    // APPLY RESTORE ON APP START
    // ==========================================

    public boolean applyPendingRestore()
            throws Exception {

        File markerFile = getMarkerFile();

        if (!markerFile.exists()) {
            return false;
        }

        File pending = getPendingRestoreFile();
        File live = getLiveDatabase();
        File rollback = getRollbackFile();

        RestoreMarker marker = readMarker();

        File safetyBackup =
                new File(marker.safetyPath);

        // Verify all restore components first.

        verifyRestoreDatabase(safetyBackup);
        verifyRestoreDatabase(pending);

        if (!hashMatches(
                safetyBackup,
                marker.safetyHash
        )) {

            throw new IOException(
                    "Safety backup hash verification failed."
            );
        }

        if (!hashMatches(
                pending,
                marker.pendingHash
        )) {

            throw new IOException(
                    "Pending restore hash verification failed."
            );
        }

        if (!live.exists()) {
            throw new IOException(
                    "Current database is missing."
            );
        }

        if (rollback.exists()) {
            throw new IOException(
                    "Rollback file already exists. Recovery required."
            );
        }

        // Checkpoint the current database before replacement.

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

        // Protect the current database first.

        renameFile(
                live,
                rollback
        );

        try {

            deleteLiveSidecars();

            // Install the pending database.

            renameFile(
                    pending,
                    live
            );

            // Verify the installed database.

            verifyRestoreDatabase(live);

            if (!hashMatches(
                    live,
                    marker.pendingHash
            )) {

                throw new IOException(
                        "Installed database hash mismatch."
                );
            }

            // Commit point:
            // Remove marker only after successful verification.

            safeDelete(markerFile);

            // Rollback is no longer required after commit.
            // If deletion fails, startup recovery will clean it.

            try {
                safeDelete(rollback);
            } catch (IOException ignored) {
                // Keep verified new database.
            }

            return true;

        } catch (Exception restoreError) {

            // Restore the original database.

            try {

                restoreRollbackDatabase();

                cancelPendingRestore();

            } catch (Exception recoveryError) {

                recoveryError.addSuppressed(
                        restoreError
                );

                throw new IOException(
                        "CRITICAL: Restore failed and " +
                        "automatic rollback needs recovery.",
                        recoveryError
                );
            }

            throw new IOException(
                    "Restore failed. Original database restored.",
                    restoreError
            );
        }
    }
}
