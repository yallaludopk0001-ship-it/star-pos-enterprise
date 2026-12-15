
package com.starpos.enterprise;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.content.ContentValues;
import android.database.Cursor;

import java.util.Locale;

public class ProductDatabaseHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "star_pos.db";
    private static final int DB_VERSION = 2;

    public ProductDatabaseHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE products (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "sku TEXT UNIQUE," +
            "name TEXT NOT NULL," +
            "purchase_price REAL," +
            "sale_price REAL," +
            "quantity INTEGER," +
            "min_stock INTEGER)"
        );

        createCounter(db, 1);
    }

    private void createCounter(SQLiteDatabase db, int next) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS product_code_counter (" +
            "id INTEGER PRIMARY KEY," +
            "next_number INTEGER NOT NULL)"
        );

        ContentValues values = new ContentValues();
        values.put("id", 1);
        values.put("next_number", next);

        db.insertWithOnConflict(
            "product_code_counter",
            null,
            values,
            SQLiteDatabase.CONFLICT_IGNORE
        );
    }

    @Override
    public void onUpgrade(SQLiteDatabase db,
                          int oldVersion, int newVersion) {

        if (oldVersion < 2) {

            int next = 1;

            Cursor cursor = db.rawQuery(
                "SELECT sku FROM products WHERE sku LIKE 'PRD-%'",
                null
            );

            try {
                while (cursor.moveToNext()) {
                    String code = cursor.getString(0);

                    try {
                        int number = Integer.parseInt(
                            code.substring(4)
                        );

                        if (number >= next) {
                            next = number + 1;
                        }

                    } catch (Exception ignored) {
                    }
                }
            } finally {
                cursor.close();
            }

            createCounter(db, next);
        }
    }

    public String getNextProductCode() {

        SQLiteDatabase db = getReadableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT next_number FROM product_code_counter WHERE id=1",
            null
        );

        try {
            if (cursor.moveToFirst()) {
                return String.format(
                    Locale.US,
                    "PRD-%04d",
                    cursor.getInt(0)
                );
            }
        } finally {
            cursor.close();
        }

        return "PRD-0001";
    }

    public String addProductAuto(
        String name,
        double purchasePrice,
        double salePrice,
        int quantity,
        int minStock
    ) {

        SQLiteDatabase db = getWritableDatabase();

        db.beginTransaction();

        String code = null;

        try {

            Cursor cursor = db.rawQuery(
                "SELECT next_number FROM product_code_counter WHERE id=1",
                null
            );

            int number = 1;

            try {
                if (cursor.moveToFirst()) {
                    number = cursor.getInt(0);
                } else {
                    createCounter(db, 1);
                }
            } finally {
                cursor.close();
            }

            code = String.format(
                Locale.US,
                "PRD-%04d",
                number
            );

            ContentValues values = new ContentValues();

            values.put("sku", code);
            values.put("name", name);
            values.put("purchase_price", purchasePrice);
            values.put("sale_price", salePrice);
            values.put("quantity", quantity);
            values.put("min_stock", minStock);

            long result = db.insert("products", null, values);

            if (result == -1) {
                code = null;
                return null;
            }

            ContentValues counter = new ContentValues();
            counter.put("next_number", number + 1);

            db.update(
                "product_code_counter",
                counter,
                "id=1",
                null
            );

            db.setTransactionSuccessful();

        } finally {
            db.endTransaction();
        }

        return code;
    }

    // Existing manual method kept for compatibility

    public long addProduct(
        String sku,
        String name,
        double purchasePrice,
        double salePrice,
        int quantity,
        int minStock
    ) {

        SQLiteDatabase db = getWritableDatabase();

        ContentValues values = new ContentValues();

        values.put("sku", sku);
        values.put("name", name);
        values.put("purchase_price", purchasePrice);
        values.put("sale_price", salePrice);
        values.put("quantity", quantity);
        values.put("min_stock", minStock);

        return db.insert("products", null, values);
    }

    public Cursor getAllProducts() {

        SQLiteDatabase db = getReadableDatabase();

        return db.query(
            "products",
            null,
            null,
            null,
            null,
            null,
            "id DESC"
        );
    }

    public int updateQuantity(int id, int quantity) {

        SQLiteDatabase db = getWritableDatabase();

        ContentValues values = new ContentValues();
        values.put("quantity", quantity);

        return db.update(
            "products",
            values,
            "id=?",
            new String[]{String.valueOf(id)}
        );
    }

    public int deleteProduct(int id) {

        SQLiteDatabase db = getWritableDatabase();

        return db.delete(
            "products",
            "id=?",
            new String[]{String.valueOf(id)}
        );
    }
}
