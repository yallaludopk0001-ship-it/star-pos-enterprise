
package com.starpos.enterprise;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * STAR POS Enterprise
 *
 * Automatic Database Backup Manager
 *
 * Features:
 * - Serialized backup execution
 * - Request coalescing
 * - Exclusive database snapshot lock
 * - SQLite VACUUM INTO snapshots
 * - Integrity verification
 * - Schema verification
 * - SHA-256 checksum
 * - Detailed metadata verification
 * - Temporary file handling
 * - Safe file promotion
 * - Callback delivery on main thread
 * - No automatic deletion of old backups
 */
public final class AutomaticBackupManager {

    private static final String TAG = "STAR_POS_BACKUP";

    private static final String BACKUP_FOLDER =
            "STAR_POS_BACKUPS";

    private static final String BACKUP_PREFIX =
            "STAR_POS_";

    private static final String BACKUP_EXTENSION =
            ".db";

    private static final String META_EXTENSION =
            ".meta";

    private static final String TEMP_SUFFIX =
            ".tmp";

    private static final long DEBOUNCE_SECONDS = 3;

    private static final long MINIMUM_DATABASE_VERSION = 5;

    private static final long MINIMUM_FREE_SPACE =
            5L * 1024L * 1024L;

    private static final Object LOCK = new Object();

    private static final ScheduledExecutorService EXECUTOR =
            Executors.newSingleThreadScheduledExecutor();

    private static final Handler MAIN_HANDLER =
            new Handler(Looper.getMainLooper());

    private static final List<BackupCallback> PENDING_CALLBACKS =
            new ArrayList<>();

    private static final List<String> REQUIRED_TABLES =
            Arrays.asList(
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
            );

    private static Context applicationContext;

    private static ScheduledFuture<?> pendingTask;

    private static boolean backupRunning = false;

    private static boolean backupRequestedAgain = false;

    private AutomaticBackupManager() {
        // Utility class.
    }

    // ---------------------------------------------------------
    // CALLBACK
    // ---------------------------------------------------------

    public interface BackupCallback {

        void onSuccess(File backupFile);

        void onFailure(String error);
    }

    // ---------------------------------------------------------
    // PUBLIC BACKUP REQUEST
    // ---------------------------------------------------------

    public static void createBackup(
            Context context,
            BackupCallback callback
    ) {

        if (context == null) {
            notifyFailure(
                    callback,
                    "Context دستیاب نہیں ہے۔"
            );
            return;
        }

        synchronized (LOCK) {

            applicationContext =
                    context.getApplicationContext();

            if (callback != null) {
                PENDING_CALLBACKS.add(callback);
            }

            if (backupRunning) {

                backupRequestedAgain = true;

                Log.i(
                        TAG,
                        "Backup already running. Another backup queued."
                );

                return;
            }

            scheduleBackupLocked();
        }
    }

    // ---------------------------------------------------------
    // SCHEDULE BACKUP
    // ---------------------------------------------------------

    private static void scheduleBackupLocked() {

        if (pendingTask != null &&
                !pendingTask.isDone()) {

            pendingTask.cancel(false);
        }

        try {

            pendingTask = EXECUTOR.schedule(
                    AutomaticBackupManager::startBackup,
                    DEBOUNCE_SECONDS,
                    TimeUnit.SECONDS
            );

            Log.i(TAG, "Backup scheduled.");

        } catch (Exception e) {

            Log.e(TAG, "Backup scheduling failed.", e);

            List<BackupCallback> failedCallbacks =
                    new ArrayList<>(PENDING_CALLBACKS);

            PENDING_CALLBACKS.clear();

            notifyFailures(
                    failedCallbacks,
                    "Backup schedule نہیں ہو سکا: " +
                            safeMessage(e)
            );
        }
    }

    // ---------------------------------------------------------
    // START BACKUP
    // ---------------------------------------------------------

