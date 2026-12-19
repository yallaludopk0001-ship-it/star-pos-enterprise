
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

    // =====================================================
    // SUPPLIERS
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

            ContentValues values = new ContentValues();

            values.put(
                "supplier_code",
                "SUP-" + System.currentTimeMillis()
            );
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

            return getWritableDatabase().insert(
                "suppliers", null, values
            );

        }, result -> result != -1);
    }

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

    public int deleteSupplier(int id) {

        return executeWrite(() -> {

            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();

            try {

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

                int deleted = db.delete(
                    "suppliers",
                    "id=?",
                    new String[]{String.valueOf(id)}
                );

                if (deleted > 0) {
                    db.setTransactionSuccessful();
                }

                return deleted;

            } finally {
                db.endTransaction();
            }

        }, result -> result > 0);
    }

    // =====================================================
    // SAVE PURCHASE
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
                false, "Invalid purchase", null, 0, 0
            );
        }

        return executeWrite(() -> {

            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();

            try {

                Cursor supplierCursor = db.query(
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

                    if (!supplierCursor.moveToFirst()) {
                        return new PurchaseResult(
                            false, "Supplier not found", null, 0, 0
                        );
                    }

                    supplierName = supplierCursor.getString(0);

                } finally {
                    supplierCursor.close();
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
                            false, "Invalid purchase item", null, 0, 0
                        );
                    }

                    Cursor productCursor = db.query(
                        "products",
                        new String[]{"id", "sku", "name"},
                        "sku=?",
                        new String[]{item.sku},
                        null,
                        null,
                        null
                    );

                    try {

                        if (!productCursor.moveToFirst()) {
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

                        p.productId = productCursor.getInt(0);
                        p.sku = productCursor.getString(1);
                        p.name = productCursor.getString(2);
                        p.quantity = item.quantity;
                        p.purchasePrice = item.purchasePrice;

                        prepared.add(p);

                        total += item.quantity * item.purchasePrice;

                    } finally {
                        productCursor.close();
                    }
                }

                if (paidAmount > total) {
                    return new PurchaseResult(
                        false, "Payment exceeds total", null, total, 0
                    );
                }

                double due = total - paidAmount;

                int number = 1;

                Cursor counterCursor = db.rawQuery(
                    "SELECT next_number FROM purchase_counter WHERE id=1",
                    null
                );

                try {
                    if (counterCursor.moveToFirst()) {
                        number = counterCursor.getInt(0);
                    }
                } finally {
                    counterCursor.close();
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
                    "purchases", null, purchase
                );

                if (purchaseId == -1) {
                    return new PurchaseResult(
                        false, "Could not save purchase", null, 0, 0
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
                                false, "Product not found", null, 0, 0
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
                            oldQuantity * oldPrice +
                            p.quantity * p.purchasePrice
                          ) / (oldQuantity + p.quantity);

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
                        "purchase_items", null, line
                    ) == -1) {
                        return new PurchaseResult(
                            false, "Could not save purchase item",
                            null, 0, 0
                        );
                    }

                    ContentValues stock = new ContentValues();
                    stock.put("quantity", oldQuantity + p.quantity);
                    stock.put("purchase_price", averagePrice);

                    if (db.update(
                        "products",
                        stock,
                        "id=?",
                        new String[]{String.valueOf(p.productId)}
                    ) != 1) {
                        return new PurchaseResult(
                            false, "Stock update failed", null, 0, 0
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
                        false, "Counter update failed", null, 0, 0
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

                String code = "CUS-" + System.currentTimeMillis();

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

                long id = db.insert("customers", null, values);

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
                        "customer_transactions", null, ledger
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
    // CUSTOMER READ METHODS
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
            db.beginTransaction();

            try {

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

                int deleted = db.delete(
                    "customers",
                    "id=?",
                    new String[]{String.valueOf(id)}
                );

                if (deleted > 0) {
                    db.setTransactionSuccessful();
                }

                return deleted;

            } finally {
                db.endTransaction();
            }

        }, result -> result > 0);
    }

    // =====================================================
    // CUSTOMER BALANCE AND LEDGER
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
                    "customer_transactions", null, ledger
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
    // END OF PART 2
    // PART 3 WILL CONTINUE INSIDE THIS CLASS
    // =====================================================

    // =========================
    // PART 3: SALES & REPORTS
    // =========================

    public long saveSale(List<SaleItem> items) {
        return saveSale(items, 0, 0);
    }

    public long saveSale(List<SaleItem> items, int customerId, double paidAmount) {
        if (items == null || items.isEmpty()) return -1;

        SQLiteDatabase db = getWritableDatabase();
        long saleId = -1;

        db.beginTransaction();
        try {
            double total = 0;
            double totalProfit = 0;

            for (SaleItem item : items) {
                if (item == null || item.quantity <= 0) {
                    throw new IllegalArgumentException("Invalid sale item");
                }

                Cursor c = db.rawQuery(
                    "SELECT name, sku, purchase_price, sale_price, quantity " +
                    "FROM products WHERE id=?",
                    new String[]{String.valueOf(item.productId)}
                );

                try {
                    if (!c.moveToFirst()) {
                        throw new IllegalStateException("Product not found");
                    }

                    int available = c.getInt(4);
                    if (available < item.quantity) {
                        throw new IllegalStateException(
                            "Insufficient stock for " + c.getString(0)
                        );
                    }

                    double cost = c.getDouble(2);
                    double price = c.getDouble(3);

                    item.name = c.getString(0);
                    item.sku = c.getString(1);
                    item.purchasePrice = cost;
                    item.salePrice = price;
                    item.lineTotal = price * item.quantity;
                    item.profit = (price - cost) * item.quantity;

                    total += item.lineTotal;
                    totalProfit += item.profit;

                } finally {
                    c.close();
                }
            }

            if (paidAmount < 0) {
                throw new IllegalArgumentException("Invalid paid amount");
            }

            if (paidAmount > total) paidAmount = total;

            String invoice = generateInvoiceNumber(db);
            long now = System.currentTimeMillis();

            ContentValues sale = new ContentValues();
            sale.put("invoice_no", invoice);
            sale.put("total", total);
            sale.put("profit", totalProfit);
            sale.put("customer_id", customerId > 0 ? customerId : null);
            sale.put("paid_amount", paidAmount);
            sale.put("due_amount", total - paidAmount);
            sale.put("payment_status",
                paidAmount >= total ? "PAID" :
                paidAmount > 0 ? "PARTIAL" : "UNPAID");
            sale.put("created_at", now);

            saleId = db.insertOrThrow("sales", null, sale);

            for (SaleItem item : items) {
                ContentValues row = new ContentValues();
                row.put("sale_id", saleId);
                row.put("product_id", item.productId);
                row.put("sku", item.sku);
                row.put("name", item.name);
                row.put("quantity", item.quantity);
                row.put("sale_price", item.salePrice);
                row.put("purchase_price", item.purchasePrice);
                row.put("line_total", item.lineTotal);
                row.put("profit", item.profit);

                db.insertOrThrow("sale_items", null, row);

                ContentValues stock = new ContentValues();
                stock.put("quantity", item.quantity);

                int changed = db.update(
                    "products",
                    stock,
                    "id=? AND quantity>=?",
                    new String[]{
                        String.valueOf(item.productId),
                        String.valueOf(item.quantity)
                    }
                );

                if (changed != 1) {
                    throw new IllegalStateException("Stock update failed");
                }
            }

            if (customerId > 0) {
                double due = total - paidAmount;

                if (due > 0) {
                    ContentValues transaction = new ContentValues();
                    transaction.put("customer_id", customerId);
                    transaction.put("type", "SALE_DUE");
                    transaction.put("amount", due);
                    transaction.put("reference_id", saleId);
                    transaction.put("description", "Invoice " + invoice);
                    transaction.put("created_at", now);

                    db.insertOrThrow(
                        "customer_transactions",
                        null,
                        transaction
                    );
                }

                if (paidAmount > 0) {
                    ContentValues transaction = new ContentValues();
                    transaction.put("customer_id", customerId);
                    transaction.put("type", "PAYMENT");
                    transaction.put("amount", paidAmount);
                    transaction.put("reference_id", saleId);
                    transaction.put("description", "Payment for " + invoice);
                    transaction.put("created_at", now);

                    db.insertOrThrow(
                        "customer_transactions",
                        null,
                        transaction
                    );
                }
            }

            db.setTransactionSuccessful();

        } finally {
            db.endTransaction();
        }

        requestAutomaticBackup("SALE");
        return saleId;
    }

    private String generateInvoiceNumber(SQLiteDatabase db) {
        Cursor c = db.rawQuery(
            "SELECT last_number FROM bill_counter WHERE id=1",
            null
        );

        int next = 1;
        try {
            if (c.moveToFirst()) {
                next = c.getInt(0) + 1;
            }
        } finally {
            c.close();
        }

        ContentValues values = new ContentValues();
        values.put("last_number", next);

        int updated = db.update(
            "bill_counter",
            values,
            "id=1",
            null
        );

        if (updated == 0) {
            values.put("id", 1);
            db.insertOrThrow("bill_counter", null, values);
        }

        return String.format(
            Locale.US,
            "INV-%06d",
            next
        );
    }

    public List<SaleItem> getSaleItems(long saleId) {
        List<SaleItem> list = new ArrayList<>();

        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
            "SELECT product_id, sku, name, quantity, sale_price, " +
            "purchase_price, line_total, profit " +
            "FROM sale_items WHERE sale_id=?",
            new String[]{String.valueOf(saleId)}
        );

        try {
            while (c.moveToNext()) {
                SaleItem item = new SaleItem();

                item.productId = c.getInt(0);
                item.sku = c.getString(1);
                item.name = c.getString(2);
                item.quantity = c.getInt(3);
                item.salePrice = c.getDouble(4);
                item.purchasePrice = c.getDouble(5);
                item.lineTotal = c.getDouble(6);
                item.profit = c.getDouble(7);

                list.add(item);
            }
        } finally {
            c.close();
        }

        return list;
    }

    public Cursor getSalesHistory() {
        SQLiteDatabase db = getReadableDatabase();

        return db.rawQuery(
            "SELECT id, invoice_no, total, profit, paid_amount, " +
            "due_amount, payment_status, created_at " +
            "FROM sales ORDER BY id DESC",
            null
        );
    }

    public Cursor getSaleById(long saleId) {
        SQLiteDatabase db = getReadableDatabase();

        return db.rawQuery(
            "SELECT * FROM sales WHERE id=?",
            new String[]{String.valueOf(saleId)}
        );
    }

    public double getTodaySales() {
        SQLiteDatabase db = getReadableDatabase();

        Cursor c = db.rawQuery(
            "SELECT COALESCE(SUM(total),0) FROM sales " +
            "WHERE date(created_at/1000,'unixepoch','localtime') = date('now','localtime')",
            null
        );

        try {
            return c.moveToFirst() ? c.getDouble(0) : 0;
        } finally {
            c.close();
        }
    }

    public double getTodayProfit() {
        SQLiteDatabase db = getReadableDatabase();

        Cursor c = db.rawQuery(
            "SELECT COALESCE(SUM(profit),0) FROM sales " +
            "WHERE date(created_at/1000,'unixepoch','localtime') = date('now','localtime')",
            null
        );

        try {
            return c.moveToFirst() ? c.getDouble(0) : 0;
        } finally {
            c.close();
        }
    }

    public int getTotalProducts() {
        SQLiteDatabase db = getReadableDatabase();

        Cursor c = db.rawQuery(
            "SELECT COUNT(*) FROM products",
            null
        );

        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public int getLowStockCount() {
        SQLiteDatabase db = getReadableDatabase();

        Cursor c = db.rawQuery(
            "SELECT COUNT(*) FROM products WHERE quantity<=min_stock",
            null
        );

        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public double getTotalPurchases() {
        SQLiteDatabase db = getReadableDatabase();

        Cursor c = db.rawQuery(
            "SELECT COALESCE(SUM(total),0) FROM purchases",
            null
        );

        try {
            return c.moveToFirst() ? c.getDouble(0) : 0;
        } finally {
            c.close();
        }
    }

    public double getTotalPaidSales() {
        SQLiteDatabase db = getReadableDatabase();

        Cursor c = db.rawQuery(
            "SELECT COALESCE(SUM(paid_amount),0) FROM sales",
            null
        );

        try {
            return c.moveToFirst() ? c.getDouble(0) : 0;
        } finally {
            c.close();
        }
    }

    public double getCustomerOutstanding() {
        SQLiteDatabase db = getReadableDatabase();

        Cursor c = db.rawQuery(
            "SELECT COALESCE(SUM(due_amount),0) FROM sales",
            null
        );

        try {
            return c.moveToFirst() ? c.getDouble(0) : 0;
        } finally {
            c.close();
        }
    }

    public double getSupplierOutstanding() {
        SQLiteDatabase db = getReadableDatabase();

        Cursor c = db.rawQuery(
            "SELECT COALESCE(SUM(balance),0) FROM suppliers",
            null
        );

        try {
            return c.moveToFirst() ? c.getDouble(0) : 0;
        } finally {
            c.close();
        }
    }

    public double getTotalSales() {
        SQLiteDatabase db = getReadableDatabase();

        Cursor c = db.rawQuery(
            "SELECT COALESCE(SUM(total),0) FROM sales",
            null
        );

        try {
            return c.moveToFirst() ? c.getDouble(0) : 0;
        } finally {
            c.close();
        }
    }

    public double getTotalProfit() {
        SQLiteDatabase db = getReadableDatabase();

        Cursor c = db.rawQuery(
            "SELECT COALESCE(SUM(profit),0) FROM sales",
            null
        );

        try {
            return c.moveToFirst() ? c.getDouble(0) : 0;
        } finally {
            c.close();
        }
    }

    // =========================
    // END OF PRODUCT DATABASE
    // =========================
}
