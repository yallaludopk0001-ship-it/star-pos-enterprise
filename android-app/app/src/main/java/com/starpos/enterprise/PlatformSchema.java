package com.starpos.enterprise;

import android.database.sqlite.SQLiteDatabase;

/**
 * Super Admin / Multi-Admin platform schema.
 *
 * All tables live in the same local SQLite database as the POS data
 * (star_pos.db). Existing tables are reused, never duplicated:
 * - branches (from WarehouseManager) gets a business_id column.
 * - sales / purchases get business_id and branch_id columns so every
 *   business record is attributed to the correct business and branch.
 */
public class PlatformSchema {

    /** The single permission catalog shared by all businesses. */
    public static final String[][] PERMISSIONS = {
        {"DASHBOARD_VIEW", "View dashboard", "General"},
        {"PRODUCTS_VIEW", "View products", "Products"},
        {"PRODUCTS_MANAGE", "Manage products", "Products"},
        {"INVENTORY_VIEW", "View inventory", "Inventory"},
        {"INVENTORY_MANAGE", "Manage inventory", "Inventory"},
        {"BILLING_CREATE", "Create sales bills", "Billing"},
        {"SALES_VIEW", "View sales history", "Sales"},
        {"PURCHASES_VIEW", "View purchases", "Purchases"},
        {"PURCHASES_MANAGE", "Manage purchases", "Purchases"},
        {"SUPPLIERS_MANAGE", "Manage suppliers", "Suppliers"},
        {"CUSTOMERS_MANAGE", "Manage customers", "Customers"},
        {"WAREHOUSE_MANAGE", "Manage branches & warehouses", "Warehouse"},
        {"REPORTS_VIEW", "View reports", "Reports"},
        {"BACKUP_MANAGE", "Manage backups", "Backup"},
        {"BRANCHES_MANAGE", "Manage branches", "Administration"},
        {"EMPLOYEES_MANAGE", "Manage employees", "Administration"},
        {"ROLES_MANAGE", "Manage roles & permissions", "Administration"},
        {"SETTINGS_MANAGE", "Manage settings", "Administration"},
        {"LICENSE_VIEW", "View license info", "Administration"},
        {"SYNC_MANAGE", "Manage sync", "Administration"}
    };

    /** Default roles cloned for every new business. */
    public static final String[][] DEFAULT_ROLES = {
        {"Manager", "Full business management", "ALL"},
        {"Cashier", "Billing and sales counter",
            "DASHBOARD_VIEW,PRODUCTS_VIEW,BILLING_CREATE,SALES_VIEW"},
        {"Accountant", "Accounts and reports",
            "DASHBOARD_VIEW,SALES_VIEW,PURCHASES_VIEW,REPORTS_VIEW"},
        {"Inventory Manager", "Stock and warehouse control",
            "DASHBOARD_VIEW,PRODUCTS_VIEW,PRODUCTS_MANAGE,INVENTORY_VIEW,INVENTORY_MANAGE,WAREHOUSE_MANAGE"},
        {"Salesperson", "Sales and billing",
            "DASHBOARD_VIEW,PRODUCTS_VIEW,BILLING_CREATE,SALES_VIEW"},
        {"Custom Role", "Empty role for custom permissions", ""}
    };

    private PlatformSchema() {
    }

    // =====================================================
    // CREATE
    // =====================================================

