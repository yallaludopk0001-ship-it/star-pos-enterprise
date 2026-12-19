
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

    private static final String TAG = "STAR_POS_DATABASE";

    private static final String DB_NAME = "star_pos.db";
    private static final int DB_VERSION = 6;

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

        // These methods will be supplied in Part 2 and Part 3.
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
            "CREATE INDEX IF NOT EXISTS idx_products_name " +
            "ON products(name)"
        );

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_products_barcode " +
            "ON products(barcode)"
        );

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_products_sku " +
            "ON products(sku)"
        );
    }

    private void createProductCodeCounter(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS product_code_counter (" +
            "id INTEGER PRIMARY KEY CHECK(id = 1)," +
            "next_number INTEGER NOT NULL DEFAULT 1" +
            ")"
        );

        db.execSQL(
            "INSERT OR IGNORE INTO product_code_counter(id, next_number) " +
            "VALUES(1, 1)"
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

        Log.i(TAG, "Database upgrade: " +
            oldVersion + " -> " + newVersion);

        // Existing upgrade stages are preserved.
        if (oldVersion < 2) {
            createProductCodeCounter(db);
            updateProductCounterFromExistingProducts(db);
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
            addProductColumnIfMissing(
                db, "pack_size", "REAL DEFAULT 1"
            );
            addProductColumnIfMissing(
                db, "profit_margin", "REAL DEFAULT 0"
            );
            addProductColumnIfMissing(
                db, "retail_price", "REAL DEFAULT 0"
            );
            addProductColumnIfMissing(
                db, "sales_tax", "REAL DEFAULT 0"
            );
            addProductColumnIfMissing(
                db, "additional_tax", "REAL DEFAULT 0"
            );
            addProductColumnIfMissing(
                db, "advance_tax", "REAL DEFAULT 0"
            );
            addProductColumnIfMissing(
                db, "apply_advance_tax", "INTEGER DEFAULT 0"
            );
            addProductColumnIfMissing(
                db, "tax_per_unit", "REAL DEFAULT 0"
            );
            addProductColumnIfMissing(
                db, "tax_mode", "TEXT DEFAULT 'EXCLUDED'"
            );
            addProductColumnIfMissing(
                db, "category", "TEXT"
            );
            addProductColumnIfMissing(
                db, "brand", "TEXT"
            );
            addProductColumnIfMissing(
                db, "item_type", "TEXT DEFAULT 'STANDARD'"
            );
            addProductColumnIfMissing(
                db, "barcode", "TEXT"
            );
            addProductColumnIfMissing(
                db, "barcode_type", "TEXT DEFAULT 'CODE128'"
            );
        }
    }

    private void addProductColumnIfMissing(
        SQLiteDatabase db,
        String column,
        String definition
    ) {

        if (!hasColumn(db, "products", column)) {
            db.execSQL(
                "ALTER TABLE products ADD COLUMN " +
                column + " " + definition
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
            cursor = db.rawQuery(
                "PRAGMA table_info(" + table + ")",
                null
            );

            while (cursor.moveToNext()) {
                String existing =
                    cursor.getString(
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

    private void updateProductCounterFromExistingProducts(
        SQLiteDatabase db
    ) {

        Cursor cursor = null;

        try {
            cursor = db.rawQuery(
                "SELECT sku FROM products " +
                "WHERE sku LIKE 'PRD-%'",
                null
            );

            int maximum = 0;

            while (cursor.moveToNext()) {
                String sku = cursor.getString(0);

                try {
                    int number = Integer.parseInt(
                        sku.substring(4)
                    );

                    if (number > maximum) {
                        maximum = number;
                    }

                } catch (Exception ignored) {
                    // Ignore old or manually entered product codes.
                }
            }

            ContentValues values = new ContentValues();
            values.put("next_number", maximum + 1);

            db.insertWithOnConflict(
                "product_code_counter",
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE
            );

        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    // =====================================================
    // COMMON DATABASE HELPERS
    // =====================================================

    private String getCurrentDate() {

        return new SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss",
            Locale.getDefault()
        ).format(new Date());
    }

    private void requestAutomaticBackup() {

        try {
            AutomaticBackupWorkScheduler.schedule(appContext);

        } catch (Exception e) {
            Log.e(TAG, "Automatic backup scheduling failed", e);
        }
    }

    private synchronized long executeInsert(
        String table,
        ContentValues values
    ) {

        SQLiteDatabase db = getWritableDatabase();

        db.beginTransaction();

        try {
            long result = db.insertOrThrow(
                table,
                null,
                values
            );

            db.setTransactionSuccessful();

            return result;

        } finally {
            db.endTransaction();
        }
    }

    // =====================================================
    // PRODUCT DATA MODEL
    // =====================================================

    public static class Product {

        public int id;
        public String sku;
        public String name;

        public double purchasePrice;
        public double salePrice;
        public double quantity;
        public double minStock;

        public double packSize;
        public double profitMargin;
        public double retailPrice;

        public double salesTax;
        public double additionalTax;
        public double advanceTax;

        public boolean applyAdvanceTax;

        public double taxPerUnit;
        public String taxMode;

        public String category;
        public String brand;
        public String itemType;

        public String barcode;
        public String barcodeType;
    }

    // =====================================================
    // SALES DATA MODELS
    // =====================================================

    public static class SaleItem {

        public int productId;
        public String sku;
        public String name;

        public int quantity;

        public double purchasePrice;
        public double salePrice;
        public double lineTotal;
        public double profit;

        // Backward-compatible constructor.
        public SaleItem(String sku, int quantity) {
            this.sku = sku;
            this.quantity = quantity;
        }

        public SaleItem(
            int productId,
            String sku,
            String name,
            int quantity,
            double purchasePrice,
            double salePrice
        ) {
            this.productId = productId;
            this.sku = sku;
            this.name = name;
            this.quantity = quantity;
            this.purchasePrice = purchasePrice;
            this.salePrice = salePrice;
        }
    }

    public static class SaleResult {

        public boolean success;
        public String invoiceNumber;
        public double total;
        public double paid;
        public double due;
        public double profit;
        public String message;
    }

    // =====================================================
    // PURCHASE DATA MODELS
    // =====================================================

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
        public String purchaseNumber;
        public double total;
        public double paid;
        public double due;
        public String message;
    }

    // =====================================================
    // REPORT DATA MODELS
    // =====================================================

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
        public double totalPaid;
        public double totalDue;
        public double supplierOutstanding;
        public double customerOutstanding;
    }

    // =====================================================
    // INTERNAL PRODUCT MODELS
    // =====================================================

    private static class PreparedItem {
        int productId;
        String sku;
        String name;
        int quantity;
        double purchasePrice;
        double salePrice;
        double lineTotal;
        double profit;
    }

    private static class PreparedPurchaseItem {
        int productId;
        String sku;
        String name;
        int quantity;
        double purchasePrice;
    }

    // =====================================================
    // PRODUCT CODE GENERATION
    // =====================================================

    public synchronized String getNextProductCode() {

        SQLiteDatabase db = getWritableDatabase();

        db.beginTransaction();

        try {
            int nextNumber = 1;

            Cursor cursor = db.rawQuery(
                "SELECT next_number " +
                "FROM product_code_counter WHERE id = 1",
                null
            );

            try {
                if (cursor.moveToFirst()) {
                    nextNumber = cursor.getInt(0);
                }
            } finally {
                cursor.close();
            }

            ContentValues values = new ContentValues();
            values.put("next_number", nextNumber + 1);

            db.update(
                "product_code_counter",
                values,
                "id = 1",
                null
            );

            db.setTransactionSuccessful();

            return String.format(
                Locale.US,
                "PRD-%04d",
                nextNumber
            );

        } finally {
            db.endTransaction();
        }
    }

    // =====================================================
    // ADD PRODUCT WITH AUTOMATIC CODE
    // =====================================================

    public synchronized long addProductAuto(
        String name,
        double purchasePrice,
        double salePrice,
        double quantity,
        double minStock
    ) {

        if (!isValidProduct(name, purchasePrice, salePrice,
                quantity, minStock)) {
            return -1;
        }

        SQLiteDatabase db = getWritableDatabase();

        long productId = -1;

        db.beginTransaction();

        try {
            String sku = getNextProductCodeInsideTransaction(db);

            ContentValues values = new ContentValues();

            values.put("sku", sku);
            values.put("name", name.trim());
            values.put("purchase_price", purchasePrice);
            values.put("sale_price", salePrice);
            values.put("quantity", quantity);
            values.put("min_stock", minStock);

            values.put("pack_size", 1);
            values.put("retail_price", salePrice);
            values.put("tax_mode", "EXCLUDED");
            values.put("item_type", "STANDARD");
            values.put("barcode_type", "CODE128");

            productId = db.insertOrThrow(
                "products",
                null,
                values
            );

            db.setTransactionSuccessful();

        } catch (Exception e) {
            Log.e(TAG, "Add product failed", e);
            productId = -1;

        } finally {
            db.endTransaction();
        }

        if (productId > 0) {
            requestAutomaticBackup();
        }

        return productId;
    }

    private String getNextProductCodeInsideTransaction(
        SQLiteDatabase db
    ) {

        int nextNumber = 1;

        Cursor cursor = db.rawQuery(
            "SELECT next_number " +
            "FROM product_code_counter WHERE id = 1",
            null
        );

        try {
            if (cursor.moveToFirst()) {
                nextNumber = cursor.getInt(0);
            }
        } finally {
            cursor.close();
        }

        ContentValues values = new ContentValues();
        values.put("next_number", nextNumber + 1);

        db.update(
            "product_code_counter",
            values,
            "id = 1",
            null
        );

        return String.format(
            Locale.US,
            "PRD-%04d",
            nextNumber
        );
    }

    private boolean isValidProduct(
        String name,
        double purchasePrice,
        double salePrice,
        double quantity,
        double minStock
    ) {

        return name != null
            && !name.trim().isEmpty()
            && purchasePrice >= 0
            && salePrice >= 0
            && quantity >= 0
            && minStock >= 0
            && isFinite(purchasePrice)
            && isFinite(salePrice)
            && isFinite(quantity)
            && isFinite(minStock);
    }

    private boolean isFinite(double value) {
        return !Double.isNaN(value)
            && !Double.isInfinite(value);
    }

    // =====================================================
    // ADD PRODUCT WITH MANUAL CODE
    // =====================================================

    public synchronized long addProduct(
        String sku,
        String name,
        double purchasePrice,
        double salePrice,
        double quantity,
        double minStock
    ) {

        if (sku == null || sku.trim().isEmpty()
                || !isValidProduct(name, purchasePrice,
                salePrice, quantity, minStock)) {
            return -1;
        }

        ContentValues values = new ContentValues();

        values.put("sku", sku.trim());
        values.put("name", name.trim());
        values.put("purchase_price", purchasePrice);
        values.put("sale_price", salePrice);
        values.put("quantity", quantity);
        values.put("min_stock", minStock);

        values.put("pack_size", 1);
        values.put("retail_price", salePrice);
        values.put("tax_mode", "EXCLUDED");
        values.put("item_type", "STANDARD");
        values.put("barcode_type", "CODE128");

        long result;

        try {
            result = executeInsert("products", values);

        } catch (Exception e) {
            Log.e(TAG, "Manual product insertion failed", e);
            return -1;
        }

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    // =====================================================
    // GET ALL PRODUCTS
    // =====================================================

    public Cursor getAllProducts() {

        SQLiteDatabase db = getReadableDatabase();

        return db.rawQuery(
            "SELECT * FROM products ORDER BY name COLLATE NOCASE ASC",
            null
        );
    }

    // =====================================================
    // SEARCH PRODUCTS
    // =====================================================

    public Cursor searchProducts(String query) {

        SQLiteDatabase db = getReadableDatabase();

        String search = query == null ? "" : query.trim();

        return db.rawQuery(
            "SELECT * FROM products " +
            "WHERE sku LIKE ? " +
            "OR name LIKE ? " +
            "OR barcode LIKE ? " +
            "ORDER BY name COLLATE NOCASE ASC",
            new String[] {
                "%" + search + "%",
                "%" + search + "%",
                "%" + search + "%"
            }
        );
    }

    // =====================================================
    // GET PRODUCT BY ID
    // =====================================================

    public Cursor getProductById(int id) {

        SQLiteDatabase db = getReadableDatabase();

        return db.rawQuery(
            "SELECT * FROM products WHERE id = ? LIMIT 1",
            new String[] { String.valueOf(id) }
        );
    }

    // =====================================================
    // GET PRODUCT BY BARCODE
    // =====================================================

    public Cursor getProductByBarcode(String barcode) {

        SQLiteDatabase db = getReadableDatabase();

        return db.rawQuery(
            "SELECT * FROM products WHERE barcode = ? LIMIT 1",
            new String[] {
                barcode == null ? "" : barcode.trim()
            }
        );
    }

    // =====================================================
    // UPDATE BASIC PRODUCT
    // =====================================================

    public synchronized int updateProduct(
        int id,
        String name,
        double purchasePrice,
        double salePrice,
        double quantity,
        double minStock
    ) {

        if (id <= 0 || !isValidProduct(
                name, purchasePrice, salePrice,
                quantity, minStock)) {
            return 0;
        }

        ContentValues values = new ContentValues();

        values.put("name", name.trim());
        values.put("purchase_price", purchasePrice);
        values.put("sale_price", salePrice);
        values.put("quantity", quantity);
        values.put("min_stock", minStock);

        int result;

        try {
            SQLiteDatabase db = getWritableDatabase();

            result = db.update(
                "products",
                values,
                "id = ?",
                new String[] { String.valueOf(id) }
            );

        } catch (Exception e) {
            Log.e(TAG, "Product update failed", e);
            return 0;
        }

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    // =====================================================
    // UPDATE STOCK QUANTITY
    // =====================================================

    public synchronized int updateQuantity(
        int productId,
        double newQuantity
    ) {

        if (productId <= 0 || newQuantity < 0
                || !isFinite(newQuantity)) {
            return 0;
        }

        ContentValues values = new ContentValues();
        values.put("quantity", newQuantity);

        int result;

        try {
            result = getWritableDatabase().update(
                "products",
                values,
                "id = ?",
                new String[] {
                    String.valueOf(productId)
                }
            );

        } catch (Exception e) {
            Log.e(TAG, "Stock update failed", e);
            return 0;
        }

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    // =====================================================
    // DELETE PRODUCT
    // =====================================================

    public synchronized int deleteProduct(int id) {

        if (id <= 0) {
            return 0;
        }

        int result;

        try {
            SQLiteDatabase db = getWritableDatabase();

            result = db.delete(
                "products",
                "id = ?",
                new String[] { String.valueOf(id) }
            );

        } catch (Exception e) {
            Log.e(TAG, "Product deletion failed", e);
            return 0;
        }

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    // Part 2 continues below this line.

    // =====================================================
    // SUPPLIER TABLE
    // =====================================================

    private void createSupplierTable(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS suppliers (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "supplier_code TEXT UNIQUE," +
            "name TEXT NOT NULL," +
            "phone TEXT," +
            "address TEXT," +
            "opening_balance REAL DEFAULT 0," +
            "current_balance REAL DEFAULT 0," +
            "created_at TEXT" +
            ")"
        );
    }

    // =====================================================
    // PURCHASE TABLES
    // =====================================================

    private void createPurchaseTables(SQLiteDatabase db) {

        createSupplierTable(db);

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS purchases (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "purchase_no TEXT UNIQUE," +
            "supplier_id INTEGER," +
            "supplier_name TEXT," +
            "total REAL DEFAULT 0," +
            "paid_amount REAL DEFAULT 0," +
            "due_amount REAL DEFAULT 0," +
            "created_at TEXT," +
            "FOREIGN KEY(supplier_id) REFERENCES suppliers(id)" +
            ")"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS purchase_items (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "purchase_id INTEGER," +
            "product_id INTEGER," +
            "sku TEXT," +
            "name TEXT," +
            "quantity REAL DEFAULT 0," +
            "purchase_price REAL DEFAULT 0," +
            "line_total REAL DEFAULT 0," +
            "FOREIGN KEY(purchase_id) REFERENCES purchases(id)" +
            ")"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS purchase_counter (" +
            "id INTEGER PRIMARY KEY CHECK(id = 1)," +
            "next_number INTEGER NOT NULL DEFAULT 1" +
            ")"
        );

        db.execSQL(
            "INSERT OR IGNORE INTO purchase_counter(id, next_number) " +
            "VALUES(1, 1)"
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
            "address TEXT," +
            "opening_balance REAL DEFAULT 0," +
            "current_balance REAL DEFAULT 0," +
            "created_at TEXT" +
            ")"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS customer_transactions (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "customer_id INTEGER," +
            "sale_id INTEGER," +
            "transaction_type TEXT," +
            "reference_no TEXT," +
            "debit REAL DEFAULT 0," +
            "credit REAL DEFAULT 0," +
            "balance_after REAL DEFAULT 0," +
            "notes TEXT," +
            "created_at TEXT," +
            "FOREIGN KEY(customer_id) REFERENCES customers(id)" +
            ")"
        );
    }

    // =====================================================
    // CUSTOMER DATABASE UPGRADE
    // =====================================================

    private void upgradeCustomerDatabase(SQLiteDatabase db) {

        createCustomerTables(db);

        if (hasColumn(db, "sales", "customer_id") == false) {
            db.execSQL(
                "ALTER TABLE sales ADD COLUMN customer_id INTEGER"
            );
        }

        if (!hasColumn(db, "sales", "paid_amount")) {
            db.execSQL(
                "ALTER TABLE sales ADD COLUMN paid_amount REAL DEFAULT 0"
            );
        }

        if (!hasColumn(db, "sales", "due_amount")) {
            db.execSQL(
                "ALTER TABLE sales ADD COLUMN due_amount REAL DEFAULT 0"
            );
        }

        if (!hasColumn(db, "sales", "payment_status")) {
            db.execSQL(
                "ALTER TABLE sales ADD COLUMN payment_status TEXT DEFAULT 'LEGACY'"
            );
        }
    }

    // =====================================================
    // SUPPLIER CODE
    // =====================================================

    private String generateSupplierCode(SQLiteDatabase db) {

        Cursor cursor = null;
        int number = 1;

        try {
            cursor = db.rawQuery(
                "SELECT IFNULL(MAX(id), 0) + 1 FROM suppliers",
                null
            );

            if (cursor.moveToFirst()) {
                number = cursor.getInt(0);
            }

        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }

        return String.format(
            Locale.US,
            "SUP-%04d",
            number
        );
    }

    // =====================================================
    // ADD SUPPLIER
    // =====================================================

    public synchronized long addSupplier(
        String name,
        String phone,
        String address,
        double openingBalance
    ) {

        if (name == null || name.trim().isEmpty()
                || !isFinite(openingBalance)) {
            return -1;
        }

        SQLiteDatabase db = getWritableDatabase();
        long id = -1;

        db.beginTransaction();

        try {
            String code = generateSupplierCode(db);

            ContentValues values = new ContentValues();

            values.put("supplier_code", code);
            values.put("name", name.trim());
            values.put("phone", phone);
            values.put("address", address);
            values.put("opening_balance", openingBalance);
            values.put("current_balance", openingBalance);
            values.put("created_at", getCurrentDate());

            id = db.insertOrThrow(
                "suppliers",
                null,
                values
            );

            db.setTransactionSuccessful();

        } catch (Exception e) {
            Log.e(TAG, "Supplier creation failed", e);
            id = -1;

        } finally {
            db.endTransaction();
        }

        if (id > 0) {
            requestAutomaticBackup();
        }

        return id;
    }

    // =====================================================
    // UPDATE SUPPLIER
    // =====================================================

    public synchronized int updateSupplier(
        int id,
        String name,
        String phone,
        String address
    ) {

        if (id <= 0 || name == null || name.trim().isEmpty()) {
            return 0;
        }

        ContentValues values = new ContentValues();

        values.put("name", name.trim());
        values.put("phone", phone);
        values.put("address", address);

        int result = getWritableDatabase().update(
            "suppliers",
            values,
            "id = ?",
            new String[] { String.valueOf(id) }
        );

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    // =====================================================
    // GET SUPPLIERS
    // =====================================================

    public Cursor getAllSuppliers() {

        return getReadableDatabase().rawQuery(
            "SELECT * FROM suppliers ORDER BY name COLLATE NOCASE",
            null
        );
    }

    public Cursor getSupplierById(int id) {

        return getReadableDatabase().rawQuery(
            "SELECT * FROM suppliers WHERE id = ? LIMIT 1",
            new String[] { String.valueOf(id) }
        );
    }

    public Cursor searchSuppliers(String query) {

        String search = query == null ? "" : query.trim();

        return getReadableDatabase().rawQuery(
            "SELECT * FROM suppliers " +
            "WHERE name LIKE ? OR phone LIKE ? OR supplier_code LIKE ? " +
            "ORDER BY name COLLATE NOCASE",
            new String[] {
                "%" + search + "%",
                "%" + search + "%",
                "%" + search + "%"
            }
        );
    }

    // =====================================================
    // DELETE SUPPLIER
    // =====================================================

    public synchronized int deleteSupplier(int id) {

        if (id <= 0) {
            return 0;
        }

        SQLiteDatabase db = getWritableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT COUNT(*) FROM purchases WHERE supplier_id = ?",
            new String[] { String.valueOf(id) }
        );

        try {
            if (cursor.moveToFirst() && cursor.getInt(0) > 0) {
                return 0;
            }
        } finally {
            cursor.close();
        }

        int result = db.delete(
            "suppliers",
            "id = ?",
            new String[] { String.valueOf(id) }
        );

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    // =====================================================
    // PURCHASE NUMBER
    // =====================================================

    private String getNextPurchaseNumber(SQLiteDatabase db) {

        int number = 1;

        Cursor cursor = db.rawQuery(
            "SELECT next_number FROM purchase_counter WHERE id = 1",
            null
        );

        try {
            if (cursor.moveToFirst()) {
                number = cursor.getInt(0);
            }
        } finally {
            cursor.close();
        }

        ContentValues values = new ContentValues();
        values.put("next_number", number + 1);

        db.update(
            "purchase_counter",
            values,
            "id = 1",
            null
        );

        return String.format(
            Locale.US,
            "PUR-%06d",
            number
        );
    }

    // =====================================================
    // SAVE PURCHASE
    // =====================================================

    public synchronized PurchaseResult savePurchase(
        int supplierId,
        List<PurchaseItem> items,
        double paidAmount
    ) {

        PurchaseResult result = new PurchaseResult();
        result.success = false;

        if (supplierId <= 0 || items == null || items.isEmpty()
                || !isFinite(paidAmount) || paidAmount < 0) {
            result.message = "Invalid purchase information";
            return result;
        }

        SQLiteDatabase db = getWritableDatabase();

        db.beginTransaction();

        try {
            Cursor supplierCursor = db.rawQuery(
                "SELECT name FROM suppliers WHERE id = ?",
                new String[] { String.valueOf(supplierId) }
            );

            String supplierName;

            try {
                if (!supplierCursor.moveToFirst()) {
                    result.message = "Supplier not found";
                    return result;
                }

                supplierName = supplierCursor.getString(0);

            } finally {
                supplierCursor.close();
            }

            List<PreparedPurchaseItem> prepared = new ArrayList<>();
            double total = 0;

            for (PurchaseItem item : items) {

                if (item == null || item.sku == null
                        || item.sku.trim().isEmpty()
                        || item.quantity <= 0
                        || item.purchasePrice < 0
                        || !isFinite(item.purchasePrice)) {
                    result.message = "Invalid purchase item";
                    return result;
                }

                Cursor productCursor = db.rawQuery(
                    "SELECT id, name FROM products WHERE sku = ? LIMIT 1",
                    new String[] { item.sku.trim() }
                );

                try {
                    if (!productCursor.moveToFirst()) {
                        result.message = "Product not found: " + item.sku;
                        return result;
                    }

                    PreparedPurchaseItem preparedItem =
                        new PreparedPurchaseItem();

                    preparedItem.productId = productCursor.getInt(0);
                    preparedItem.name = productCursor.getString(1);
                    preparedItem.sku = item.sku.trim();
                    preparedItem.quantity = item.quantity;
                    preparedItem.purchasePrice = item.purchasePrice;

                    prepared.add(preparedItem);

                } finally {
                    productCursor.close();
                }

                total += item.quantity * item.purchasePrice;
            }

            if (paidAmount > total) {
                result.message = "Paid amount cannot exceed purchase total";
                return result;
            }

            String purchaseNumber = getNextPurchaseNumber(db);
            double due = total - paidAmount;

            ContentValues purchaseValues = new ContentValues();

            purchaseValues.put("purchase_no", purchaseNumber);
            purchaseValues.put("supplier_id", supplierId);
            purchaseValues.put("supplier_name", supplierName);
            purchaseValues.put("total", total);
            purchaseValues.put("paid_amount", paidAmount);
            purchaseValues.put("due_amount", due);
            purchaseValues.put("created_at", getCurrentDate());

            long purchaseId = db.insertOrThrow(
                "purchases",
                null,
                purchaseValues
            );

            for (PreparedPurchaseItem item : prepared) {

                double lineTotal =
                    item.quantity * item.purchasePrice;

                ContentValues itemValues = new ContentValues();

                itemValues.put("purchase_id", purchaseId);
                itemValues.put("product_id", item.productId);
                itemValues.put("sku", item.sku);
                itemValues.put("name", item.name);
                itemValues.put("quantity", item.quantity);
                itemValues.put("purchase_price", item.purchasePrice);
                itemValues.put("line_total", lineTotal);

                db.insertOrThrow(
                    "purchase_items",
                    null,
                    itemValues
                );

                Cursor stockCursor = db.rawQuery(
                    "SELECT quantity, purchase_price " +
                    "FROM products WHERE id = ?",
                    new String[] {
                        String.valueOf(item.productId)
                    }
                );

                double oldQuantity;
                double oldPrice;

                try {
                    stockCursor.moveToFirst();
                    oldQuantity = stockCursor.getDouble(0);
                    oldPrice = stockCursor.getDouble(1);
                } finally {
                    stockCursor.close();
                }

                double newQuantity = oldQuantity + item.quantity;

                double averagePrice = newQuantity > 0
                    ? ((oldQuantity * oldPrice) +
                       (item.quantity * item.purchasePrice))
                       / newQuantity
                    : item.purchasePrice;

                ContentValues stockValues = new ContentValues();

                stockValues.put("quantity", newQuantity);
                stockValues.put("purchase_price", averagePrice);

                db.update(
                    "products",
                    stockValues,
                    "id = ?",
                    new String[] {
                        String.valueOf(item.productId)
                    }
                );
            }

            if (due > 0) {

                ContentValues supplierValues = new ContentValues();

                supplierValues.put(
                    "current_balance",
                    getSupplierBalanceInsideTransaction(db, supplierId) + due
                );

                db.update(
                    "suppliers",
                    supplierValues,
                    "id = ?",
                    new String[] { String.valueOf(supplierId) }
                );
            }

            result.success = true;
            result.purchaseNumber = purchaseNumber;
            result.total = total;
            result.paid = paidAmount;
            result.due = due;
            result.message = "Purchase saved";

            db.setTransactionSuccessful();

        } catch (Exception e) {

            Log.e(TAG, "Purchase save failed", e);
            result.success = false;
            result.message = "Purchase failed: " + e.getMessage();

        } finally {
            db.endTransaction();
        }

        if (result.success) {
            requestAutomaticBackup();
        }

        return result;
    }

    private double getSupplierBalanceInsideTransaction(
        SQLiteDatabase db,
        int supplierId
    ) {

        Cursor cursor = db.rawQuery(
            "SELECT current_balance FROM suppliers WHERE id = ?",
            new String[] { String.valueOf(supplierId) }
        );

        try {
            return cursor.moveToFirst()
                ? cursor.getDouble(0)
                : 0;
        } finally {
            cursor.close();
        }
    }

    // =====================================================
    // PURCHASE HISTORY
    // =====================================================

    public Cursor getPurchaseHistory() {

        return getReadableDatabase().rawQuery(
            "SELECT * FROM purchases ORDER BY id DESC",
            null
        );
    }

    public Cursor getPurchaseItems(int purchaseId) {

        return getReadableDatabase().rawQuery(
            "SELECT * FROM purchase_items WHERE purchase_id = ?",
            new String[] { String.valueOf(purchaseId) }
        );
    }

    public Cursor getSupplierPurchases(int supplierId) {

        return getReadableDatabase().rawQuery(
            "SELECT * FROM purchases WHERE supplier_id = ? ORDER BY id DESC",
            new String[] { String.valueOf(supplierId) }
        );
    }

    // =====================================================
    // CUSTOMER CODE
    // =====================================================

    private String generateCustomerCode(SQLiteDatabase db) {

        Cursor cursor = db.rawQuery(
            "SELECT IFNULL(MAX(id), 0) + 1 FROM customers",
            null
        );

        int number = 1;

        try {
            if (cursor.moveToFirst()) {
                number = cursor.getInt(0);
            }
        } finally {
            cursor.close();
        }

        return String.format(
            Locale.US,
            "CUS-%04d",
            number
        );
    }

    // =====================================================
    // ADD CUSTOMER
    // =====================================================

    public synchronized long addCustomer(
        String name,
        String phone,
        String address,
        double openingBalance
    ) {

        if (name == null || name.trim().isEmpty()
                || !isFinite(openingBalance)) {
            return -1;
        }

        SQLiteDatabase db = getWritableDatabase();
        long customerId = -1;

        db.beginTransaction();

        try {
            String code = generateCustomerCode(db);

            ContentValues values = new ContentValues();

            values.put("customer_code", code);
            values.put("name", name.trim());
            values.put("phone", phone);
            values.put("address", address);
            values.put("opening_balance", openingBalance);
            values.put("current_balance", openingBalance);
            values.put("created_at", getCurrentDate());

            customerId = db.insertOrThrow(
                "customers",
                null,
                values
            );

            if (openingBalance != 0) {

                ContentValues transaction = new ContentValues();

                transaction.put("customer_id", customerId);
                transaction.put("transaction_type", "OPENING");
                transaction.put("reference_no", code);
                transaction.put("debit",
                    Math.max(openingBalance, 0));
                transaction.put("credit",
                    Math.max(-openingBalance, 0));
                transaction.put("balance_after", openingBalance);
                transaction.put("notes", "Opening balance");
                transaction.put("created_at", getCurrentDate());

                db.insertOrThrow(
                    "customer_transactions",
                    null,
                    transaction
                );
            }

            db.setTransactionSuccessful();

        } catch (Exception e) {
            Log.e(TAG, "Customer creation failed", e);
            customerId = -1;

        } finally {
            db.endTransaction();
        }

        if (customerId > 0) {
            requestAutomaticBackup();
        }

        return customerId;
    }

    // =====================================================
    // UPDATE CUSTOMER
    // =====================================================

    public synchronized int updateCustomer(
        int id,
        String name,
        String phone,
        String address
    ) {

        if (id <= 0 || name == null || name.trim().isEmpty()) {
            return 0;
        }

        ContentValues values = new ContentValues();

        values.put("name", name.trim());
        values.put("phone", phone);
        values.put("address", address);

        int updated = getWritableDatabase().update(
            "customers",
            values,
            "id = ?",
            new String[] { String.valueOf(id) }
        );

        if (updated > 0) {
            requestAutomaticBackup();
        }

        return updated;
    }

    // =====================================================
    // GET CUSTOMERS
    // =====================================================

    public Cursor getAllCustomers() {

        return getReadableDatabase().rawQuery(
            "SELECT * FROM customers ORDER BY name COLLATE NOCASE",
            null
        );
    }

    public Cursor getCustomerById(int id) {

        return getReadableDatabase().rawQuery(
            "SELECT * FROM customers WHERE id = ? LIMIT 1",
            new String[] { String.valueOf(id) }
        );
    }

    public Cursor searchCustomers(String query) {

        String search = query == null ? "" : query.trim();

        return getReadableDatabase().rawQuery(
            "SELECT * FROM customers " +
            "WHERE name LIKE ? OR phone LIKE ? OR customer_code LIKE ? " +
            "ORDER BY name COLLATE NOCASE",
            new String[] {
                "%" + search + "%",
                "%" + search + "%",
                "%" + search + "%"
            }
        );
    }

    // =====================================================
    // CUSTOMER OUTSTANDING
    // =====================================================

    public double getCustomerOutstanding(int customerId) {

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT current_balance FROM customers WHERE id = ?",
            new String[] { String.valueOf(customerId) }
        );

        try {
            return cursor.moveToFirst()
                ? cursor.getDouble(0)
                : 0;
        } finally {
            cursor.close();
        }
    }

    // =====================================================
    // CUSTOMER LEDGER
    // =====================================================

    public Cursor getCustomerLedger(int customerId) {

        return getReadableDatabase().rawQuery(
            "SELECT * FROM customer_transactions " +
            "WHERE customer_id = ? ORDER BY id DESC",
            new String[] { String.valueOf(customerId) }
        );
    }

    // =====================================================
    // CUSTOMER PAYMENT
    // =====================================================

    public synchronized boolean saveCustomerPayment(
        int customerId,
        double amount,
        String notes
    ) {

        if (customerId <= 0 || amount <= 0 || !isFinite(amount)) {
            return false;
        }

        SQLiteDatabase db = getWritableDatabase();

        db.beginTransaction();

        boolean success = false;

        try {
            double balance = getCustomerOutstandingInsideTransaction(
                db, customerId
            );

            if (balance <= 0 || amount > balance) {
                return false;
            }

            double newBalance = balance - amount;

            ContentValues customerValues = new ContentValues();
            customerValues.put("current_balance", newBalance);

            db.update(
                "customers",
                customerValues,
                "id = ?",
                new String[] { String.valueOf(customerId) }
            );

            ContentValues transaction = new ContentValues();

            transaction.put("customer_id", customerId);
            transaction.put("transaction_type", "PAYMENT");
            transaction.put("reference_no", "PAY-" + System.currentTimeMillis());
            transaction.put("debit", 0);
            transaction.put("credit", amount);
            transaction.put("balance_after", newBalance);
            transaction.put("notes", notes);
            transaction.put("created_at", getCurrentDate());

            db.insertOrThrow(
                "customer_transactions",
                null,
                transaction
            );

            db.setTransactionSuccessful();
            success = true;

        } catch (Exception e) {

            Log.e(TAG, "Customer payment failed", e);
            success = false;

        } finally {
            db.endTransaction();
        }

        if (success) {
            requestAutomaticBackup();
        }

        return success;
    }

    private double getCustomerOutstandingInsideTransaction(
        SQLiteDatabase db,
        int customerId
    ) {

        Cursor cursor = db.rawQuery(
            "SELECT current_balance FROM customers WHERE id = ?",
            new String[] { String.valueOf(customerId) }
        );

        try {
            return cursor.moveToFirst()
                ? cursor.getDouble(0)
                : 0;
        } finally {
            cursor.close();
        }
    }

    // =====================================================
    // DELETE CUSTOMER
    // =====================================================

    public synchronized int deleteCustomer(int id) {

        if (id <= 0) {
            return 0;
        }

        SQLiteDatabase db = getWritableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT COUNT(*) FROM customer_transactions " +
            "WHERE customer_id = ?",
            new String[] { String.valueOf(id) }
        );

        try {
            if (cursor.moveToFirst() && cursor.getInt(0) > 0) {
                return 0;
            }
        } finally {
            cursor.close();
        }

        int result = db.delete(
            "customers",
            "id = ?",
            new String[] { String.valueOf(id) }
        );

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    // Part 3 continues below this line.

    // =====================================================
    // SALES TABLES
    // =====================================================

    private void createSalesTables(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS sales (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "bill_no TEXT UNIQUE," +
            "total REAL DEFAULT 0," +
            "created_at TEXT," +
            "customer_id INTEGER," +
            "paid_amount REAL DEFAULT 0," +
            "due_amount REAL DEFAULT 0," +
            "payment_status TEXT DEFAULT 'PAID'" +
            ")"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS sale_items (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "sale_id INTEGER," +
            "product_id INTEGER," +
            "sku TEXT," +
            "name TEXT," +
            "quantity REAL DEFAULT 0," +
            "sale_price REAL DEFAULT 0," +
            "purchase_price REAL DEFAULT 0," +
            "line_total REAL DEFAULT 0," +
            "profit REAL DEFAULT 0," +
            "FOREIGN KEY(sale_id) REFERENCES sales(id)" +
            ")"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS bill_counter (" +
            "id INTEGER PRIMARY KEY CHECK(id = 1)," +
            "next_number INTEGER NOT NULL DEFAULT 1" +
            ")"
        );

        db.execSQL(
            "INSERT OR IGNORE INTO bill_counter(id, next_number) " +
            "VALUES(1, 1)"
        );
    }

    // =====================================================
    // INVOICE NUMBER
    // =====================================================

    private String getNextInvoiceNumber(SQLiteDatabase db) {

        int number = 1;

        Cursor cursor = db.rawQuery(
            "SELECT next_number FROM bill_counter WHERE id = 1",
            null
        );

        try {
            if (cursor.moveToFirst()) {
                number = cursor.getInt(0);
            }
        } finally {
            cursor.close();
        }

        ContentValues values = new ContentValues();
        values.put("next_number", number + 1);

        db.update(
            "bill_counter",
            values,
            "id = 1",
            null
        );

        return String.format(
            Locale.US,
            "INV-%06d",
            number
        );
    }

    // =====================================================
    // SAVE SALE - BACKWARD COMPATIBLE METHODS
    // =====================================================

    public synchronized SaleResult saveSale(
        List<SaleItem> items,
        double paidAmount
    ) {
        return saveSale(items, 0, paidAmount);
    }

    public synchronized SaleResult saveSale(
        List<SaleItem> items,
        int customerId,
        double paidAmount
    ) {

        SaleResult result = new SaleResult();
        result.success = false;

        if (items == null || items.isEmpty()
                || paidAmount < 0 || !isFinite(paidAmount)) {
            result.message = "Invalid sale information";
            return result;
        }

        SQLiteDatabase db = getWritableDatabase();

        db.beginTransaction();

        try {

            // Check customer when one is selected.
            if (customerId > 0) {

                Cursor customerCursor = db.rawQuery(
                    "SELECT id FROM customers WHERE id = ?",
                    new String[] { String.valueOf(customerId) }
                );

                try {
                    if (!customerCursor.moveToFirst()) {
                        result.message = "Customer not found";
                        return result;
                    }
                } finally {
                    customerCursor.close();
                }
            }

            List<PreparedItem> prepared = new ArrayList<>();

            double total = 0;
            double totalProfit = 0;

            // Validate all products before changing stock.
            for (SaleItem item : items) {

                if (item == null || item.quantity <= 0) {
                    result.message = "Invalid sale quantity";
                    return result;
                }

                Cursor productCursor;

                if (item.productId > 0) {
                    productCursor = db.rawQuery(
                        "SELECT * FROM products WHERE id = ? LIMIT 1",
                        new String[] {
                            String.valueOf(item.productId)
                        }
                    );
                } else {
                    productCursor = db.rawQuery(
                        "SELECT * FROM products WHERE sku = ? LIMIT 1",
                        new String[] {
                            item.sku == null ? "" : item.sku.trim()
                        }
                    );
                }

                try {

                    if (!productCursor.moveToFirst()) {
                        result.message = "Product not found: " + item.sku;
                        return result;
                    }

                    int id = productCursor.getInt(
                        productCursor.getColumnIndexOrThrow("id")
                    );

                    String sku = productCursor.getString(
                        productCursor.getColumnIndexOrThrow("sku")
                    );

                    String name = productCursor.getString(
                        productCursor.getColumnIndexOrThrow("name")
                    );

                    double purchasePrice = productCursor.getDouble(
                        productCursor.getColumnIndexOrThrow("purchase_price")
                    );

                    double salePrice = productCursor.getDouble(
                        productCursor.getColumnIndexOrThrow("sale_price")
                    );

                    double stock = productCursor.getDouble(
                        productCursor.getColumnIndexOrThrow("quantity")
                    );

                    double salesTax = productCursor.getDouble(
                        productCursor.getColumnIndexOrThrow("sales_tax")
                    );

                    double additionalTax = productCursor.getDouble(
                        productCursor.getColumnIndexOrThrow("additional_tax")
                    );

                    double advanceTax = productCursor.getDouble(
                        productCursor.getColumnIndexOrThrow("advance_tax")
                    );

                    int applyAdvanceTax = productCursor.getInt(
                        productCursor.getColumnIndexOrThrow("apply_advance_tax")
                    );

                    double taxPerUnit = productCursor.getDouble(
                        productCursor.getColumnIndexOrThrow("tax_per_unit")
                    );

                    String taxMode = productCursor.getString(
                        productCursor.getColumnIndexOrThrow("tax_mode")
                    );

                    if (stock < item.quantity) {
                        result.message = "Insufficient stock: " + name;
                        return result;
                    }

                    if (!isFinite(salePrice)
                            || !isFinite(purchasePrice)
                            || salePrice < 0
                            || purchasePrice < 0) {
                        result.message = "Invalid product price: " + name;
                        return result;
                    }

                    double baseAmount = salePrice * item.quantity;

                    double taxAmount =
                        baseAmount * Math.max(0, salesTax) / 100.0;

                    taxAmount +=
                        baseAmount * Math.max(0, additionalTax) / 100.0;

                    if (applyAdvanceTax == 1) {
                        taxAmount +=
                            baseAmount * Math.max(0, advanceTax) / 100.0;
                    }

                    taxAmount +=
                        Math.max(0, taxPerUnit) * item.quantity;

                    boolean taxIncluded =
                        taxMode != null &&
                        taxMode.equalsIgnoreCase("INCLUDED");

                    double lineTotal = taxIncluded
                        ? baseAmount
                        : baseAmount + taxAmount;

                    double lineProfit =
                        (salePrice - purchasePrice) * item.quantity;

                    PreparedItem preparedItem = new PreparedItem();

                    preparedItem.productId = id;
                    preparedItem.sku = sku;
                    preparedItem.name = name;
                    preparedItem.quantity = item.quantity;
                    preparedItem.purchasePrice = purchasePrice;
                    preparedItem.salePrice = salePrice;
                    preparedItem.lineTotal = lineTotal;
                    preparedItem.profit = lineProfit;

                    prepared.add(preparedItem);

                    total += lineTotal;
                    totalProfit += lineProfit;

                } finally {
                    productCursor.close();
                }
            }

            if (paidAmount > total) {
                result.message = "Paid amount cannot exceed bill total";
                return result;
            }

            double due = total - paidAmount;

            String invoiceNumber = getNextInvoiceNumber(db);

            String paymentStatus;

            if (due <= 0.000001) {
                paymentStatus = "PAID";
            } else if (paidAmount > 0) {
                paymentStatus = "PARTIAL";
            } else {
                paymentStatus = "CREDIT";
            }

            ContentValues saleValues = new ContentValues();

            saleValues.put("bill_no", invoiceNumber);
            saleValues.put("total", total);
            saleValues.put("created_at", getCurrentDate());
            saleValues.put("customer_id",
                customerId > 0 ? customerId : null);
            saleValues.put("paid_amount", paidAmount);
            saleValues.put("due_amount", due);
            saleValues.put("payment_status", paymentStatus);

            long saleId = db.insertOrThrow(
                "sales",
                null,
                saleValues
            );

            // Save sale items and decrease stock.
            for (PreparedItem item : prepared) {

                ContentValues itemValues = new ContentValues();

                itemValues.put("sale_id", saleId);
                itemValues.put("product_id", item.productId);
                itemValues.put("sku", item.sku);
                itemValues.put("name", item.name);
                itemValues.put("quantity", item.quantity);
                itemValues.put("sale_price", item.salePrice);
                itemValues.put("purchase_price", item.purchasePrice);
                itemValues.put("line_total", item.lineTotal);
                itemValues.put("profit", item.profit);

                db.insertOrThrow(
                    "sale_items",
                    null,
                    itemValues
                );

                db.execSQL(
                    "UPDATE products SET quantity = quantity - ? " +
                    "WHERE id = ? AND quantity >= ?",
                    new Object[] {
                        item.quantity,
                        item.productId,
                        item.quantity
                    }
                );

                Cursor checkStock = db.rawQuery(
                    "SELECT quantity FROM products WHERE id = ?",
                    new String[] {
                        String.valueOf(item.productId)
                    }
                );

                try {
                    if (!checkStock.moveToFirst()
                            || checkStock.getDouble(0) < 0) {
                        throw new IllegalStateException(
                            "Stock update failed: " + item.name
                        );
                    }
                } finally {
                    checkStock.close();
                }
            }

            // Update customer balance and ledger for credit sales.
            if (customerId > 0 && due > 0.000001) {

                double oldBalance =
                    getCustomerOutstandingInsideTransaction(
                        db, customerId
                    );

                double newBalance = oldBalance + due;

                ContentValues customerValues = new ContentValues();
                customerValues.put("current_balance", newBalance);

                db.update(
                    "customers",
                    customerValues,
                    "id = ?",
                    new String[] {
                        String.valueOf(customerId)
                    }
                );

                ContentValues transaction = new ContentValues();

                transaction.put("customer_id", customerId);
                transaction.put("sale_id", saleId);
                transaction.put("transaction_type", "SALE_DUE");
                transaction.put("reference_no", invoiceNumber);
                transaction.put("debit", due);
                transaction.put("credit", 0);
                transaction.put("balance_after", newBalance);
                transaction.put("notes", "Sale on credit");
                transaction.put("created_at", getCurrentDate());

                db.insertOrThrow(
                    "customer_transactions",
                    null,
                    transaction
                );
            }

            result.success = true;
            result.invoiceNumber = invoiceNumber;
            result.total = total;
            result.paid = paidAmount;
            result.due = due;
            result.profit = totalProfit;
            result.message = "Sale saved successfully";

            db.setTransactionSuccessful();

        } catch (Exception e) {

            Log.e(TAG, "Sale save failed", e);

            result.success = false;
            result.message = "Sale failed: " + e.getMessage();

        } finally {
            db.endTransaction();
        }

        if (result.success) {
            requestAutomaticBackup();
        }

        return result;
    }

    // =====================================================
    // SALES HISTORY
    // =====================================================

    public Cursor getSalesHistory() {

        return getReadableDatabase().rawQuery(
            "SELECT * FROM sales ORDER BY id DESC",
            null
        );
    }

    public Cursor getSaleItems(int saleId) {

        return getReadableDatabase().rawQuery(
            "SELECT * FROM sale_items WHERE sale_id = ?",
            new String[] { String.valueOf(saleId) }
        );
    }

    public Cursor searchSales(String query) {

        String search = query == null ? "" : query.trim();

        return getReadableDatabase().rawQuery(
            "SELECT * FROM sales WHERE bill_no LIKE ? " +
            "ORDER BY id DESC",
            new String[] { "%" + search + "%" }
        );
    }

    public Cursor getSaleById(int saleId) {

        return getReadableDatabase().rawQuery(
            "SELECT * FROM sales WHERE id = ? LIMIT 1",
            new String[] { String.valueOf(saleId) }
        );
    }

    // =====================================================
    // DASHBOARD STATISTICS
    // =====================================================

    public DashboardStats getDashboardStats() {

        DashboardStats stats = new DashboardStats();

        SQLiteDatabase db = getReadableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT " +
            "IFNULL((SELECT SUM(total) FROM sales " +
            "WHERE date(created_at) = date('now','localtime')), 0)," +

            "IFNULL((SELECT SUM(si.profit) FROM sale_items si " +
            "INNER JOIN sales s ON s.id = si.sale_id " +
            "WHERE date(s.created_at) = date('now','localtime')), 0)," +

            "(SELECT COUNT(*) FROM products)," +

            "(SELECT COUNT(*) FROM products " +
            "WHERE quantity <= min_stock) ",
            null
        );

        try {
            if (cursor.moveToFirst()) {
                stats.todaySales = cursor.getDouble(0);
                stats.todayProfit = cursor.getDouble(1);
                stats.totalProducts = cursor.getInt(2);
                stats.lowStockProducts = cursor.getInt(3);
            }
        } finally {
            cursor.close();
        }

        return stats;
    }

    // =====================================================
    // REPORT STATISTICS
    // =====================================================

    public ReportStats getReportStats() {

        ReportStats stats = new ReportStats();

        SQLiteDatabase db = getReadableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT " +
            "IFNULL((SELECT SUM(total) FROM sales), 0)," +

            "IFNULL((SELECT SUM(profit) FROM sale_items), 0)," +

            "IFNULL((SELECT SUM(total) FROM purchases), 0)," +

            "IFNULL((SELECT SUM(paid_amount) FROM sales), 0)," +

            "IFNULL((SELECT SUM(due_amount) FROM sales), 0)," +

            "IFNULL((SELECT SUM(current_balance) FROM suppliers), 0)," +

            "IFNULL((SELECT SUM(current_balance) FROM customers), 0)",
            null
        );

        try {
            if (cursor.moveToFirst()) {
                stats.totalSales = cursor.getDouble(0);
                stats.totalProfit = cursor.getDouble(1);
                stats.totalPurchases = cursor.getDouble(2);
                stats.totalPaid = cursor.getDouble(3);
                stats.totalDue = cursor.getDouble(4);
                stats.supplierOutstanding = cursor.getDouble(5);
                stats.customerOutstanding = cursor.getDouble(6);
            }
        } finally {
            cursor.close();
        }

        return stats;
    }

    // =====================================================
    // OUTSTANDING BALANCES
    // =====================================================

    public double getSupplierOutstanding() {

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT IFNULL(SUM(current_balance), 0) FROM suppliers",
            null
        );

        try {
            return cursor.moveToFirst() ? cursor.getDouble(0) : 0;
        } finally {
            cursor.close();
        }
    }

    public double getTotalCustomerOutstanding() {

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT IFNULL(SUM(current_balance), 0) FROM customers",
            null
        );

        try {
            return cursor.moveToFirst() ? cursor.getDouble(0) : 0;
        } finally {
            cursor.close();
        }
    }

    // =====================================================
    // TOTAL SALES AND PROFIT
    // =====================================================

    public double getTotalSales() {

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT IFNULL(SUM(total), 0) FROM sales",
            null
        );

        try {
            return cursor.moveToFirst() ? cursor.getDouble(0) : 0;
        } finally {
            cursor.close();
        }
    }

    public double getTotalProfit() {

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT IFNULL(SUM(profit), 0) FROM sale_items",
            null
        );

        try {
            return cursor.moveToFirst() ? cursor.getDouble(0) : 0;
        } finally {
            cursor.close();
        }
    }

    public double getTotalPurchases() {

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT IFNULL(SUM(total), 0) FROM purchases",
            null
        );

        try {
            return cursor.moveToFirst() ? cursor.getDouble(0) : 0;
        } finally {
            cursor.close();
        }
    }

    // =====================================================
    // TOTAL PRODUCT COUNT
    // =====================================================

    public int getTotalProducts() {

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT COUNT(*) FROM products",
            null
        );

        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    public int getLowStockCount() {

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT COUNT(*) FROM products WHERE quantity <= min_stock",
            null
        );

        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    // =====================================================
    // DATABASE CLOSE
    // =====================================================

    @Override
    public synchronized void close() {
        super.close();
    }

}
