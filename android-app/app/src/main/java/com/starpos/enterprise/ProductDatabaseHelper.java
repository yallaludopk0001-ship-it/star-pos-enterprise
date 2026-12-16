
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

    public ProductDatabaseHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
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

// ACCOUNTS AND REPORTS STATISTICS

public static class ReportStats {
    public double totalSales;
    public double totalProfit;
    public double totalPurchases;
    public double totalPurchasePaid;
    public double totalPurchaseDue;
    public double supplierOutstanding;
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
            "created_at TEXT NOT NULL)"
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
            return code;

        } finally {
            db.endTransaction();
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

        return getWritableDatabase().insert(
            "products", null, values
        );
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

        return getWritableDatabase().update(
            "products", values, "id=?",
            new String[]{String.valueOf(id)}
        );
    }

    public int updateQuantity(int id, int quantity) {

        ContentValues values = new ContentValues();
        values.put("quantity", quantity);

        return getWritableDatabase().update(
            "products", values, "id=?",
            new String[]{String.valueOf(id)}
        );
    }

    public int deleteProduct(int id) {
        return getWritableDatabase().delete(
            "products", "id=?",
            new String[]{String.valueOf(id)}
        );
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

        return db.insert("suppliers", null, values);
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

        return getWritableDatabase().update(
            "suppliers", values, "id=?",
            new String[]{String.valueOf(id)}
        );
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
    // Supplier with purchase history cannot be deleted.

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

        return db.delete(
            "suppliers", "id=?",
            new String[]{String.valueOf(id)}
        );
    }

    // SAVE PURCHASE AND INCREASE STOCK

    public PurchaseResult savePurchase(
        int supplierId,
        List<PurchaseItem> items,
        double paidAmount
    ) {

        if (items == null || items.isEmpty()) {
            return new PurchaseResult(
                false, "Purchase cart is empty", null, 0, 0
            );
        }

        if (supplierId <= 0 || paidAmount < 0) {
            return new PurchaseResult(
                false, "Invalid supplier or payment", null, 0, 0
            );
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();

        try {

            Cursor supplierCursor = db.query(
                "suppliers",
                new String[]{"name"},
                "id=?",
                new String[]{String.valueOf(supplierId)},
                null, null, null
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

            // VALIDATE PURCHASE ITEMS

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
                    null, null, null
                );

                try {

                    if (!productCursor.moveToFirst()) {
                        return new PurchaseResult(
                            false,
                            "Product not found: " + item.sku,
                            null, 0, 0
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
                    false,
                    "Payment cannot exceed purchase total",
                    null, total, 0
                );
            }

            double due = total - paidAmount;

            // PURCHASE NUMBER

            int number = 1;

            Cursor counter = db.rawQuery(
                "SELECT next_number FROM purchase_counter WHERE id=1",
                null
            );

            try {
                if (counter.moveToFirst()) {
                    number = counter.getInt(0);
                }
            } finally {
                counter.close();
            }

            String purchaseNo = String.format(
                Locale.US, "PUR-%06d", number
            );

            // SAVE PURCHASE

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
                    false, "Could not save purchase",
                    null, 0, 0
                );
            }

            // SAVE ITEMS AND UPDATE STOCK

            for (PreparedPurchaseItem p : prepared) {

                Cursor stockCursor = db.query(
                    "products",
                    new String[]{"quantity", "purchase_price"},
                    "id=?",
                    new String[]{String.valueOf(p.productId)},
                    null, null, null
                );

                int oldQuantity;
                double oldPrice;

                try {
                    if (!stockCursor.moveToFirst()) {
                        return new PurchaseResult(
                            false, "Product disappeared",
                            null, 0, 0
                        );
                    }

                    oldQuantity = stockCursor.getInt(0);
                    oldPrice = stockCursor.getDouble(1);

                } finally {
                    stockCursor.close();
                }

                double averagePrice;

                if (oldQuantity <= 0) {
                    averagePrice = p.purchasePrice;
                } else {
                    averagePrice =
                        ((oldQuantity * oldPrice) +
                         (p.quantity * p.purchasePrice)) /
                        (oldQuantity + p.quantity);
                }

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

                long lineId = db.insert(
                    "purchase_items", null, line
                );

                if (lineId == -1) {
                    return new PurchaseResult(
                        false, "Could not save purchase items",
                        null, 0, 0
                    );
                }

                ContentValues stock = new ContentValues();
                stock.put("quantity", oldQuantity + p.quantity);
                stock.put("purchase_price", averagePrice);

                int updated = db.update(
                    "products",
                    stock,
                    "id=?",
                    new String[]{String.valueOf(p.productId)}
                );

                if (updated != 1) {
                    return new PurchaseResult(
                        false, "Stock update failed: " + p.name,
                        null, 0, 0
                    );
                }
            }

            // UPDATE SUPPLIER BALANCE

            db.execSQL(
                "UPDATE suppliers " +
                "SET current_balance = current_balance + ? " +
                "WHERE id=?",
                new Object[]{
                    due,
                    supplierId
                }
            );

            // UPDATE PURCHASE COUNTER

            ContentValues next = new ContentValues();
            next.put("next_number", number + 1);

            int counterUpdated = db.update(
                "purchase_counter",
                next,
                "id=1",
                null
            );

            if (counterUpdated != 1) {
                return new PurchaseResult(
                    false, "Purchase counter update failed",
                    null, 0, 0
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
    }

    // PURCHASE HISTORY

    public Cursor getPurchaseHistory() {
        return getReadableDatabase().query(
            "purchases", null, null, null,
            null, null, "id DESC"
        );
    }

    // PURCHASE ITEMS

    public Cursor getPurchaseItems(long purchaseId) {
        return getReadableDatabase().query(
            "purchase_items", null,
            "purchase_id=?",
            new String[]{String.valueOf(purchaseId)},
            null, null, "id ASC"
        );
    }

    // SUPPLIER PURCHASE HISTORY

    public Cursor getSupplierPurchases(int supplierId) {
        return getReadableDatabase().query(
            "purchases", null,
            "supplier_id=?",
            new String[]{String.valueOf(supplierId)},
            null, null, "id DESC"
        );
    }

    // SAVE SALE AND REDUCE STOCK

    public SaleResult saveSale(List<SaleItem> items) {

        if (items == null || items.isEmpty()) {
            return new SaleResult(
                false, "Cart is empty", null, 0
            );
        }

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
                        false, "Invalid product or quantity",
                        null, 0
                    );
                }

                Cursor cursor = db.query(
                    "products",
                    new String[]{
                        "id", "sku", "name",
                        "sale_price", "purchase_price", "quantity"
                    },
                    "sku=?",
                    new String[]{item.sku},
                    null, null, null
                );

                try {

                    if (!cursor.moveToFirst()) {
                        return new SaleResult(
                            false, "Product not found: " + item.sku,
                            null, 0
                        );
                    }

                    PreparedItem p = new PreparedItem();

                    p.productId = cursor.getInt(0);
                    p.sku = cursor.getString(1);
                    p.name = cursor.getString(2);
                    p.salePrice = cursor.getDouble(3);
                    p.purchasePrice = cursor.getDouble(4);
                    p.quantity = item.quantity;

                    int stock = cursor.getInt(5);

                    if (item.quantity > stock) {
                        return new SaleResult(
                            false, "Insufficient stock: " + p.name,
                            null, 0
                        );
                    }

                    prepared.add(p);
                    total += p.salePrice * p.quantity;

                } finally {
                    cursor.close();
                }
            }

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
                Locale.US, "INV-%06d", billNumber
            );

            ContentValues sale = new ContentValues();
            sale.put("bill_no", billNo);
            sale.put("total", total);
            sale.put("created_at", getCurrentDate());

            long saleId = db.insert("sales", null, sale);

            if (saleId == -1) {
                return new SaleResult(
                    false, "Could not save bill", null, 0
                );
            }

            for (PreparedItem p : prepared) {

                double lineTotal = p.salePrice * p.quantity;

                double profit =
                    (p.salePrice - p.purchasePrice) * p.quantity;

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

                long lineId = db.insert(
                    "sale_items", null, line
                );

                if (lineId == -1) {
                    return new SaleResult(
                        false, "Could not save bill items",
                        null, 0
                    );
                }

                SQLiteStatement statement =
                    db.compileStatement(
                        "UPDATE products " +
                        "SET quantity = quantity - ? " +
                        "WHERE id=? AND quantity>=?"
                    );

                try {
                    statement.bindLong(1, p.quantity);
                    statement.bindLong(2, p.productId);
                    statement.bindLong(3, p.quantity);

                    if (statement.executeUpdateDelete() != 1) {
                        return new SaleResult(
                            false, "Stock update failed: " + p.name,
                            null, 0
                        );
                    }
                } finally {
                    statement.close();
                }
            }

            ContentValues next = new ContentValues();
            next.put("next_number", billNumber + 1);

            if (db.update(
                "bill_counter", next, "id=1", null
            ) != 1) {
                return new SaleResult(
                    false, "Invoice counter update failed",
                    null, 0
                );
            }

            db.setTransactionSuccessful();

            return new SaleResult(
                true, "Bill saved successfully", billNo, total
            );

        } finally {
            db.endTransaction();
        }
    }

    // SALES HISTORY

    public Cursor getSalesHistory() {
        return getReadableDatabase().query(
            "sales", null, null, null,
            null, null, "id DESC"
        );
    }

    public Cursor getSaleItems(long saleId) {
        return getReadableDatabase().query(
            "sale_items", null,
            "sale_id=?",
            new String[]{String.valueOf(saleId)},
            null, null, "id ASC"
        );
    }

    // DASHBOARD STATISTICS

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
            "WHERE quantity <= min_stock)",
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


    // ACCOUNTS AND REPORTS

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
            "WHERE sale_id IN (" +
            "SELECT id FROM sales " +
            "WHERE date(created_at) BETWEEN date(?) AND date(?)))," +

            "(SELECT IFNULL(SUM(total),0) FROM purchases " +
            "WHERE date(created_at) BETWEEN date(?) AND date(?))," +

            "(SELECT IFNULL(SUM(paid_amount),0) FROM purchases " +
            "WHERE date(created_at) BETWEEN date(?) AND date(?))," +

            "(SELECT IFNULL(SUM(due_amount),0) FROM purchases " +
            "WHERE date(created_at) BETWEEN date(?) AND date(?))," +

            "(SELECT IFNULL(SUM(current_balance),0) FROM suppliers)",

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
            }
        } finally {
            cursor.close();
        }

        return stats;
    }

}
