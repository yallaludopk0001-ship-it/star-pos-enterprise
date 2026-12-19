
package com.starpos.enterprise;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeoutException;

public class ProductDatabaseHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "star_pos.db";
    private static final int DB_VERSION = 6;
    private static final String BACKUP_TAG = "STAR_POS_BACKUP";

    private final Context appContext;

    public ProductDatabaseHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
        appContext = context.getApplicationContext();
    }

    // =====================================================
    // LOCKED WRITE OPERATIONS
    // =====================================================

    private interface WriteTask<T> {
        T execute();
    }

    private interface BackupCondition<T> {
        boolean shouldBackup(T result);
    }

    private <T> T executeWrite(
            WriteTask<T> task,
            BackupCondition<T> backupCondition
    ) {

        T result;

        try (
            DatabaseOperationLock.Guard guard =
                DatabaseOperationLock.acquireDatabaseWrite()
        ) {

            result = task.execute();

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                "Database operation interrupted", e
            );

        } catch (TimeoutException e) {

            throw new IllegalStateException(
                "Database lock timeout", e
            );

        } catch (Exception e) {

            throw new IllegalStateException(
                "Database operation failed", e
            );
        }

        if (backupCondition != null &&
                backupCondition.shouldBackup(result)) {
            requestAutomaticBackup();
        }

        return result;
    }

    // =====================================================
    // AUTOMATIC BACKUP
    // =====================================================

    private void requestAutomaticBackup() {

        try {

            BackupQueueDatabase queue =
                BackupQueueDatabase.getInstance(appContext);

            queue.enqueueRequest("DATABASE_CHANGE");

            AutomaticBackupWorkScheduler.schedule(appContext);

            Log.i(
                BACKUP_TAG,
                "Automatic backup request queued."
            );

        } catch (Exception e) {

            Log.e(
                BACKUP_TAG,
                "Could not enqueue automatic backup.",
                e
            );
        }
    }

    // =====================================================
    // DATA CLASSES
    // =====================================================

    public static class SaleItem {
        public String sku;
        public int quantity;

        public SaleItem(String sku, int quantity) {
            this.sku = sku;
            this.quantity = quantity;
        }
    }

    public static class SaleResult {
        public boolean success;
        public String message;
        public String billNumber;
        public double total;

        public SaleResult(
                boolean success,
                String message,
                String billNumber,
                double total
        ) {
            this.success = success;
            this.message = message;
            this.billNumber = billNumber;
            this.total = total;
        }
    }

    public static class PurchaseItem {
        public String sku;
        public int quantity;
        public double purchasePrice;

        public PurchaseItem(
                String sku,
                int quantity,
                double purchasePrice
        ) {
            this.sku = sku;
            this.quantity = quantity;
            this.purchasePrice = purchasePrice;
        }
    }

    public static class PurchaseResult {
        public boolean success;
        public String message;
        public String purchaseNumber;
        public double total;
        public double due;

        public PurchaseResult(
                boolean success,
                String message,
                String purchaseNumber,
                double total,
                double due
        ) {
            this.success = success;
            this.message = message;
            this.purchaseNumber = purchaseNumber;
            this.total = total;
            this.due = due;
        }
    }

    public static class DashboardStats {
        public double todaySales;
        public double todayProfit;
        public int totalProducts;
        public int lowStockProducts;
    }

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

    // =====================================================
    // DATABASE CREATION
    // =====================================================

    @Override
    public void onCreate(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE products (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "sku TEXT UNIQUE," +
            "name TEXT NOT NULL," +
            "purchase_price REAL DEFAULT 0," +
            "sale_price REAL DEFAULT 0," +
            "quantity INTEGER DEFAULT 0," +
            "min_stock INTEGER DEFAULT 0," +
            "pack_size TEXT DEFAULT ''," +
            "profit_margin REAL DEFAULT 0," +
            "retail_price REAL DEFAULT 0," +
            "sales_tax REAL DEFAULT 0," +
            "additional_tax REAL DEFAULT 0," +
            "advance_tax REAL DEFAULT 0," +
            "apply_advance_tax INTEGER DEFAULT 0," +
            "tax_per_unit REAL DEFAULT 0," +
            "tax_mode TEXT DEFAULT 'EXCLUSIVE'," +
            "category TEXT DEFAULT ''," +
            "brand TEXT DEFAULT ''," +
            "item_type TEXT DEFAULT 'STANDARD'," +
            "barcode TEXT DEFAULT ''," +
            "barcode_type TEXT DEFAULT 'CODE128'" +
            ")"
        );

        createCounter(db, 1);
        createSalesTables(db);
        createPurchaseTables(db);
        createCustomerTables(db);
    }

    private String getCurrentDate() {
        return new SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss",
            Locale.US
        ).format(new Date());
    }

    // =====================================================
    // PRODUCT COUNTER
    // =====================================================

    private void createCounter(
            SQLiteDatabase db,
            int nextNumber
    ) {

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

    // =====================================================
    // SALES TABLES
    // =====================================================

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
            "bill_counter",
            null,
            values,
            SQLiteDatabase.CONFLICT_IGNORE
        );
    }

    // =====================================================
    // PURCHASE TABLES
    // =====================================================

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
            "purchase_counter",
            null,
            values,
            SQLiteDatabase.CONFLICT_IGNORE
        );
    }

    // =====================================================
    // CUSTOMER TABLES
    // =====================================================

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

    // =====================================================
    // DATABASE UPGRADE
    // =====================================================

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

                    if (code != null &&
                            code.startsWith("PRD-")) {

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
                "ALTER TABLE sales ADD COLUMN payment_status " +
                "TEXT DEFAULT 'LEGACY'"
            );

            createCustomerTables(db);
        }

        if (oldVersion < 6) {

            addColumnIfMissing(
                db, "pack_size", "TEXT DEFAULT ''"
            );

            addColumnIfMissing(
                db, "profit_margin", "REAL DEFAULT 0"
            );

            addColumnIfMissing(
                db, "retail_price", "REAL DEFAULT 0"
            );

            addColumnIfMissing(
                db, "sales_tax", "REAL DEFAULT 0"
            );

            addColumnIfMissing(
                db, "additional_tax", "REAL DEFAULT 0"
            );

            addColumnIfMissing(
                db, "advance_tax", "REAL DEFAULT 0"
            );

            addColumnIfMissing(
                db, "apply_advance_tax", "INTEGER DEFAULT 0"
            );

            addColumnIfMissing(
                db, "tax_per_unit", "REAL DEFAULT 0"
            );

            addColumnIfMissing(
                db, "tax_mode", "TEXT DEFAULT 'EXCLUSIVE'"
            );

            addColumnIfMissing(
                db, "category", "TEXT DEFAULT ''"
            );

            addColumnIfMissing(
                db, "brand", "TEXT DEFAULT ''"
            );

            addColumnIfMissing(
                db, "item_type", "TEXT DEFAULT 'STANDARD'"
            );

            addColumnIfMissing(
                db, "barcode", "TEXT DEFAULT ''"
            );

            addColumnIfMissing(
                db, "barcode_type", "TEXT DEFAULT 'CODE128'"
            );

            db.execSQL(
                "UPDATE products SET retail_price=sale_price " +
                "WHERE retail_price IS NULL OR retail_price=0"
            );
        }
    }

    private void addColumnIfMissing(
            SQLiteDatabase db,
            String columnName,
            String columnDefinition
    ) {

        boolean exists = false;

        Cursor cursor = db.rawQuery(
            "PRAGMA table_info(products)",
            null
        );

        try {

            int nameIndex = cursor.getColumnIndex("name");

            while (cursor.moveToNext()) {

                if (columnName.equalsIgnoreCase(
                    cursor.getString(nameIndex)
                )) {
                    exists = true;
                    break;
                }
            }

        } finally {
            cursor.close();
        }

        if (!exists) {

            db.execSQL(
                "ALTER TABLE products ADD COLUMN " +
                columnName + " " + columnDefinition
            );
        }
    }

    // =====================================================
    // PRODUCT CODE
    // =====================================================

    public String getNextProductCode() {

        Cursor cursor = getReadableDatabase().rawQuery(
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

        return null;
    }

    // =====================================================
    // ADD PRODUCT AUTOMATICALLY
    // =====================================================

    public String addProductAuto(
            String name,
            double purchasePrice,
            double salePrice,
            int quantity,
            int minStock
    ) {

        return executeWrite(() -> {

            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();

            try {

                int number = 1;

                Cursor cursor = db.rawQuery(
                    "SELECT next_number FROM " +
                    "product_code_counter WHERE id=1",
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
                values.put("retail_price", salePrice);
                values.put("quantity", quantity);
                values.put("min_stock", minStock);

                long result = db.insert("products", null, values);

                if (result == -1) {
                    return null;
                }

                ContentValues counter = new ContentValues();
                counter.put("next_number", number + 1);

                if (db.update(
                    "product_code_counter",
                    counter,
                    "id=1",
                    null
                ) != 1) {
                    return null;
                }

                db.setTransactionSuccessful();
                return code;

            } finally {
                db.endTransaction();
            }

        }, code -> code != null);
    }

    // =====================================================
    // ADD PRODUCT MANUALLY
    // =====================================================

    public long addProduct(
            String sku,
            String name,
            double purchasePrice,
            double salePrice,
            int quantity,
            int minStock
    ) {

        return executeWrite(() -> {

            ContentValues values = new ContentValues();
            values.put("sku", sku);
            values.put("name", name);
            values.put("purchase_price", purchasePrice);
            values.put("sale_price", salePrice);
            values.put("retail_price", salePrice);
            values.put("quantity", quantity);
            values.put("min_stock", minStock);

            return getWritableDatabase().insert(
                "products", null, values
            );

        }, result -> result != -1);
    }

    // =====================================================
    // PRODUCT READ METHODS
    // =====================================================

    public Cursor getAllProducts() {

        return getReadableDatabase().query(
            "products", null, null, null, null, null, "id DESC"
        );
    }

    public Cursor searchProducts(String keyword) {

        return getReadableDatabase().query(
            "products",
            null,
            "sku LIKE ? OR name LIKE ? OR barcode LIKE ?",
            new String[]{
                "%" + keyword + "%",
                "%" + keyword + "%",
                "%" + keyword + "%"
            },
            null,
            null,
            "id DESC"
        );
    }

    public Cursor getProductById(int id) {

        return getReadableDatabase().query(
            "products",
            null,
            "id=?",
            new String[]{String.valueOf(id)},
            null,
            null,
            null
        );
    }

    public Cursor getProductByBarcode(String barcode) {

        return getReadableDatabase().query(
            "products",
            null,
            "barcode=?",
            new String[]{barcode},
            null,
            null,
            null
        );
    }

    // =====================================================
    // UPDATE AND DELETE PRODUCT
    // =====================================================

    public int updateProduct(
            int id,
            String name,
            double purchasePrice,
            double salePrice,
            int quantity,
            int minStock
    ) {

        return executeWrite(() -> {

            ContentValues values = new ContentValues();
            values.put("name", name);
            values.put("purchase_price", purchasePrice);
            values.put("sale_price", salePrice);
            values.put("retail_price", salePrice);
            values.put("quantity", quantity);
            values.put("min_stock", minStock);

            return getWritableDatabase().update(
                "products",
                values,
                "id=?",
                new String[]{String.valueOf(id)}
            );

        }, result -> result > 0);
    }

    public int updateQuantity(int id, int quantity) {

        return executeWrite(() -> {

            ContentValues values = new ContentValues();
            values.put("quantity", quantity);

            return getWritableDatabase().update(
                "products",
                values,
                "id=?",
                new String[]{String.valueOf(id)}
            );

        }, result -> result > 0);
    }

    public int deleteProduct(int id) {

        return executeWrite(() -> {

            return getWritableDatabase().delete(
                "products",
                "id=?",
                new String[]{String.valueOf(id)}
            );

        }, result -> result > 0);
    }

    // =====================================================
    // END OF PART 1
    // PART 2 WILL CONTINUE INSIDE THIS CLASS
    // =====================================================
