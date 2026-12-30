
package com.starpos.enterprise;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class ProductDatabaseHelper extends SQLiteOpenHelper {

    private static final String TAG = "STAR_POS_DATABASE";
    private static final String DB_NAME = "star_pos.db";
    private static final int DB_VERSION = 15;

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
        WarehouseManager.createTables(db);
        InventoryManager.createTables(db);
        PlatformSchema.createTables(db);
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

    // =====================================================
    // PRODUCT CODE COUNTER
    // ProductCodeManager handles the counter.
    // =====================================================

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
        WarehouseManager.createTables(db);
        InventoryManager.createTables(db);
        PlatformSchema.createTables(db);

        updateProductCounterFromExistingProducts(db);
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
    // PRODUCT COUNTER SYNC
    // ProductCodeManager handles existing product codes.
    // =====================================================

    private void updateProductCounterFromExistingProducts(SQLiteDatabase db) {
        ProductCodeManager.updateCounterFromExistingProducts(db);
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

    private synchronized long executeInsert(
        String table,
        ContentValues values
    ) {

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();

        try {
            long result = db.insertOrThrow(table, null, values);
            db.setTransactionSuccessful();
            return result;
        } finally {
            db.endTransaction();
        }
    }

    private boolean exists(
        SQLiteDatabase db,
        String table,
        String column,
        long id
    ) {

        Cursor cursor = db.rawQuery(
            "SELECT 1 FROM " + table +
            " WHERE " + column + " = ? LIMIT 1",
            new String[]{String.valueOf(id)}
        );

        try {
            return cursor.moveToFirst();
        } finally {
            cursor.close();
        }
    }

    // =====================================================
    // PRODUCT MODEL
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
    // SALE MODELS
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
    // PURCHASE MODELS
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
    // REPORT MODELS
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
        public double totalPurchasePaid;
        public double totalPurchaseDue;
        public double supplierOutstanding;
        public double customerOutstanding;
    }

    // =====================================================
    // INTERNAL MODELS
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
        double stockBefore;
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
    // ProductCodeManager is the only code generator.
    // =====================================================

    public synchronized String getNextProductCode() {
        return ProductCodeManager.getNextProductCode(
            getReadableDatabase()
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
            && isValidMoney(purchasePrice)
            && isValidMoney(salePrice)
            && isValidMoney(quantity)
            && isValidMoney(minStock);
    }

    // =====================================================
    // ADD PRODUCT - AUTOMATIC CODE
    // =====================================================

    public synchronized String addProductAuto(
        String name,
        double purchasePrice,
        double salePrice,
        double quantity,
        double minStock
    ) {
        return addProductAuto(
            name, purchasePrice, salePrice, quantity, minStock, null, 1
        );
    }

    public synchronized String addProductAuto(
        String name,
        double purchasePrice,
        double salePrice,
        double quantity,
        double minStock,
        String barcode,
        double packSize
    ) {

        if (!isValidProduct(
            name, purchasePrice, salePrice, quantity, minStock
        )) {
            return null;
        }

        SQLiteDatabase db = getWritableDatabase();
        String generatedCode = null;

        db.beginTransaction();

        try {
            String sku = ProductCodeManager.getNextProductCodeInsideTransaction(db);

            ContentValues values = new ContentValues();
            values.put("sku", sku);
            values.put("name", name.trim());
            values.put("purchase_price", purchasePrice);
            values.put("sale_price", salePrice);
            values.put("quantity", quantity);
            values.put("min_stock", minStock);
            values.put("pack_size", packSize > 0 ? packSize : 1);
            values.put("retail_price", salePrice);
            values.put("tax_mode", "EXCLUDED");
            values.put("item_type", "STANDARD");
            values.put("barcode_type", "CODE128");

            if (barcode != null && !barcode.trim().isEmpty()) {
                values.put("barcode", barcode.trim());
            }

            long productId = db.insertOrThrow("products", null, values);
            WarehouseManager.creditDefault(db, productId, quantity);
            InventoryManager.recordOpening(
                db, productId, sku, name.trim(), quantity
            );
            SyncManager.enqueueProduct(
                db, productId, sku, name.trim(), quantity, salePrice, "UPSERT"
            );

            generatedCode = sku;
            db.setTransactionSuccessful();

        } catch (Exception e) {
            Log.e(TAG, "Add product failed", e);
            generatedCode = null;

        } finally {
            db.endTransaction();
        }

        if (generatedCode != null) {
            requestAutomaticBackup();
        }

        return generatedCode;
    }

    // =====================================================
    // ADD PRODUCT - MANUAL CODE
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
            || !isValidProduct(
                name, purchasePrice, salePrice, quantity, minStock
            )) {
            return -1;
        }

        sku = sku.trim();

        SQLiteDatabase db = getWritableDatabase();
        long id = -1;

        db.beginTransaction();

        try {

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

            id = db.insertOrThrow("products", null, values);
            WarehouseManager.creditDefault(db, id, quantity);
            InventoryManager.recordOpening(db, id, sku, name.trim(), quantity);
            SyncManager.enqueueProduct(
                db, id, sku, name.trim(), quantity, salePrice, "UPSERT"
            );

            ProductCodeManager.syncCounterWithManualCode(db, sku);

            db.setTransactionSuccessful();

        } catch (Exception e) {
            Log.e(TAG, "Manual product insertion failed", e);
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
    // PRODUCT READ METHODS
    // =====================================================

    public Cursor getAllProducts() {
        return getReadableDatabase().rawQuery(
            "SELECT * FROM products ORDER BY name COLLATE NOCASE ASC",
            null
        );
    }

    public Cursor searchProducts(String query) {

        String search = query == null ? "" : query.trim();

        return getReadableDatabase().rawQuery(
            "SELECT * FROM products " +
            "WHERE sku LIKE ? OR name LIKE ? OR barcode LIKE ? " +
            "ORDER BY name COLLATE NOCASE ASC",
            new String[]{
                "%" + search + "%",
                "%" + search + "%",
                "%" + search + "%"
            }
        );
    }

    public Cursor getProductById(int id) {
        return getReadableDatabase().rawQuery(
            "SELECT * FROM products WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(id)}
        );
    }

    public Cursor getProductByBarcode(String barcode) {
        return getReadableDatabase().rawQuery(
            "SELECT * FROM products WHERE barcode = ? LIMIT 1",
            new String[]{barcode == null ? "" : barcode.trim()}
        );
    }

    // =====================================================
    // PRODUCT UPDATE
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
            name, purchasePrice, salePrice, quantity, minStock
        )) {
            return 0;
        }

        ContentValues values = new ContentValues();
        values.put("name", name.trim());
        values.put("purchase_price", purchasePrice);
        values.put("sale_price", salePrice);
        values.put("quantity", quantity);
        values.put("min_stock", minStock);

        int result = 0;
        SQLiteDatabase db = getWritableDatabase();

        db.beginTransaction();

        try {
            double oldQuantity = getProductQuantity(db, id);
            String[] info = getProductInfo(db, id);

            result = db.update(
                "products",
                values,
                "id = ?",
                new String[]{String.valueOf(id)}
            );

            if (result > 0) {
                double delta = quantity - oldQuantity;

                WarehouseManager.adjustDefaultForDelta(db, id, delta);

                if (Math.abs(delta) > 0.000001) {
                    InventoryManager.recordEdit(
                        db, id, info[0], info[1], delta,
                        oldQuantity, quantity
                    );
                    SyncManager.enqueueProduct(
                        db, id, info[0], info[1], quantity, salePrice, "UPSERT"
                    );
                }
            }

            db.setTransactionSuccessful();

        } catch (Exception e) {
            Log.e(TAG, "Product update failed", e);
            result = 0;

        } finally {
            db.endTransaction();
        }

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    private String[] getProductInfo(SQLiteDatabase db, long productId) {
        Cursor c = db.rawQuery(
            "SELECT sku, name FROM products WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(productId)}
        );
        try {
            if (c.moveToFirst()) {
                return new String[]{c.getString(0), c.getString(1)};
            }
            return new String[]{"", ""};
        } finally {
            c.close();
        }
    }

    /**
     * Updates catalog details that are not part of the stock transaction
     * (barcode and pack size). Stock quantity is untouched here.
     */
    public synchronized int updateProductDetails(
        int id,
        String barcode,
        double packSize
    ) {

        if (id <= 0) {
            return 0;
        }

        ContentValues values = new ContentValues();

        if (barcode != null && !barcode.trim().isEmpty()) {
            values.put("barcode", barcode.trim());
        } else {
            values.putNull("barcode");
        }

        values.put("pack_size", packSize > 0 ? packSize : 1);

        int result = getWritableDatabase().update(
            "products",
            values,
            "id = ?",
            new String[]{String.valueOf(id)}
        );

        if (result > 0) {
            SyncManager.enqueueProductById(
                getWritableDatabase(), id, "UPSERT"
            );
            requestAutomaticBackup();
        }

        return result;
    }

    private double getProductQuantity(SQLiteDatabase db, long productId) {
        Cursor c = db.rawQuery(
            "SELECT quantity FROM products WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(productId)}
        );
        try {
            return c.moveToFirst() ? c.getDouble(0) : 0;
        } finally {
            c.close();
        }
    }

    public synchronized int updateQuantity(
        int productId,
        double newQuantity
    ) {

        if (productId <= 0 || !isValidMoney(newQuantity)) {
            return 0;
        }

        ContentValues values = new ContentValues();
        values.put("quantity", newQuantity);

        int result = 0;
        SQLiteDatabase db = getWritableDatabase();

        db.beginTransaction();

        try {
            double oldQuantity = getProductQuantity(db, productId);
            String[] info = getProductInfo(db, productId);

            result = db.update(
                "products",
                values,
                "id = ?",
                new String[]{String.valueOf(productId)}
            );

            if (result > 0) {
                double delta = newQuantity - oldQuantity;

                WarehouseManager.adjustDefaultForDelta(
                    db, productId, delta
                );

                if (Math.abs(delta) > 0.000001) {
                    InventoryManager.recordAdjustment(
                        db, productId, info[0], info[1], delta,
                        oldQuantity, newQuantity,
                        "Data Correction", "Manual stock update"
                    );
                }
            }

            db.setTransactionSuccessful();

        } catch (Exception e) {
            Log.e(TAG, "Stock update failed", e);
            result = 0;

        } finally {
            db.endTransaction();
        }

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    public synchronized int deleteProduct(int id) {

        if (id <= 0) {
            return 0;
        }

        SQLiteDatabase db = getWritableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT " +
            "(SELECT COUNT(*) FROM sale_items WHERE product_id = ?) + " +
            "(SELECT COUNT(*) FROM purchase_items WHERE product_id = ?)",
            new String[]{String.valueOf(id), String.valueOf(id)}
        );

        try {
            if (cursor.moveToFirst() && cursor.getInt(0) > 0) {
                return 0;
            }
        } finally {
            cursor.close();
        }

        int result = 0;
        db.beginTransaction();

        try {
            double stock = getProductQuantity(db, id);
            String[] info = getProductInfo(db, id);

            result = db.delete(
                "products",
                "id = ?",
                new String[]{String.valueOf(id)}
            );

            if (result > 0) {
                InventoryManager.recordDelete(
                    db, id, info[0], info[1], stock
                );
                SyncManager.enqueueProduct(
                    db, id, info[0], info[1], 0, 0, "DELETE"
                );
                WarehouseManager.deleteProductStock(db, id);
            }

            db.setTransactionSuccessful();

        } catch (Exception e) {
            Log.e(TAG, "Product delete failed", e);
            result = 0;

        } finally {
            db.endTransaction();
        }

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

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
            "whatsapp TEXT," +
            "email TEXT," +
            "address TEXT," +
            "city TEXT," +
            "opening_balance REAL DEFAULT 0," +
            "current_balance REAL DEFAULT 0," +
            "notes TEXT," +
            "created_at TEXT)"
        );
    }

    /**
     * Applies one Employee sale to this Business database exactly once.
     * The inbox event UUID is the idempotency key. Product stock is checked
     * and decremented inside the same transaction as the sale and its items.
     * Returns null on success, DUPLICATE when already applied, or an error.
     */
    public synchronized String applyLanSaleEvent(
        String eventUuid,
        JSONObject payload
    ) {
        if (eventUuid == null || eventUuid.trim().isEmpty() || payload == null) {
            return "Invalid sale event";
        }
        JSONArray items = payload.optJSONArray("items");
        if (items == null || items.length() == 0 || items.length() > 200) {
            return "Sale has no valid line items";
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Cursor duplicate = db.rawQuery(
                "SELECT id FROM sales WHERE source_event_id = ? LIMIT 1",
                new String[]{eventUuid});
            try {
                if (duplicate.moveToFirst()) return "DUPLICATE";
            } finally {
                duplicate.close();
            }

            double declaredTotal = payload.optDouble("total", -1);
            double paid = payload.optDouble("paid_amount", -1);
            if (Double.isNaN(declaredTotal) || Double.isInfinite(declaredTotal)
                || Double.isNaN(paid) || Double.isInfinite(paid)
                || declaredTotal < 0 || paid < 0 || paid > declaredTotal + 0.000001) {
                return "Invalid sale totals";
            }

            class PreparedLanLine {
                String sku, name;
                long productId;
                double quantity, salePrice, purchasePrice, lineTotal, profit, stockBefore;
            }
            List<PreparedLanLine> prepared = new ArrayList<>();
            double calculatedTotal = 0;

            for (int i = 0; i < items.length(); i++) {
                JSONObject line = items.optJSONObject(i);
                if (line == null) return "Invalid sale line";
                String sku = line.optString("sku", "").trim();
                double quantity = line.optDouble("quantity", 0);
                double salePrice = line.optDouble("sale_price", -1);
                double lineTotal = line.optDouble("line_total", -1);
                if (sku.isEmpty() || quantity <= 0 || salePrice < 0
                    || lineTotal < 0
                    || Double.isNaN(quantity) || Double.isInfinite(quantity)
                    || Double.isNaN(salePrice) || Double.isInfinite(salePrice)
                    || Double.isNaN(lineTotal) || Double.isInfinite(lineTotal)
                    || Math.abs(lineTotal - (quantity * salePrice)) > 0.02) {
                    return "Invalid sale item values or line total";
                }

                // Purchase cost and product identity come from the Business
                // database, never from the untrusted Employee payload.
                Cursor product = db.rawQuery(
                    "SELECT id, name, quantity, purchase_price FROM products WHERE sku = ? LIMIT 1",
                    new String[]{sku});
                PreparedLanLine preparedLine = new PreparedLanLine();
                try {
                    if (!product.moveToFirst()) return "Product not found: " + sku;
                    preparedLine.productId = product.getLong(0);
                    preparedLine.name = product.getString(1);
                    preparedLine.stockBefore = product.getDouble(2);
                    preparedLine.purchasePrice = product.getDouble(3);
                } finally {
                    product.close();
                }
                if (preparedLine.stockBefore + 0.000001 < quantity) {
                    return "Insufficient stock for " + sku;
                }
                preparedLine.sku = sku;
                preparedLine.quantity = quantity;
                preparedLine.salePrice = salePrice;
                preparedLine.lineTotal = lineTotal;
                preparedLine.profit = (salePrice - preparedLine.purchasePrice) * quantity;
                calculatedTotal += lineTotal;
                prepared.add(preparedLine);
            }

            if (Math.abs(calculatedTotal - declaredTotal) > 0.02) {
                return "Sale total does not match its line items";
            }

            String invoice = "LAN-" + getNextInvoiceNumber(db);
            double due = Math.max(0, declaredTotal - paid);
            ContentValues sale = new ContentValues();
            sale.put("bill_no", invoice);
            sale.put("total", declaredTotal);
            sale.put("created_at", payload.optString("created_at", getCurrentDate()));
            sale.putNull("customer_id");
            sale.put("paid_amount", paid);
            sale.put("due_amount", due);
            sale.put("payment_status", due <= 0.000001 ? "PAID" : (paid > 0 ? "PARTIAL" : "CREDIT"));
            sale.put("source_event_id", eventUuid);
            long saleId = db.insertOrThrow("sales", null, sale);

            for (PreparedLanLine line : prepared) {
                ContentValues item = new ContentValues();
                item.put("sale_id", saleId);
                item.put("product_id", line.productId);
                item.put("sku", line.sku);
                item.put("name", line.name);
                item.put("quantity", line.quantity);
                item.put("sale_price", line.salePrice);
                item.put("purchase_price", line.purchasePrice);
                item.put("line_total", line.lineTotal);
                item.put("profit", line.profit);
                db.insertOrThrow("sale_items", null, item);

                db.execSQL(
                    "UPDATE products SET quantity = quantity - ? WHERE id = ? AND quantity >= ?",
                    new Object[]{line.quantity, line.productId, line.quantity});
                Cursor changed = db.rawQuery("SELECT changes()", null);
                try {
                    if (!changed.moveToFirst() || changed.getInt(0) != 1) {
                        throw new IllegalStateException("Stock changed during LAN sale");
                    }
                } finally {
                    changed.close();
                }
                InventoryManager.recordSale(db, line.productId, line.sku,
                    line.name, line.quantity, line.stockBefore,
                    line.stockBefore - line.quantity, invoice);
            }

            // Business Admin becomes the upstream source for central SQL sync.
            SyncManager.enqueueSale(db, saleId, invoice, declaredTotal, paid, due);
            db.setTransactionSuccessful();
            return null;
        } catch (Exception e) {
            Log.e(TAG, "LAN sale apply failed", e);
            return "Could not apply sale: " + e.getMessage();
        } finally {
            db.endTransaction();
        }
    }

    /** Applies one reviewed stock delta once, preserving current Business stock. */
    public synchronized String applyLanStockAdjustmentEvent(
        String eventUuid,
        JSONObject payload
    ) {
        if (eventUuid == null || eventUuid.trim().isEmpty() || payload == null) {
            return "Invalid stock event";
        }
        String sku = payload.optString("sku", "").trim();
        String reason = payload.optString("reason", "Employee LAN adjustment").trim();
        double delta = payload.optDouble("delta", Double.NaN);
        if (sku.isEmpty() || reason.isEmpty() || Double.isNaN(delta)
            || Double.isInfinite(delta) || Math.abs(delta) < 0.000001) {
            return "Invalid stock adjustment values";
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Cursor duplicate = db.rawQuery(
                "SELECT id FROM stock_movements WHERE source_event_id = ? LIMIT 1",
                new String[]{eventUuid});
            try {
                if (duplicate.moveToFirst()) return "DUPLICATE";
            } finally {
                duplicate.close();
            }

            Cursor product = db.rawQuery(
                "SELECT id, name, quantity FROM products WHERE sku = ? LIMIT 1",
                new String[]{sku});
            long productId;
            String name;
            double before;
            try {
                if (!product.moveToFirst()) return "Product not found: " + sku;
                productId = product.getLong(0);
                name = product.getString(1);
                before = product.getDouble(2);
            } finally {
                product.close();
            }

            double after = before + delta;
            if (Double.isNaN(after) || Double.isInfinite(after) || after < -0.000001) {
                return "Business stock would become negative for " + sku;
            }
            ContentValues stock = new ContentValues();
            stock.put("quantity", Math.max(0, after));
            int updated = db.update("products", stock,
                "id = ? AND quantity = ?",
                new String[]{String.valueOf(productId), String.valueOf(before)});
            if (updated != 1) return "Stock changed; refresh and review again";

            WarehouseManager.adjustDefaultForDelta(db, productId, delta);
            ContentValues movement = new ContentValues();
            movement.put("product_id", productId);
            movement.put("sku", sku);
            movement.put("product_name", name);
            movement.put("movement_type", "ADJUSTMENT");
            movement.put("quantity_change", delta);
            movement.put("stock_before", before);
            movement.put("stock_after", Math.max(0, after));
            movement.put("reference_no", "LAN-" + eventUuid);
            movement.put("reason", reason);
            movement.put("note", "Reviewed Employee LAN stock adjustment");
            movement.put("created_at", getCurrentDate());
            movement.put("source_event_id", eventUuid);
            db.insertOrThrow("stock_movements", null, movement);
            // Queue a separate Business-owned event for later central SQL sync.
            SyncManager.enqueueAdjustment(db, productId, delta, Math.max(0, after), reason);

            db.setTransactionSuccessful();
            return null;
        } catch (Exception e) {
            Log.e(TAG, "LAN stock adjustment apply failed", e);
            return "Could not apply stock adjustment: " + e.getMessage();
        } finally {
            db.endTransaction();
        }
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
            "FOREIGN KEY(supplier_id) REFERENCES suppliers(id))"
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
            "FOREIGN KEY(purchase_id) REFERENCES purchases(id))"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS purchase_counter (" +
            "id INTEGER PRIMARY KEY CHECK(id = 1)," +
            "next_number INTEGER NOT NULL DEFAULT 1)"
        );

        db.execSQL(
            "INSERT OR IGNORE INTO purchase_counter " +
            "(id, next_number) VALUES(1, 1)"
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
            "created_at TEXT)"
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
            "FOREIGN KEY(customer_id) REFERENCES customers(id))"
        );
    }

    private void upgradeCustomerDatabase(SQLiteDatabase db) {

        createCustomerTables(db);

        if (!hasColumn(db, "sales", "customer_id")) {
            db.execSQL("ALTER TABLE sales ADD COLUMN customer_id INTEGER");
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

        Cursor cursor = db.rawQuery(
            "SELECT IFNULL(MAX(id), 0) + 1 FROM suppliers",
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

        return String.format(Locale.US, "SUP-%04d", number);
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
        return addSupplier(
            name, phone, null, null,
            address, null, openingBalance, null
        );
    }

    public synchronized long addSupplier(
        String name,
        String phone,
        String whatsapp,
        String email,
        String address,
        String city,
        double openingBalance,
        String notes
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
            values.put("whatsapp", whatsapp);
            values.put("email", email);
            values.put("address", address);
            values.put("city", city);
            values.put("opening_balance", openingBalance);
            values.put("current_balance", openingBalance);
            values.put("notes", notes);
            values.put("created_at", getCurrentDate());

            id = db.insertOrThrow("suppliers", null, values);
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

    // Old method: update only the supplied fields.
    // It does not erase WhatsApp, email, city or notes.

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

        int result;

        try {
            result = getWritableDatabase().update(
                "suppliers",
                values,
                "id = ?",
                new String[]{String.valueOf(id)}
            );
        } catch (Exception e) {
            Log.e(TAG, "Legacy supplier update failed", e);
            return 0;
        }

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    // New method used by SupplierActivity.

    public synchronized int updateSupplier(
        int id,
        String name,
        String phone,
        String whatsapp,
        String email,
        String address,
        String city,
        String notes
    ) {

        if (id <= 0 || name == null || name.trim().isEmpty()) {
            return 0;
        }

        ContentValues values = new ContentValues();
        values.put("name", name.trim());
        values.put("phone", phone);
        values.put("whatsapp", whatsapp);
        values.put("email", email);
        values.put("address", address);
        values.put("city", city);
        values.put("notes", notes);

        int result;

        try {
            result = getWritableDatabase().update(
                "suppliers",
                values,
                "id = ?",
                new String[]{String.valueOf(id)}
            );
        } catch (Exception e) {
            Log.e(TAG, "Supplier update failed", e);
            return 0;
        }

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    public Cursor getAllSuppliers() {
        return getReadableDatabase().rawQuery(
            "SELECT * FROM suppliers ORDER BY name COLLATE NOCASE",
            null
        );
    }

    public Cursor getSupplierById(int id) {
        return getReadableDatabase().rawQuery(
            "SELECT * FROM suppliers WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(id)}
        );
    }

    public Cursor searchSuppliers(String query) {

        String search = query == null ? "" : query.trim();
        String pattern = "%" + search + "%";

        return getReadableDatabase().rawQuery(
            "SELECT * FROM suppliers " +
            "WHERE name LIKE ? OR phone LIKE ? OR whatsapp LIKE ? " +
            "OR email LIKE ? OR city LIKE ? OR supplier_code LIKE ? " +
            "ORDER BY name COLLATE NOCASE",
            new String[]{
                pattern, pattern, pattern,
                pattern, pattern, pattern
            }
        );
    }

    public synchronized int deleteSupplier(int id) {

        if (id <= 0) {
            return 0;
        }

        SQLiteDatabase db = getWritableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT COUNT(*) FROM purchases WHERE supplier_id = ?",
            new String[]{String.valueOf(id)}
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
            new String[]{String.valueOf(id)}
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

        if (number <= 0 || number == Integer.MAX_VALUE) {
            throw new IllegalStateException("Purchase number limit reached");
        }

        ContentValues values = new ContentValues();
        values.put("next_number", number + 1);

        int updated = db.update(
            "purchase_counter",
            values,
            "id = 1",
            null
        );

        if (updated != 1) {
            throw new IllegalStateException("Purchase counter update failed");
        }

        return String.format(Locale.US, "PUR-%06d", number);
    }

    // =====================================================
    // SUPPLIER BALANCE HELPER
    // =====================================================

    private double getSupplierBalanceInsideTransaction(
        SQLiteDatabase db,
        int supplierId
    ) {

        Cursor cursor = db.rawQuery(
            "SELECT current_balance FROM suppliers WHERE id = ?",
            new String[]{String.valueOf(supplierId)}
        );

        try {
            return cursor.moveToFirst() ? cursor.getDouble(0) : 0;
        } finally {
            cursor.close();
        }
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
            || !isValidMoney(paidAmount)) {
            result.message = "Invalid purchase information";
            return result;
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();

        try {
            Cursor supplierCursor = db.rawQuery(
                "SELECT name FROM suppliers WHERE id = ?",
                new String[]{String.valueOf(supplierId)}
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
                    || !isValidMoney(item.purchasePrice)) {
                    result.message = "Invalid purchase item";
                    return result;
                }

                Cursor productCursor = db.rawQuery(
                    "SELECT id, name FROM products WHERE sku = ? LIMIT 1",
                    new String[]{item.sku.trim()}
                );

                try {
                    if (!productCursor.moveToFirst()) {
                        result.message = "Product not found: " + item.sku;
                        return result;
                    }

                    PreparedPurchaseItem p = new PreparedPurchaseItem();
                    p.productId = productCursor.getInt(0);
                    p.name = productCursor.getString(1);
                    p.sku = item.sku.trim();
                    p.quantity = item.quantity;
                    p.purchasePrice = item.purchasePrice;

                    prepared.add(p);

                } finally {
                    productCursor.close();
                }

                total += item.quantity * item.purchasePrice;

                if (!isFinite(total)) {
                    result.message = "Purchase total is too large";
                    return result;
                }
            }

            if (paidAmount > total + 0.000001) {
                result.message = "Paid amount cannot exceed purchase total";
                return result;
            }

            double due = Math.max(0, total - paidAmount);
            String purchaseNumber = getNextPurchaseNumber(db);

            ContentValues purchaseValues = new ContentValues();
            purchaseValues.put("purchase_no", purchaseNumber);
            purchaseValues.put("supplier_id", supplierId);
            purchaseValues.put("supplier_name", supplierName);
            purchaseValues.put("total", total);
            purchaseValues.put("paid_amount", paidAmount);
            purchaseValues.put("due_amount", due);
            purchaseValues.put("created_at", getCurrentDate());

            long purchaseId = db.insertOrThrow(
                "purchases", null, purchaseValues
            );

            for (PreparedPurchaseItem item : prepared) {

                double lineTotal = item.quantity * item.purchasePrice;

                ContentValues itemValues = new ContentValues();
                itemValues.put("purchase_id", purchaseId);
                itemValues.put("product_id", item.productId);
                itemValues.put("sku", item.sku);
                itemValues.put("name", item.name);
                itemValues.put("quantity", item.quantity);
                itemValues.put("purchase_price", item.purchasePrice);
                itemValues.put("line_total", lineTotal);

                db.insertOrThrow("purchase_items", null, itemValues);

                Cursor stockCursor = db.rawQuery(
                    "SELECT quantity, purchase_price FROM products WHERE id = ?",
                    new String[]{String.valueOf(item.productId)}
                );

                double oldQuantity;
                double oldPrice;

                try {
                    if (!stockCursor.moveToFirst()) {
                        throw new IllegalStateException("Product disappeared");
                    }

                    oldQuantity = stockCursor.getDouble(0);
                    oldPrice = stockCursor.getDouble(1);

                } finally {
                    stockCursor.close();
                }

                double newQuantity = oldQuantity + item.quantity;

                if (!isFinite(newQuantity)) {
                    throw new IllegalStateException("Stock quantity overflow");
                }

                double averagePrice = newQuantity > 0
                    ? ((oldQuantity * oldPrice) +
                       (item.quantity * item.purchasePrice)) / newQuantity
                    : item.purchasePrice;

                ContentValues stockValues = new ContentValues();
                stockValues.put("quantity", newQuantity);
                stockValues.put("purchase_price", averagePrice);

                int updated = db.update(
                    "products",
                    stockValues,
                    "id = ?",
                    new String[]{String.valueOf(item.productId)}
                );

                if (updated != 1) {
                    throw new IllegalStateException("Stock update failed");
                }

                WarehouseManager.creditDefault(
                    db, item.productId, item.quantity
                );

                InventoryManager.recordPurchase(
                    db, item.productId, item.sku, item.name,
                    item.quantity, oldQuantity, newQuantity,
                    purchaseNumber
                );
            }

            SyncManager.enqueuePurchase(
                db, purchaseId, purchaseNumber, total, paidAmount, due
            );

            if (due > 0.000001) {

                double oldBalance =
                    getSupplierBalanceInsideTransaction(db, supplierId);

                double newBalance = oldBalance + due;

                if (!isFinite(newBalance)) {
                    throw new IllegalStateException("Supplier balance overflow");
                }

                ContentValues supplierValues = new ContentValues();
                supplierValues.put("current_balance", newBalance);

                int supplierUpdated = db.update(
                    "suppliers",
                    supplierValues,
                    "id = ?",
                    new String[]{String.valueOf(supplierId)}
                );

                if (supplierUpdated != 1) {
                    throw new IllegalStateException("Supplier balance update failed");
                }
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

    // =====================================================
    // PURCHASE HISTORY
    // =====================================================

    public Cursor getPurchaseHistory() {
        return getReadableDatabase().rawQuery(
            "SELECT * FROM purchases ORDER BY id DESC",
            null
        );
    }

    public Cursor getPurchaseItems(long purchaseId) {
        return getReadableDatabase().rawQuery(
            "SELECT * FROM purchase_items WHERE purchase_id = ?",
            new String[]{String.valueOf(purchaseId)}
        );
    }

    public Cursor getPurchaseItems(int purchaseId) {
        return getPurchaseItems((long) purchaseId);
    }

    public Cursor getSupplierPurchases(int supplierId) {
        return getReadableDatabase().rawQuery(
            "SELECT * FROM purchases WHERE supplier_id = ? ORDER BY id DESC",
            new String[]{String.valueOf(supplierId)}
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

        return String.format(Locale.US, "CUS-%04d", number);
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

            customerId = db.insertOrThrow("customers", null, values);

            if (Math.abs(openingBalance) > 0.000001) {

                ContentValues transaction = new ContentValues();
                transaction.put("customer_id", customerId);
                transaction.put("transaction_type", "OPENING");
                transaction.put("reference_no", code);
                transaction.put("debit", Math.max(openingBalance, 0));
                transaction.put("credit", Math.max(-openingBalance, 0));
                transaction.put("balance_after", openingBalance);
                transaction.put("notes", "Opening balance");
                transaction.put("created_at", getCurrentDate());

                db.insertOrThrow(
                    "customer_transactions", null, transaction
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

        int result;

        try {
            result = getWritableDatabase().update(
                "customers",
                values,
                "id = ?",
                new String[]{String.valueOf(id)}
            );
        } catch (Exception e) {
            Log.e(TAG, "Customer update failed", e);
            return 0;
        }

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

    // =====================================================
    // CUSTOMER READ METHODS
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
            new String[]{String.valueOf(id)}
        );
    }

    public Cursor searchCustomers(String query) {

        String search = query == null ? "" : query.trim();

        return getReadableDatabase().rawQuery(
            "SELECT * FROM customers " +
            "WHERE name LIKE ? OR phone LIKE ? OR customer_code LIKE ? " +
            "ORDER BY name COLLATE NOCASE",
            new String[]{
                "%" + search + "%",
                "%" + search + "%",
                "%" + search + "%"
            }
        );
    }

    // =====================================================
    // CUSTOMER BALANCE
    // =====================================================

    public double getCustomerOutstanding(int customerId) {

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT current_balance FROM customers WHERE id = ?",
            new String[]{String.valueOf(customerId)}
        );

        try {
            return cursor.moveToFirst() ? cursor.getDouble(0) : 0;
        } finally {
            cursor.close();
        }
    }

    private double getCustomerOutstandingInsideTransaction(
        SQLiteDatabase db,
        int customerId
    ) {

        Cursor cursor = db.rawQuery(
            "SELECT current_balance FROM customers WHERE id = ?",
            new String[]{String.valueOf(customerId)}
        );

        try {
            return cursor.moveToFirst() ? cursor.getDouble(0) : 0;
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
            new String[]{String.valueOf(customerId)}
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
            double balance =
                getCustomerOutstandingInsideTransaction(db, customerId);

            if (balance <= 0 || amount > balance + 0.000001) {
                return false;
            }

            double newBalance = Math.max(0, balance - amount);

            ContentValues customerValues = new ContentValues();
            customerValues.put("current_balance", newBalance);

            int updated = db.update(
                "customers",
                customerValues,
                "id = ?",
                new String[]{String.valueOf(customerId)}
            );

            if (updated != 1) {
                throw new IllegalStateException("Customer not found");
            }

            ContentValues transaction = new ContentValues();
            transaction.put("customer_id", customerId);
            transaction.put("transaction_type", "PAYMENT");
            transaction.put(
                "reference_no",
                "PAY-" + System.currentTimeMillis()
            );
            transaction.put("debit", 0);
            transaction.put("credit", amount);
            transaction.put("balance_after", newBalance);
            transaction.put("notes", notes);
            transaction.put("created_at", getCurrentDate());

            db.insertOrThrow(
                "customer_transactions", null, transaction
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

    // =====================================================
    // DELETE CUSTOMER
    // =====================================================

    public synchronized int deleteCustomer(int id) {

        if (id <= 0) {
            return 0;
        }

        SQLiteDatabase db = getWritableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT " +
            "(SELECT COUNT(*) FROM customer_transactions WHERE customer_id = ?) + " +
            "(SELECT COUNT(*) FROM sales WHERE customer_id = ?)",
            new String[]{String.valueOf(id), String.valueOf(id)}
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
            new String[]{String.valueOf(id)}
        );

        if (result > 0) {
            requestAutomaticBackup();
        }

        return result;
    }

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
            "payment_status TEXT DEFAULT 'PAID')"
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
            "FOREIGN KEY(sale_id) REFERENCES sales(id))"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS bill_counter (" +
            "id INTEGER PRIMARY KEY CHECK(id = 1)," +
            "next_number INTEGER NOT NULL DEFAULT 1)"
        );

        db.execSQL(
            "INSERT OR IGNORE INTO bill_counter " +
            "(id, next_number) VALUES(1, 1)"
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

        if (number <= 0 || number == Integer.MAX_VALUE) {
            throw new IllegalStateException("Invoice number limit reached");
        }

        ContentValues values = new ContentValues();
        values.put("next_number", number + 1);

        int updated = db.update(
            "bill_counter",
            values,
            "id = 1",
            null
        );

        if (updated != 1) {
            throw new IllegalStateException("Invoice counter update failed");
        }

        return String.format(Locale.US, "INV-%06d", number);
    }

    // =====================================================
    // SAVE SALE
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
            || !isValidMoney(paidAmount)) {
            result.message = "Invalid sale information";
            return result;
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();

        try {

            if (customerId < 0) {
                result.message = "Invalid customer";
                return result;
            }

            if (customerId > 0 &&
                !exists(db, "customers", "id", customerId)) {
                result.message = "Customer not found";
                return result;
            }

            List<PreparedItem> prepared = new ArrayList<>();

            double total = 0;
            double totalProfit = 0;

            for (SaleItem item : items) {

                if (item == null || item.quantity <= 0) {
                    result.message = "Invalid sale quantity";
                    return result;
                }

                Cursor productCursor;

                if (item.productId > 0) {
                    productCursor = db.rawQuery(
                        "SELECT * FROM products WHERE id = ? LIMIT 1",
                        new String[]{String.valueOf(item.productId)}
                    );
                } else {
                    productCursor = db.rawQuery(
                        "SELECT * FROM products WHERE sku = ? LIMIT 1",
                        new String[]{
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

                    if (!isValidMoney(purchasePrice)
                        || !isValidMoney(salePrice)
                        || !isValidMoney(stock)
                        || !isValidMoney(salesTax)
                        || !isValidMoney(additionalTax)
                        || !isValidMoney(advanceTax)
                        || !isValidMoney(taxPerUnit)) {
                        result.message = "Invalid product values: " + name;
                        return result;
                    }

                    if (stock + 0.000001 < item.quantity) {
                        result.message = "Insufficient stock: " + name;
                        return result;
                    }

                    double baseAmount = salePrice * item.quantity;
                    double taxAmount = baseAmount * salesTax / 100.0;

                    taxAmount += baseAmount * additionalTax / 100.0;

                    if (applyAdvanceTax == 1) {
                        taxAmount += baseAmount * advanceTax / 100.0;
                    }

                    taxAmount += taxPerUnit * item.quantity;

                    boolean taxIncluded =
                        taxMode != null &&
                        taxMode.equalsIgnoreCase("INCLUDED");

                    double lineTotal = taxIncluded
                        ? baseAmount
                        : baseAmount + taxAmount;

                    double lineProfit =
                        (salePrice - purchasePrice) * item.quantity;

                    if (!isFinite(baseAmount)
                        || !isFinite(taxAmount)
                        || !isFinite(lineTotal)
                        || !isFinite(lineProfit)) {
                        result.message = "Sale amount is too large";
                        return result;
                    }

                    PreparedItem preparedItem = new PreparedItem();

                    preparedItem.productId = id;
                    preparedItem.sku = sku;
                    preparedItem.name = name;
                    preparedItem.quantity = item.quantity;
                    preparedItem.purchasePrice = purchasePrice;
                    preparedItem.salePrice = salePrice;
                    preparedItem.lineTotal = lineTotal;
                    preparedItem.profit = lineProfit;
                    preparedItem.stockBefore = stock;

                    prepared.add(preparedItem);

                    total += lineTotal;
                    totalProfit += lineProfit;

                    if (!isFinite(total) || !isFinite(totalProfit)) {
                        result.message = "Sale total is too large";
                        return result;
                    }

                } finally {
                    productCursor.close();
                }
            }

            if (paidAmount > total + 0.000001) {
                result.message = "Paid amount cannot exceed bill total";
                return result;
            }

            double due = Math.max(0, total - paidAmount);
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

            if (customerId > 0) {
                saleValues.put("customer_id", customerId);
            } else {
                saleValues.putNull("customer_id");
            }

            saleValues.put("paid_amount", paidAmount);
            saleValues.put("due_amount", due);
            saleValues.put("payment_status", paymentStatus);

            long saleId = db.insertOrThrow(
                "sales", null, saleValues
            );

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

                db.insertOrThrow("sale_items", null, itemValues);

                db.execSQL(
                    "UPDATE products " +
                    "SET quantity = quantity - ? " +
                    "WHERE id = ? AND quantity >= ?",
                    new Object[]{
                        item.quantity,
                        item.productId,
                        item.quantity
                    }
                );

                Cursor changedCursor = db.rawQuery("SELECT changes()", null);

                try {
                    if (!changedCursor.moveToFirst()
                        || changedCursor.getInt(0) != 1) {
                        throw new IllegalStateException(
                            "Stock update failed: " + item.name
                        );
                    }
                } finally {
                    changedCursor.close();
                }

                WarehouseManager.debitFromWarehouses(
                    db, item.productId, item.quantity
                );

                InventoryManager.recordSale(
                    db, item.productId, item.sku, item.name,
                    item.quantity, item.stockBefore,
                    item.stockBefore - item.quantity,
                    invoiceNumber
                );
            }

            SyncManager.enqueueSale(
                db, saleId, invoiceNumber, total, paidAmount, due
            );

            if (customerId > 0 && due > 0.000001) {

                double oldBalance =
                    getCustomerOutstandingInsideTransaction(db, customerId);

                double newBalance = oldBalance + due;

                if (!isFinite(newBalance)) {
                    throw new IllegalStateException("Customer balance overflow");
                }

                ContentValues customerValues = new ContentValues();
                customerValues.put("current_balance", newBalance);

                int updated = db.update(
                    "customers",
                    customerValues,
                    "id = ?",
                    new String[]{String.valueOf(customerId)}
                );

                if (updated != 1) {
                    throw new IllegalStateException(
                        "Customer balance update failed"
                    );
                }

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
                    "customer_transactions", null, transaction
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
            new String[]{String.valueOf(saleId)}
        );
    }

    public Cursor searchSales(String query) {

        String search = query == null ? "" : query.trim();

        return getReadableDatabase().rawQuery(
            "SELECT * FROM sales WHERE bill_no LIKE ? ORDER BY id DESC",
            new String[]{"%" + search + "%"}
        );
    }

    public Cursor getSaleById(int saleId) {
        return getReadableDatabase().rawQuery(
            "SELECT * FROM sales WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(saleId)}
        );
    }

    // =====================================================
    // DASHBOARD STATISTICS
    // =====================================================

    public DashboardStats getDashboardStats() {

        DashboardStats stats = new DashboardStats();

        Cursor cursor = getReadableDatabase().rawQuery(
            "SELECT " +
            "IFNULL((SELECT SUM(total) FROM sales " +
            "WHERE date(created_at) = date('now','localtime')), 0)," +

            "IFNULL((SELECT SUM(si.profit) FROM sale_items si " +
            "INNER JOIN sales s ON s.id = si.sale_id " +
            "WHERE date(s.created_at) = date('now','localtime')), 0)," +

            "(SELECT COUNT(*) FROM products)," +

            "(SELECT COUNT(*) FROM products WHERE quantity <= min_stock)",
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
        return getReportStats("2000-01-01", "2999-12-31");
    }

    public ReportStats getReportStats(
        String startDate,
        String endDate
    ) {

        ReportStats stats = new ReportStats();

        if (startDate == null || endDate == null
            || startDate.trim().isEmpty()
            || endDate.trim().isEmpty()
            || startDate.compareTo(endDate) > 0) {
            return stats;
        }

        SQLiteDatabase db = getReadableDatabase();

        Cursor cursor = db.rawQuery(
            "SELECT " +

            "IFNULL((SELECT SUM(total) FROM sales " +
            "WHERE substr(created_at,1,10) BETWEEN ? AND ?),0)," +

            "IFNULL((SELECT SUM(si.profit) FROM sale_items si " +
            "INNER JOIN sales s ON s.id = si.sale_id " +
            "WHERE substr(s.created_at,1,10) BETWEEN ? AND ?),0)," +

            "IFNULL((SELECT SUM(total) FROM purchases " +
            "WHERE substr(created_at,1,10) BETWEEN ? AND ?),0)," +

            "IFNULL((SELECT SUM(paid_amount) FROM sales " +
            "WHERE substr(created_at,1,10) BETWEEN ? AND ?),0)," +

            "IFNULL((SELECT SUM(due_amount) FROM sales " +
            "WHERE substr(created_at,1,10) BETWEEN ? AND ?),0)," +

            "IFNULL((SELECT SUM(paid_amount) FROM purchases " +
            "WHERE substr(created_at,1,10) BETWEEN ? AND ?),0)," +

            "IFNULL((SELECT SUM(due_amount) FROM purchases " +
            "WHERE substr(created_at,1,10) BETWEEN ? AND ?),0)," +

            "IFNULL((SELECT SUM(current_balance) FROM suppliers),0)," +

            "IFNULL((SELECT SUM(current_balance) FROM customers),0)",

            new String[]{
                startDate, endDate,
                startDate, endDate,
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
                stats.totalPaid = cursor.getDouble(3);
                stats.totalDue = cursor.getDouble(4);
                stats.totalPurchasePaid = cursor.getDouble(5);
                stats.totalPurchaseDue = cursor.getDouble(6);
                stats.supplierOutstanding = cursor.getDouble(7);
                stats.customerOutstanding = cursor.getDouble(8);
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
            "SELECT IFNULL(SUM(current_balance),0) FROM suppliers",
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
            "SELECT IFNULL(SUM(current_balance),0) FROM customers",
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
            "SELECT IFNULL(SUM(total),0) FROM sales",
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
            "SELECT IFNULL(SUM(profit),0) FROM sale_items",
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
            "SELECT IFNULL(SUM(total),0) FROM purchases",
            null
        );

        try {
            return cursor.moveToFirst() ? cursor.getDouble(0) : 0;
        } finally {
            cursor.close();
        }
    }

    /**
     * Cache the Business Admin's safe product catalog on this Employee device.
     * Existing purchase cost and other private fields are never overwritten.
     * If the Employee has pending local sales/stock events, preserve local
     * quantities so a catalog refresh cannot undo local offline activity.
     */
    public int applyLanProductCatalog(JSONArray products) {
        if (products == null) return 0;
        SQLiteDatabase db = getWritableDatabase();
        int applied = 0;
        Cursor pending = db.rawQuery(
            "SELECT COUNT(*) FROM sync_outbox WHERE synced = 0 " +
            "AND entity IN ('sale','stock_adjustment')", null);
        boolean preserveLocalQuantity;
        try {
            preserveLocalQuantity = pending.moveToFirst() && pending.getInt(0) > 0;
        } finally {
            pending.close();
        }

        db.beginTransaction();
        try {
            for (int i = 0; i < products.length(); i++) {
                JSONObject product = products.optJSONObject(i);
                if (product == null) continue;
                long remoteId = product.optLong("id", 0);
                String sku = product.optString("sku", "").trim();
                if (sku.isEmpty()) sku = "LAN-" + remoteId;
                String name = product.optString("name", "").trim();
                if (name.isEmpty()) continue;

                ContentValues values = new ContentValues();
                values.put("name", name);
                values.put("sale_price", product.optDouble("sale_price", 0));
                values.put("min_stock", product.optDouble("min_stock", 0));
                values.put("category", product.optString("category", ""));
                values.put("brand", product.optString("brand", ""));
                values.put("barcode", product.optString("barcode", ""));
                values.put("sales_tax", product.optDouble("sales_tax", 0));
                values.put("additional_tax", product.optDouble("additional_tax", 0));
                values.put("advance_tax", product.optDouble("advance_tax", 0));
                values.put("apply_advance_tax", product.optInt("apply_advance_tax", 0));
                values.put("tax_per_unit", product.optDouble("tax_per_unit", 0));
                values.put("tax_mode", product.optString("tax_mode", "EXCLUDED"));
                if (!preserveLocalQuantity) {
                    values.put("quantity", product.optDouble("quantity", 0));
                }

                Cursor existing = db.rawQuery(
                    "SELECT id FROM products WHERE sku = ? LIMIT 1",
                    new String[]{sku});
                boolean found;
                try {
                    found = existing.moveToFirst();
                } finally {
                    existing.close();
                }
                if (found) {
                    db.update("products", values, "sku = ?", new String[]{sku});
                } else {
                    values.put("sku", sku);
                    if (preserveLocalQuantity) values.put("quantity", 0);
                    db.insert("products", null, values);
                }
                applied++;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return applied;
    }

    // =====================================================
    // PRODUCT COUNTS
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
    // CLOSE DATABASE
    // =====================================================

    @Override
    public synchronized void close() {
        super.close();
    }
}
