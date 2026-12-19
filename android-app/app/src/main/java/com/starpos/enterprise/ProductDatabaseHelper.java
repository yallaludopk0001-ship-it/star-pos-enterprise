package com.starpos.enterprise;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class ProductDatabaseHelper extends SQLiteOpenHelper {

    private static final String TAG = "STAR_POS_DATABASE";
    private static final String DB_NAME = "star_pos.db";
    private static final int DB_VERSION = 7;

    private final Context appContext;

    public ProductDatabaseHelper(Context context) {
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
        appContext = context.getApplicationContext();
    }

    // =====================================================
    // DATABASE CREATION
    // =====================================================

    @Override
    public void onCreate(SQLiteDatabase db) {
        createProductsTable(db);
        createProductCodeCounter(db);
        createSalesTables(db);
        createPurchaseTables(db);
        createCustomerTables(db);
    }

    private void createProductsTable(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS products (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "sku TEXT UNIQUE," +
            "name TEXT NOT NULL," +
            "purchase_price REAL DEFAULT 0," +
            "sale_price REAL DEFAULT 0," +
            "quantity REAL DEFAULT 0," +
            "min_stock REAL DEFAULT 0," +
            "pack_size REAL DEFAULT 1," +
            "profit_margin REAL DEFAULT 0," +
            "retail_price REAL DEFAULT 0," +
            "sales_tax REAL DEFAULT 0," +
            "additional_tax REAL DEFAULT 0," +
            "advance_tax REAL DEFAULT 0," +
            "apply_advance_tax INTEGER DEFAULT 0," +
            "tax_per_unit REAL DEFAULT 0," +
            "tax_mode TEXT DEFAULT 'EXCLUDED'," +
            "category TEXT," +
            "brand TEXT," +
            "item_type TEXT DEFAULT 'STANDARD'," +
            "barcode TEXT," +
            "barcode_type TEXT DEFAULT 'CODE128'" +
            ")"
        );

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_products_name ON products(name)"
        );

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_products_barcode ON products(barcode)"
        );

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_products_sku ON products(sku)"
        );
    }

    private void createProductCodeCounter(SQLiteDatabase db) {
        ProductCodeManager.initialize(db);
    }

    // =====================================================
    // DATABASE UPGRADE
    // =====================================================

    @Override
    public void onUpgrade(
        SQLiteDatabase db,
        int oldVersion,
        int newVersion
    ) {

        Log.i(TAG, "Database upgrade: " + oldVersion + " -> " + newVersion);

        if (oldVersion < 2) {
            createProductCodeCounter(db);
        }

        if (oldVersion < 3) {
            createSalesTables(db);
        }

        if (oldVersion < 4) {
            createPurchaseTables(db);
        }

        if (oldVersion < 5) {
            upgradeCustomerDatabase(db);
        }

        if (oldVersion < 6) {
            addProductColumnIfMissing(db, "pack_size", "REAL DEFAULT 1");
            addProductColumnIfMissing(db, "profit_margin", "REAL DEFAULT 0");
            addProductColumnIfMissing(db, "retail_price", "REAL DEFAULT 0");
            addProductColumnIfMissing(db, "sales_tax", "REAL DEFAULT 0");
            addProductColumnIfMissing(db, "additional_tax", "REAL DEFAULT 0");
            addProductColumnIfMissing(db, "advance_tax", "REAL DEFAULT 0");
            addProductColumnIfMissing(db, "apply_advance_tax", "INTEGER DEFAULT 0");
            addProductColumnIfMissing(db, "tax_per_unit", "REAL DEFAULT 0");
            addProductColumnIfMissing(db, "tax_mode", "TEXT DEFAULT 'EXCLUDED'");
            addProductColumnIfMissing(db, "category", "TEXT");
            addProductColumnIfMissing(db, "brand", "TEXT");
            addProductColumnIfMissing(db, "item_type", "TEXT DEFAULT 'STANDARD'");
            addProductColumnIfMissing(db, "barcode", "TEXT");
            addProductColumnIfMissing(db, "barcode_type", "TEXT DEFAULT 'CODE128'");
        }

        if (oldVersion < 7) {
            createSupplierTable(db);

            addColumnIfMissing(db, "suppliers", "whatsapp", "TEXT");
            addColumnIfMissing(db, "suppliers", "email", "TEXT");
            addColumnIfMissing(db, "suppliers", "city", "TEXT");
            addColumnIfMissing(db, "suppliers", "notes", "TEXT");
        }

        createProductCodeCounter(db);
        createSalesTables(db);
        createPurchaseTables(db);
        createCustomerTables(db);

        updateProductCounterFromExistingProducts(db);
    }

    private void updateProductCounterFromExistingProducts(SQLiteDatabase db) {
        ProductCodeManager.updateCounterFromExistingProducts(db);
    }

    private void addProductColumnIfMissing(
        SQLiteDatabase db,
        String column,
        String definition
    ) {
        addColumnIfMissing(db, "products", column, definition);
    }

    private void addColumnIfMissing(
        SQLiteDatabase db,
        String table,
        String column,
        String definition
    ) {
        if (!hasColumn(db, table, column)) {
            db.execSQL(
                "ALTER TABLE " + table +
                " ADD COLUMN " + column + " " + definition
            );
        }
    }

    private boolean hasColumn(
        SQLiteDatabase db,
        String table,
        String column
    ) {

        Cursor cursor = null;

        try {
            cursor = db.rawQuery("PRAGMA table_info(" + table + ")", null);

            while (cursor.moveToNext()) {
                String existing = cursor.getString(
                    cursor.getColumnIndexOrThrow("name")
                );

                if (column.equalsIgnoreCase(existing)) {
                    return true;
                }
            }

        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }

        return false;
    }

    // =====================================================
    // COMMON HELPERS
    // =====================================================

    private String getCurrentDate() {
        return new SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss",
            Locale.getDefault()
        ).format(new Date());
    }

    private boolean isFinite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    private boolean isValidMoney(double value) {
        return isFinite(value) && value >= 0;
    }

    private void requestAutomaticBackup() {
        try {
            AutomaticBackupWorkScheduler.schedule(appContext);
        } catch (Exception e) {
            Log.e(TAG, "Automatic backup scheduling failed", e);
        }
    }