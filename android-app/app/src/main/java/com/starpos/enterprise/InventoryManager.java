package com.starpos.enterprise;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Inventory management: stock movement history, stock adjustments with
 * reasons, low/out-of-stock alerts, valuation and stock reports.
 *
 * The products table remains the single source of total stock
 * (products.quantity). WarehouseManager keeps per-warehouse allocation in
 * sync. This class only records the audit trail in stock_movements and
 * performs safe adjustment transactions.
 */
public class InventoryManager {

    private static final String TAG = "STAR_POS_INVENTORY";

    public static final String TYPE_OPENING = "OPENING";
    public static final String TYPE_SALE = "SALE";
    public static final String TYPE_PURCHASE = "PURCHASE";
    public static final String TYPE_ADJUSTMENT = "ADJUSTMENT";
    public static final String TYPE_EDIT = "EDIT";
    public static final String TYPE_DELETE = "DELETE";

    public static final String[] ADJUSTMENT_REASONS = {
        "Physical Count Correction",
        "Damaged Goods",
        "Expired Goods",
        "Theft / Lost",
        "Returned To Supplier",
        "Customer Return",
        "Sample / Promotion",
        "Data Correction",
        "Other"
    };

    private InventoryManager() {
    }

    // =====================================================
    // MODELS
    // =====================================================

    public static class ProductRow {
        public long id;
        public String sku;
        public String name;
        public String barcode;
        public double quantity;
        public double minStock;
        public double purchasePrice;
        public double salePrice;
        public double packSize;
        public String category;

        public double costValue() {
            return quantity * purchasePrice;
        }

        public double retailValue() {
            return quantity * salePrice;
        }
    }

    public static class Movement {
        public long id;
        public long productId;
        public String sku;
        public String productName;
        public String movementType;
        public double quantityChange;
        public double stockBefore;
        public double stockAfter;
        public String referenceNo;
        public String reason;
        public String note;
        public String createdAt;
    }

    public static class Valuation {
        public int productCount;
        public double totalUnits;
        public double costValue;
        public double retailValue;

        public double potentialProfit() {
            return retailValue - costValue;
        }
    }

    public static class CategoryValue {
        public String category;
        public int productCount;
        public double units;
        public double costValue;
        public double retailValue;
    }

    public static class MovementSummary {
        public String movementType;
        public int movementCount;
        public double netQuantity;
    }

    public static class AdjustmentResult {
        public boolean success;
        public String message;
    }

    // =====================================================
    // SCHEMA
    // =====================================================

