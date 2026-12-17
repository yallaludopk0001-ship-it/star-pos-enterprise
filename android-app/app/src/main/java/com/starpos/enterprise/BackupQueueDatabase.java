
package com.starpos.enterprise;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class BackupQueueDatabase extends SQLiteOpenHelper {

    private static final String TAG = "STAR_BACKUP_QUEUE";

    private static final String DATABASE_NAME =
            "star_pos_backup_queue.db";

    private static final int DATABASE_VERSION = 1;

    private static final String TABLE_JOBS = "backup_jobs";

    private static final String COL_ID = "id";
    private static final String COL_REASON = "reason";
    private static final String COL_STATUS = "status";
    private static final String COL_ATTEMPTS = "attempts";
    private static final String COL_CREATED = "created_at";
    private static final String COL_UPDATED = "updated_at";
    private static final String COL_NEXT_ATTEMPT = "next_attempt_at";
    private static final String COL_LEASE = "lease_until";
    private static final String COL_ERROR = "last_error";
    private static final String COL_FILE = "backup_file";
    private static final String COL_HASH = "sha256";
    private static final String COL_CLOUD_STATUS = "cloud_status";

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_LOCAL_COMPLETE = "LOCAL_COMPLETE";
    public static final String STATUS_FAILED = "FAILED";

    public static final String CLOUD_PENDING = "PENDING";
    public static final String CLOUD_UPLOADED = "UPLOADED";
    public static final String CLOUD_FAILED = "FAILED";

    private static final long MINIMUM_LEASE_MILLIS = 60000L;

    private static volatile BackupQueueDatabase instance;

    private final Object databaseLock = new Object();

    // -------------------------------------------------
    // JOB MODEL
    // -------------------------------------------------

    public static final class BackupJob {

        public final long id;
        public final String reason;
        public final String status;
        public final int attempts;
        public final long createdAt;
        public final long updatedAt;
        public final long nextAttemptAt;
        public final long leaseUntil;
        public final String lastError;
        public final String backupFile;
        public final String sha256;
        public final String cloudStatus;

        public BackupJob(
                long id,
                String reason,
                String status,
                int attempts,
                long createdAt,
                long updatedAt,
                long nextAttemptAt,
                long leaseUntil,
                String lastError,
                String backupFile,
                String sha256,
                String cloudStatus
        ) {
            this.id = id;
            this.reason = reason;
            this.status = status;
            this.attempts = attempts;
            this.createdAt = createdAt;
            this.updatedAt = updatedAt;
            this.nextAttemptAt = nextAttemptAt;
            this.leaseUntil = leaseUntil;
            this.lastError = lastError;
            this.backupFile = backupFile;
            this.sha256 = sha256;
            this.cloudStatus = cloudStatus;
        }
    }

    // -------------------------------------------------
    // SINGLETON
    // -------------------------------------------------

    private BackupQueueDatabase(Context context) {

        super(
                context.getApplicationContext(),
                DATABASE_NAME,
                null,
                DATABASE_VERSION
        );
    }

    public static BackupQueueDatabase getInstance(Context context) {

        if (context == null) {
            throw new IllegalArgumentException(
                    "Context دستیاب نہیں۔"
            );
        }

        if (instance == null) {

            synchronized (BackupQueueDatabase.class) {

                if (instance == null) {
                    instance = new BackupQueueDatabase(context);
                }
            }
        }

        return instance;
    }

    // -------------------------------------------------
    // CREATE DATABASE
    // -------------------------------------------------

    @Override
    public void onCreate(SQLiteDatabase db) {

        String sql =
                "CREATE TABLE " + TABLE_JOBS + " (" +

                        COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +

                        COL_REASON + " TEXT NOT NULL, " +

                        COL_STATUS + " TEXT NOT NULL, " +

                        COL_ATTEMPTS + " INTEGER NOT NULL DEFAULT 0, " +

                        COL_CREATED + " INTEGER NOT NULL, " +

                        COL_UPDATED + " INTEGER NOT NULL, " +

                        COL_NEXT_ATTEMPT + " INTEGER NOT NULL DEFAULT 0, " +

                        COL_LEASE + " INTEGER NOT NULL DEFAULT 0, " +

                        COL_ERROR + " TEXT, " +

                        COL_FILE + " TEXT, " +

                        COL_HASH + " TEXT, " +

                        COL_CLOUD_STATUS +
                        " TEXT NOT NULL DEFAULT 'PENDING'" +

                        ")";

        db.execSQL(sql);

        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_backup_status " +
                        "ON " + TABLE_JOBS +
                        "(" + COL_STATUS + ")"
        );

        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_backup_next_attempt " +
                        "ON " + TABLE_JOBS +
                        "(" + COL_STATUS + ", " + COL_NEXT_ATTEMPT + ")"
        );

        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_backup_cloud_status " +
                        "ON " + TABLE_JOBS +
                        "(" + COL_CLOUD_STATUS + ")"
        );

        Log.i(TAG, "Backup queue database created.");
    }

    // -------------------------------------------------
    // DATABASE UPGRADE
    // -------------------------------------------------

    @Override
    public void onUpgrade(
            SQLiteDatabase db,
            int oldVersion,
            int newVersion
    ) {
        // Existing queue data is never dropped.
    }

    // -------------------------------------------------
    // SAFE TIME ADDITION
    // -------------------------------------------------

    private long safeAddTime(
            long currentTime,
            long duration
    ) {

        if (duration < 0) {
            duration = 0;
        }

        if (Long.MAX_VALUE - currentTime < duration) {
            return Long.MAX_VALUE;
        }

        return currentTime + duration;
    }

    // -------------------------------------------------
    // ENQUEUE BACKUP REQUEST
    // -------------------------------------------------

    public long enqueueRequest(String reason) throws Exception {

        if (reason == null || reason.trim().isEmpty()) {
            reason = "GENERAL";
        }

        reason = reason.trim();

        synchronized (databaseLock) {

            SQLiteDatabase db = getWritableDatabase();

            long now = System.currentTimeMillis();

            db.beginTransaction();

            try {

                Cursor cursor = db.query(
                        TABLE_JOBS,
                        new String[]{COL_ID},
                        COL_STATUS + "=?",
                        new String[]{STATUS_PENDING},
                        null,
                        null,
                        COL_ID + " ASC",
                        "1"
                );

                try {

                    if (cursor.moveToFirst()) {

                        long existingId = cursor.getLong(0);

                        ContentValues update = new ContentValues();

                        update.put(COL_REASON, reason);
                        update.put(COL_UPDATED, now);
                        update.put(COL_NEXT_ATTEMPT, now);
                        update.put(COL_ATTEMPTS, 0);
                        update.putNull(COL_ERROR);

                        db.update(
                                TABLE_JOBS,
                                update,
                                COL_ID + "=? AND " + COL_STATUS + "=?",
                                new String[]{
                                        String.valueOf(existingId),
                                        STATUS_PENDING
                                }
                        );

                        db.setTransactionSuccessful();

                        return existingId;
                    }

                } finally {
                    cursor.close();
                }

                ContentValues values = new ContentValues();

                values.put(COL_REASON, reason);
                values.put(COL_STATUS, STATUS_PENDING);
                values.put(COL_ATTEMPTS, 0);
                values.put(COL_CREATED, now);
                values.put(COL_UPDATED, now);
                values.put(COL_NEXT_ATTEMPT, now);
                values.put(COL_LEASE, 0);
                values.put(COL_CLOUD_STATUS, CLOUD_PENDING);

                long id = db.insertOrThrow(
                        TABLE_JOBS,
                        null,
                        values
                );

                db.setTransactionSuccessful();

                return id;

            } finally {
                db.endTransaction();
            }
        }
    }

    // -------------------------------------------------
    // GET NEXT PENDING JOB
    // -------------------------------------------------

    public BackupJob getNextPendingJob() throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getReadableDatabase();

            long now = System.currentTimeMillis();

            Cursor cursor = db.query(
                    TABLE_JOBS,
                    null,
                    COL_STATUS + "=? AND " +
                            COL_NEXT_ATTEMPT + "<=?",
                    new String[]{
                            STATUS_PENDING,
                            String.valueOf(now)
                    },
                    null,
                    null,
                    COL_ID + " ASC",
                    "1"
            );

            try {

                if (!cursor.moveToFirst()) {
                    return null;
                }

                return readJob(cursor);

            } finally {
                cursor.close();
            }
        }
    }

    // -------------------------------------------------
    // ATOMICALLY CLAIM NEXT PENDING JOB
    // -------------------------------------------------

    public BackupJob claimNextPendingJob(
            long leaseDurationMillis
    ) throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getWritableDatabase();

            long now = System.currentTimeMillis();

            long leaseUntil = safeAddTime(
                    now,
                    Math.max(
                            MINIMUM_LEASE_MILLIS,
                            leaseDurationMillis
                    )
            );

            db.beginTransaction();

            try {

                long jobId = -1;

                Cursor cursor = db.query(
                        TABLE_JOBS,
                        new String[]{COL_ID},
                        COL_STATUS + "=? AND " +
                                COL_NEXT_ATTEMPT + "<=?",
                        new String[]{
                                STATUS_PENDING,
                                String.valueOf(now)
                        },
                        null,
                        null,
                        COL_ID + " ASC",
                        "1"
                );

                try {

                    if (cursor.moveToFirst()) {
                        jobId = cursor.getLong(0);
                    }

                } finally {
                    cursor.close();
                }

                if (jobId == -1) {
                    db.setTransactionSuccessful();
                    return null;
                }

                ContentValues values = new ContentValues();

                values.put(COL_STATUS, STATUS_RUNNING);
                values.put(COL_UPDATED, now);
                values.put(COL_LEASE, leaseUntil);

                int changed = db.update(
                        TABLE_JOBS,
                        values,
                        COL_ID + "=? AND " +
                                COL_STATUS + "=?",
                        new String[]{
                                String.valueOf(jobId),
                                STATUS_PENDING
                        }
                );

                if (changed != 1) {
                    return null;
                }

                BackupJob claimedJob = getJobFromDatabase(
                        db,
                        jobId
                );

                db.setTransactionSuccessful();

                return claimedJob;

            } finally {
                db.endTransaction();
            }
        }
    }

    // -------------------------------------------------
    // MARK JOB RUNNING
    // -------------------------------------------------

    public boolean markRunning(
            long jobId,
            long leaseDurationMillis
    ) throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getWritableDatabase();

            long now = System.currentTimeMillis();

            long leaseUntil = safeAddTime(
                    now,
                    Math.max(
                            MINIMUM_LEASE_MILLIS,
                            leaseDurationMillis
                    )
            );

            ContentValues values = new ContentValues();

            values.put(COL_STATUS, STATUS_RUNNING);
            values.put(COL_UPDATED, now);
            values.put(COL_LEASE, leaseUntil);

            int changed = db.update(
                    TABLE_JOBS,
                    values,
                    COL_ID + "=? AND " +
                            COL_STATUS + "=? AND " +
                            COL_NEXT_ATTEMPT + "<=?",
                    new String[]{
                            String.valueOf(jobId),
                            STATUS_PENDING,
                            String.valueOf(now)
                    }
            );

            return changed == 1;
        }
    }

    // -------------------------------------------------
    // EXTEND RUNNING JOB LEASE
    // -------------------------------------------------

    public boolean extendLease(
            long jobId,
            long leaseDurationMillis
    ) throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getWritableDatabase();

            long now = System.currentTimeMillis();

            long leaseUntil = safeAddTime(
                    now,
                    Math.max(
                            MINIMUM_LEASE_MILLIS,
                            leaseDurationMillis
                    )
            );

            ContentValues values = new ContentValues();

            values.put(COL_LEASE, leaseUntil);
            values.put(COL_UPDATED, now);

            int changed = db.update(
                    TABLE_JOBS,
                    values,
                    COL_ID + "=? AND " +
                            COL_STATUS + "=?",
                    new String[]{
                            String.valueOf(jobId),
                            STATUS_RUNNING
                    }
            );

            return changed == 1;
        }
    }

    // -------------------------------------------------
    // MARK LOCAL BACKUP COMPLETE
    // -------------------------------------------------

    public boolean markLocalComplete(
            long jobId,
            String backupPath,
            String sha256
    ) throws Exception {

        if (backupPath == null ||
                backupPath.trim().isEmpty()) {

            throw new Exception(
                    "Backup path خالی نہیں ہو سکتا۔"
            );
        }

        if (sha256 == null ||
                !sha256.matches("(?i)[0-9a-f]{64}")) {

            throw new Exception(
                    "SHA-256 Hash درست نہیں۔"
            );
        }

        File backupFile = new File(backupPath);

        if (!backupFile.exists() ||
                !backupFile.isFile() ||
                backupFile.length() <= 0) {

            throw new Exception(
                    "Backup file موجود یا درست نہیں۔"
            );
        }

        synchronized (databaseLock) {

            SQLiteDatabase db = getWritableDatabase();

            ContentValues values = new ContentValues();

            values.put(COL_STATUS, STATUS_LOCAL_COMPLETE);
            values.put(COL_FILE, backupFile.getAbsolutePath());
            values.put(COL_HASH, sha256.toLowerCase());
            values.put(COL_CLOUD_STATUS, CLOUD_PENDING);
            values.put(COL_UPDATED, System.currentTimeMillis());
            values.put(COL_LEASE, 0);
            values.putNull(COL_ERROR);

            int changed = db.update(
                    TABLE_JOBS,
                    values,
                    COL_ID + "=? AND " +
                            COL_STATUS + "=?",
                    new String[]{
                            String.valueOf(jobId),
                            STATUS_RUNNING
                    }
            );

            return changed == 1;
        }
    }

    // -------------------------------------------------
    // MARK RETRY
    // -------------------------------------------------

    public boolean markRetry(
            long jobId,
            String error,
            int maximumDelaySeconds
    ) throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getWritableDatabase();

            db.beginTransaction();

            try {

                BackupJob job = getJobFromDatabase(
                        db,
                        jobId
                );

                if (job == null ||
                        !STATUS_RUNNING.equals(job.status)) {

                    return false;
                }

                int attempts = job.attempts + 1;

                long delaySeconds = calculateRetryDelay(
                        attempts,
                        maximumDelaySeconds
                );

                long now = System.currentTimeMillis();

                long nextAttempt = safeAddTime(
                        now,
                        delaySeconds * 1000L
                );

                ContentValues values = new ContentValues();

                values.put(COL_STATUS, STATUS_PENDING);
                values.put(COL_ATTEMPTS, attempts);
                values.put(COL_UPDATED, now);
                values.put(COL_NEXT_ATTEMPT, nextAttempt);
                values.put(COL_ERROR, limitError(error));
                values.put(COL_LEASE, 0);

                int changed = db.update(
                        TABLE_JOBS,
                        values,
                        COL_ID + "=? AND " +
                                COL_STATUS + "=?",
                        new String[]{
                                String.valueOf(jobId),
                                STATUS_RUNNING
                        }
                );

                if (changed != 1) {
                    return false;
                }

                db.setTransactionSuccessful();

                return true;

            } finally {
                db.endTransaction();
            }
        }
    }

    // -------------------------------------------------
    // CALCULATE RETRY DELAY
    // -------------------------------------------------

    private long calculateRetryDelay(
            int attempts,
            int maximumDelaySeconds
    ) {

        int max = Math.max(60, maximumDelaySeconds);

        int exponent = Math.min(
                20,
                Math.max(0, attempts - 1)
        );

        long delay = 30L * (1L << exponent);

        return Math.min(delay, max);
    }

    // -------------------------------------------------
    // MARK PERMANENT FAILURE
    // -------------------------------------------------

    public boolean markFailed(
            long jobId,
            String error
    ) throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getWritableDatabase();

            ContentValues values = new ContentValues();

            values.put(COL_STATUS, STATUS_FAILED);
            values.put(COL_ERROR, limitError(error));
            values.put(COL_UPDATED, System.currentTimeMillis());
            values.put(COL_LEASE, 0);

            int changed = db.update(
                    TABLE_JOBS,
                    values,
                    COL_ID + "=? AND " +
                            COL_STATUS + "=?",
                    new String[]{
                            String.valueOf(jobId),
                            STATUS_RUNNING
                    }
            );

            return changed == 1;
        }
    }

    // -------------------------------------------------
    // RECOVER EXPIRED RUNNING JOBS
    // -------------------------------------------------

    public int recoverExpiredRunningJobs() throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getWritableDatabase();

            long now = System.currentTimeMillis();

            ContentValues values = new ContentValues();

            values.put(COL_STATUS, STATUS_PENDING);
            values.put(COL_UPDATED, now);
            values.put(COL_NEXT_ATTEMPT, now);
            values.put(
                    COL_ERROR,
                    "Recovered after interrupted backup."
            );
            values.put(COL_LEASE, 0);

            return db.update(
                    TABLE_JOBS,
                    values,
                    COL_STATUS + "=? AND " +
                            COL_LEASE + "<?",
                    new String[]{
                            STATUS_RUNNING,
                            String.valueOf(now)
                    }
            );
        }
    }

    // -------------------------------------------------
    // MARK CLOUD UPLOADED
    // -------------------------------------------------

    public boolean markCloudUploaded(long jobId) throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getWritableDatabase();

            ContentValues values = new ContentValues();

            values.put(COL_CLOUD_STATUS, CLOUD_UPLOADED);
            values.put(COL_UPDATED, System.currentTimeMillis());
            values.putNull(COL_ERROR);

            return db.update(
                    TABLE_JOBS,
                    values,
                    COL_ID + "=? AND " +
                            COL_STATUS + "=?",
                    new String[]{
                            String.valueOf(jobId),
                            STATUS_LOCAL_COMPLETE
                    }
            ) == 1;
        }
    }

    // -------------------------------------------------
    // MARK CLOUD FAILURE
    // -------------------------------------------------

    public boolean markCloudFailed(
            long jobId,
            String error
    ) throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getWritableDatabase();

            ContentValues values = new ContentValues();

            values.put(COL_CLOUD_STATUS, CLOUD_FAILED);
            values.put(COL_ERROR, limitError(error));
            values.put(COL_UPDATED, System.currentTimeMillis());

            return db.update(
                    TABLE_JOBS,
                    values,
                    COL_ID + "=? AND " +
                            COL_STATUS + "=?",
                    new String[]{
                            String.valueOf(jobId),
                            STATUS_LOCAL_COMPLETE
                    }
            ) == 1;
        }
    }

    // -------------------------------------------------
    // GET JOB
    // -------------------------------------------------

    public BackupJob getJob(long jobId) throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getReadableDatabase();

            return getJobFromDatabase(db, jobId);
        }
    }

    private BackupJob getJobFromDatabase(
            SQLiteDatabase db,
            long jobId
    ) {

        Cursor cursor = db.query(
                TABLE_JOBS,
                null,
                COL_ID + "=?",
                new String[]{
                        String.valueOf(jobId)
                },
                null,
                null,
                null,
                "1"
        );

        try {

            if (!cursor.moveToFirst()) {
                return null;
            }

            return readJob(cursor);

        } finally {
            cursor.close();
        }
    }

    // -------------------------------------------------
    // GET JOB HISTORY
    // -------------------------------------------------

    public List<BackupJob> getRecentJobs(int limit)
            throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getReadableDatabase();

            List<BackupJob> result = new ArrayList<>();

            Cursor cursor = db.query(
                    TABLE_JOBS,
                    null,
                    null,
                    null,
                    null,
                    null,
                    COL_ID + " DESC",
                    String.valueOf(
                            Math.max(1, Math.min(limit, 500))
                    )
            );

            try {

                while (cursor.moveToNext()) {
                    result.add(readJob(cursor));
                }

            } finally {
                cursor.close();
            }

            return result;
        }
    }

    // -------------------------------------------------
    // GET NEXT PENDING ATTEMPT TIME
    // -------------------------------------------------

    public long getNextPendingAttemptAt() throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getReadableDatabase();

            Cursor cursor = db.rawQuery(
                    "SELECT MIN(" + COL_NEXT_ATTEMPT + ") FROM " +
                            TABLE_JOBS +
                            " WHERE " + COL_STATUS + "=?",
                    new String[]{STATUS_PENDING}
            );

            try {

                if (cursor.moveToFirst() && !cursor.isNull(0)) {
                    return cursor.getLong(0);
                }

                return -1L;

            } finally {
                cursor.close();
            }
        }
    }

    // -------------------------------------------------
    // PENDING COUNT
    // -------------------------------------------------

    public int getPendingCount() throws Exception {

        synchronized (databaseLock) {

            SQLiteDatabase db = getReadableDatabase();

            Cursor cursor = db.rawQuery(
                    "SELECT COUNT(*) FROM " +
                            TABLE_JOBS +
                            " WHERE " +
                            COL_STATUS + "=?",
                    new String[]{STATUS_PENDING}
            );

            try {

                if (cursor.moveToFirst()) {
                    return cursor.getInt(0);
                }

                return 0;

            } finally {
                cursor.close();
            }
        }
    }

    // -------------------------------------------------
    // READ JOB FROM CURSOR
    // -------------------------------------------------

    private BackupJob readJob(Cursor cursor) {

        return new BackupJob(
                cursor.getLong(
                        cursor.getColumnIndexOrThrow(COL_ID)
                ),
                cursor.getString(
                        cursor.getColumnIndexOrThrow(COL_REASON)
                ),
                cursor.getString(
                        cursor.getColumnIndexOrThrow(COL_STATUS)
                ),
                cursor.getInt(
                        cursor.getColumnIndexOrThrow(COL_ATTEMPTS)
                ),
                cursor.getLong(
                        cursor.getColumnIndexOrThrow(COL_CREATED)
                ),
                cursor.getLong(
                        cursor.getColumnIndexOrThrow(COL_UPDATED)
                ),
                cursor.getLong(
                        cursor.getColumnIndexOrThrow(COL_NEXT_ATTEMPT)
                ),
                cursor.getLong(
                        cursor.getColumnIndexOrThrow(COL_LEASE)
                ),
                cursor.getString(
                        cursor.getColumnIndexOrThrow(COL_ERROR)
                ),
                cursor.getString(
                        cursor.getColumnIndexOrThrow(COL_FILE)
                ),
                cursor.getString(
                        cursor.getColumnIndexOrThrow(COL_HASH)
                ),
                cursor.getString(
                        cursor.getColumnIndexOrThrow(COL_CLOUD_STATUS)
                )
        );
    }

    // -------------------------------------------------
    // LIMIT ERROR TEXT
    // -------------------------------------------------

    private String limitError(String error) {

        if (error == null) {
            return "Unknown error.";
        }

        if (error.length() > 2000) {
            return error.substring(0, 2000);
        }

        return error;
    }

    // -------------------------------------------------
    // DATABASE HEALTH
    // -------------------------------------------------

    public boolean isDatabaseAccessible() {

        synchronized (databaseLock) {

            try {

                SQLiteDatabase db = getReadableDatabase();

                Cursor cursor = db.rawQuery(
                        "PRAGMA quick_check",
                        null
                );

                try {

                    return cursor.moveToFirst() &&
                            "ok".equalsIgnoreCase(
                                    cursor.getString(0)
                            );

                } finally {
                    cursor.close();
                }

            } catch (Exception e) {

                Log.e(
                        TAG,
                        "Queue database health check failed.",
                        e
                );

                return false;
            }
        }
    }
}
