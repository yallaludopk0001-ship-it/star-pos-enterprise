package com.starpos.enterprise;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.Locale;

public final class ProductCodeManager {

    private static final String TABLE = "product_code_counter";

    private ProductCodeManager() {
        // Utility class
    }

    // Create counter table
    public static void initialize(SQLiteDatabase db) {

        if (db == null) {
            throw new IllegalArgumentException(
                    "Database cannot be null."
            );
        }

        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE + " (" +
                        "id INTEGER PRIMARY KEY CHECK(id = 1), " +
                        "next_number INTEGER NOT NULL)"
        );

        db.execSQL(
                "INSERT OR IGNORE INTO " + TABLE +
                        " (id, next_number) VALUES (1, 1)"
        );
    }

    // Update counter from existing products
    public static void updateCounterFromExistingProducts(
            SQLiteDatabase db
    ) {

        initialize(db);

        long nextNumber = 1;

        Cursor cursor = db.rawQuery(
                "SELECT sku FROM products WHERE sku LIKE 'PRD-%'",
                null
        );

        try {

            while (cursor.moveToNext()) {

                String sku = cursor.getString(0);

                if (sku == null || !sku.startsWith("PRD-")) {
                    continue;
                }

                try {

                    long number = Long.parseLong(
                            sku.substring(4)
                    );

                    if (number >= nextNumber &&
                            number < Long.MAX_VALUE) {

                        nextNumber = number + 1;
                    }

                } catch (NumberFormatException ignored) {
                    // Ignore invalid product codes
                }
            }

        } finally {
            cursor.close();
        }

        db.execSQL(
                "UPDATE " + TABLE +
                        " SET next_number = MAX(next_number, ?) WHERE id = 1",
                new Object[]{nextNumber}
        );
    }

    // Preview next product code without increasing counter
    public static String getNextProductCode(
            SQLiteDatabase db
    ) {

        initialize(db);

        Cursor cursor = db.rawQuery(
                "SELECT next_number FROM " + TABLE +
                        " WHERE id = 1",
                null
        );

        try {

            if (cursor.moveToFirst()) {

                long number = cursor.getLong(0);

                return String.format(
                        Locale.US,
                        "PRD-%04d",
                        number
                );
            }

        } finally {
            cursor.close();
        }

        return "PRD-0001";
    }

    // Generate and reserve next product code
    // Call inside product insertion transaction
    public static String getNextProductCodeInsideTransaction(
            SQLiteDatabase db
    ) {

        initialize(db);

        Cursor cursor = db.rawQuery(
                "SELECT next_number FROM " + TABLE +
                        " WHERE id = 1",
                null
        );

        long number = 1;

        try {

            if (cursor.moveToFirst()) {
                number = cursor.getLong(0);
            }

        } finally {
            cursor.close();
        }

        if (number <= 0 || number == Long.MAX_VALUE) {

            throw new IllegalStateException(
                    "Product code counter limit reached."
            );
        }

        db.execSQL(
                "UPDATE " + TABLE +
                        " SET next_number = ? WHERE id = 1",
                new Object[]{number + 1}
        );

        return String.format(
                Locale.US,
                "PRD-%04d",
                number
        );
    }

    // Update counter after manually adding a PRD product code
    public static void updateCounterFromManualCode(
            SQLiteDatabase db,
            String sku
    ) {

        if (db == null || sku == null) {
            return;
        }

        sku = sku.trim();

        if (!sku.matches("PRD-[0-9]+")) {
            return;
        }

        long manualNumber;

        try {

            manualNumber = Long.parseLong(
                    sku.substring(4)
            );

        } catch (NumberFormatException e) {
            return;
        }

        if (manualNumber == Long.MAX_VALUE) {

            throw new IllegalStateException(
                    "Product code limit reached."
            );
        }

        initialize(db);

        db.execSQL(
                "UPDATE " + TABLE +
                        " SET next_number = MAX(next_number, ?) WHERE id = 1",
                new Object[]{manualNumber + 1}
        );
    }

    // Compatibility method used by ProductDatabaseHelper
    public static void syncCounterWithManualCode(
            SQLiteDatabase db,
            String sku
    ) {

        updateCounterFromManualCode(db, sku);
    }
}