
package com.starpos.enterprise;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;

import java.util.Locale;
import java.util.List;
import java.util.ArrayList;
import java.text.SimpleDateFormat;
import java.util.Date;

public class ProductDatabaseHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "star_pos.db";
    private static final int DB_VERSION = 5;

    private final Context appContext;

    public ProductDatabaseHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
        this.appContext = context.getApplicationContext();
    }

    // AUTOMATIC BACKUP REQUEST
    private void requestAutomaticBackup() {
        AutomaticBackupManager.createBackup(appContext, null);
    }

    // SALE ITEM
    public static class SaleItem {
        public String sku;
        public int quantity;

        public SaleItem(String sku, int quantity) {
            this.sku = sku;
            this.quantity = quantity;
        }
    }

    // SALE RESULT
    public static class SaleResult {
        public boolean success;
        public String message;
        public String billNumber;
        public double total;

        public SaleResult(boolean success, String message,
                          String billNumber, double total) {
            this.success = success;
            this.message = message;
            this.billNumber = billNumber;
            this.total = total;
        }
    }

    // PURCHASE ITEM
    public static class PurchaseItem {
        public String sku;
        public int quantity;
        public double purchasePrice;

        public PurchaseItem(String sku, int quantity,
                            double purchasePrice) {
            this.sku = sku;
            this.quantity = quantity;
            this.purchasePrice = purchasePrice;
        }
    }

    // PURCHASE RESULT
    public static class PurchaseResult {
        public boolean success;
        public String message;
        public String purchaseNumber;
        public double total;
        public double due;

        public PurchaseResult(boolean success, String message,
                              String purchaseNumber,
                              double total, double due) {
            this.success = success;
            this.message = message;
            this.purchaseNumber = purchaseNumber;
            this.total = total;
            this.due = due;
        }
    }

    // DASHBOARD STATISTICS
    public static class DashboardStats {
        public double todaySales;
        public double todayProfit;
        public int totalProducts;
        public int lowStockProducts;
    }

    // REPORT STATISTICS
    public static class ReportStats {
        public double totalSales;
        public double totalProfit;
        public double totalPurchases;
        public double totalPurchasePaid;
        public double totalPurchaseDue;
        public double supplierOutstanding;
        public double customerOutstanding;
    }

    private static class PreparedItem {
        int productId;
        String sku;
        String name;
        int quantity;
        double salePrice;
        double purchasePrice;
    }

    private static class PreparedPurchaseItem {
        int productId;
        String sku;
        String name;
        int quantity;
        double purchasePrice;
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
        createSalesTables(db);
        createPurchaseTables(db);
        createCustomerTables(db);
    }

    // DATE
    private String getCurrentDate() {
        return new SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss",
            Locale.US
        ).format(new Date());
    }

    // PRODUCT COUNTER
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
            "product_code_counter", null, values,
            SQLiteDatabase.CONFLICT_IGNORE
        );
    }

    // SALES TABLES
    private void createSalesTables(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS sales (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "bill_no TEXT UNIQUE," +
            "total REAL NOT NULL," +
            "created_at TEXT NOT NULL," +
            "customer_id INTEGER," +
            "paid_amount REAL," +
            "due_amount REAL," +
            "payment_status TEXT DEFAULT 'LEGACY')"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS sale_items (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "sale_id INTEGER NOT NULL," +
            "product_id INTEGER NOT NULL," +
            "sku TEXT," +
            "name TEXT," +
            "quantity INTEGER NOT NULL," +
            "sale_price REAL NOT NULL," +
            "purchase_price REAL NOT NULL," +
            "line_total REAL NOT NULL," +
            "profit REAL NOT NULL)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS bill_counter (" +
            "id INTEGER PRIMARY KEY," +
            "next_number INTEGER NOT NULL)"
        );

        ContentValues values = new ContentValues();
        values.put("id", 1);
        values.put("next_number", 1);

        db.insertWithOnConflict(
            "bill_counter", null, values,
            SQLiteDatabase.CONFLICT_IGNORE
        );
    }

    // SUPPLIER AND PURCHASE TABLES
    private void createPurchaseTables(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS suppliers (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "supplier_code TEXT UNIQUE," +
            "name TEXT NOT NULL," +
            "phone TEXT," +
            "whatsapp TEXT," +
            "email TEXT," +
            "address TEXT," +
            "city TEXT," +
            "opening_balance REAL DEFAULT 0," +
            "current_balance REAL DEFAULT 0," +
            "notes TEXT," +
            "created_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS purchases (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "purchase_no TEXT UNIQUE," +
            "supplier_id INTEGER," +
            "supplier_name TEXT," +
            "total REAL NOT NULL," +
            "paid_amount REAL DEFAULT 0," +
            "due_amount REAL DEFAULT 0," +
            "created_at TEXT NOT NULL)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS purchase_items (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "purchase_id INTEGER NOT NULL," +
            "product_id INTEGER NOT NULL," +
            "sku TEXT," +
            "name TEXT," +
            "quantity INTEGER NOT NULL," +
            "purchase_price REAL NOT NULL," +
            "line_total REAL NOT NULL)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS purchase_counter (" +
            "id INTEGER PRIMARY KEY," +
            "next_number INTEGER NOT NULL)"
        );

        ContentValues values = new ContentValues();
        values.put("id", 1);
        values.put("next_number", 1);

        db.insertWithOnConflict(
            "purchase_counter", null, values,
            SQLiteDatabase.CONFLICT_IGNORE
        );
    }

    // CUSTOMER TABLES
    private void createCustomerTables(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS customers (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "customer_code TEXT UNIQUE," +
            "name TEXT NOT NULL," +
            "phone TEXT," +
            "whatsapp TEXT," +
            "email TEXT," +
            "address TEXT," +
            "city TEXT," +
            "opening_balance REAL DEFAULT 0," +
            "current_balance REAL DEFAULT 0," +
            "notes TEXT," +
            "created_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS customer_transactions (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "customer_id INTEGER NOT NULL," +
            "sale_id INTEGER," +
            "transaction_type TEXT NOT NULL," +
            "reference_no TEXT," +
            "debit REAL DEFAULT 0," +
            "credit REAL DEFAULT 0," +
            "balance_after REAL DEFAULT 0," +
            "notes TEXT," +
            "created_at TEXT NOT NULL)"
        );
    }

    // DATABASE UPGRADE
    @Override
    public void onUpgrade(SQLiteDatabase db,
                          int oldVersion, int newVersion) {

        if (oldVersion < 2) {

            int nextNumber = 1;

            Cursor cursor = db.rawQuery(
                "SELECT sku FROM products", null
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

        if (oldVersion < 3) {
            createSalesTables(db);
        }

        if (oldVersion < 4) {
            createPurchaseTables(db);
        }

        if (oldVersion < 5) {

            db.execSQL(
                "ALTER TABLE sales ADD COLUMN customer_id INTEGER"
            );

            db.execSQL(
                "ALTER TABLE sales ADD COLUMN paid_amount REAL"
            );

            db.execSQL(
                "ALTER TABLE sales ADD COLUMN due_amount REAL"
            );

            db.execSQL(
                "ALTER TABLE sales ADD COLUMN payment_status TEXT DEFAULT 'LEGACY'"
            );

            createCustomerTables(db);
        }
    }

    // NEXT PRODUCT CODE
    public String getNextProductCode() {

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT next_number FROM product_code_counter WHERE id=1",
            null
        );

        try {
            if (cursor.moveToFirst()) {
                return String.format(
                    Locale.US, "PRD-%04d", cursor.getInt(0)
                );
            }
        } finally {
            cursor.close();
        }

        return null;
    }

    // ADD PRODUCT AUTOMATICALLY
    public String addProductAuto(String name,
                                 double purchasePrice,
                                 double salePrice,
                                 int quantity,
                                 int minStock) {

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();

        boolean backupAfterCommit = false;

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
                Locale.US, "PRD-%04d", number
            );

            ContentValues values = new ContentValues();
            values.put("sku", code);
            values.put("name", name);
            values.put("purchase_price", purchasePrice);
            values.put("sale_price", salePrice);
            values.put("quantity", quantity);
            values.put("min_stock", minStock);

            long result = db.insert("products", null, values);

            if (result == -1) return null;

            ContentValues counter = new ContentValues();
            counter.put("next_number", number + 1);

            db.update(
                "product_code_counter", counter, "id=1", null
            );

            db.setTransactionSuccessful();
            backupAfterCommit = true;
            return code;

        } finally {
            db.endTransaction();

            if (backupAfterCommit) {
                requestAutomaticBackup();
            }
        }
    }

    // ADD PRODUCT MANUALLY
    public long addProduct(String sku, String name,
                           double purchasePrice, double salePrice,
                           int quantity, int minStock) {

        ContentValues values = new ContentValues();
        values.put("sku", sku);
        values.put("name", name);
        values.put("purchase_price", purchasePrice);
        values.put("sale_price", salePrice);
        values.put("quantity", quantity);
        values.put("min_stock", minStock);

        long result = getWritableDatabase().insert(
            "products", null, values
        );

        if (result != -1) requestAutomaticBackup();

        return result;
    }

    // PRODUCTS
    public Cursor getAllProducts() {
        return getReadableDatabase().query(
            "products", null, null, null, null, null, "id DESC"
        );
    }

    public Cursor searchProducts(String keyword) {
        return getReadableDatabase().query(
            "products", null,
            "sku LIKE ? OR name LIKE ?",
            new String[]{"%" + keyword + "%", "%" + keyword + "%"},
            null, null, "id DESC"
        );
    }

    public int updateProduct(int id, String name,
                             double purchasePrice, double salePrice,
                             int quantity, int minStock) {

        ContentValues values = new ContentValues();
        values.put("name", name);
        values.put("purchase_price", purchasePrice);
        values.put("sale_price", salePrice);
        values.put("quantity", quantity);
        values.put("min_stock", minStock);

        int result = getWritableDatabase().update(
            "products", values, "id=?",
            new String[]{String.valueOf(id)}
        );

        if (result > 0) requestAutomaticBackup();

        return result;
    }

    public int updateQuantity(int id, int quantity) {

        ContentValues values = new ContentValues();
        values.put("quantity", quantity);

        int result = getWritableDatabase().update(
            "products", values, "id=?",
            new String[]{String.valueOf(id)}
        );

        if (result > 0) requestAutomaticBackup();

        return result;
    }

    public int deleteProduct(int id) {

        int result = getWritableDatabase().delete(
            "products", "id=?",
            new String[]{String.valueOf(id)}
        );

        if (result > 0) requestAutomaticBackup();

        return result;
    }

    public Cursor getProductById(int id) {
        return getReadableDatabase().query(
            "products", null, "id=?",
            new String[]{String.valueOf(id)},
            null, null, null
        );
    }

    // ADD SUPPLIER
    public long addSupplier(String name, String phone,
                            String whatsapp, String email,
                            String address, String city,
                            double openingBalance, String notes) {

        if (name == null || name.trim().isEmpty() ||
            openingBalance < 0) {
            return -1;
        }

        SQLiteDatabase db = getWritableDatabase();

        ContentValues values = new ContentValues();
        String code = "SUP-" + System.currentTimeMillis();

        values.put("supplier_code", code);
        values.put("name", name.trim());
        values.put("phone", phone);
        values.put("whatsapp", whatsapp);
        values.put("email", email);
        values.put("address", address);
        values.put("city", city);
        values.put("opening_balance", openingBalance);
        values.put("current_balance", openingBalance);
        values.put("notes", notes);
        values.put("created_at", getCurrentDate());

        long result = db.insert("suppliers", null, values);

        if (result != -1) requestAutomaticBackup();

        return result;
    }

    // UPDATE SUPPLIER
    public int updateSupplier(int id, String name,
                              String phone, String whatsapp,
                              String email, String address,
                              String city, String notes) {

        ContentValues values = new ContentValues();
        values.put("name", name);
        values.put("phone", phone);
        values.put("whatsapp", whatsapp);
        values.put("email", email);
        values.put("address", address);
        values.put("city", city);
        values.put("notes", notes);

        int result = getWritableDatabase().update(
            "suppliers", values, "id=?",
            new String[]{String.valueOf(id)}
        );

        if (result > 0) requestAutomaticBackup();

        return result;
    }

    // GET SUPPLIERS
    public Cursor getAllSuppliers() {
        return getReadableDatabase().query(
            "suppliers", null, null, null, null, null, "id DESC"
        );
    }

    public Cursor getSupplierById(int id) {
        return getReadableDatabase().query(
            "suppliers", null, "id=?",
            new String[]{String.valueOf(id)},
            null, null, null
        );
    }

    public Cursor searchSuppliers(String keyword) {
        return getReadableDatabase().query(
            "suppliers", null,
            "name LIKE ? OR phone LIKE ? OR supplier_code LIKE ?",
            new String[]{
                "%" + keyword + "%",
                "%" + keyword + "%",
                "%" + keyword + "%"
            },
            null, null, "id DESC"
        );
    }

    // DELETE SUPPLIER
    public int deleteSupplier(int id) {

        SQLiteDatabase db = getWritableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT COUNT(*) FROM purchases WHERE supplier_id=?",
            new String[]{String.valueOf(id)}
        );

        try {
            if (cursor.moveToFirst() && cursor.getInt(0) > 0) {
                return -1;
            }
        } finally {
            cursor.close();
        }

        int result = db.delete(
            "suppliers", "id=?",
            new String[]{String.valueOf(id)}
        );

        if (result > 0) requestAutomaticBackup();

        return result;
    }

    // PART 2 CONTINUES HERE
