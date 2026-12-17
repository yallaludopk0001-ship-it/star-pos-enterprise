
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

    // =====================================================
    // WRITE OPERATION INTERFACES
    // =====================================================

    private interface WriteTask<T> {
        T execute();
    }

    private interface BackupCondition<T> {
        boolean shouldBackup(T result);
    }

    /**
     * Runs a database write operation while holding
     * the shared database lock.
     *
     * Automatic backup is requested only after:
     * 1. Database operation finishes.
     * 2. Transaction commits successfully.
     * 3. Shared lock is released.
     */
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
                "Database operation interrupted",
                e
            );
        }

        if (backupCondition != null &&
                backupCondition.shouldBackup(result)) {

            requestAutomaticBackup();
        }

        return result;
    }

    private void requestAutomaticBackup() {
        AutomaticBackupWorkScheduler.schedule(appContext);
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
                values.put("quantity", quantity);
                values.put("min_stock", minStock);

                long result = db.insert(
                    "products",
                    null,
                    values
                );

                if (result == -1) {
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
            values.put("quantity", quantity);
            values.put("min_stock", minStock);

            return getWritableDatabase().insert(
                "products",
                null,
                values
            );

        }, result -> result != -1);
    }

    // =====================================================
    // PRODUCT LIST
    // =====================================================

    public Cursor getAllProducts() {

        return getReadableDatabase().query(
            "products",
            null,
            null,
            null,
            null,
            null,
            "id DESC"
        );
    }

    public Cursor searchProducts(String keyword) {

        return getReadableDatabase().query(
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

    // =====================================================
    // UPDATE PRODUCT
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

    // =====================================================
    // ADD SUPPLIER
    // =====================================================

    public long addSupplier(
            String name,
            String phone,
            String whatsapp,
            String email,
            String address,
            String city,
            double openingBalance,
            String notes
    ) {

        if (name == null ||
                name.trim().isEmpty() ||
                openingBalance < 0) {
            return -1;
        }

        return executeWrite(() -> {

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

            return db.insert(
                "suppliers",
                null,
                values
            );

        }, result -> result != -1);
    }

    // =====================================================
    // UPDATE SUPPLIER
    // =====================================================

    public int updateSupplier(
            int id,
            String name,
            String phone,
            String whatsapp,
            String email,
            String address,
            String city,
            String notes
    ) {

        return executeWrite(() -> {

            ContentValues values = new ContentValues();

            values.put("name", name);
            values.put("phone", phone);
            values.put("whatsapp", whatsapp);
            values.put("email", email);
            values.put("address", address);
            values.put("city", city);
            values.put("notes", notes);

            return getWritableDatabase().update(
                "suppliers",
                values,
                "id=?",
                new String[]{String.valueOf(id)}
            );

        }, result -> result > 0);
    }

    public Cursor getAllSuppliers() {

        return getReadableDatabase().query(
            "suppliers",
            null,
            null,
            null,
            null,
            null,
            "id DESC"
        );
    }

    public Cursor getSupplierById(int id) {

        return getReadableDatabase().query(
            "suppliers",
            null,
            "id=?",
            new String[]{String.valueOf(id)},
            null,
            null,
            null
        );
    }

    public Cursor searchSuppliers(String keyword) {

        return getReadableDatabase().query(
            "suppliers",
            null,
            "name LIKE ? OR phone LIKE ? OR supplier_code LIKE ?",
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

    // =====================================================
    // DELETE SUPPLIER
    // =====================================================

    public int deleteSupplier(int id) {

        return executeWrite(() -> {

            SQLiteDatabase db = getWritableDatabase();

            Cursor cursor = db.rawQuery(
                "SELECT COUNT(*) FROM purchases WHERE supplier_id=?",
                new String[]{String.valueOf(id)}
            );

            try {

                if (cursor.moveToFirst() &&
                        cursor.getInt(0) > 0) {
                    return -1;
                }

            } finally {
                cursor.close();
            }

            return db.delete(
                "suppliers",
                "id=?",
                new String[]{String.valueOf(id)}
            );

        }, result -> result > 0);
    }

    // =====================================================
    // SAVE PURCHASE AND INCREASE STOCK
    // =====================================================

    public PurchaseResult savePurchase(
            int supplierId,
            List<PurchaseItem> items,
            double paidAmount
    ) {

        if (items == null ||
                items.isEmpty() ||
                supplierId <= 0 ||
                paidAmount < 0) {

            return new PurchaseResult(
                false,
                "Invalid purchase",
                null,
                0,
                0
            );
        }

        return executeWrite(() -> {

            SQLiteDatabase db = getWritableDatabase();

            db.beginTransaction();

            try {

                Cursor sc = db.query(
                    "suppliers",
                    new String[]{"name"},
                    "id=?",
                    new String[]{String.valueOf(supplierId)},
                    null,
                    null,
                    null
                );

                String supplierName;

                try {

                    if (!sc.moveToFirst()) {

                        return new PurchaseResult(
                            false,
                            "Supplier not found",
                            null,
                            0,
                            0
                        );
                    }

                    supplierName = sc.getString(0);

                } finally {
                    sc.close();
                }

                ArrayList<PreparedPurchaseItem> prepared =
                        new ArrayList<>();

                double total = 0;

                for (PurchaseItem item : items) {

                    if (item == null ||
                            item.sku == null ||
                            item.quantity <= 0 ||
                            item.purchasePrice < 0) {

                        return new PurchaseResult(
                            false,
                            "Invalid purchase item",
                            null,
                            0,
                            0
                        );
                    }

                    Cursor pc = db.query(
                        "products",
                        new String[]{"id", "sku", "name"},
                        "sku=?",
                        new String[]{item.sku},
                        null,
                        null,
                        null
                    );

                    try {

                        if (!pc.moveToFirst()) {

                            return new PurchaseResult(
                                false,
                                "Product not found: " + item.sku,
                                null,
                                0,
                                0
                            );
                        }

                        PreparedPurchaseItem p =
                                new PreparedPurchaseItem();

                        p.productId = pc.getInt(0);
                        p.sku = pc.getString(1);
                        p.name = pc.getString(2);
                        p.quantity = item.quantity;
                        p.purchasePrice = item.purchasePrice;

                        prepared.add(p);

                        total += item.quantity *
                                item.purchasePrice;

                    } finally {
                        pc.close();
                    }
                }

                if (paidAmount > total) {

                    return new PurchaseResult(
                        false,
                        "Payment exceeds total",
                        null,
                        total,
                        0
                    );
                }

                double due = total - paidAmount;

                int number = 1;

                Cursor cc = db.rawQuery(
                    "SELECT next_number FROM purchase_counter WHERE id=1",
                    null
                );

                try {

                    if (cc.moveToFirst()) {
                        number = cc.getInt(0);
                    }

                } finally {
                    cc.close();
                }

                String purchaseNo = String.format(
                    Locale.US,
                    "PUR-%06d",
                    number
                );

                ContentValues purchase = new ContentValues();

                purchase.put("purchase_no", purchaseNo);
                purchase.put("supplier_id", supplierId);
                purchase.put("supplier_name", supplierName);
                purchase.put("total", total);
                purchase.put("paid_amount", paidAmount);
                purchase.put("due_amount", due);
                purchase.put("created_at", getCurrentDate());

                long purchaseId = db.insert(
                    "purchases",
                    null,
                    purchase
                );

                if (purchaseId == -1) {

                    return new PurchaseResult(
                        false,
                        "Could not save purchase",
                        null,
                        0,
                        0
                    );
                }

                for (PreparedPurchaseItem p : prepared) {

                    Cursor stockCursor = db.query(
                        "products",
                        new String[]{"quantity", "purchase_price"},
                        "id=?",
                        new String[]{String.valueOf(p.productId)},
                        null,
                        null,
                        null
                    );

                    int oldQuantity;
                    double oldPrice;

                    try {

                        if (!stockCursor.moveToFirst()) {

                            return new PurchaseResult(
                                false,
                                "Product not found",
                                null,
                                0,
                                0
                            );
                        }

                        oldQuantity = stockCursor.getInt(0);
                        oldPrice = stockCursor.getDouble(1);

                    } finally {
                        stockCursor.close();
                    }

                    double averagePrice = oldQuantity <= 0
                            ? p.purchasePrice
                            : (
                                (oldQuantity * oldPrice) +
                                (p.quantity * p.purchasePrice)
                              ) /
                              (oldQuantity + p.quantity);

                    ContentValues line = new ContentValues();

                    line.put("purchase_id", purchaseId);
                    line.put("product_id", p.productId);
                    line.put("sku", p.sku);
                    line.put("name", p.name);
                    line.put("quantity", p.quantity);
                    line.put("purchase_price", p.purchasePrice);
                    line.put(
                        "line_total",
                        p.quantity * p.purchasePrice
                    );

                    if (db.insert(
                        "purchase_items",
                        null,
                        line
                    ) == -1) {

                        return new PurchaseResult(
                            false,
                            "Could not save purchase item",
                            null,
                            0,
                            0
                        );
                    }

                    ContentValues stock = new ContentValues();

                    stock.put(
                        "quantity",
                        oldQuantity + p.quantity
                    );

                    stock.put(
                        "purchase_price",
                        averagePrice
                    );

                    if (db.update(
                        "products",
                        stock,
                        "id=?",
                        new String[]{String.valueOf(p.productId)}
                    ) != 1) {

                        return new PurchaseResult(
                            false,
                            "Stock update failed",
                            null,
                            0,
                            0
                        );
                    }
                }

                db.execSQL(
                    "UPDATE suppliers SET current_balance = " +
                    "current_balance + ? WHERE id=?",
                    new Object[]{due, supplierId}
                );

                ContentValues next = new ContentValues();

                next.put("next_number", number + 1);

                if (db.update(
                    "purchase_counter",
                    next,
                    "id=1",
                    null
                ) != 1) {

                    return new PurchaseResult(
                        false,
                        "Counter update failed",
                        null,
                        0,
                        0
                    );
                }

                db.setTransactionSuccessful();

                return new PurchaseResult(
                    true,
                    "Purchase saved successfully",
                    purchaseNo,
                    total,
                    due
                );

            } finally {
                db.endTransaction();
            }

        }, result -> result != null && result.success);
    }

    // =====================================================
    // PURCHASE HISTORY
    // =====================================================

    public Cursor getPurchaseHistory() {

        return getReadableDatabase().query(
            "purchases",
            null,
            null,
            null,
            null,
            null,
            "id DESC"
        );
    }

    public Cursor getPurchaseItems(long purchaseId) {

        return getReadableDatabase().query(
            "purchase_items",
            null,
            "purchase_id=?",
            new String[]{String.valueOf(purchaseId)},
            null,
            null,
            "id ASC"
        );
    }

    public Cursor getSupplierPurchases(int supplierId) {

        return getReadableDatabase().query(
            "purchases",
            null,
            "supplier_id=?",
            new String[]{String.valueOf(supplierId)},
            null,
            null,
            "id DESC"
        );
    }

    // =====================================================
    // ADD CUSTOMER
    // =====================================================

    public long addCustomer(
            String name,
            String phone,
            String whatsapp,
            String email,
            String address,
            String city,
            double openingBalance,
            String notes
    ) {

        if (name == null ||
                name.trim().isEmpty() ||
                openingBalance < 0) {
            return -1;
        }

        return executeWrite(() -> {

            SQLiteDatabase db = getWritableDatabase();

            db.beginTransaction();

            try {

                String code =
                        "CUS-" + System.currentTimeMillis();

                ContentValues values = new ContentValues();

                values.put("customer_code", code);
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

                long id = db.insert(
                    "customers",
                    null,
                    values
                );

                if (id == -1) {
                    return -1L;
                }

                if (openingBalance > 0) {

                    ContentValues ledger = new ContentValues();

                    ledger.put("customer_id", id);
                    ledger.put("transaction_type", "OPENING");
                    ledger.put("reference_no", code);
                    ledger.put("debit", openingBalance);
                    ledger.put("credit", 0);
                    ledger.put("balance_after", openingBalance);
                    ledger.put("notes", "Opening balance");
                    ledger.put("created_at", getCurrentDate());

                    if (db.insert(
                        "customer_transactions",
                        null,
                        ledger
                    ) == -1) {
                        return -1L;
                    }
                }

                db.setTransactionSuccessful();

                return id;

            } finally {
                db.endTransaction();
            }

        }, result -> result != -1);
    }

    // =====================================================
    // UPDATE CUSTOMER
    // =====================================================

    public int updateCustomer(
            int id,
            String name,
            String phone,
            String whatsapp,
            String email,
            String address,
            String city,
            String notes
    ) {

        if (name == null || name.trim().isEmpty()) {
            return 0;
        }

        return executeWrite(() -> {

            ContentValues values = new ContentValues();

            values.put("name", name.trim());
            values.put("phone", phone);
            values.put("whatsapp", whatsapp);
            values.put("email", email);
            values.put("address", address);
            values.put("city", city);
            values.put("notes", notes);

            return getWritableDatabase().update(
                "customers",
                values,
                "id=?",
                new String[]{String.valueOf(id)}
            );

        }, result -> result > 0);
    }

    // =====================================================
    // CUSTOMER LIST
    // =====================================================

    public Cursor getAllCustomers() {

        return getReadableDatabase().query(
            "customers",
            null,
            null,
            null,
            null,
            null,
            "id DESC"
        );
    }

    public Cursor getCustomerById(int id) {

        return getReadableDatabase().query(
            "customers",
            null,
            "id=?",
            new String[]{String.valueOf(id)},
            null,
            null,
            null
        );
    }

    public Cursor searchCustomers(String keyword) {

        return getReadableDatabase().query(
            "customers",
            null,
            "name LIKE ? OR phone LIKE ? OR customer_code LIKE ?",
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

    // =====================================================
    // DELETE CUSTOMER
    // =====================================================

    public int deleteCustomer(int id) {

        return executeWrite(() -> {

            SQLiteDatabase db = getWritableDatabase();

            Cursor cursor = db.rawQuery(
                "SELECT " +
                "(SELECT COUNT(*) FROM customer_transactions " +
                "WHERE customer_id=?), " +
                "(SELECT COUNT(*) FROM sales WHERE customer_id=?)",
                new String[]{
                    String.valueOf(id),
                    String.valueOf(id)
                }
            );

            try {

                if (cursor.moveToFirst() &&
                        (cursor.getInt(0) > 0 ||
                         cursor.getInt(1) > 0)) {
                    return -1;
                }

            } finally {
                cursor.close();
            }

            return db.delete(
                "customers",
                "id=?",
                new String[]{String.valueOf(id)}
            );

        }, result -> result > 0);
    }

    // =====================================================
    // CUSTOMER OUTSTANDING
    // =====================================================

    public double getCustomerOutstanding(int customerId) {

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT current_balance FROM customers WHERE id=?",
            new String[]{String.valueOf(customerId)}
        );

        try {

            if (cursor.moveToFirst()) {
                return cursor.getDouble(0);
            }

        } finally {
            cursor.close();
        }

        return 0;
    }

    // =====================================================
    // CUSTOMER LEDGER
    // =====================================================

    public Cursor getCustomerLedger(int customerId) {

        return getReadableDatabase().query(
            "customer_transactions",
            null,
            "customer_id=?",
            new String[]{String.valueOf(customerId)},
            null,
            null,
            "id ASC"
        );
    }

    // =====================================================
    // SAVE CUSTOMER PAYMENT
    // =====================================================

    public boolean saveCustomerPayment(
            int customerId,
            double amount,
            String notes
    ) {

        if (customerId <= 0 || amount <= 0) {
            return false;
        }

        return executeWrite(() -> {

            SQLiteDatabase db = getWritableDatabase();

            db.beginTransaction();

            try {

                Cursor cursor = db.query(
                    "customers",
                    new String[]{"current_balance"},
                    "id=?",
                    new String[]{String.valueOf(customerId)},
                    null,
                    null,
                    null
                );

                double balance;

                try {

                    if (!cursor.moveToFirst()) {
                        return false;
                    }

                    balance = cursor.getDouble(0);

                } finally {
                    cursor.close();
                }

                if (amount > balance) {
                    return false;
                }

                double newBalance = balance - amount;

                ContentValues customer = new ContentValues();

                customer.put("current_balance", newBalance);

                if (db.update(
                    "customers",
                    customer,
                    "id=?",
                    new String[]{String.valueOf(customerId)}
                ) != 1) {
                    return false;
                }

                ContentValues ledger = new ContentValues();

                ledger.put("customer_id", customerId);
                ledger.put("transaction_type", "PAYMENT");
                ledger.put(
                    "reference_no",
                    "REC-" + System.currentTimeMillis()
                );
                ledger.put("debit", 0);
                ledger.put("credit", amount);
                ledger.put("balance_after", newBalance);
                ledger.put("notes", notes);
                ledger.put("created_at", getCurrentDate());

                if (db.insert(
                    "customer_transactions",
                    null,
                    ledger
                ) == -1) {
                    return false;
                }

                db.setTransactionSuccessful();

                return true;

            } finally {
                db.endTransaction();
            }

        }, result -> result);
    }

    // =====================================================
    // SAVE SALE
    // =====================================================

    public SaleResult saveSale(List<SaleItem> items) {

        return saveSale(items, 0, -1);
    }

    // =====================================================
    // CUSTOMER SALE
    // =====================================================

    public SaleResult saveSale(
            List<SaleItem> items,
            int customerId,
            double paidAmount
    ) {

        if (items == null || items.isEmpty()) {

            return new SaleResult(
                false,
                "Cart is empty",
                null,
                0
            );
        }

        return executeWrite(() -> {

            SQLiteDatabase db = getWritableDatabase();

            db.beginTransaction();

            try {

                ArrayList<PreparedItem> prepared =
                        new ArrayList<>();

                double total = 0;

                for (SaleItem item : items) {

                    if (item == null ||
                            item.sku == null ||
                            item.quantity <= 0) {

                        return new SaleResult(
                            false,
                            "Invalid product or quantity",
                            null,
                            0
                        );
                    }

                    Cursor cursor = db.query(
                        "products",
                        new String[]{
                            "id",
                            "sku",
                            "name",
                            "sale_price",
                            "purchase_price",
                            "quantity"
                        },
                        "sku=?",
                        new String[]{item.sku},
                        null,
                        null,
                        null
                    );

                    try {

                        if (!cursor.moveToFirst()) {

                            return new SaleResult(
                                false,
                                "Product not found: " + item.sku,
                                null,
                                0
                            );
                        }

                        PreparedItem p = new PreparedItem();

                        p.productId = cursor.getInt(0);
                        p.sku = cursor.getString(1);
                        p.name = cursor.getString(2);
                        p.salePrice = cursor.getDouble(3);
                        p.purchasePrice = cursor.getDouble(4);
                        p.quantity = item.quantity;

                        if (item.quantity > cursor.getInt(5)) {

                            return new SaleResult(
                                false,
                                "Insufficient stock: " + p.name,
                                null,
                                0
                            );
                        }

                        prepared.add(p);

                        total += p.salePrice * p.quantity;

                    } finally {
                        cursor.close();
                    }
                }

                if (paidAmount == -1) {
                    paidAmount = total;
                }

                if (paidAmount < 0 || paidAmount > total) {

                    return new SaleResult(
                        false,
                        "Invalid payment amount",
                        null,
                        0
                    );
                }

                if (customerId == 0 &&
                        paidAmount != total) {

                    return new SaleResult(
                        false,
                        "Credit sale requires a customer",
                        null,
                        0
                    );
                }

                if (customerId > 0) {

                    Cursor customerCursor = db.query(
                        "customers",
                        new String[]{"id"},
                        "id=?",
                        new String[]{String.valueOf(customerId)},
                        null,
                        null,
                        null
                    );

                    try {

                        if (!customerCursor.moveToFirst()) {

                            return new SaleResult(
                                false,
                                "Customer not found",
                                null,
                                0
                            );
                        }

                    } finally {
                        customerCursor.close();
                    }
                }

                double due = total - paidAmount;

                int billNumber = 1;

                Cursor counterCursor = db.rawQuery(
                    "SELECT next_number FROM bill_counter WHERE id=1",
                    null
                );

                try {

                    if (counterCursor.moveToFirst()) {
                        billNumber = counterCursor.getInt(0);
                    }

                } finally {
                    counterCursor.close();
                }

                String billNo = String.format(
                    Locale.US,
                    "INV-%06d",
                    billNumber
                );

                ContentValues sale = new ContentValues();

                sale.put("bill_no", billNo);
                sale.put("total", total);
                sale.put("created_at", getCurrentDate());

                sale.put(
                    "customer_id",
                    customerId == 0 ? null : customerId
                );

                sale.put("paid_amount", paidAmount);
                sale.put("due_amount", due);

                sale.put(
                    "payment_status",
                    due <= 0
                        ? "PAID"
                        : (paidAmount > 0 ? "PARTIAL" : "CREDIT")
                );

                long saleId = db.insert(
                    "sales",
                    null,
                    sale
                );

                if (saleId == -1) {

                    return new SaleResult(
                        false,
                        "Could not save bill",
                        null,
                        0
                    );
                }

                for (PreparedItem p : prepared) {

                    double lineTotal =
                            p.salePrice * p.quantity;

                    double profit =
                            (p.salePrice - p.purchasePrice) *
                            p.quantity;

                    ContentValues line = new ContentValues();

                    line.put("sale_id", saleId);
                    line.put("product_id", p.productId);
                    line.put("sku", p.sku);
                    line.put("name", p.name);
                    line.put("quantity", p.quantity);
                    line.put("sale_price", p.salePrice);
                    line.put("purchase_price", p.purchasePrice);
                    line.put("line_total", lineTotal);
                    line.put("profit", profit);

                    if (db.insert(
                        "sale_items",
                        null,
                        line
                    ) == -1) {

                        return new SaleResult(
                            false,
                            "Could not save bill items",
                            null,
                            0
                        );
                    }

                    SQLiteStatement statement =
                            db.compileStatement(
                        "UPDATE products SET quantity=quantity-? " +
                        "WHERE id=? AND quantity>=?"
                    );

                    try {

                        statement.bindLong(1, p.quantity);
                        statement.bindLong(2, p.productId);
                        statement.bindLong(3, p.quantity);

                        if (statement.executeUpdateDelete() != 1) {

                            return new SaleResult(
                                false,
                                "Stock update failed: " + p.name,
                                null,
                                0
                            );
                        }

                    } finally {
                        statement.close();
                    }
                }

                // CUSTOMER LEDGER

                if (customerId > 0) {

                    Cursor balanceCursor = db.query(
                        "customers",
                        new String[]{"current_balance"},
                        "id=?",
                        new String[]{String.valueOf(customerId)},
                        null,
                        null,
                        null
                    );

                    double oldBalance;

                    try {

                        if (!balanceCursor.moveToFirst()) {

                            return new SaleResult(
                                false,
                                "Customer not found",
                                null,
                                0
                            );
                        }

                        oldBalance = balanceCursor.getDouble(0);

                    } finally {
                        balanceCursor.close();
                    }

                    double newBalance = oldBalance + due;

                    ContentValues updateCustomer =
                            new ContentValues();

                    updateCustomer.put(
                        "current_balance",
                        newBalance
                    );

                    if (db.update(
                        "customers",
                        updateCustomer,
                        "id=?",
                        new String[]{String.valueOf(customerId)}
                    ) != 1) {

                        return new SaleResult(
                            false,
                            "Customer balance update failed",
                            null,
                            0
                        );
                    }

                    ContentValues debit = new ContentValues();

                    debit.put("customer_id", customerId);
                    debit.put("sale_id", saleId);
                    debit.put("transaction_type", "SALE");
                    debit.put("reference_no", billNo);
                    debit.put("debit", total);
                    debit.put("credit", 0);
                    debit.put("balance_after", oldBalance + total);
                    debit.put("notes", "Invoice");
                    debit.put("created_at", getCurrentDate());

                    if (db.insert(
                        "customer_transactions",
                        null,
                        debit
                    ) == -1) {

                        return new SaleResult(
                            false,
                            "Ledger save failed",
                            null,
                            0
                        );
                    }

                    if (paidAmount > 0) {

                        ContentValues credit =
                                new ContentValues();

                        credit.put("customer_id", customerId);
                        credit.put("sale_id", saleId);
                        credit.put("transaction_type", "PAYMENT");
                        credit.put("reference_no", billNo);
                        credit.put("debit", 0);
                        credit.put("credit", paidAmount);
                        credit.put("balance_after", newBalance);
                        credit.put("notes", "Payment with invoice");
                        credit.put("created_at", getCurrentDate());

                        if (db.insert(
                            "customer_transactions",
                            null,
                            credit
                        ) == -1) {

                            return new SaleResult(
                                false,
                                "Payment ledger save failed",
                                null,
                                0
                            );
                        }
                    }
                }

                ContentValues next = new ContentValues();

                next.put("next_number", billNumber + 1);

                if (db.update(
                    "bill_counter",
                    next,
                    "id=1",
                    null
                ) != 1) {

                    return new SaleResult(
                        false,
                        "Invoice counter update failed",
                        null,
                        0
                    );
                }

                db.setTransactionSuccessful();

                return new SaleResult(
                    true,
                    "Bill saved successfully",
                    billNo,
                    total
                );

            } finally {
                db.endTransaction();
            }

        }, result -> result != null && result.success);
    }

    // =====================================================
    // SALES HISTORY
    // =====================================================

    public Cursor getSalesHistory() {

        return getReadableDatabase().query(
            "sales",
            null,
            null,
            null,
            null,
            null,
            "id DESC"
        );
    }

    public Cursor getSaleItems(long saleId) {

        return getReadableDatabase().query(
            "sale_items",
            null,
            "sale_id=?",
            new String[]{String.valueOf(saleId)},
            null,
            null,
            "id ASC"
        );
    }

    // =====================================================
    // DASHBOARD STATISTICS
    // =====================================================

    public DashboardStats getDashboardStats() {

        DashboardStats stats = new DashboardStats();

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT " +
            "(SELECT IFNULL(SUM(total),0) FROM sales " +
            "WHERE substr(created_at,1,10)=date('now','localtime'))," +

            "(SELECT IFNULL(SUM(profit),0) FROM sale_items " +
            "WHERE sale_id IN (SELECT id FROM sales " +
            "WHERE substr(created_at,1,10)=date('now','localtime')))," +

            "(SELECT COUNT(*) FROM products)," +

            "(SELECT COUNT(*) FROM products " +
            "WHERE quantity<=min_stock)",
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
    // ACCOUNTS AND REPORTS
    // =====================================================

    public ReportStats getReportStats(
            String startDate,
            String endDate
    ) {

        ReportStats stats = new ReportStats();

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT " +

            "(SELECT IFNULL(SUM(total),0) FROM sales " +
            "WHERE date(created_at) BETWEEN date(?) AND date(?))," +

            "(SELECT IFNULL(SUM(profit),0) FROM sale_items " +
            "WHERE sale_id IN (SELECT id FROM sales " +
            "WHERE date(created_at) BETWEEN date(?) AND date(?)))," +

            "(SELECT IFNULL(SUM(total),0) FROM purchases " +
            "WHERE date(created_at) BETWEEN date(?) AND date(?))," +

            "(SELECT IFNULL(SUM(paid_amount),0) FROM purchases " +
            "WHERE date(created_at) BETWEEN date(?) AND date(?))," +

            "(SELECT IFNULL(SUM(due_amount),0) FROM purchases " +
            "WHERE date(created_at) BETWEEN date(?) AND date(?))," +

            "(SELECT IFNULL(SUM(current_balance),0) FROM suppliers)," +

            "(SELECT IFNULL(SUM(current_balance),0) FROM customers)",

            new String[]{
                startDate, endDate,
                startDate, endDate,
                startDate, endDate,
                startDate, endDate,
                startDate, endDate
            }
        );

        try {

            if (cursor.moveToFirst()) {

                stats.totalSales = cursor.getDouble(0);
                stats.totalProfit = cursor.getDouble(1);
                stats.totalPurchases = cursor.getDouble(2);
                stats.totalPurchasePaid = cursor.getDouble(3);
                stats.totalPurchaseDue = cursor.getDouble(4);
                stats.supplierOutstanding = cursor.getDouble(5);
                stats.customerOutstanding = cursor.getDouble(6);
            }

        } finally {
            cursor.close();
        }

        return stats;
    }

}
