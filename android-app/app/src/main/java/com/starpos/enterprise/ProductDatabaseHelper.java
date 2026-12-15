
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

    // DATABASE CREATE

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

    // COUNTER TABLE

    private void createCounter(SQLiteDatabase db, int nextNumber) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS product_code_counter (" +
            "id INTEGER PRIMARY KEY," +
            "next_number INTEGER NOT NULL)"
        );

        ContentValues values = new ContentValues();

        values.put("id", 1);
        values.put("next_number", nextNumber);

        db.insertWithOnConflict(
            "product_code_counter",
            null,
            values,
            SQLiteDatabase.CONFLICT_IGNORE
        );
    }

    // DATABASE UPGRADE

    @Override
    public void onUpgrade(
        SQLiteDatabase db,
        int oldVersion,
        int newVersion
    ) {

        if (oldVersion < 2) {

            int nextNumber = 1;

            Cursor cursor = db.rawQuery(
                "SELECT sku FROM products",
                null
            );

            try {

                while (cursor.moveToNext()) {

                    String code = cursor.getString(0);

                    if (code != null && code.startsWith("PRD-")) {

                        try {

                            int number = Integer.parseInt(
                                code.substring(4)
                            );

                            if (number >= nextNumber) {
                                nextNumber = number + 1;
                            }

                        } catch (NumberFormatException ignored) {
                        }
                    }
                }

            } finally {
                cursor.close();
            }

            createCounter(db, nextNumber);
        }
    }

    // GET NEXT PRODUCT CODE

    public String getNextProductCode() {

        SQLiteDatabase db = getReadableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT next_number FROM product_code_counter WHERE id=1",
            null
        );

        try {

            if (cursor.moveToFirst()) {

                int number = cursor.getInt(0);

                return String.format(
                    Locale.US,
                    "PRD-%04d",
                    number
                );
            }

        } finally {
            cursor.close();
        }

        return null;
    }

    // ADD PRODUCT WITH AUTO CODE

    public String addProductAuto(
        String name,
        double purchasePrice,
        double salePrice,
        int quantity,
        int minStock
    ) {

        SQLiteDatabase db = getWritableDatabase();

        db.beginTransaction();

        try {

            int number = 1;

            Cursor cursor = db.rawQuery(
                "SELECT next_number FROM product_code_counter WHERE id=1",
                null
            );

            try {

                if (cursor.moveToFirst()) {
                    number = cursor.getInt(0);
                } else {
                    createCounter(db, 1);
                }

            } finally {
                cursor.close();
            }

            String code = String.format(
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
                return null;
            }

            ContentValues counter = new ContentValues();

            counter.put("next_number", number + 1);

            int updated = db.update(
                "product_code_counter",
                counter,
                "id=1",
                null
            );

            if (updated == 0) {
                return null;
            }

            db.setTransactionSuccessful();

            return code;

        } finally {

            db.endTransaction();
        }
    }

    // ADD PRODUCT MANUALLY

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

    // GET ALL PRODUCTS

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

    // SEARCH PRODUCTS

    public Cursor searchProducts(String keyword) {

        SQLiteDatabase db = getReadableDatabase();

        return db.query(
            "products",
            null,
            "sku LIKE ? OR name LIKE ?",
            new String[]{
                "%" + keyword + "%",
                "%" + keyword + "%"
            },
            null,
            null,
            "id DESC"
        );
    }

    // UPDATE PRODUCT

    public int updateProduct(
        int id,
        String name,
        double purchasePrice,
        double salePrice,
        int quantity,
        int minStock
    ) {

        SQLiteDatabase db = getWritableDatabase();

        ContentValues values = new ContentValues();

        values.put("name", name);
        values.put("purchase_price", purchasePrice);
        values.put("sale_price", salePrice);
        values.put("quantity", quantity);
        values.put("min_stock", minStock);

        return db.update(
            "products",
            values,
            "id=?",
            new String[]{String.valueOf(id)}
        );
    }

    // UPDATE STOCK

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

    // DELETE PRODUCT

    public int deleteProduct(int id) {

        SQLiteDatabase db = getWritableDatabase();

        return db.delete(
            "products",
            "id=?",
            new String[]{String.valueOf(id)}
        );
    }

    // GET SINGLE PRODUCT

    public Cursor getProductById(int id) {

        SQLiteDatabase db = getReadableDatabase();

        return db.query(
            "products",
            null,
            "id=?",
            new String[]{String.valueOf(id)},
            null,
            null,
            null
        );
    }
}
