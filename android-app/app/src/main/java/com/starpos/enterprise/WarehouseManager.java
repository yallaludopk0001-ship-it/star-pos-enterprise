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
 * Branch, warehouse and stock-transfer management.
 *
 * Total product quantity stays in {@code products.quantity}. The sum of a
 * product's rows in {@code warehouse_stock} is kept in sync with that total:
 * new stock and purchases go to the default warehouse, sales deduct from the
 * default warehouse first and then from other warehouses, and transfers only
 * move quantity between warehouses.
 */
public class WarehouseManager {

    private static final String TAG = "STAR_POS_WAREHOUSE";

    public static final String DEFAULT_BRANCH_CODE = "BR-MAIN";
    public static final String DEFAULT_WAREHOUSE_CODE = "WH-MAIN";

    private WarehouseManager() {
    }

    // =====================================================
    // MODELS
    // =====================================================

    public static class Branch {
        public long id;
        public String code;
        public String name;
        public String address;
        public String phone;
        public String manager;
        public String createdAt;
        public int warehouseCount;
    }

    public static class Warehouse {
        public long id;
        public String code;
        public String name;
        public long branchId;
        public String branchName;
        public String location;
        public String manager;
        public String phone;
        public String createdAt;
        public double stockUnits;
    }

    public static class WarehouseStock {
        public long productId;
        public String sku;
        public String name;
        public double quantity;
        public double minStock;
        public double salePrice;
    }

    public static class Transfer {
        public long id;
        public String transferNo;
        public long fromWarehouseId;
        public String fromWarehouseName;
        public long toWarehouseId;
        public String toWarehouseName;
        public long productId;
        public String productSku;
        public String productName;
        public double quantity;
        public String note;
        public String createdAt;
    }

    public static class TransferResult {
        public boolean success;
        public String message;
    }

    // =====================================================
    // SCHEMA
    // =====================================================

    public static void createTables(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS branches (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "code TEXT UNIQUE," +
            "name TEXT NOT NULL," +
            "address TEXT," +
            "phone TEXT," +
            "manager TEXT," +
            "is_active INTEGER DEFAULT 1," +
            "created_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS warehouses (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "code TEXT UNIQUE," +
            "name TEXT NOT NULL," +
            "branch_id INTEGER," +
            "location TEXT," +
            "manager TEXT," +
            "phone TEXT," +
            "is_active INTEGER DEFAULT 1," +
            "created_at TEXT," +
            "FOREIGN KEY(branch_id) REFERENCES branches(id))"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS warehouse_stock (" +
            "warehouse_id INTEGER NOT NULL," +
            "product_id INTEGER NOT NULL," +
            "quantity REAL DEFAULT 0," +
            "updated_at TEXT," +
            "PRIMARY KEY(warehouse_id, product_id)," +
            "FOREIGN KEY(warehouse_id) REFERENCES warehouses(id)," +
            "FOREIGN KEY(product_id) REFERENCES products(id))"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS stock_transfers (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "transfer_no TEXT UNIQUE," +
            "from_warehouse_id INTEGER," +
            "to_warehouse_id INTEGER," +
            "product_id INTEGER," +
            "product_sku TEXT," +
            "product_name TEXT," +
            "quantity REAL DEFAULT 0," +
            "note TEXT," +
            "created_at TEXT)"
        );

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_warehouses_branch " +
            "ON warehouses(branch_id)"
        );

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_warehouse_stock_product " +
            "ON warehouse_stock(product_id)"
        );

        ensureDefaultBranchAndWarehouse(db);
        syncMissingProductStocks(db);
    }

