package com.starpos.enterprise;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

/**
 * Local session management. Only the SHA-256 hash of a session token is
 * stored in the database; the raw token stays in memory / private prefs.
 */
public final class SessionManager {

    public static final String PRINCIPAL_SUPER_ADMIN = "SUPER_ADMIN";
    public static final String PRINCIPAL_ADMIN = "ADMIN";
    public static final String PRINCIPAL_EMPLOYEE = "EMPLOYEE";

    /** Standard session: 12 hours. */
    private static final long DEFAULT_DURATION_MS = 12L * 60L * 60L * 1000L;

    /** Short session after login with lockout risk: 1 hour. */
    private static final long SHORT_DURATION_MS = 60L * 60L * 1000L;

    public static class Session {
        public long id;
        public String principalType;
        public long principalId;
        public long businessId;
        public String deviceId;
        public long createdAt;
        public long expiresAt;
        public String rawToken;
    }

    private SessionManager() {
    }

    public static Session create(
        SQLiteDatabase db,
        String principalType,
        long principalId,
        long businessId,
        String deviceId
    ) {
        String token = PasswordHasher.randomToken();
        long now = System.currentTimeMillis();
        long expires = now + DEFAULT_DURATION_MS;

        ContentValues values = new ContentValues();
        values.put("token_hash", PasswordHasher.sha256(token));
        values.put("principal_type", principalType);
        values.put("principal_id", principalId);
        values.put("business_id", businessId);
        values.put("device_id", deviceId);
        values.put("created_at", now);
        values.put("expires_at", expires);
        values.put("revoked", 0);

        long id = db.insertOrThrow("sessions", null, values);

        Session session = new Session();
        session.id = id;
        session.principalType = principalType;
        session.principalId = principalId;
        session.businessId = businessId;
        session.deviceId = deviceId;
        session.createdAt = now;
        session.expiresAt = expires;
        session.rawToken = token;
        return session;
    }

    public static Session validate(SQLiteDatabase db, String rawToken) {
        if (rawToken == null || rawToken.trim().isEmpty()) {
            return null;
        }

        Cursor c = db.rawQuery(
            "SELECT id, principal_type, principal_id, business_id, " +
            "device_id, created_at, expires_at FROM sessions " +
            "WHERE token_hash = ? AND revoked = 0 LIMIT 1",
            new String[]{PasswordHasher.sha256(rawToken)}
        );

        try {
            if (!c.moveToFirst()) {
                return null;
            }

            Session session = new Session();
            session.id = c.getLong(0);
            session.principalType = c.getString(1);
            session.principalId = c.getLong(2);
            session.businessId = c.getLong(3);
            session.deviceId = c.getString(4);
            session.createdAt = c.getLong(5);
            session.expiresAt = c.getLong(6);
            session.rawToken = rawToken;

            if (session.expiresAt < System.currentTimeMillis()) {
                revoke(db, session.id);
                return null;
            }

            return session;

        } finally {
            c.close();
        }
    }

    public static void revoke(SQLiteDatabase db, long sessionId) {
        ContentValues values = new ContentValues();
        values.put("revoked", 1);
        db.update(
            "sessions", values, "id = ?",
            new String[]{String.valueOf(sessionId)}
        );
    }

    public static void revokeAllFor(
        SQLiteDatabase db,
        String principalType,
        long principalId
    ) {
        ContentValues values = new ContentValues();
        values.put("revoked", 1);
        db.update(
            "sessions", values,
            "principal_type = ? AND principal_id = ?",
            new String[]{principalType, String.valueOf(principalId)}
        );
    }

    /** Removes expired sessions to keep the table small. */
    public static void purgeExpired(SQLiteDatabase db) {
        db.delete(
            "sessions",
            "expires_at < ? OR revoked = 1",
            new String[]{String.valueOf(System.currentTimeMillis())}
        );
    }

    /** Revokes all sessions for the given principal type. */
    public static void revokeAllByPrincipalType(
        SQLiteDatabase db,
        String principalType
    ) {
        ContentValues values = new ContentValues();
        values.put("revoked", 1);
        db.update(
            "sessions", values,
            "principal_type = ?",
            new String[]{principalType}
        );
    }
}
