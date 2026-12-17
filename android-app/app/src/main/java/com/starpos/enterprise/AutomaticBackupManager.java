
package com.starpos.enterprise;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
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

public final class AutomaticBackupManager {

    private static final String TAG = "STAR_POS_BACKUP";

    private static final String BACKUP_FOLDER = "STAR_POS_BACKUPS";
    private static final String BACKUP_PREFIX = "STAR_POS_";
    private static final String BACKUP_EXTENSION = ".db";
    private static final String META_EXTENSION = ".meta";
    private static final String TEMP_SUFFIX = ".tmp";

    private static final long DEBOUNCE_SECONDS = 3;
    private static final long MINIMUM_DATABASE_VERSION = 5;
    private static final long MINIMUM_FREE_SPACE = 5L * 1024L * 1024L;

    private static final Object LOCK = new Object();

    private static final ScheduledExecutorService EXECUTOR =
            Executors.newSingleThreadScheduledExecutor();

    private static final Handler MAIN_HANDLER =
            new Handler(Looper.getMainLooper());

    private static final List<BackupRequest> PENDING_REQUESTS =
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
    private static BackupBatch activeBatch;

    private AutomaticBackupManager() {
    }

    // ---------------------------------------------------------
    // CALLBACK
    // ---------------------------------------------------------

    public interface BackupCallback {

        void onSuccess(File backupFile);

        void onFailure(String error);
    }

    // ---------------------------------------------------------
    // BACKUP REQUEST
    // ---------------------------------------------------------

    private static final class BackupRequest {

        final BackupCallback callback;

        volatile boolean cancelled;
        volatile boolean finished;

        BackupBatch batch;

        BackupRequest(BackupCallback callback) {
            this.callback = callback;
        }
    }

    // ---------------------------------------------------------
    // BACKUP BATCH
    // ---------------------------------------------------------

    private static final class BackupBatch {

        final List<BackupRequest> requests;

        volatile boolean cancellationRequested;

        BackupBatch(List<BackupRequest> requests) {
            this.requests = requests;
        }

        boolean isCancellationRequested() {

            if (cancellationRequested) {
                return true;
            }

            synchronized (LOCK) {

                for (BackupRequest request : requests) {

                    if (!request.cancelled) {
                        return false;
                    }
                }

                cancellationRequested = true;
                return true;
            }
        }
    }

    // ---------------------------------------------------------
    // CANCELLATION HANDLE
    // ---------------------------------------------------------

    public static final class BackupHandle {

        private final BackupRequest request;

        private BackupHandle(BackupRequest request) {
            this.request = request;
        }

        public void cancel() {
            cancelRequest(request);
        }

        public boolean isCancellationRequested() {
            return request.cancelled;
        }

        public boolean isFinished() {
            return request.finished;
        }
    }

    // ---------------------------------------------------------
    // PUBLIC BACKUP REQUEST
    // ---------------------------------------------------------

    public static BackupHandle createBackup(
            Context context,
            BackupCallback callback
    ) {

        BackupRequest request =
                new BackupRequest(callback);

        BackupHandle handle =
                new BackupHandle(request);

        if (context == null) {

            request.finished = true;

            notifyFailure(
                    request,
                    "Context دستیاب نہیں ہے۔"
            );

            return handle;
        }

        synchronized (LOCK) {

            applicationContext =
                    context.getApplicationContext();

            if (request.cancelled) {
                request.finished = true;
                return handle;
            }

            PENDING_REQUESTS.add(request);

            if (activeBatch != null) {

                Log.i(
                        TAG,
                        "Backup running. New request queued."
                );

                return handle;
            }

            scheduleBackupLocked();
        }

        return handle;
    }

    // ---------------------------------------------------------
    // CANCEL REQUEST
    // ---------------------------------------------------------

    private static void cancelRequest(
            BackupRequest request
    ) {

        if (request == null) {
            return;
        }

        synchronized (LOCK) {

            if (request.finished ||
                    request.cancelled) {
                return;
            }

            request.cancelled = true;

            /*
             * Pending request has not started yet.
             * Remove it without starting unnecessary backup.
             */

            if (request.batch == null) {

                PENDING_REQUESTS.remove(request);

                request.finished = true;

                if (PENDING_REQUESTS.isEmpty() &&
                        pendingTask != null) {

                    pendingTask.cancel(false);
                    pendingTask = null;
                }

                Log.i(
                        TAG,
                        "Pending backup request cancelled."
                );

                return;
            }

            /*
             * Active batch:
             * Cancel the actual operation only when
             * every request in this batch is cancelled.
             */

            if (request.batch.isCancellationRequested()) {

                Log.i(
                        TAG,
                        "All requests in active backup batch cancelled."
                );
            }
        }
    }

