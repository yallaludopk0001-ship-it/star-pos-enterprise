package com.starpos.enterprise;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Offline-first synchronization: POS operations are written to a local
 * outbox and pushed to the central server when the device is online.
 */
public final class SyncManager {

    public static final String PREFS = "STAR_POS_SYNC";
    private static final String KEY_TOKEN = "server_token";
    private static final String KEY_BUSINESS_ID = "server_business_id";
    private static final String KEY_USERNAME = "server_username";

    public static final String SETTING_URL = "server_url";
    public static final String SETTING_LAST_SYNC = "last_sync_time";

    private SyncManager() {
    }

    // =====================================================
    // SETTINGS / TOKEN
    // =====================================================

    public static String getServerUrl(SQLiteDatabase db) {
        return LicenseManager.getSetting(db, SETTING_URL, "");
    }

    public static void setServerUrl(SQLiteDatabase db, String url) {
        LicenseManager.setSetting(
            db, SETTING_URL, url == null ? "" : url.trim()
        );
    }

    public static boolean isEnabled(SQLiteDatabase db) {
        String url = getServerUrl(db);
        return url != null && !url.trim().isEmpty();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(
            PREFS, Context.MODE_PRIVATE
        );
    }

    public static String getToken(Context context) {
        return prefs(context).getString(KEY_TOKEN, null);
    }

    public static void setToken(Context context, String token) {
        prefs(context).edit().putString(KEY_TOKEN, token).apply();
    }

    public static long getServerBusinessId(Context context) {
        return prefs(context).getLong(KEY_BUSINESS_ID, 0);
    }

    public static void setServerBusinessId(Context context, long id) {
        prefs(context).edit().putLong(KEY_BUSINESS_ID, id).apply();
    }

    public static String getServerUsername(Context context) {
        return prefs(context).getString(KEY_USERNAME, "");
    }

    public static void setServerUsername(Context context, String username) {
        prefs(context).edit().putString(KEY_USERNAME, username).apply();
    }

    public static void clearToken(Context context) {
        prefs(context).edit()
            .remove(KEY_TOKEN)
            .remove(KEY_BUSINESS_ID)
            .apply();
    }

    public static String getLastSync(SQLiteDatabase db) {
        return LicenseManager.getSetting(db, SETTING_LAST_SYNC, "");
    }

    public static void setLastSync(SQLiteDatabase db, String time) {
        LicenseManager.setSetting(db, SETTING_LAST_SYNC, time);
    }

    // =====================================================
    // OUTBOX
    // =====================================================

    /**
     * Queues every POS change locally, even before a server URL is configured.
     * Local persistence is mandatory for offline-first operation; network
     * availability only controls when the outbox is drained.
     */
    public static void enqueue(
        SQLiteDatabase db,
        String entity,
        long entityId,
        String operation,
        JSONObject payload
    ) {
        try {
            if (db == null || !db.isOpen()) {
                return;
            }

            long businessId = PlatformRepository.getPrimaryBusinessId(db);

            ContentValues values = new ContentValues();
            values.put("business_id", businessId);
            values.put("entity", entity);
            values.put("entity_id", entityId);
            values.put("operation", operation);
            values.put("payload", payload == null
                ? "{}" : payload.toString());
            values.put("created_at", ActivityLogger.now());
            values.put("synced", 0);
            values.put("event_uuid", UUID.randomUUID().toString());

            db.insert("sync_outbox", null, values);

        } catch (Exception ignored) {
            // Sync must never break a sale, purchase or product change.
        }
    }

    // =====================================================
    // CONVENIENCE ENQUEUE HELPERS
    // =====================================================