    public static void createTables(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS stock_movements (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "product_id INTEGER," +
            "sku TEXT," +
            "product_name TEXT," +
            "movement_type TEXT NOT NULL," +
            "quantity_change REAL DEFAULT 0," +
            "stock_before REAL DEFAULT 0," +
            "stock_after REAL DEFAULT 0," +
            "reference_no TEXT," +
            "reason TEXT," +
            "note TEXT," +
            "created_at TEXT)"
        );

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_stock_movements_product " +
            "ON stock_movements(product_id)"
        );

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_stock_movements_date " +
            "ON stock_movements(created_at)"
        );

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_stock_movements_type " +
            "ON stock_movements(movement_type)"
        );

        seedOpeningBalances(db);
    }

    /**
     * Existing products (from before this module existed) get one OPENING
     * movement so history and valuation reports start from a known point.
     * Only inserts into the new table, never touches products.
     */
    private static void seedOpeningBalances(SQLiteDatabase db) {

        db.execSQL(
            "INSERT INTO stock_movements " +
            "(product_id, sku, product_name, movement_type, " +
            "quantity_change, stock_before, stock_after, " +
            "reference_no, reason, note, created_at) " +
            "SELECT p.id, p.sku, p.name, 'OPENING', p.quantity, 0, " +
            "p.quantity, 'MIGRATION', 'Opening balance', " +
            "'Existing stock at inventory module setup', ? " +
            "FROM products p " +
            "WHERE NOT EXISTS (" +
            "SELECT 1 FROM stock_movements m WHERE m.product_id = p.id)",
            new Object[]{now()}
        );
    }

    // =====================================================
    // RECORDING
    // =====================================================

    public static void record(
        SQLiteDatabase db,
        long productId,
        String sku,
        String productName,
        String movementType,
        double quantityChange,
        double stockBefore,
        double stockAfter,
        String referenceNo,
        String reason,
        String note
    ) {

        if (db == null || movementType == null) {
            return;
        }

        try {
            ContentValues values = new ContentValues();
            values.put("product_id", productId);
            values.put("sku", safe(sku));
            values.put("product_name", safe(productName));
            values.put("movement_type", movementType);
            values.put("quantity_change", quantityChange);
            values.put("stock_before", stockBefore);
            values.put("stock_after", stockAfter);
            values.put("reference_no", safe(referenceNo));
            values.put("reason", safe(reason));
            values.put("note", safe(note));
            values.put("created_at", now());

            db.insertOrThrow("stock_movements", null, values);

        } catch (Exception e) {
            // Never break a sale/purchase because of history recording,
            // but a caller inside a transaction will still see failures.
            Log.e(TAG, "Stock movement record failed", e);
        }
    }

    public static void recordOpening(
        SQLiteDatabase db,
        long productId,
        String sku,
        String name,
        double quantity
    ) {
        record(
            db, productId, sku, name, TYPE_OPENING,
            quantity, 0, quantity,
            "OPENING", "Opening stock", null
        );
    }

    public static void recordSale(
        SQLiteDatabase db,
        long productId,
        String sku,
        String name,
        double quantity,
        double stockBefore,
        double stockAfter,
        String billNo
    ) {
        record(
            db, productId, sku, name, TYPE_SALE,
            -quantity, stockBefore, stockAfter,
            billNo, "Sale", null
        );
    }

    public static void recordPurchase(
        SQLiteDatabase db,
        long productId,
        String sku,
        String name,
        double quantity,
        double stockBefore,
        double stockAfter,
        String purchaseNo
    ) {
        record(
            db, productId, sku, name, TYPE_PURCHASE,
            quantity, stockBefore, stockAfter,
            purchaseNo, "Purchase", null
        );
    }

    public static void recordAdjustment(
        SQLiteDatabase db,
        long productId,
        String sku,
        String name,
        double delta,
        double stockBefore,
        double stockAfter,
        String reason,
        String note
    ) {
        record(
            db, productId, sku, name, TYPE_ADJUSTMENT,
            delta, stockBefore, stockAfter,
            "ADJ-" + System.currentTimeMillis(),
            reason, note
        );
    }

    public static void recordEdit(
        SQLiteDatabase db,
        long productId,
        String sku,
        String name,
        double delta,
        double stockBefore,
        double stockAfter
    ) {
        record(
            db, productId, sku, name, TYPE_EDIT,
            delta, stockBefore, stockAfter,
            "EDIT", "Product edit", "Quantity changed while editing product"
        );
    }

    public static void recordDelete(
        SQLiteDatabase db,
        long productId,
        String sku,
        String name,
        double stockBefore
    ) {
        record(
            db, productId, sku, name, TYPE_DELETE,
            -stockBefore, stockBefore, 0,
            "DELETE", "Product deleted", null
        );
    }

    // =====================================================
    // STOCK ADJUSTMENT
    // =====================================================

    public static AdjustmentResult adjustStock(
        SQLiteDatabase db,
        long productId,
        double newQuantity,
        String reason,
        String note
    ) {

        AdjustmentResult result = new AdjustmentResult();

        if (db == null || productId <= 0) {
            result.message = "Select a product";
            return result;
        }

        if (Double.isNaN(newQuantity) || Double.isInfinite(newQuantity)
            || newQuantity < 0) {
            result.message = "Quantity must be zero or more";
            return result;
        }

        if (reason == null || reason.trim().isEmpty()) {
            result.message = "Select a reason for the adjustment";
            return result;
        }

        Cursor c = db.rawQuery(
            "SELECT sku, name, quantity FROM products WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(productId)}
        );

        String sku;
        String name;
        double stockBefore;

        try {
            if (!c.moveToFirst()) {
                result.message = "Product not found";
                return result;
            }
            sku = c.getString(0);
            name = c.getString(1);
            stockBefore = c.getDouble(2);
        } finally {
            c.close();
        }

        double delta = newQuantity - stockBefore;

        if (Math.abs(delta) < 0.000001) {
            result.message = "Stock is already " + formatQty(newQuantity);
            return result;
        }

        db.beginTransaction();

        try {
            ContentValues values = new ContentValues();
            values.put("quantity", newQuantity);

            int updated = db.update(
                "products",
                values,
                "id = ?",
                new String[]{String.valueOf(productId)}
            );

            if (updated != 1) {
                throw new IllegalStateException("Product update failed");
            }

            WarehouseManager.adjustDefaultForDelta(db, productId, delta);

            recordAdjustment(
                db, productId, sku, name, delta,
                stockBefore, newQuantity, reason, note
            );

            SyncManager.enqueueAdjustment(
                db, productId, delta, newQuantity, reason
            );

            db.setTransactionSuccessful();

            result.success = true;
            result.message = "Stock adjusted: "
                + formatQty(stockBefore) + " -> " + formatQty(newQuantity);

        } catch (Exception e) {
            Log.e(TAG, "Stock adjustment failed", e);
            result.success = false;
            result.message = "Adjustment failed: " + e.getMessage();

        } finally {
            db.endTransaction();
        }

        return result;
    }

    // =====================================================
    // PRODUCT QUERIES
    // =====================================================

    public static ProductRow findProduct(
        SQLiteDatabase db,
        String code
    ) {
        String search = code == null ? "" : code.trim();
        if (search.isEmpty()) {
            return null;
        }

        Cursor c = db.rawQuery(
            "SELECT id, sku, name, barcode, quantity, min_stock, " +
            "purchase_price, sale_price, pack_size, category " +
            "FROM products " +
            "WHERE sku = ? OR barcode = ? OR name = ? " +
            "ORDER BY CASE WHEN sku = ? THEN 0 WHEN barcode = ? THEN 1 ELSE 2 END " +
            "LIMIT 1",
            new String[]{search, search, search, search, search}
        );

        try {
            return c.moveToFirst() ? readProductRow(c) : null;
        } finally {
            c.close();
        }
    }

    public static List<ProductRow> searchProductRows(
        SQLiteDatabase db,
        String query,
        int limit
    ) {
        List<ProductRow> list = new ArrayList<>();
        String search = query == null ? "" : query.trim();
        String like = "%" + search + "%";
        int max = limit <= 0 ? 200 : limit;

        Cursor c = db.rawQuery(
            "SELECT id, sku, name, barcode, quantity, min_stock, " +
            "purchase_price, sale_price, pack_size, category " +
            "FROM products " +
            "WHERE ? = '' OR sku LIKE ? OR name LIKE ? OR barcode LIKE ? " +
            "ORDER BY name COLLATE NOCASE ASC LIMIT " + max,
            new String[]{search, like, like, like}
        );

        try {
            while (c.moveToNext()) {
                list.add(readProductRow(c));
            }
        } finally {
            c.close();
        }

        return list;
    }

    private static ProductRow readProductRow(Cursor c) {
        ProductRow p = new ProductRow();
        p.id = c.getLong(0);
        p.sku = c.getString(1);
        p.name = c.getString(2);
        p.barcode = c.getString(3);
        p.quantity = c.getDouble(4);
        p.minStock = c.getDouble(5);
        p.purchasePrice = c.getDouble(6);
        p.salePrice = c.getDouble(7);
        p.packSize = c.getDouble(8) <= 0 ? 1 : c.getDouble(8);
        p.category = c.getString(9);
        return p;
    }

    public static List<ProductRow> getLowStockProducts(SQLiteDatabase db) {
        return queryProducts(
            db,
            "WHERE quantity > 0 AND quantity <= min_stock"
        );
    }

    public static List<ProductRow> getOutOfStockProducts(SQLiteDatabase db) {
        return queryProducts(
            db,
            "WHERE quantity <= 0"
        );
    }

    private static List<ProductRow> queryProducts(
        SQLiteDatabase db,
        String where
    ) {
        List<ProductRow> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT id, sku, name, barcode, quantity, min_stock, " +
            "purchase_price, sale_price, pack_size, category " +
            "FROM products " + where +
            " ORDER BY name COLLATE NOCASE ASC",
            null
        );

        try {
            while (c.moveToNext()) {
                list.add(readProductRow(c));
            }
        } finally {
            c.close();
        }

        return list;
    }

    // =====================================================
    // VALUATION
    // =====================================================

    public static Valuation getValuation(SQLiteDatabase db) {
        Valuation v = new Valuation();

        Cursor c = db.rawQuery(
            "SELECT COUNT(*), IFNULL(SUM(quantity), 0), " +
            "IFNULL(SUM(quantity * purchase_price), 0), " +
            "IFNULL(SUM(quantity * sale_price), 0) FROM products",
            null
        );

        try {
            if (c.moveToFirst()) {
                v.productCount = c.getInt(0);
                v.totalUnits = c.getDouble(1);
                v.costValue = c.getDouble(2);
                v.retailValue = c.getDouble(3);
            }
        } finally {
            c.close();
        }

        return v;
    }

    public static List<CategoryValue> getValuationByCategory(
        SQLiteDatabase db
    ) {
        List<CategoryValue> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT CASE WHEN category IS NULL OR TRIM(category) = '' " +
            "THEN 'Uncategorized' ELSE category END AS cat, " +
            "COUNT(*), IFNULL(SUM(quantity), 0), " +
            "IFNULL(SUM(quantity * purchase_price), 0), " +
            "IFNULL(SUM(quantity * sale_price), 0) " +
            "FROM products GROUP BY cat " +
            "ORDER BY SUM(quantity * purchase_price) DESC",
            null
        );

        try {
            while (c.moveToNext()) {
                CategoryValue cv = new CategoryValue();
                cv.category = c.getString(0);
                cv.productCount = c.getInt(1);
                cv.units = c.getDouble(2);
                cv.costValue = c.getDouble(3);
                cv.retailValue = c.getDouble(4);
                list.add(cv);
            }
        } finally {
            c.close();
        }

        return list;
    }

    // =====================================================
    // MOVEMENT HISTORY
    // =====================================================

    public static List<Movement> getMovements(
        SQLiteDatabase db,
        long productId,
        int limit
    ) {
        List<Movement> list = new ArrayList<>();
        int max = limit <= 0 ? 200 : limit;

        String sql;
        String[] args;

        if (productId > 0) {
            sql = "SELECT id, product_id, sku, product_name, movement_type, " +
                "quantity_change, stock_before, stock_after, reference_no, " +
                "reason, note, created_at FROM stock_movements " +
                "WHERE product_id = ? ORDER BY id DESC LIMIT " + max;
            args = new String[]{String.valueOf(productId)};
        } else {
            sql = "SELECT id, product_id, sku, product_name, movement_type, " +
                "quantity_change, stock_before, stock_after, reference_no, " +
                "reason, note, created_at FROM stock_movements " +
                "ORDER BY id DESC LIMIT " + max;
            args = null;
        }

        Cursor c = db.rawQuery(sql, args);

        try {
            while (c.moveToNext()) {
                Movement m = new Movement();
                m.id = c.getLong(0);
                m.productId = c.getLong(1);
                m.sku = c.getString(2);
                m.productName = c.getString(3);
                m.movementType = c.getString(4);
                m.quantityChange = c.getDouble(5);
                m.stockBefore = c.getDouble(6);
                m.stockAfter = c.getDouble(7);
                m.referenceNo = c.getString(8);
                m.reason = c.getString(9);
                m.note = c.getString(10);
                m.createdAt = c.getString(11);
                list.add(m);
            }
        } finally {
            c.close();
        }

        return list;
    }

    // =====================================================
    // STOCK REPORT
    // =====================================================

    public static List<MovementSummary> getMovementSummary(
        SQLiteDatabase db,
        String startDate,
        String endDate
    ) {
        List<MovementSummary> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT movement_type, COUNT(*), IFNULL(SUM(quantity_change), 0) " +
            "FROM stock_movements " +
            "WHERE substr(created_at, 1, 10) BETWEEN ? AND ? " +
            "GROUP BY movement_type ORDER BY movement_type",
            new String[]{startDate, endDate}
        );

        try {
            while (c.moveToNext()) {
                MovementSummary s = new MovementSummary();
                s.movementType = c.getString(0);
                s.movementCount = c.getInt(1);
                s.netQuantity = c.getDouble(2);
                list.add(s);
            }
        } finally {
            c.close();
        }

        return list;
    }

    public static int getMovementCount(
        SQLiteDatabase db,
        String startDate,
        String endDate
    ) {
        Cursor c = db.rawQuery(
            "SELECT COUNT(*) FROM stock_movements " +
            "WHERE substr(created_at, 1, 10) BETWEEN ? AND ?",
            new String[]{startDate, endDate}
        );
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public static int getLowStockCount(SQLiteDatabase db) {
        return countQuery(
            db,
            "SELECT COUNT(*) FROM products " +
            "WHERE quantity > 0 AND quantity <= min_stock"
        );
    }

    public static int getOutOfStockCount(SQLiteDatabase db) {
        return countQuery(
            db,
            "SELECT COUNT(*) FROM products WHERE quantity <= 0"
        );
    }

    private static int countQuery(SQLiteDatabase db, String sql) {
        Cursor c = db.rawQuery(sql, null);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    // =====================================================
    // PACK SIZE & FORMATTING
    // =====================================================

    public static String describeStock(double quantity, double packSize) {
        String base = formatQty(quantity) + " units";

        if (packSize <= 1.000001) {
            return base;
        }

        double packs = quantity / packSize;
        return base + " (" + formatQty(packs) + " packs of "
            + formatQty(packSize) + ")";
    }

    public static double packCount(double quantity, double packSize) {
        if (packSize <= 0) {
            return quantity;
        }
        return quantity / packSize;
    }

    public static String formatQty(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.000001) {
            return String.valueOf((long) Math.rint(value));
        }
        return String.format(Locale.US, "%.2f", value);
    }

    public static String formatMoney(double value) {
        return String.format(Locale.US, "Rs. %.2f", value);
    }

    public static String typeLabel(String type) {
        if (TYPE_OPENING.equals(type)) return "Opening";
        if (TYPE_SALE.equals(type)) return "Sale";
        if (TYPE_PURCHASE.equals(type)) return "Purchase";
        if (TYPE_ADJUSTMENT.equals(type)) return "Adjustment";
        if (TYPE_EDIT.equals(type)) return "Edit";
        if (TYPE_DELETE.equals(type)) return "Delete";
        return type == null ? "-" : type;
    }

    // =====================================================
    // HELPERS
    // =====================================================

    private static String now() {
        return new SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss", Locale.US
        ).format(new Date());
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