    // ---------------------------------------------------------
    // SCHEDULE BACKUP
    // ---------------------------------------------------------

    private static void scheduleBackupLocked() {

        if (PENDING_REQUESTS.isEmpty()) {
            return;
        }

        if (activeBatch != null) {
            return;
        }

        if (pendingTask != null &&
                !pendingTask.isDone()) {

            return;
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

            List<BackupRequest> failedRequests =
                    new ArrayList<>(PENDING_REQUESTS);

            PENDING_REQUESTS.clear();

            pendingTask = null;

            for (BackupRequest request : failedRequests) {
                request.finished = true;
            }

            notifyFailures(
                    failedRequests,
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
        final BackupBatch batch;

        synchronized (LOCK) {

            pendingTask = null;

            if (activeBatch != null) {
                return;
            }

            if (PENDING_REQUESTS.isEmpty()) {
                return;
            }

            if (applicationContext == null) {

                List<BackupRequest> failedRequests =
                        new ArrayList<>(PENDING_REQUESTS);

                PENDING_REQUESTS.clear();

                for (BackupRequest request : failedRequests) {
                    request.finished = true;
                }

                notifyFailures(
                        failedRequests,
                        "Application Context دستیاب نہیں۔"
                );

                return;
            }

            List<BackupRequest> currentRequests =
                    new ArrayList<>(PENDING_REQUESTS);

            PENDING_REQUESTS.clear();

            List<BackupRequest> activeRequests =
                    new ArrayList<>();

            for (BackupRequest request : currentRequests) {

                if (!request.cancelled) {

                    activeRequests.add(request);
                } else {

                    request.finished = true;
                }
            }

            if (activeRequests.isEmpty()) {
                scheduleBackupLocked();
                return;
            }

            batch = new BackupBatch(activeRequests);

            for (BackupRequest request : activeRequests) {
                request.batch = batch;
            }

            activeBatch = batch;

            context = applicationContext;
        }

        File createdBackup = null;
        String failure = null;

        try {

            checkCancellation(batch);

            createdBackup = performBackup(
                    context,
                    batch
            );

            checkCancellation(batch);

            Log.i(
                    TAG,
                    "Backup completed: " +
                            createdBackup.getAbsolutePath()
            );

        } catch (Exception e) {

            if (batch.isCancellationRequested()) {

                Log.i(
                        TAG,
                        "Backup safely cancelled."
                );

            } else {

                failure = safeMessage(e);

                Log.e(
                        TAG,
                        "Backup failed.",
                        e
                );
            }

        } finally {

            completeBatch(
                    batch,
                    createdBackup,
                    failure
            );
        }
    }

    // ---------------------------------------------------------
    // COMPLETE BATCH
    // ---------------------------------------------------------

    private static void completeBatch(
            BackupBatch batch,
            File backupFile,
            String failure
    ) {

        boolean cancelled =
                batch.isCancellationRequested();

        for (BackupRequest request : batch.requests) {

            request.finished = true;

            if (request.cancelled) {
                continue;
            }

            if (cancelled) {
                continue;
            }

            if (backupFile != null) {

                notifySuccess(
                        request,
                        backupFile
                );

            } else {

                notifyFailure(
                        request,
                        failure == null
                                ? "Unknown backup error."
                                : failure
                );
            }
        }

        synchronized (LOCK) {

            if (activeBatch == batch) {
                activeBatch = null;
            }

            for (BackupRequest request : batch.requests) {
                request.batch = null;
            }

            if (!PENDING_REQUESTS.isEmpty()) {

                Log.i(
                        TAG,
                        "Processing queued backup requests."
                );

                scheduleBackupLocked();
            }
        }
    }

    // ---------------------------------------------------------
    // CANCELLATION CHECK
    // ---------------------------------------------------------

    private static void checkCancellation(
            BackupBatch batch
    ) throws Exception {

        if (Thread.currentThread().isInterrupted()) {

            throw new InterruptedException(
                    "Backup thread interrupted."
            );
        }

        if (batch != null &&
                batch.isCancellationRequested()) {

            throw new BackupCancelledException();
        }
    }

    private static final class BackupCancelledException
            extends Exception {

        BackupCancelledException() {
            super("Backup cancellation requested.");
        }
    }

    // ---------------------------------------------------------
    // CREATE BACKUP
    // ---------------------------------------------------------

    private static File performBackup(
            Context context,
            BackupBatch batch
    ) throws Exception {

        ProductDatabaseHelper helper = null;

        DatabaseOperationLock.Guard snapshotGuard = null;

        File temporaryDatabase = null;
        File finalDatabase = null;
        File temporaryMetadata = null;
        File finalMetadata = null;

        boolean completed = false;

        try {

            checkCancellation(batch);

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

            checkCancellation(batch);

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

            checkCancellation(batch);

            /*
             * Exclusive database snapshot lock.
             */

            snapshotGuard =
                    DatabaseOperationLock.acquireBackupSnapshot();

            checkCancellation(batch);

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

            checkCancellation(batch);

            String destinationPath =
                    temporaryDatabase.getAbsolutePath()
                            .replace("'", "''");

            /*
             * SQLite VACUUM INTO is a native operation.
             * It is not forcibly interrupted.
             * Cancellation is checked immediately afterward.
             */

            sourceDatabase.execSQL(
                    "VACUUM INTO '" +
                            destinationPath +
                            "'"
            );

            checkCancellation(batch);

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

            checkCancellation(batch);

            String sha256 =
                    calculateSHA256Internal(
                            temporaryDatabase,
                            batch
                    );

            checkCancellation(batch);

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

            checkCancellation(batch);

            verifyMetadata(
                    temporaryMetadata,
                    temporaryDatabase,
                    sourceVersion,
                    sha256
            );

            checkCancellation(batch);

            /*
             * Promote verified temporary files.
             */

            moveFileSafely(
                    temporaryDatabase,
                    finalDatabase
            );

            checkCancellation(batch);

            moveFileSafely(
                    temporaryMetadata,
                    finalMetadata
            );

            checkCancellation(batch);

            verifyBackupDatabase(
                    finalDatabase,
                    sourceVersion
            );

            checkCancellation(batch);

            String finalHash =
                    calculateSHA256Internal(
                            finalDatabase,
                            batch
                    );

            checkCancellation(batch);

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

            checkCancellation(batch);

            completed = true;

            return finalDatabase;

        } finally {

            /*
             * Close helper before releasing snapshot lock.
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
             * Delete only files belonging to this
             * incomplete operation.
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
    // PUBLIC SHA-256
    // ---------------------------------------------------------

    public static String calculateSHA256(
            File file
    ) throws Exception {

        return calculateSHA256Internal(
                file,
                null
        );
    }

    // ---------------------------------------------------------
    // CANCELLABLE SHA-256
    // ---------------------------------------------------------

    private static String calculateSHA256Internal(
            File file,
            BackupBatch batch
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

                checkCancellation(batch);

                digest.update(
                        buffer,
                        0,
                        bytesRead
                );
            }
        }

        checkCancellation(batch);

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
    // TEMPORARY FILE CLEANUP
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
    // CALLBACK SUCCESS
    // ---------------------------------------------------------

    private static void notifySuccess(
            BackupRequest request,
            File backupFile
    ) {

        if (request == null ||
                request.callback == null) {
            return;
        }

        MAIN_HANDLER.post(() -> {

            if (request.cancelled) {
                return;
            }

            try {

                request.callback.onSuccess(backupFile);

            } catch (Exception e) {

                Log.e(
                        TAG,
                        "Backup success callback failed.",
                        e
                );
            }
        });
    }

    // ---------------------------------------------------------
    // CALLBACK FAILURE
    // ---------------------------------------------------------

    private static void notifyFailure(
            BackupRequest request,
            String error
    ) {

        if (request == null ||
                request.callback == null) {
            return;
        }

        MAIN_HANDLER.post(() -> {

            if (request.cancelled) {
                return;
            }

            try {

                request.callback.onFailure(error);

            } catch (Exception e) {

                Log.e(
                        TAG,
                        "Backup failure callback failed.",
                        e
                );
            }
        });
    }

    // ---------------------------------------------------------
    // MULTIPLE CALLBACK FAILURES
    // ---------------------------------------------------------

    private static void notifyFailures(
            List<BackupRequest> requests,
            String error
    ) {

        if (requests == null ||
                requests.isEmpty()) {
            return;
        }

        for (BackupRequest request : requests) {

            notifyFailure(
                    request,
                    error
            );
        }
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
