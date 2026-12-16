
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

public class ProductDatabaseHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "star_pos.db";
    private static final int DB_VERSION = 3;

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

    // DASHBOARD STATISTICS

    public static class DashboardStats {
        public double todaySales;
        public double todayProfit;
        public int totalProducts;
        public int lowStockProducts;
    }

    private static class PreparedItem {
        int productId;
        String sku;
        String name;
        int quantity;
        double salePrice;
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
            "product_code_counter",
            null,
            values,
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
            "bill_counter",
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

        if (oldVersion < 3) {
            createSalesTables(db);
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

    // SAVE SALE AND REDUCE STOCK

    public SaleResult saveSale(List<SaleItem> items) {

        if (items == null || items.isEmpty()) {

            return new SaleResult(
                false,
                "Cart is empty",
                null,
                0
            );
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();

        try {

            ArrayList<PreparedItem> prepared =
                new ArrayList<>();

            double total = 0;

            // CHECK PRODUCTS AND STOCK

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

                    int stock = cursor.getInt(5);

                    if (item.quantity > stock) {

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

            // GENERATE INVOICE NUMBER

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

            // SAVE SALE

            ContentValues sale = new ContentValues();

            sale.put("bill_no", billNo);
            sale.put("total", total);

            sale.put(
                "created_at",
                new java.text.SimpleDateFormat(
                    "yyyy-MM-dd HH:mm:ss",
                    Locale.US
                ).format(new java.util.Date())
            );

            long saleId = db.insert("sales", null, sale);

            if (saleId == -1) {

                return new SaleResult(
                    false,
                    "Could not save bill",
                    null,
                    0
                );
            }

            // SAVE ITEMS AND REDUCE STOCK

            for (PreparedItem p : prepared) {

                double lineTotal =
                    p.salePrice * p.quantity;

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
                    "sale_items",
                    null,
                    line
                );

                if (lineId == -1) {

                    return new SaleResult(
                        false,
                        "Could not save bill items",
                        null,
                        0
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

                    int updated =
                        statement.executeUpdateDelete();

                    if (updated != 1) {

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

            // UPDATE BILL COUNTER

            ContentValues next = new ContentValues();

            next.put("next_number", billNumber + 1);

            int counterUpdated = db.update(
                "bill_counter",
                next,
                "id=1",
                null
            );

            if (counterUpdated != 1) {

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
    }

    // GET SALES HISTORY

    public Cursor getSalesHistory() {

        SQLiteDatabase db = getReadableDatabase();

        return db.query(
            "sales",
            null,
            null,
            null,
            null,
            null,
            "id DESC"
        );
    }

    // GET BILL ITEMS

    public Cursor getSaleItems(long saleId) {

        SQLiteDatabase db = getReadableDatabase();

        return db.query(
            "sale_items",
            null,
            "sale_id=?",
            new String[]{String.valueOf(saleId)},
            null,
            null,
            "id ASC"
        );
    }

    // GET LIVE DASHBOARD STATISTICS

    public DashboardStats getDashboardStats() {

        DashboardStats stats = new DashboardStats();

        SQLiteDatabase db = getReadableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT " +

            "(SELECT IFNULL(SUM(total), 0) " +
            "FROM sales " +
            "WHERE substr(created_at, 1, 10) = " +
            "date('now','localtime'))," +

            "(SELECT IFNULL(SUM(profit), 0) " +
            "FROM sale_items " +
            "WHERE sale_id IN (" +
            "SELECT id FROM sales " +
            "WHERE substr(created_at, 1, 10) = " +
            "date('now','localtime')))," +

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
}