    public static void createTables(SQLiteDatabase db) {

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS super_admin (" +
            "id INTEGER PRIMARY KEY CHECK(id = 1)," +
            "username TEXT UNIQUE NOT NULL," +
            "password_hash TEXT NOT NULL," +
            "salt TEXT NOT NULL," +
            "failed_attempts INTEGER DEFAULT 0," +
            "locked_until INTEGER DEFAULT 0," +
            "created_at TEXT," +
            "updated_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS businesses (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "business_code TEXT UNIQUE," +
            "name TEXT NOT NULL," +
            "owner_admin_id INTEGER," +
            "address TEXT," +
            "city TEXT," +
            "phone TEXT," +
            "status TEXT DEFAULT 'ACTIVE'," +
            "server_business_id INTEGER," +
            "created_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS admins (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "username TEXT UNIQUE NOT NULL," +
            "display_name TEXT," +
            "email TEXT," +
            "phone TEXT," +
            "password_hash TEXT NOT NULL," +
            "salt TEXT NOT NULL," +
            "status TEXT NOT NULL DEFAULT 'ACTIVE'," +
            "role TEXT NOT NULL DEFAULT 'BUSINESS_ADMIN'," +
            "app_type TEXT NOT NULL DEFAULT 'business'," +
            "business_id INTEGER," +
            "license_id INTEGER," +
            "expiry_date TEXT," +
            "permissions TEXT," +
            "failed_attempts INTEGER DEFAULT 0," +
            "locked_until INTEGER DEFAULT 0," +
            "created_at TEXT," +
            "updated_at TEXT," +
            "last_login_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS users (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "business_id INTEGER NOT NULL," +
            "branch_id INTEGER," +
            "employee_id TEXT," +
            "username TEXT UNIQUE NOT NULL," +
            "display_name TEXT," +
            "phone TEXT," +
            "password_hash TEXT NOT NULL," +
            "salt TEXT NOT NULL," +
            "status TEXT NOT NULL DEFAULT 'ACTIVE'," +
            "permissions TEXT," +
            "failed_attempts INTEGER DEFAULT 0," +
            "locked_until INTEGER DEFAULT 0," +
            "created_at TEXT," +
            "updated_at TEXT," +
            "last_login_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS roles (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "business_id INTEGER," +
            "name TEXT NOT NULL," +
            "description TEXT," +
            "is_system INTEGER DEFAULT 0," +
            "created_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS permissions (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "code TEXT UNIQUE NOT NULL," +
            "name TEXT," +
            "category TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS role_permissions (" +
            "role_id INTEGER NOT NULL," +
            "permission_id INTEGER NOT NULL," +
            "PRIMARY KEY(role_id, permission_id))"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS user_roles (" +
            "user_id INTEGER NOT NULL," +
            "role_id INTEGER NOT NULL," +
            "PRIMARY KEY(user_id, role_id))"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS licenses (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "license_key TEXT UNIQUE NOT NULL," +
            "admin_id INTEGER," +
            "business_id INTEGER," +
            "status TEXT DEFAULT 'UNUSED'," +
            "activation_date TEXT," +
            "expiry_date TEXT," +
            "max_devices INTEGER DEFAULT 1," +
            "notes TEXT," +
            "created_at TEXT," +
            "updated_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS registered_devices (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "device_id TEXT UNIQUE NOT NULL," +
            "admin_id INTEGER," +
            "license_id INTEGER," +
            "device_name TEXT," +
            "app_version TEXT," +
            "status TEXT DEFAULT 'ACTIVE'," +
            "registered_at TEXT," +
            "last_seen_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS activity_logs (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "actor_type TEXT," +
            "actor_id INTEGER," +
            "business_id INTEGER," +
            "action TEXT NOT NULL," +
            "entity TEXT," +
            "entity_id INTEGER," +
            "details TEXT," +
            "created_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS sessions (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "token_hash TEXT UNIQUE NOT NULL," +
            "principal_type TEXT NOT NULL," +
            "principal_id INTEGER NOT NULL," +
            "business_id INTEGER," +
            "device_id TEXT," +
            "created_at INTEGER," +
            "expires_at INTEGER," +
            "revoked INTEGER DEFAULT 0)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS login_attempts (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "username TEXT," +
            "principal_type TEXT," +
            "success INTEGER," +
            "device_id TEXT," +
            "created_at TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS platform_settings (" +
            "setting_key TEXT PRIMARY KEY," +
            "setting_value TEXT)"
        );

        db.execSQL(
            "CREATE TABLE IF NOT EXISTS sync_outbox (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "business_id INTEGER," +
            "entity TEXT," +
            "entity_id INTEGER," +
            "operation TEXT," +
            "payload TEXT," +
            "created_at TEXT," +
            "synced INTEGER DEFAULT 0," +
            "synced_at TEXT," +
            "event_uuid TEXT," +
            "lan_synced INTEGER DEFAULT 0)"
        );

        createIndexes(db);
        addBusinessColumns(db);
        seedPermissions(db);
    }

    private static void createIndexes(SQLiteDatabase db) {
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_admins_business ON admins(business_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_users_business ON users(business_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_businesses_server ON businesses(server_business_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_users_branch ON users(branch_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_roles_business ON roles(business_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_licenses_admin ON licenses(admin_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_devices_admin ON registered_devices(admin_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_logs_business ON activity_logs(business_id)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_logs_created ON activity_logs(created_at)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sessions_token ON sessions(token_hash)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_outbox_synced ON sync_outbox(synced)");
    }

    /**
     * Attribute business records to a business and branch without touching
     * existing values. branches.business_id links the existing branch table
     * to the platform businesses.
     */
    private static void addBusinessColumns(SQLiteDatabase db) {
        addColumnIfMissing(db, "sync_outbox", "event_uuid", "TEXT");
        addColumnIfMissing(db, "sales", "source_event_id", "TEXT");
        addColumnIfMissing(db, "stock_movements", "source_event_id", "TEXT");
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_stock_source_event " +
            "ON stock_movements(source_event_id) WHERE source_event_id IS NOT NULL"
        );
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_sales_source_event " +
            "ON sales(source_event_id) WHERE source_event_id IS NOT NULL"
        );
        addColumnIfMissing(db, "sync_outbox", "lan_synced", "INTEGER DEFAULT 0");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_outbox_lan_synced ON sync_outbox(lan_synced)");
        // Backfill stable identifiers for queued events created by older app versions.
        db.execSQL(
            "UPDATE sync_outbox SET event_uuid = lower(hex(randomblob(16))) " +
            "WHERE event_uuid IS NULL OR trim(event_uuid) = ''"
        );
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS idx_outbox_event_uuid " +
            "ON sync_outbox(event_uuid) WHERE event_uuid IS NOT NULL"
        );
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS lan_sync_inbox (" +
            "id INTEGER PRIMARY KEY AUTOINCREMENT," +
            "event_uuid TEXT NOT NULL UNIQUE," +
            "business_id INTEGER NOT NULL," +
            "employee_id INTEGER NOT NULL," +
            "device_id TEXT NOT NULL," +
            "entity TEXT NOT NULL," +
            "entity_id TEXT," +
            "operation TEXT NOT NULL," +
            "payload TEXT NOT NULL," +
            "received_at TEXT NOT NULL," +
            "status TEXT NOT NULL DEFAULT 'PENDING_REVIEW'," +
            "reviewed_at TEXT," +
            "review_note TEXT)"
        );
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_lan_inbox_status " +
            "ON lan_sync_inbox(business_id, status, received_at)"
        );

        addColumnIfMissing(db, "branches", "business_id", "INTEGER");
        addColumnIfMissing(db, "sales", "business_id", "INTEGER");
        addColumnIfMissing(db, "sales", "branch_id", "INTEGER");
        addColumnIfMissing(db, "purchases", "business_id", "INTEGER");
        addColumnIfMissing(db, "purchases", "branch_id", "INTEGER");
        addColumnIfMissing(db, "businesses", "server_business_id", "INTEGER");
        addColumnIfMissing(db, "admins", "role", "TEXT DEFAULT 'BUSINESS_ADMIN'");
        addColumnIfMissing(db, "admins", "app_type", "TEXT DEFAULT 'business'");
        addColumnIfMissing(db, "users", "employee_id", "TEXT");
        addColumnIfMissing(db, "users", "permissions", "TEXT");
        if (hasTable(db, "warehouses")) {
            addColumnIfMissing(db, "warehouses", "business_id", "INTEGER");
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_warehouses_business " +
                "ON warehouses(business_id)"
            );
        }
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_businesses_server " +
            "ON businesses(server_business_id)"
        );
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_users_employee_id " +
            "ON users(employee_id)"
        );
        db.execSQL("UPDATE admins SET role = 'BUSINESS_ADMIN' " +
            "WHERE role IS NULL OR trim(role) = '' OR role = 'ADMIN'");
        db.execSQL("UPDATE admins SET app_type = 'business' " +
            "WHERE app_type IS NULL OR trim(app_type) = ''");

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_branches_business " +
            "ON branches(business_id)"
        );
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_sales_business " +
            "ON sales(business_id)"
        );
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_purchases_business " +
            "ON purchases(business_id)"
        );
    }

    private static void addColumnIfMissing(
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

    private static boolean hasTable(SQLiteDatabase db, String table) {
        android.database.Cursor cursor = null;
        try {
            cursor = db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' " +
                "AND name = ? LIMIT 1",
                new String[]{table}
            );
            return cursor.moveToFirst();
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private static boolean hasColumn(
        SQLiteDatabase db,
        String table,
        String column
    ) {
        android.database.Cursor cursor = null;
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
    // SEED PERMISSIONS
    // =====================================================

    private static void seedPermissions(SQLiteDatabase db) {
        for (String[] permission : PERMISSIONS) {
            db.execSQL(
                "INSERT OR IGNORE INTO permissions (code, name, category) " +
                "VALUES (?, ?, ?)",
                new Object[]{permission[0], permission[1], permission[2]}
            );
        }
    }

    // =====================================================
    // DEFAULT BUSINESS SETUP
    // =====================================================

    /**
     * Creates the business, its primary branch link and the default roles.
     * Called when a Super Admin creates an Admin account.
     */
    public static long createBusiness(
        SQLiteDatabase db,
        String name,
        String address,
        String city,
        String phone
    ) {
        String code = "BIZ-" + System.currentTimeMillis();

        android.content.ContentValues values =
            new android.content.ContentValues();
        values.put("business_code", code);
        values.put("name", name);
        values.put("address", address);
        values.put("city", city);
        values.put("phone", phone);
        values.put("status", "ACTIVE");
        values.put("created_at", now());

        long businessId = db.insertOrThrow("businesses", null, values);

        createDefaultRoles(db, businessId);

        return businessId;
    }

    public static void createDefaultRoles(
        SQLiteDatabase db,
        long businessId
    ) {
        for (String[] role : DEFAULT_ROLES) {
            android.content.ContentValues values =
                new android.content.ContentValues();
            values.put("business_id", businessId);
            values.put("name", role[0]);
            values.put("description", role[1]);
            values.put("is_system", 1);
            values.put("created_at", now());

            long roleId = db.insertOrThrow("roles", null, values);
            assignDefaultPermissions(db, roleId, role[2]);
        }
    }

    private static void assignDefaultPermissions(
        SQLiteDatabase db,
        long roleId,
        String permissionSpec
    ) {
        if (permissionSpec == null || permissionSpec.trim().isEmpty()) {
            return;
        }

        if ("ALL".equals(permissionSpec)) {
            db.execSQL(
                "INSERT OR IGNORE INTO role_permissions " +
                "(role_id, permission_id) " +
                "SELECT ?, id FROM permissions",
                new Object[]{roleId}
            );
            return;
        }

        for (String code : permissionSpec.split(",")) {
            db.execSQL(
                "INSERT OR IGNORE INTO role_permissions " +
                "(role_id, permission_id) " +
                "SELECT ?, id FROM permissions WHERE code = ?",
                new Object[]{roleId, code.trim()}
            );
        }
    }

    private static String now() {
        return new java.text.SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss", java.util.Locale.US
        ).format(new java.util.Date());
    }
}