    private static void startBackup() {

        final Context context;

        final List<BackupCallback> currentCallbacks;

        synchronized (LOCK) {

            pendingTask = null;

            if (backupRunning) {
                backupRequestedAgain = true;
                return;
            }

            if (applicationContext == null) {

                List<BackupCallback> failedCallbacks =
                        new ArrayList<>(PENDING_CALLBACKS);

                PENDING_CALLBACKS.clear();

                notifyFailures(
                        failedCallbacks,
                        "Application Context دستیاب نہیں۔"
                );

                return;
            }

            backupRunning = true;
            backupRequestedAgain = false;

            context = applicationContext;

            currentCallbacks =
                    new ArrayList<>(PENDING_CALLBACKS);

            PENDING_CALLBACKS.clear();
        }

        File createdBackup = null;
        String failure = null;

        try {

            createdBackup = performBackup(context);

            Log.i(
                    TAG,
                    "Backup completed: " +
                            createdBackup.getAbsolutePath()
            );

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            failure = "Backup عمل درمیان میں روک دیا گیا۔";

            Log.e(TAG, "Backup interrupted.", e);

        } catch (Exception e) {

            failure = safeMessage(e);

            Log.e(TAG, "Backup failed.", e);

        } finally {

            if (createdBackup != null) {

                notifySuccess(
                        currentCallbacks,
                        createdBackup
                );

            } else {

                notifyFailures(
                        currentCallbacks,
                        failure == null
                                ? "Unknown backup error."
                                : failure
                );
            }

            finishBackup();
        }
    }

    // ---------------------------------------------------------
    // CREATE BACKUP
    // ---------------------------------------------------------