    private static String now() {
        return new SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss", Locale.US
        ).format(new Date());
    }

    public static void ensureDefaultBranchAndWarehouse(SQLiteDatabase db) {

        long branchId = -1;

        Cursor branchCursor = db.rawQuery(
            "SELECT id FROM branches WHERE code = ? LIMIT 1",
            new String[]{DEFAULT_BRANCH_CODE}
        );

        try {
            if (branchCursor.moveToFirst()) {
                branchId = branchCursor.getLong(0);
            }
        } finally {
            branchCursor.close();
        }

        if (branchId <= 0) {
            ContentValues branch = new ContentValues();
            branch.put("code", DEFAULT_BRANCH_CODE);
            branch.put("name", "Main Branch");
            branch.put("is_active", 1);
            branch.put("created_at", now());

            try {
                branchId = db.insertOrThrow("branches", null, branch);
            } catch (Exception e) {
                branchId = findBranchIdByCode(db, DEFAULT_BRANCH_CODE);
            }
        }

        if (branchId <= 0) {
            return;
        }

        if (findWarehouseIdByCode(db, DEFAULT_WAREHOUSE_CODE) <= 0) {
            ContentValues warehouse = new ContentValues();
            warehouse.put("code", DEFAULT_WAREHOUSE_CODE);
            warehouse.put("name", "Main Warehouse");
            warehouse.put("branch_id", branchId);
            warehouse.put("is_active", 1);
            warehouse.put("created_at", now());

            try {
                db.insertOrThrow("warehouses", null, warehouse);
            } catch (Exception e) {
                Log.e(TAG, "Default warehouse creation failed", e);
            }
        }
    }

    private static long findBranchIdByCode(SQLiteDatabase db, String code) {
        Cursor c = db.rawQuery(
            "SELECT id FROM branches WHERE code = ? LIMIT 1",
            new String[]{code}
        );
        try {
            return c.moveToFirst() ? c.getLong(0) : -1;
        } finally {
            c.close();
        }
    }

    private static long findWarehouseIdByCode(SQLiteDatabase db, String code) {
        Cursor c = db.rawQuery(
            "SELECT id FROM warehouses WHERE code = ? LIMIT 1",
            new String[]{code}
        );
        try {
            return c.moveToFirst() ? c.getLong(0) : -1;
        } finally {
            c.close();
        }
    }

    private static long getDefaultWarehouseId(SQLiteDatabase db) {
        long id = findWarehouseIdByCode(db, DEFAULT_WAREHOUSE_CODE);
        if (id <= 0) {
            ensureDefaultBranchAndWarehouse(db);
            id = findWarehouseIdByCode(db, DEFAULT_WAREHOUSE_CODE);
        }
        return id;
    }

    /**
     * Any product that has no warehouse allocation yet is placed in the
     * default warehouse with its full current quantity.
     */
    public static void syncMissingProductStocks(SQLiteDatabase db) {

        long defaultId = getDefaultWarehouseId(db);
        if (defaultId <= 0) {
            return;
        }

        db.execSQL(
            "INSERT OR IGNORE INTO warehouse_stock " +
            "(warehouse_id, product_id, quantity, updated_at) " +
            "SELECT ?, id, quantity, ? FROM products",
            new Object[]{defaultId, now()}
        );
    }

    // =====================================================
    // SYNC HOOKS (called by ProductDatabaseHelper)
    // =====================================================

    public static void creditDefault(
        SQLiteDatabase db,
        long productId,
        double quantity
    ) {
        if (productId <= 0 || !(quantity > 0)) {
            return;
        }

        long defaultId = getDefaultWarehouseId(db);
        if (defaultId <= 0) {
            return;
        }

        addStock(db, defaultId, productId, quantity);
    }

    private static void addStock(
        SQLiteDatabase db,
        long warehouseId,
        long productId,
        double delta
    ) {
        if (!(delta > 0)) {
            return;
        }

        double current = 0;
        boolean exists = false;

        Cursor c = db.rawQuery(
            "SELECT quantity FROM warehouse_stock " +
            "WHERE warehouse_id = ? AND product_id = ? LIMIT 1",
            new String[]{
                String.valueOf(warehouseId),
                String.valueOf(productId)
            }
        );

        try {
            if (c.moveToFirst()) {
                current = c.getDouble(0);
                exists = true;
            }
        } finally {
            c.close();
        }

        if (exists) {
            ContentValues update = new ContentValues();
            update.put("quantity", current + delta);
            update.put("updated_at", now());

            db.update(
                "warehouse_stock",
                update,
                "warehouse_id = ? AND product_id = ?",
                new String[]{
                    String.valueOf(warehouseId),
                    String.valueOf(productId)
                }
            );
        } else {
            ContentValues insert = new ContentValues();
            insert.put("warehouse_id", warehouseId);
            insert.put("product_id", productId);
            insert.put("quantity", delta);
            insert.put("updated_at", now());

            db.insertWithOnConflict(
                "warehouse_stock",
                null,
                insert,
                SQLiteDatabase.CONFLICT_REPLACE
            );
        }
    }

    public static void debitFromWarehouses(
        SQLiteDatabase db,
        long productId,
        double quantity
    ) {
        if (productId <= 0 || !(quantity > 0)) {
            return;
        }

        long defaultId = getDefaultWarehouseId(db);
        double remaining = quantity;
        List<Long> ids = new ArrayList<>();
        List<Double> quantities = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT warehouse_id, quantity FROM warehouse_stock " +
            "WHERE product_id = ? AND quantity > 0 " +
            "ORDER BY CASE WHEN warehouse_id = ? THEN 0 ELSE 1 END, warehouse_id",
            new String[]{
                String.valueOf(productId),
                String.valueOf(defaultId)
            }
        );

        try {
            while (c.moveToNext()) {
                ids.add(c.getLong(0));
                quantities.add(c.getDouble(1));
            }
        } finally {
            c.close();
        }

        for (int i = 0; i < ids.size() && remaining > 0.000001; i++) {
            long wid = ids.get(i);
            double available = quantities.get(i);
            double take = Math.min(available, remaining);
            double left = available - take;

            ContentValues values = new ContentValues();
            values.put("quantity", left);
            values.put("updated_at", now());

            db.update(
                "warehouse_stock",
                values,
                "warehouse_id = ? AND product_id = ?",
                new String[]{
                    String.valueOf(wid),
                    String.valueOf(productId)
                }
            );

            remaining -= take;
        }
    }

    public static void adjustDefaultForDelta(
        SQLiteDatabase db,
        long productId,
        double delta
    ) {
        if (productId <= 0 || Math.abs(delta) < 0.000001) {
            return;
        }
        if (delta > 0) {
            creditDefault(db, productId, delta);
        } else {
            debitFromWarehouses(db, productId, -delta);
        }
    }

    public static void deleteProductStock(SQLiteDatabase db, long productId) {
        if (productId <= 0) {
            return;
        }
        db.delete(
            "warehouse_stock",
            "product_id = ?",
            new String[]{String.valueOf(productId)}
        );
    }

    // =====================================================
    // BRANCHES
    // =====================================================

    public static long addBranch(
        SQLiteDatabase db,
        String name,
        String address,
        String phone,
        String manager
    ) {
        if (name == null || name.trim().isEmpty()) {
            return -1;
        }

        String code = nextBranchCode(db);

        ContentValues values = new ContentValues();
        values.put("code", code);
        values.put("name", name.trim());
        values.put("address", safe(address));
        values.put("phone", safe(phone));
        values.put("manager", safe(manager));
        values.put("is_active", 1);
        values.put("created_at", now());

        try {
            return db.insertOrThrow("branches", null, values);
        } catch (Exception e) {
            Log.e(TAG, "Branch insert failed", e);
            return -1;
        }
    }

    private static String nextBranchCode(SQLiteDatabase db) {
        long next = nextId(db, "branches");
        String code;
        int guard = 0;
        do {
            code = String.format(Locale.US, "BR-%03d", next++);
            guard++;
        } while (codeExists(db, "branches", "code", code) && guard < 10000);
        return code;
    }

    public static boolean updateBranch(
        SQLiteDatabase db,
        long id,
        String name,
        String address,
        String phone,
        String manager
    ) {
        if (id <= 0 || name == null || name.trim().isEmpty()) {
            return false;
        }

        ContentValues values = new ContentValues();
        values.put("name", name.trim());
        values.put("address", safe(address));
        values.put("phone", safe(phone));
        values.put("manager", safe(manager));

        return db.update(
            "branches", values, "id = ?", new String[]{String.valueOf(id)}
        ) > 0;
    }

    public static boolean deleteBranch(SQLiteDatabase db, long id) {
        if (id <= 0) {
            return false;
        }

        long warehouseCount = countRows(
            db,
            "SELECT COUNT(*) FROM warehouses WHERE branch_id = ?",
            new String[]{String.valueOf(id)}
        );

        if (warehouseCount > 0) {
            return false;
        }

        return db.delete(
            "branches", "id = ?", new String[]{String.valueOf(id)}
        ) > 0;
    }

    public static List<Branch> getBranches(SQLiteDatabase db) {
        List<Branch> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT b.id, b.code, b.name, b.address, b.phone, b.manager, " +
            "b.created_at, " +
            "(SELECT COUNT(*) FROM warehouses w WHERE w.branch_id = b.id) " +
            "FROM branches b ORDER BY b.id ASC",
            null
        );

        try {
            while (c.moveToNext()) {
                Branch b = new Branch();
                b.id = c.getLong(0);
                b.code = c.getString(1);
                b.name = c.getString(2);
                b.address = c.getString(3);
                b.phone = c.getString(4);
                b.manager = c.getString(5);
                b.createdAt = c.getString(6);
                b.warehouseCount = c.getInt(7);
                list.add(b);
            }
        } finally {
            c.close();
        }

        return list;
    }

    // =====================================================
    // WAREHOUSES
    // =====================================================

    public static long addWarehouse(
        SQLiteDatabase db,
        String name,
        long branchId,
        String location,
        String manager,
        String phone
    ) {
        if (name == null || name.trim().isEmpty() || branchId <= 0) {
            return -1;
        }

        if (!rowExists(db, "branches", branchId)) {
            return -1;
        }

        String code = nextWarehouseCode(db);

        ContentValues values = new ContentValues();
        values.put("code", code);
        values.put("name", name.trim());
        values.put("branch_id", branchId);
        values.put("location", safe(location));
        values.put("manager", safe(manager));
        values.put("phone", safe(phone));
        values.put("is_active", 1);
        values.put("created_at", now());

        try {
            return db.insertOrThrow("warehouses", null, values);
        } catch (Exception e) {
            Log.e(TAG, "Warehouse insert failed", e);
            return -1;
        }
    }

    private static String nextWarehouseCode(SQLiteDatabase db) {
        long next = nextId(db, "warehouses");
        String code;
        int guard = 0;
        do {
            code = String.format(Locale.US, "WH-%03d", next++);
            guard++;
        } while (codeExists(db, "warehouses", "code", code) && guard < 10000);
        return code;
    }

    public static boolean updateWarehouse(
        SQLiteDatabase db,
        long id,
        String name,
        long branchId,
        String location,
        String manager,
        String phone
    ) {
        if (id <= 0 || name == null || name.trim().isEmpty()
            || branchId <= 0 || !rowExists(db, "branches", branchId)) {
            return false;
        }

        ContentValues values = new ContentValues();
        values.put("name", name.trim());
        values.put("branch_id", branchId);
        values.put("location", safe(location));
        values.put("manager", safe(manager));
        values.put("phone", safe(phone));

        return db.update(
            "warehouses", values, "id = ?", new String[]{String.valueOf(id)}
        ) > 0;
    }

    public static boolean deleteWarehouse(SQLiteDatabase db, long id) {
        if (id <= 0) {
            return false;
        }

        Cursor c = db.rawQuery(
            "SELECT code FROM warehouses WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(id)}
        );
        try {
            if (c.moveToFirst()
                && DEFAULT_WAREHOUSE_CODE.equals(c.getString(0))) {
                return false;
            }
        } finally {
            c.close();
        }

        double stock = 0;
        Cursor stockCursor = db.rawQuery(
            "SELECT IFNULL(SUM(quantity), 0) FROM warehouse_stock " +
            "WHERE warehouse_id = ?",
            new String[]{String.valueOf(id)}
        );
        try {
            if (stockCursor.moveToFirst()) {
                stock = stockCursor.getDouble(0);
            }
        } finally {
            stockCursor.close();
        }

        if (stock > 0.000001) {
            return false;
        }

        long transfers = countRows(
            db,
            "SELECT COUNT(*) FROM stock_transfers " +
            "WHERE from_warehouse_id = ? OR to_warehouse_id = ?",
            new String[]{String.valueOf(id), String.valueOf(id)}
        );
        if (transfers > 0) {
            return false;
        }

        db.delete(
            "warehouse_stock",
            "warehouse_id = ?",
            new String[]{String.valueOf(id)}
        );

        return db.delete(
            "warehouses", "id = ?", new String[]{String.valueOf(id)}
        ) > 0;
    }

    public static List<Warehouse> getWarehouses(SQLiteDatabase db) {
        List<Warehouse> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT w.id, w.code, w.name, w.branch_id, b.name, " +
            "w.location, w.manager, w.phone, w.created_at, " +
            "IFNULL((SELECT SUM(ws.quantity) FROM warehouse_stock ws " +
            "WHERE ws.warehouse_id = w.id), 0) " +
            "FROM warehouses w LEFT JOIN branches b ON b.id = w.branch_id " +
            "ORDER BY w.id ASC",
            null
        );

        try {
            while (c.moveToNext()) {
                Warehouse w = new Warehouse();
                w.id = c.getLong(0);
                w.code = c.getString(1);
                w.name = c.getString(2);
                w.branchId = c.getLong(3);
                w.branchName = c.getString(4);
                w.location = c.getString(5);
                w.manager = c.getString(6);
                w.phone = c.getString(7);
                w.createdAt = c.getString(8);
                w.stockUnits = c.getDouble(9);
                list.add(w);
            }
        } finally {
            c.close();
        }

        return list;
    }

    public static Warehouse getWarehouse(SQLiteDatabase db, long id) {
        for (Warehouse w : getWarehouses(db)) {
            if (w.id == id) {
                return w;
            }
        }
        return null;
    }

    // =====================================================
    // WAREHOUSE STOCK
    // =====================================================

    public static List<WarehouseStock> getWarehouseStock(
        SQLiteDatabase db,
        long warehouseId
    ) {
        List<WarehouseStock> list = new ArrayList<>();
        if (warehouseId <= 0) {
            return list;
        }

        Cursor c = db.rawQuery(
            "SELECT p.id, p.sku, p.name, ws.quantity, p.min_stock, p.sale_price " +
            "FROM warehouse_stock ws " +
            "INNER JOIN products p ON p.id = ws.product_id " +
            "WHERE ws.warehouse_id = ? " +
            "ORDER BY p.name COLLATE NOCASE ASC",
            new String[]{String.valueOf(warehouseId)}
        );

        try {
            while (c.moveToNext()) {
                WarehouseStock s = new WarehouseStock();
                s.productId = c.getLong(0);
                s.sku = c.getString(1);
                s.name = c.getString(2);
                s.quantity = c.getDouble(3);
                s.minStock = c.getDouble(4);
                s.salePrice = c.getDouble(5);
                list.add(s);
            }
        } finally {
            c.close();
        }

        return list;
    }

    public static double getAvailableStock(
        SQLiteDatabase db,
        long warehouseId,
        long productId
    ) {
        Cursor c = db.rawQuery(
            "SELECT quantity FROM warehouse_stock " +
            "WHERE warehouse_id = ? AND product_id = ? LIMIT 1",
            new String[]{
                String.valueOf(warehouseId),
                String.valueOf(productId)
            }
        );
        try {
            return c.moveToFirst() ? c.getDouble(0) : 0;
        } finally {
            c.close();
        }
    }

    // =====================================================
    // STOCK TRANSFERS
    // =====================================================

    public static TransferResult transferStock(
        SQLiteDatabase db,
        long fromWarehouseId,
        long toWarehouseId,
        long productId,
        double quantity,
        String note
    ) {
        TransferResult result = new TransferResult();

        if (fromWarehouseId <= 0 || toWarehouseId <= 0
            || productId <= 0) {
            result.message = "Select warehouses and a product";
            return result;
        }

        if (fromWarehouseId == toWarehouseId) {
            result.message = "Source and destination must be different";
            return result;
        }

        if (!(quantity > 0) || Double.isNaN(quantity)
            || Double.isInfinite(quantity)) {
            result.message = "Enter a valid quantity";
            return result;
        }

        if (!rowExists(db, "warehouses", fromWarehouseId)
            || !rowExists(db, "warehouses", toWarehouseId)) {
            result.message = "Warehouse not found";
            return result;
        }

        double available = getAvailableStock(
            db, fromWarehouseId, productId
        );

        if (available + 0.000001 < quantity) {
            result.message = "Insufficient stock. Available: "
                + formatQty(available);
            return result;
        }

        String sku = "";
        String productName = "";
        Cursor pc = db.rawQuery(
            "SELECT sku, name FROM products WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(productId)}
        );
        try {
            if (!pc.moveToFirst()) {
                result.message = "Product not found";
                return result;
            }
            sku = pc.getString(0);
            productName = pc.getString(1);
        } finally {
            pc.close();
        }

        db.beginTransaction();
        try {
            double left = available - quantity;
            ContentValues source = new ContentValues();
            source.put("quantity", left);
            source.put("updated_at", now());

            int sourceUpdated = db.update(
                "warehouse_stock",
                source,
                "warehouse_id = ? AND product_id = ?",
                new String[]{
                    String.valueOf(fromWarehouseId),
                    String.valueOf(productId)
                }
            );

            if (sourceUpdated != 1) {
                throw new IllegalStateException("Source stock update failed");
            }

            addStock(db, toWarehouseId, productId, quantity);

            String transferNo = nextTransferNo(db);

            ContentValues transfer = new ContentValues();
            transfer.put("transfer_no", transferNo);
            transfer.put("from_warehouse_id", fromWarehouseId);
            transfer.put("to_warehouse_id", toWarehouseId);
            transfer.put("product_id", productId);
            transfer.put("product_sku", sku == null ? "" : sku);
            transfer.put("product_name", productName == null ? "" : productName);
            transfer.put("quantity", quantity);
            transfer.put("note", safe(note));
            transfer.put("created_at", now());

            db.insertOrThrow("stock_transfers", null, transfer);
            db.setTransactionSuccessful();

            result.success = true;
            result.message = "Transferred " + formatQty(quantity)
                + " x " + productName;
        } catch (Exception e) {
            Log.e(TAG, "Stock transfer failed", e);
            result.success = false;
            result.message = "Transfer failed: " + e.getMessage();
        } finally {
            db.endTransaction();
        }

        return result;
    }

    private static String nextTransferNo(SQLiteDatabase db) {
        long next = nextId(db, "stock_transfers");
        String no;
        int guard = 0;
        do {
            no = String.format(Locale.US, "TR-%06d", next++);
            guard++;
        } while (codeExists(db, "stock_transfers", "transfer_no", no)
                 && guard < 100000);
        return no;
    }

    public static List<Transfer> getTransfers(SQLiteDatabase db) {
        List<Transfer> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT t.id, t.transfer_no, t.from_warehouse_id, " +
            "fw.name, t.to_warehouse_id, tw.name, t.product_id, " +
            "t.product_sku, t.product_name, t.quantity, t.note, t.created_at " +
            "FROM stock_transfers t " +
            "LEFT JOIN warehouses fw ON fw.id = t.from_warehouse_id " +
            "LEFT JOIN warehouses tw ON tw.id = t.to_warehouse_id " +
            "ORDER BY t.id DESC LIMIT 100",
            null
        );

        try {
            while (c.moveToNext()) {
                Transfer t = new Transfer();
                t.id = c.getLong(0);
                t.transferNo = c.getString(1);
                t.fromWarehouseId = c.getLong(2);
                t.fromWarehouseName = c.getString(3);
                t.toWarehouseId = c.getLong(4);
                t.toWarehouseName = c.getString(5);
                t.productId = c.getLong(6);
                t.productSku = c.getString(7);
                t.productName = c.getString(8);
                t.quantity = c.getDouble(9);
                t.note = c.getString(10);
                t.createdAt = c.getString(11);
                list.add(t);
            }
        } finally {
            c.close();
        }

        return list;
    }

    // =====================================================
    // SMALL HELPERS
    // =====================================================

    public static String formatQty(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.000001) {
            return String.valueOf((long) Math.rint(value));
        }
        return String.format(Locale.US, "%.2f", value);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static long nextId(SQLiteDatabase db, String table) {
        return countRows(db, "SELECT IFNULL(MAX(id), 0) + 1 FROM " + table, null);
    }

    private static long countRows(
        SQLiteDatabase db,
        String sql,
        String[] args
    ) {
        Cursor c = db.rawQuery(sql, args);
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    private static boolean codeExists(
        SQLiteDatabase db,
        String table,
        String column,
        String value
    ) {
        Cursor c = db.rawQuery(
            "SELECT 1 FROM " + table + " WHERE " + column +
            " = ? LIMIT 1",
            new String[]{value}
        );
        try {
            return c.moveToFirst();
        } finally {
            c.close();
        }
    }

    private static boolean rowExists(
        SQLiteDatabase db,
        String table,
        long id
    ) {
        Cursor c = db.rawQuery(
            "SELECT 1 FROM " + table + " WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(id)}
        );
        try {
            return c.moveToFirst();
        } finally {
            c.close();
        }
    }
}