    public static void enqueueProduct(
        SQLiteDatabase db,
        long id,
        String sku,
        String name,
        double quantity,
        double salePrice,
        String operation
    ) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("sku", sku);
            payload.put("name", name);
            payload.put("quantity", quantity);
            payload.put("sale_price", salePrice);
            enqueue(db, "product", id, operation, payload);
        } catch (Exception ignored) {
        }
    }

    /** Reads the product first so the payload never contains empty values. */
    public static void enqueueProductById(
        SQLiteDatabase db,
        long id,
        String operation
    ) {
        try {
            if (db == null || !db.isOpen()) {
                return;
            }

            Cursor c = db.rawQuery(
                "SELECT sku, name, quantity, sale_price FROM products " +
                "WHERE id = ? LIMIT 1",
                new String[]{String.valueOf(id)}
            );

            try {
                if (c.moveToFirst()) {
                    enqueueProduct(
                        db, id, c.getString(0), c.getString(1),
                        c.getDouble(2), c.getDouble(3), operation
                    );
                }
            } finally {
                c.close();
            }
        } catch (Exception ignored) {
        }
    }

    public static void enqueueSale(
        SQLiteDatabase db,
        long saleId,
        String invoiceNumber,
        double total,
        double paid,
        double due
    ) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("bill_no", invoiceNumber);
            payload.put("total", total);
            payload.put("paid_amount", paid);
            payload.put("due_amount", due);

            Cursor saleCursor = db.rawQuery(
                "SELECT created_at FROM sales WHERE id = ? LIMIT 1",
                new String[]{String.valueOf(saleId)});
            try {
                if (saleCursor.moveToFirst()) {
                    payload.put("created_at", saleCursor.getString(0));
                }
            } finally {
                saleCursor.close();
            }

            JSONArray saleItems = new JSONArray();
            Cursor itemCursor = db.rawQuery(
                "SELECT sku, name, quantity, sale_price, purchase_price, line_total, profit " +
                "FROM sale_items WHERE sale_id = ? ORDER BY id ASC",
                new String[]{String.valueOf(saleId)});
            try {
                while (itemCursor.moveToNext()) {
                    JSONObject line = new JSONObject();
                    line.put("sku", itemCursor.getString(0));
                    line.put("name", itemCursor.getString(1));
                    line.put("quantity", itemCursor.getDouble(2));
                    line.put("sale_price", itemCursor.getDouble(3));
                    line.put("purchase_price", itemCursor.getDouble(4));
                    line.put("line_total", itemCursor.getDouble(5));
                    line.put("profit", itemCursor.getDouble(6));
                    saleItems.put(line);
                }
            } finally {
                itemCursor.close();
            }
            payload.put("items", saleItems);
            enqueue(db, "sale", saleId, "UPSERT", payload);
        } catch (Exception ignored) {
        }
    }

    public static void enqueuePurchase(
        SQLiteDatabase db,
        long purchaseId,
        String purchaseNumber,
        double total,
        double paid,
        double due
    ) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("purchase_no", purchaseNumber);
            payload.put("total", total);
            payload.put("paid_amount", paid);
            payload.put("due_amount", due);
            enqueue(db, "purchase", purchaseId, "UPSERT", payload);
        } catch (Exception ignored) {
        }
    }

    public static void enqueueAdjustment(
        SQLiteDatabase db,
        long productId,
        double delta,
        double stockAfter,
        String reason
    ) {
        try {
            JSONObject payload = new JSONObject();
            payload.put("delta", delta);
            payload.put("stock_after", stockAfter);
            payload.put("reason", reason);
            Cursor product = db.rawQuery(
                "SELECT sku, name FROM products WHERE id = ? LIMIT 1",
                new String[]{String.valueOf(productId)});
            try {
                if (product.moveToFirst()) {
                    payload.put("sku", product.getString(0));
                    payload.put("name", product.getString(1));
                }
            } finally {
                product.close();
            }
            enqueue(db, "stock_adjustment", productId, "UPSERT", payload);
        } catch (Exception ignored) {
        }
    }

    public static int pendingCount(SQLiteDatabase db) {
        Cursor c = db.rawQuery(
            "SELECT COUNT(*) FROM sync_outbox WHERE synced = 0", null
        );
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public static class OutboxBatch {
        public JSONArray records = new JSONArray();
        public List<Long> ids = new ArrayList<>();
    }

    public static OutboxBatch nextBatch(SQLiteDatabase db, int limit) {
        OutboxBatch batch = new OutboxBatch();

        Cursor c = db.rawQuery(
            "SELECT id, entity, entity_id, operation, payload, created_at " +
            "FROM sync_outbox WHERE lan_synced = 0 ORDER BY id ASC LIMIT ?",
            new String[]{String.valueOf(limit <= 0 ? 100 : limit)}
        );

        try {
            while (c.moveToNext()) {
                try {
                    JSONObject record = new JSONObject();
                    record.put("entity", c.getString(1));
                    record.put("entity_id", String.valueOf(c.getLong(2)));
                    record.put("operation", c.getString(3));
                    record.put("payload", c.getString(4));
                    record.put("updated_at", c.getString(5));
                    batch.records.put(record);
                    batch.ids.add(c.getLong(0));
                } catch (Exception ignored) {
                }
            }
        } finally {
            c.close();
        }

        return batch;
    }


    /**
     * Returns pending events for the Business Admin LAN relay.
     * event_id is stable across retries; central-server batches keep their
     * existing wire format and do not expose this field.
     */
    public static OutboxBatch nextLanBatch(SQLiteDatabase db, int limit) {
        OutboxBatch batch = new OutboxBatch();
        Cursor c = db.rawQuery(
            "SELECT id, event_uuid, entity, entity_id, operation, payload, created_at " +
            "FROM sync_outbox WHERE lan_synced = 0 ORDER BY id ASC LIMIT ?",
            new String[]{String.valueOf(limit <= 0 ? 100 : Math.min(limit, 100))}
        );
        try {
            while (c.moveToNext()) {
                try {
                    String eventId = c.getString(1);
                    if (eventId == null || eventId.trim().isEmpty()) continue;
                    JSONObject record = new JSONObject();
                    record.put("event_id", eventId);
                    record.put("entity", c.getString(2));
                    record.put("entity_id", String.valueOf(c.getLong(3)));
                    record.put("operation", c.getString(4));
                    record.put("payload", c.getString(5));
                    record.put("updated_at", c.getString(6));
                    batch.records.put(record);
                    batch.ids.add(c.getLong(0));
                } catch (Exception ignored) {
                    // A malformed event stays pending for diagnostics.
                }
            }
        } finally {
            c.close();
        }
        return batch;
    }

    /** Marks delivery to the Business Admin LAN only; central sync remains pending. */
    public static void markLanSynced(SQLiteDatabase db, List<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("lan_synced", 1);
            for (Long id : ids) {
                db.update("sync_outbox", values, "id = ?",
                    new String[]{String.valueOf(id)});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public static void markSynced(SQLiteDatabase db, List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }

        String now = ActivityLogger.now();

        db.beginTransaction();
        try {
            for (Long id : ids) {
                ContentValues values = new ContentValues();
                values.put("synced", 1);
                values.put("synced_at", now);
                db.update(
                    "sync_outbox", values, "id = ?",
                    new String[]{String.valueOf(id)}
                );
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Stores pulled server records for review (never auto-overwrites POS data). */
    public static int storePulled(
        SQLiteDatabase db,
        long businessId,
        JSONArray records
    ) {
        if (records == null || records.length() == 0) {
            return 0;
        }

        int stored = 0;

        db.beginTransaction();
        try {
            for (int i = 0; i < records.length(); i++) {
                JSONObject record = records.optJSONObject(i);
                if (record == null) {
                    continue;
                }

                String entity = record.optString("entity", "");
                String entityId = record.optString("entity_id", "");
                String operation = "SERVER_" + record.optString("operation", "UPSERT");
                String payload = record.optString("payload", "{}");
                String updatedAt = record.optString("updated_at", "");

                // Pulls are incremental but may be repeated after a timeout or
                // app restart. Keep the review queue idempotent.
                Cursor existing = db.rawQuery(
                    "SELECT 1 FROM sync_outbox WHERE business_id = ? " +
                    "AND entity = ? AND entity_id = ? AND operation = ? " +
                    "AND payload = ? AND created_at = ? LIMIT 1",
                    new String[]{String.valueOf(businessId), entity, entityId,
                        operation, payload, updatedAt}
                );
                boolean alreadyStored;
                try {
                    alreadyStored = existing.moveToFirst();
                } finally {
                    existing.close();
                }
                if (alreadyStored) continue;

                ContentValues values = new ContentValues();
                values.put("business_id", businessId);
                values.put("entity", entity);
                values.put("entity_id", entityId);
                values.put("operation", operation);
                values.put("payload", payload);
                values.put("created_at", updatedAt);
                values.put("synced", 1);
                values.put("synced_at", ActivityLogger.now());

                db.insert("sync_outbox", null, values);
                stored++;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        return stored;
    }

    public static List<String> recentOutbox(SQLiteDatabase db, int limit) {
        List<String> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT entity, entity_id, operation, synced, created_at " +
            "FROM sync_outbox ORDER BY id DESC LIMIT ?",
            new String[]{String.valueOf(limit <= 0 ? 20 : limit)}
        );

        try {
            while (c.moveToNext()) {
                list.add(
                    c.getString(0) + " #" + c.getLong(1) +
                    "  " + c.getString(2) +
                    (c.getInt(3) == 1 ? "  [synced]" : "  [pending]") +
                    "\n" + c.getString(4)
                );
            }
        } finally {
            c.close();
        }

        return list;
    }
}