    private static File performBackup(
            Context context
    ) throws Exception {

        ProductDatabaseHelper helper = null;

        DatabaseOperationLock.Guard snapshotGuard = null;

        File temporaryDatabase = null;
        File finalDatabase = null;
        File temporaryMetadata = null;
        File finalMetadata = null;

        boolean completed = false;

        try {

            File backupDirectory =
                    getBackupDirectory(context);

            if (!backupDirectory.exists()) {

                if (!backupDirectory.mkdirs()) {
                    throw new Exception(
                            "Backup directory نہیں بن سکی۔"
                    );
                }
            }

            if (!backupDirectory.isDirectory()) {
                throw new Exception(
                        "Backup path ایک Directory نہیں ہے۔"
                );
            }

            if (!backupDirectory.canWrite()) {
                throw new Exception(
                        "Backup directory میں Write permission نہیں۔"
                );
            }

            long usableSpace =
                    backupDirectory.getUsableSpace();

            if (usableSpace > 0 &&
                    usableSpace < MINIMUM_FREE_SPACE) {

                throw new Exception(
                        "Storage میں 5 MB سے کم جگہ باقی ہے۔"
                );
            }

            String uniqueName =
                    createUniqueBackupName();

            finalDatabase = new File(
                    backupDirectory,
                    uniqueName + BACKUP_EXTENSION
            );

            temporaryDatabase = new File(
                    backupDirectory,
                    uniqueName + BACKUP_EXTENSION + TEMP_SUFFIX
            );

            finalMetadata = new File(
                    backupDirectory,
                    uniqueName + META_EXTENSION
            );

            temporaryMetadata = new File(
                    backupDirectory,
                    uniqueName + META_EXTENSION + TEMP_SUFFIX
            );

            if (finalDatabase.exists() ||
                    temporaryDatabase.exists() ||
                    finalMetadata.exists() ||
                    temporaryMetadata.exists()) {

                throw new Exception(
                        "Backup filename پہلے سے موجود ہے۔"
                );
            }

            /*
             * IMPORTANT:
             * Acquire exclusive snapshot lock before opening
             * the main database for backup.
             *
             * Database writes using DatabaseOperationLock
             * must wait until this snapshot is completed.
             */

            snapshotGuard =
                    DatabaseOperationLock.acquireBackupSnapshot();

            helper = new ProductDatabaseHelper(context);

            SQLiteDatabase sourceDatabase =
                    helper.getWritableDatabase();

            if (sourceDatabase == null ||
                    !sourceDatabase.isOpen()) {

                throw new Exception(
                        "اصل Database نہیں کھل سکا۔"
                );
            }

            int sourceVersion =
                    getDatabaseVersion(sourceDatabase);

            if (sourceVersion < MINIMUM_DATABASE_VERSION) {

                throw new Exception(
                        "Database version پرانا یا غیر درست ہے: " +
                                sourceVersion
                );
            }

            verifyRequiredTables(sourceDatabase);

            String destinationPath =
                    temporaryDatabase.getAbsolutePath()
                            .replace("'", "''");

            /*
             * VACUUM INTO creates a consistent SQLite snapshot.
             * Original database is never overwritten.
             */

            sourceDatabase.execSQL(
                    "VACUUM INTO '" +
                            destinationPath +
                            "'"
            );

            if (!temporaryDatabase.exists() ||
                    temporaryDatabase.length() <= 0) {

                throw new Exception(
                        "Temporary backup فائل نہیں بنی۔"
                );
            }

            verifyBackupDatabase(
                    temporaryDatabase,
                    sourceVersion
            );

            String sha256 =
                    calculateSHA256(temporaryDatabase);

            if (sha256 == null ||
                    sha256.length() != 64) {

                throw new Exception(
                        "SHA-256 verification ناکام ہوگئی۔"
                );
            }

            writeMetadata(
                    temporaryMetadata,
                    temporaryDatabase,
                    sourceVersion,
                    sha256
            );

            verifyMetadata(
                    temporaryMetadata,
                    temporaryDatabase,
                    sourceVersion,
                    sha256
            );

            /*
             * Promote verified temporary files.
             */

            moveFileSafely(
                    temporaryDatabase,
                    finalDatabase
            );

            moveFileSafely(
                    temporaryMetadata,
                    finalMetadata
            );

            /*
             * Verify final database after promotion.
             */

            verifyBackupDatabase(
                    finalDatabase,
                    sourceVersion
            );

            String finalHash =
                    calculateSHA256(finalDatabase);

            if (!sha256.equalsIgnoreCase(finalHash)) {

                throw new Exception(
                        "Final backup SHA-256 match نہیں ہوا۔"
                );
            }

            verifyMetadata(
                    finalMetadata,
                    finalDatabase,
                    sourceVersion,
                    finalHash
            );

            completed = true;

            return finalDatabase;

        } finally {

            /*
             * Close database helper before releasing
             * exclusive snapshot lock.
             */

            try {

                if (helper != null) {
                    helper.close();
                }

            } catch (Exception e) {

                Log.e(
                        TAG,
                        "Database helper close failed.",
                        e
                );

            } finally {

                if (snapshotGuard != null) {

                    try {
                        snapshotGuard.close();

                    } catch (Exception e) {

                        Log.e(
                                TAG,
                                "Snapshot lock release failed.",
                                e
                        );
                    }
                }
            }

            /*
             * Remove only incomplete files belonging
             * to this backup operation.
             *
             * Successful backups are never deleted.
             */

            if (!completed) {

                deleteTemporaryFile(temporaryDatabase);
                deleteTemporaryFile(temporaryMetadata);
                deleteTemporaryFile(finalDatabase);
                deleteTemporaryFile(finalMetadata);
            }
        }
    }

    // ---------------------------------------------------------
    // BACKUP DIRECTORY
    // ---------------------------------------------------------

    public static File getBackupDirectory(
            Context context
    ) throws Exception {

        if (context == null) {
            throw new Exception(
                    "Context دستیاب نہیں ہے۔"
            );
        }

        File documentsDirectory =
                context.getExternalFilesDir(
                        android.os.Environment.DIRECTORY_DOCUMENTS
                );

        if (documentsDirectory == null) {
            throw new Exception(
                    "App Documents storage دستیاب نہیں۔"
            );
        }

        return new File(
                documentsDirectory,
                BACKUP_FOLDER
        );
    }

    // ---------------------------------------------------------
    // UNIQUE BACKUP NAME
    // ---------------------------------------------------------

    private static String createUniqueBackupName() {

        String timestamp =
                new SimpleDateFormat(
                        "yyyyMMdd_HHmmss_SSS",
                        Locale.US
                ).format(new Date());

        String randomId =
                UUID.randomUUID()
                        .toString()
                        .replace("-", "")
                        .substring(0, 12);

        return BACKUP_PREFIX +
                timestamp +
                "_" +
                randomId;
    }

    // ---------------------------------------------------------
    // DATABASE VERSION
    // ---------------------------------------------------------

