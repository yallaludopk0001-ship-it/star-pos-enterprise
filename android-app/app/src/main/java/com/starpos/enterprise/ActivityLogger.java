package com.starpos.enterprise;

import android.content.ContentValues;
import android.database.sqlite.SQLiteDatabase;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Append-only activity log for security-relevant events. */
public final class ActivityLogger {

    private ActivityLogger() {
    }

    public static void log(
        SQLiteDatabase db,
        String actorType,
        long actorId,
        long businessId,
        String action,
        String entity,
        long entityId,
        String details
    ) {
        if (db == null || action == null) {
            return;
        }

        try {
            ContentValues values = new ContentValues();
            values.put("actor_type", actorType);
            values.put("actor_id", actorId);
            values.put("business_id", businessId);
            values.put("action", action);
            values.put("entity", entity);
            values.put("entity_id", entityId);
            values.put("details", details);
            values.put("created_at", now());

            db.insertOrThrow("activity_logs", null, values);

        } catch (Exception ignored) {
            // Logging must never break a business operation.
        }
    }

    public static void login(
        SQLiteDatabase db,
        String actorType,
        long actorId,
        long businessId,
        boolean success,
        String username
    ) {
        log(
            db, actorType, actorId, businessId,
            success ? "LOGIN_SUCCESS" : "LOGIN_FAILED",
            "auth", actorId,
            "username=" + (username == null ? "" : username)
        );
    }

    public static String now() {
        return new SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss", Locale.US
        ).format(new Date());
    }
}
