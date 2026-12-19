
package com.starpos.enterprise;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.Locale;

/**
 * STAR POS
 * Automatic Product Code Manager
 */
public final class ProductCodeManager {

    private static final String TABLE = "product_code_counter";
    private static final String PRODUCT_TABLE = "products";

    private ProductCodeManager() {
    }

    /**
     * Creates counter table if it does not exist.
     */
    public static void initialize(SQLiteDatabase db) {

        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE + " (" +
                        "id INTEGER PRIMARY KEY, " +
                        "next_number INTEGER NOT NULL)"
        );

        ContentValues values = new ContentValues();
        values.put("id", 1);
        values.put("next_number", 1);

        db.insertWithOnConflict(
                TABLE,
                null,
                values,
                SQLiteDatabase.CONFLICT_IGNORE
        );
    }

    /**
     * Updates counter using existing PRD product codes.
     *
     * Call this during database migration or initialization.
     */
    public static void updateCounterFromExistingProducts(
            SQLiteDatabase db
    ) {

        initialize(db);

        long maximum = 0;

        try (Cursor cursor = db.rawQuery(
                "SELECT sku FROM " + PRODUCT_TABLE +
                        " WHERE sku LIKE 'PRD-%'",
                null
        )) {

            while (cursor.moveToNext()) {

                String sku = cursor.getString(0);

                if (sku == null || !sku.matches("PRD-[0-9]+")) {
                    continue;
                }

                try {

                    long number = Long.parseLong(
                            sku.substring(4)
                    );

                    if (number > maximum) {
                        maximum = number;
                    }

                } catch (NumberFormatException ignored) {
                    // Ignore invalid or excessively large codes.
                }
            }
        }

        if (maximum == Long.MAX_VALUE) {
            throw new IllegalStateException(
                    "Product code limit reached."
            );
        }

        long nextNumber = maximum + 1;

        ContentValues values = new ContentValues();
        values.put("next_number", nextNumber);

        db.update(
                TABLE,
                values,
                "id = ?",
                new String[]{"1"}
        );
    }

    /**
     * Generates the next product code.
     *
     * IMPORTANT:
     * Call this inside an active database transaction.
     */
    public static String getNextProductCodeInsideTransaction(
            SQLiteDatabase db
    ) {

        initialize(db);

        long nextNumber = 1;

        try (Cursor cursor = db.rawQuery(
                "SELECT next_number FROM " + TABLE +
                        " WHERE id = 1",
                null
        )) {

            if (cursor.moveToFirst()) {
                nextNumber = cursor.getLong(0);
            }
        }

        if (nextNumber <= 0 || nextNumber == Long.MAX_VALUE) {
            throw new IllegalStateException(
                    "Product code limit reached."
            );
        }

        ContentValues values = new ContentValues();
        values.put("next_number", nextNumber + 1);

        int updated = db.update(
                TABLE,
                values,
                "id = ?",
                new String[]{"1"}
        );

        if (updated == 0) {
            throw new IllegalStateException(
                    "Product counter update failed."
            );
        }

        return String.format(
                Locale.US,
                "PRD-%04d",
                nextNumber
        );
    }
}