    private static int getDatabaseVersion(
            SQLiteDatabase database
    ) throws Exception {

        Cursor cursor = null;

        try {

            cursor = database.rawQuery(
                    "PRAGMA user_version",
                    null
            );

            if (!cursor.moveToFirst()) {
                throw new Exception(
                        "Database version پڑھا نہیں جا سکا۔"
                );
            }

            return cursor.getInt(0);

        } finally {

            if (cursor != null) {
                cursor.close();
            }
        }
    }

    // ---------------------------------------------------------
    // REQUIRED TABLE VERIFICATION
    // ---------------------------------------------------------

    private static void verifyRequiredTables(
            SQLiteDatabase database
    ) throws Exception {

        for (String table : REQUIRED_TABLES) {

            if (!tableExists(database, table)) {

                throw new Exception(
                        "ضروری Database Table موجود نہیں: " +
                                table
                );
            }
        }
    }

    private static boolean tableExists(
            SQLiteDatabase database,
            String tableName
    ) {

        Cursor cursor = null;

        try {

            cursor = database.rawQuery(
                    "SELECT name FROM sqlite_master " +
                            "WHERE type='table' AND name=?",
                    new String[]{tableName}
            );

            return cursor.moveToFirst();

        } finally {

            if (cursor != null) {
                cursor.close();
            }
        }
    }

    // ---------------------------------------------------------
    // SQLITE INTEGRITY CHECK
    // ---------------------------------------------------------

    private static void verifyIntegrity(
            SQLiteDatabase database
    ) throws Exception {

        Cursor cursor = null;

        try {

            cursor = database.rawQuery(
                    "PRAGMA integrity_check",
                    null
            );

            if (!cursor.moveToFirst()) {
                throw new Exception(
                        "SQLite integrity check کا نتیجہ نہیں ملا۔"
                );
            }

            String result =
                    cursor.getString(0);

            if (result == null ||
                    !"ok".equalsIgnoreCase(result.trim())) {

                throw new Exception(
                        "Database integrity خراب ہے: " +
                                result
                );
            }

        } finally {

            if (cursor != null) {
                cursor.close();
            }
        }
    }

    // ---------------------------------------------------------
    // VERIFY BACKUP DATABASE
    // ---------------------------------------------------------

    private static void verifyBackupDatabase(
            File backupFile,
            int expectedVersion
    ) throws Exception {

        if (backupFile == null ||
                !backupFile.exists() ||
                !backupFile.isFile() ||
                backupFile.length() <= 0) {

            throw new Exception(
                    "Backup database فائل درست نہیں۔"
            );
        }

        SQLiteDatabase database = null;

        try {

            database = SQLiteDatabase.openDatabase(
                    backupFile.getAbsolutePath(),
                    null,
                    SQLiteDatabase.OPEN_READONLY
            );

            verifyIntegrity(database);

            int actualVersion =
                    getDatabaseVersion(database);

            if (actualVersion != expectedVersion) {

                throw new Exception(
                        "Backup database version mismatch. Expected: " +
                                expectedVersion +
                                ", Found: " +
                                actualVersion
                );
            }

            verifyRequiredTables(database);

        } finally {

            if (database != null &&
                    database.isOpen()) {

                database.close();
            }
        }
    }

    // ---------------------------------------------------------
    // SHA-256
    // ---------------------------------------------------------

    public static String calculateSHA256(
            File file
    ) throws Exception {

        if (file == null ||
                !file.exists() ||
                !file.isFile()) {

            throw new Exception(
                    "Hash کے لیے فائل دستیاب نہیں۔"
            );
        }

        MessageDigest digest =
                MessageDigest.getInstance("SHA-256");

        byte[] buffer = new byte[64 * 1024];

        try (FileInputStream input =
                     new FileInputStream(file)) {

            int bytesRead;

            while ((bytesRead = input.read(buffer)) != -1) {

                digest.update(
                        buffer,
                        0,
                        bytesRead
                );
            }
        }

        byte[] hashBytes =
                digest.digest();

        StringBuilder result =
                new StringBuilder();

        for (byte value : hashBytes) {

            result.append(
                    String.format(
                            Locale.US,
                            "%02x",
                            value & 0xff
                    )
            );
        }

        return result.toString();
    }

