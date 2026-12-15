package com.starpos.enterprise;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.content.ContentValues;
import android.database.Cursor;

public class ProductDatabaseHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "star_pos.db";
    private static final int DB_VERSION = 1;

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
    }

    @Override
    public void onUpgrade(SQLiteDatabase db,
                          int oldVersion, int newVersion) {
    }

    public long addProduct(String sku, String name,
                           double purchasePrice,
                           double salePrice,
                           int quantity, int minStock) {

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
            "products", null, null,
            null, null, null, "id DESC"
        );
    }

    public int updateQuantity(int id, int quantity) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("quantity", quantity);

        return db.update(
            "products", values, "id=?",
            new String[]{String.valueOf(id)}
        );
    }

    public int deleteProduct(int id) {
        SQLiteDatabase db = getWritableDatabase();

        return db.delete(
            "products", "id=?",
            new String[]{String.valueOf(id)}
        );
    }
}