    // ---------------------------------------------------------
    // METADATA WRITER
    // ---------------------------------------------------------

    private static void writeMetadata(
            File metadataFile,
            File databaseFile,
            int databaseVersion,
            String sha256
    ) throws Exception {

        if (metadataFile == null ||
                databaseFile == null) {

            throw new Exception(
                    "Metadata کے لیے فائل دستیاب نہیں۔"
            );
        }

        Properties properties = new Properties();

        properties.setProperty(
                "format",
                "STAR_POS_BACKUP_V1"
        );

        properties.setProperty(
                "database",
                databaseFile.getName()
        );

        properties.setProperty(
                "database_version",
                String.valueOf(databaseVersion)
        );

        properties.setProperty(
                "created_at",
                String.valueOf(System.currentTimeMillis())
        );

        properties.setProperty(
                "file_size",
                String.valueOf(databaseFile.length())
        );

        properties.setProperty(
                "sha256",
                sha256
        );

        try (FileOutputStream output =
                     new FileOutputStream(metadataFile)) {

            properties.store(
                    output,
                    "STAR POS Backup Metadata"
            );

            output.flush();

            output.getFD().sync();
        }

        if (!metadataFile.exists() ||
                metadataFile.length() <= 0) {

            throw new Exception(
                    "Backup metadata محفوظ نہیں ہو سکا۔"
            );
        }
    }

    // ---------------------------------------------------------
    // METADATA VERIFICATION
    // ---------------------------------------------------------

    private static void verifyMetadata(
            File metadataFile,
            File databaseFile,
            int expectedVersion,
            String expectedHash
    ) throws Exception {

        if (metadataFile == null ||
                !metadataFile.exists() ||
                !metadataFile.isFile() ||
                metadataFile.length() <= 0) {

            throw new Exception(
                    "Backup metadata موجود نہیں۔"
            );
        }

        if (databaseFile == null ||
                !databaseFile.exists() ||
                !databaseFile.isFile()) {

            throw new Exception(
                    "Metadata کے ساتھ Database فائل موجود نہیں۔"
            );
        }

        Properties properties = new Properties();

        try (FileInputStream input =
                     new FileInputStream(metadataFile)) {

            properties.load(input);
        }

        String format =
                properties.getProperty("format", "");

        String databaseName =
                properties.getProperty("database", "");

        String versionText =
                properties.getProperty("database_version", "");

        String createdAtText =
                properties.getProperty("created_at", "");

        String fileSizeText =
                properties.getProperty("file_size", "");

        String storedHash =
                properties.getProperty("sha256", "");

        if (!"STAR_POS_BACKUP_V1".equals(format)) {
            throw new Exception(
                    "Backup metadata format درست نہیں۔"
            );
        }

        if (!databaseFile.getName().equals(databaseName)) {
            throw new Exception(
                    "Metadata میں Database filename درست نہیں۔"
            );
        }

        int storedVersion;
        long createdAt;
        long storedSize;

        try {

            storedVersion = Integer.parseInt(versionText);
            createdAt = Long.parseLong(createdAtText);
            storedSize = Long.parseLong(fileSizeText);

        } catch (NumberFormatException e) {

            throw new Exception(
                    "Backup metadata میں عددی معلومات درست نہیں۔",
                    e
            );
        }

        if (storedVersion != expectedVersion) {
            throw new Exception(
                    "Metadata Database Version match نہیں ہوا۔"
            );
        }

        if (createdAt <= 0) {
            throw new Exception(
                    "Metadata creation time درست نہیں۔"
            );
        }

        if (storedSize != databaseFile.length()) {
            throw new Exception(
                    "Metadata file size match نہیں ہوا۔"
            );
        }

        if (storedHash == null ||
                !storedHash.matches("[0-9a-fA-F]{64}")) {

            throw new Exception(
                    "Metadata SHA-256 format درست نہیں۔"
            );
        }

        if (!storedHash.equalsIgnoreCase(expectedHash)) {
            throw new Exception(
                    "Backup metadata hash match نہیں ہوا۔"
            );
        }
    }

    // ---------------------------------------------------------
    // SAFE FILE MOVE
    // ---------------------------------------------------------

    private static void moveFileSafely(
            File source,
            File destination
    ) throws Exception {

        if (source == null ||
                !source.exists() ||
                !source.isFile()) {

            throw new Exception(
                    "Move کرنے کے لیے source file موجود نہیں۔"
            );
        }

        if (destination.exists()) {

            throw new Exception(
                    "Destination file پہلے سے موجود ہے۔"
            );
        }

        try {

            Files.move(
                    source.toPath(),
                    destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE
            );

        } catch (Exception atomicError) {

            Log.w(
                    TAG,
                    "Atomic move unavailable. Trying same-directory rename.",
                    atomicError
            );

            if (!source.renameTo(destination)) {

                throw new Exception(
                        "Backup file محفوظ طریقے سے منتقل نہیں ہو سکی۔",
                        atomicError
                );
            }
        }

        if (!destination.exists() ||
                destination.length() <= 0 ||
                source.exists()) {

            throw new Exception(
                    "File move verification ناکام ہوگئی۔"
            );
        }
    }

    // ---------------------------------------------------------
    // SAFE TEMPORARY FILE CLEANUP
    // ---------------------------------------------------------

    private static void deleteTemporaryFile(
            File file
    ) {

        if (file == null ||
                !file.exists()) {
            return;
        }

        try {

            if (!file.delete()) {

                Log.w(
                        TAG,
                        "Could not delete incomplete file: " +
                                file.getName()
                );
            }

        } catch (Exception e) {

            Log.e(
                    TAG,
                    "Temporary file cleanup failed.",
                    e
            );
        }
    }

    // ---------------------------------------------------------
    // FINISH BACKUP
    // ---------------------------------------------------------

    private static void finishBackup() {

        synchronized (LOCK) {

            backupRunning = false;

            boolean anotherBackupRequired =
                    backupRequestedAgain ||
                            !PENDING_CALLBACKS.isEmpty();

            backupRequestedAgain = false;

            if (anotherBackupRequired) {

                Log.i(
                        TAG,
                        "Processing queued backup request."
                );

                scheduleBackupLocked();
            }
        }
    }

    // ---------------------------------------------------------
    // CALLBACK SUCCESS
    // ---------------------------------------------------------

    private static void notifySuccess(
            List<BackupCallback> callbacks,
            File backupFile
    ) {

        if (callbacks == null ||
                callbacks.isEmpty()) {
            return;
        }

        MAIN_HANDLER.post(() -> {

            for (BackupCallback callback : callbacks) {

                if (callback == null) {
                    continue;
                }

                try {

                    callback.onSuccess(backupFile);

                } catch (Exception e) {

                    Log.e(
                            TAG,
                            "Backup success callback failed.",
                            e
                    );
                }
            }
        });
    }

    // ---------------------------------------------------------
    // CALLBACK FAILURE
    // ---------------------------------------------------------

    private static void notifyFailure(
            BackupCallback callback,
            String error
    ) {

        if (callback == null) {
            return;
        }

        MAIN_HANDLER.post(() -> {

            try {

                callback.onFailure(error);

            } catch (Exception e) {

                Log.e(
                        TAG,
                        "Backup failure callback failed.",
                        e
                );
            }
        });
    }

    private static void notifyFailures(
            List<BackupCallback> callbacks,
            String error
    ) {

        if (callbacks == null ||
                callbacks.isEmpty()) {
            return;
        }

        MAIN_HANDLER.post(() -> {

            for (BackupCallback callback : callbacks) {

                if (callback == null) {
                    continue;
                }

                try {

                    callback.onFailure(error);

                } catch (Exception e) {

                    Log.e(
                            TAG,
                            "Backup failure callback failed.",
                            e
                    );
                }
            }
        });
    }

    // ---------------------------------------------------------
    // SAFE ERROR MESSAGE
    // ---------------------------------------------------------

    private static String safeMessage(
            Exception exception
    ) {

        if (exception == null) {
            return "Unknown error.";
        }

        String message =
                exception.getMessage();

        if (message == null ||
                message.trim().isEmpty()) {

            return exception.getClass().getSimpleName();
        }

        return message;
    }
}
