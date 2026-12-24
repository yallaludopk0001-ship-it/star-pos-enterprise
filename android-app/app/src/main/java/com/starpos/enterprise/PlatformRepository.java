package com.starpos.enterprise;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Data access for the platform administration layer.
 * Every business-scoped query takes a businessId and filters on it, which
 * is how one Admin is prevented from reading another Admin's data.
 */
public class PlatformRepository {

    public static final String ACTIVE = "ACTIVE";
    public static final String SUSPENDED = "SUSPENDED";
    public static final String DEACTIVATED = "DEACTIVATED";

    // =====================================================
    // MODELS
    // =====================================================

    public static class AdminRow {
        public long id;
        public String username;
        public String displayName;
        public String email;
        public String phone;
        public String status;
        public long businessId;
        public String businessName;
        public long licenseId;
        public String licenseKey;
        public String expiryDate;
        public String permissions;
        public String createdAt;
        public String lastLoginAt;
    }

    public static class BusinessRow {
        public long id;
        public String code;
        public String name;
        public String address;
        public String city;
        public String phone;
        public String status;
        public String createdAt;
        public int branchCount;
        public int employeeCount;
    }

    public static class EmployeeRow {
        public long id;
        public long businessId;
        public long branchId;
        public String branchName;
        public String username;
        public String employeeId;
        public String displayName;
        public String phone;
        public String status;
        public String roleNames;
        public String createdAt;
        public String lastLoginAt;
    }

    public static class RoleRow {
        public long id;
        public String name;
        public String description;
        public boolean system;
        public int userCount;
        public int permissionCount;
    }

    public static class BranchRow {
        public long id;
        public String code;
        public String name;
        public String address;
        public String phone;
        public String manager;
        public int warehouseCount;
        public int employeeCount;
    }

    public static class ActivityRow {
        public long id;
        public String actorType;
        public String action;
        public String entity;
        public String details;
        public String createdAt;
        public String businessName;
    }

    public static class DashboardCounts {
        public int totalAdmins;
        public int activeAdmins;
        public int suspendedAdmins;
        public int totalUsers;
        public int totalBusinesses;
        public int totalBranches;
        public int totalApplications;
        public int activeLicenses;
        public int expiredLicenses;
    }

    // =====================================================
    // SUPER ADMIN
    // =====================================================

    public static class SuperAdminRow {
        public long id;
        public String username;
        public String createdAt;
    }

    public static SuperAdminRow getSuperAdmin(SQLiteDatabase db) {
        Cursor c = db.rawQuery(
            "SELECT id, username, created_at FROM super_admin LIMIT 1",
            null
        );
        try {
            if (!c.moveToFirst()) {
                return null;
            }
            SuperAdminRow row = new SuperAdminRow();
            row.id = c.getLong(0);
            row.username = c.getString(1);
            row.createdAt = c.getString(2);
            return row;
        } finally {
            c.close();
        }
    }

    public static boolean changeSuperAdminPassword(
        SQLiteDatabase db,
        String oldPassword,
        String newPassword
    ) {
        Cursor c = db.rawQuery(
            "SELECT password_hash, salt FROM super_admin WHERE id = 1",
            null
        );

        String hash;
        String salt;
        try {
            if (!c.moveToFirst()) {
                return false;
            }
            hash = c.getString(0);
            salt = c.getString(1);
        } finally {
            c.close();
        }

        if (!PasswordHasher.verify(oldPassword, salt, hash)) {
            return false;
        }

        String newSalt = PasswordHasher.newSalt();
        String newHash = PasswordHasher.hash(newPassword, newSalt);

        ContentValues values = new ContentValues();
        values.put("password_hash", newHash);
        values.put("salt", newSalt);
        values.put("updated_at", ActivityLogger.now());

        int updated = db.update(
            "super_admin", values, "id = 1", null
        );

        if (updated > 0) {
            SessionManager.revokeAllFor(
                db, SessionManager.PRINCIPAL_SUPER_ADMIN, 1
            );
            ActivityLogger.log(
                db, SessionManager.PRINCIPAL_SUPER_ADMIN, 1, 0,
                "SUPER_ADMIN_PASSWORD_CHANGED", "super_admin", 1, null
            );
        }

        return updated > 0;
    }

    // =====================================================
    // ADMINS
    // =====================================================

    public static boolean usernameExists(
        SQLiteDatabase db,
        String username
    ) {
        String[] args = new String[]{username};
        int count = 0;

        count += count(
            db, "SELECT COUNT(*) FROM super_admin WHERE username = ?", args
        );
        count += count(
            db, "SELECT COUNT(*) FROM admins WHERE username = ?", args
        );
        count += count(
            db, "SELECT COUNT(*) FROM users WHERE username = ?", args
        );

        return count > 0;
    }

    private static int count(
        SQLiteDatabase db,
        String sql,
        String[] args
    ) {
        Cursor c = db.rawQuery(sql, args);
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    public static long createAdmin(
        SQLiteDatabase db,
        String username,
        String displayName,
        String email,
        String phone,
        String password,
        String businessName,
        String businessAddress,
        String businessCity
    ) {
        if (username == null || username.trim().length() < 3
            || password == null || password.length() < 6
            || businessName == null || businessName.trim().isEmpty()
            || usernameExists(db, username.trim())) {
            return -1;
        }

        long result = -1;

        db.beginTransaction();
        try {
            long businessId = PlatformSchema.createBusiness(
                db, businessName.trim(), businessAddress,
                businessCity, phone
            );

            claimUnassignedRecords(db, businessId);

            String salt = PasswordHasher.newSalt();
            String hash = PasswordHasher.hash(password, salt);
            String now = ActivityLogger.now();

            ContentValues values = new ContentValues();
            values.put("username", username.trim());
            values.put("display_name", displayName);
            values.put("email", email);
            values.put("phone", phone);
            values.put("password_hash", hash);
            values.put("salt", salt);
            values.put("status", ACTIVE);
            values.put("role", "BUSINESS_ADMIN");
            values.put("app_type", "business");
            values.put("business_id", businessId);
            values.put("created_at", now);
            values.put("updated_at", now);

            long adminId = db.insertOrThrow("admins", null, values);

            ContentValues business = new ContentValues();
            business.put("owner_admin_id", adminId);
            db.update(
                "businesses", business, "id = ?",
                new String[]{String.valueOf(businessId)}
            );

            ensureMainBranch(db, businessId);

            ActivityLogger.log(
                db, SessionManager.PRINCIPAL_SUPER_ADMIN, 1, businessId,
                "ADMIN_CREATED", "admins", adminId,
                "username=" + username.trim() + ", business=" + businessName
            );

            result = adminId;
            db.setTransactionSuccessful();

        } finally {
            db.endTransaction();
        }

        return result;
    }

    /**
     * Historic POS records (from before the platform layer existed) have no
     * business_id. The first business claims them so reports stay complete.
     */
    private static void claimUnassignedRecords(
        SQLiteDatabase db,
        long businessId
    ) {
        int businessCount = count(
            db, "SELECT COUNT(*) FROM businesses", null
        );

        if (businessCount > 1) {
            return;
        }

        long branchId = getPrimaryBranchId(db, businessId);

        db.execSQL(
            "UPDATE sales SET business_id = ?, branch_id = ? " +
            "WHERE business_id IS NULL",
            new Object[]{businessId, branchId > 0 ? branchId : null}
        );
        db.execSQL(
            "UPDATE purchases SET business_id = ?, branch_id = ? " +
            "WHERE business_id IS NULL",
            new Object[]{businessId, branchId > 0 ? branchId : null}
        );
        db.execSQL(
            "UPDATE branches SET business_id = ? WHERE business_id IS NULL",
            new Object[]{businessId}
        );
    }

    private static void ensureMainBranch(
        SQLiteDatabase db,
        long businessId
    ) {
        if (getPrimaryBranchId(db, businessId) > 0) {
            return;
        }

        ContentValues values = new ContentValues();
        values.put("code", "BR-" + businessId + "-001");
        values.put("name", "Main Branch");
        values.put("business_id", businessId);
        values.put("is_active", 1);
        values.put("created_at", ActivityLogger.now());

        db.insertOrThrow("branches", null, values);
    }

    public static List<AdminRow> getAdmins(SQLiteDatabase db, String query) {
        List<AdminRow> list = new ArrayList<>();

        String search = query == null ? "" : query.trim();
        String like = "%" + search + "%";

        Cursor c = db.rawQuery(
            "SELECT a.id, a.username, a.display_name, a.email, a.phone, " +
            "a.status, IFNULL(a.business_id, 0), IFNULL(b.name, ''), " +
            "IFNULL(a.license_id, 0), IFNULL(l.license_key, ''), " +
            "IFNULL(a.expiry_date, ''), IFNULL(a.permissions, ''), " +
            "IFNULL(a.created_at, ''), IFNULL(a.last_login_at, '') " +
            "FROM admins a " +
            "LEFT JOIN businesses b ON b.id = a.business_id " +
            "LEFT JOIN licenses l ON l.id = a.license_id " +
            "WHERE ? = '' OR a.username LIKE ? OR a.display_name LIKE ? " +
            "OR b.name LIKE ? ORDER BY a.id ASC",
            new String[]{search, like, like, like}
        );

        try {
            while (c.moveToNext()) {
                list.add(readAdmin(c));
            }
        } finally {
            c.close();
        }

        return list;
    }

    public static AdminRow getAdmin(SQLiteDatabase db, long adminId) {
        Cursor c = db.rawQuery(
            "SELECT a.id, a.username, a.display_name, a.email, a.phone, " +
            "a.status, IFNULL(a.business_id, 0), IFNULL(b.name, ''), " +
            "IFNULL(a.license_id, 0), IFNULL(l.license_key, ''), " +
            "IFNULL(a.expiry_date, ''), IFNULL(a.permissions, ''), " +
            "IFNULL(a.created_at, ''), IFNULL(a.last_login_at, '') " +
            "FROM admins a " +
            "LEFT JOIN businesses b ON b.id = a.business_id " +
            "LEFT JOIN licenses l ON l.id = a.license_id " +
            "WHERE a.id = ? LIMIT 1",
            new String[]{String.valueOf(adminId)}
        );

        try {
            return c.moveToFirst() ? readAdmin(c) : null;
        } finally {
            c.close();
        }
    }

    private static AdminRow readAdmin(Cursor c) {
        AdminRow row = new AdminRow();
        row.id = c.getLong(0);
        row.username = c.getString(1);
        row.displayName = c.getString(2);
        row.email = c.getString(3);
        row.phone = c.getString(4);
        row.status = c.getString(5);
        row.businessId = c.getLong(6);
        row.businessName = c.getString(7);
        row.licenseId = c.getLong(8);
        row.licenseKey = c.getString(9);
        row.expiryDate = c.getString(10);
        row.permissions = c.getString(11);
        row.createdAt = c.getString(12);
        row.lastLoginAt = c.getString(13);
        return row;
    }

    public static boolean updateAdmin(
        SQLiteDatabase db,
        long adminId,
        String displayName,
        String email,
        String phone
    ) {
        ContentValues values = new ContentValues();
        values.put("display_name", displayName);
        values.put("email", email);
        values.put("phone", phone);
        values.put("updated_at", ActivityLogger.now());

        int updated = db.update(
            "admins", values, "id = ?",
            new String[]{String.valueOf(adminId)}
        );

        if (updated > 0) {
            ActivityLogger.log(
                db, SessionManager.PRINCIPAL_SUPER_ADMIN, 1, 0,
                "ADMIN_UPDATED", "admins", adminId, null
            );
        }

        return updated > 0;
    }

    public static boolean setAdminStatus(
        SQLiteDatabase db,
        long adminId,
        String status
    ) {
        ContentValues values = new ContentValues();
        values.put("status", status);
        values.put("updated_at", ActivityLogger.now());

        int updated = db.update(
            "admins", values, "id = ?",
            new String[]{String.valueOf(adminId)}
        );

        if (updated > 0) {
            if (!ACTIVE.equals(status)) {
                SessionManager.revokeAllFor(
                    db, SessionManager.PRINCIPAL_ADMIN, adminId
                );
            }
            ActivityLogger.log(
                db, SessionManager.PRINCIPAL_SUPER_ADMIN, 1, 0,
                "ADMIN_" + status, "admins", adminId, null
            );
        }

        return updated > 0;
    }

    public static boolean resetAdminPassword(
        SQLiteDatabase db,
        long adminId,
        String newPassword
    ) {
        if (newPassword == null || newPassword.length() < 6) {
            return false;
        }

        String salt = PasswordHasher.newSalt();
        String hash = PasswordHasher.hash(newPassword, salt);

        ContentValues values = new ContentValues();
        values.put("password_hash", hash);
        values.put("salt", salt);
        values.put("failed_attempts", 0);
        values.put("locked_until", 0);
        values.put("updated_at", ActivityLogger.now());

        int updated = db.update(
            "admins", values, "id = ?",
            new String[]{String.valueOf(adminId)}
        );

        if (updated > 0) {
            SessionManager.revokeAllFor(
                db, SessionManager.PRINCIPAL_ADMIN, adminId
            );
            ActivityLogger.log(
                db, SessionManager.PRINCIPAL_SUPER_ADMIN, 1, 0,
                "ADMIN_PASSWORD_RESET", "admins", adminId, null
            );
        }

        return updated > 0;
    }

    public static boolean setAdminPermissions(
        SQLiteDatabase db,
        long adminId,
        Collection<String> codes
    ) {
        String value = codes == null || codes.isEmpty()
            ? null
            : String.join(",", codes);

        ContentValues values = new ContentValues();
        if (value == null) {
            values.putNull("permissions");
        } else {
            values.put("permissions", value);
        }
        values.put("updated_at", ActivityLogger.now());

        int updated = db.update(
            "admins", values, "id = ?",
            new String[]{String.valueOf(adminId)}
        );

        if (updated > 0) {
            ActivityLogger.log(
                db, SessionManager.PRINCIPAL_SUPER_ADMIN, 1, 0,
                "ADMIN_PERMISSIONS_CHANGED", "admins", adminId,
                value == null ? "full" : value
            );
        }

        return updated > 0;
    }

    // =====================================================
    // BUSINESSES
    // =====================================================

    public static List<BusinessRow> getBusinesses(SQLiteDatabase db) {
        List<BusinessRow> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT b.id, b.business_code, b.name, b.address, b.city, " +
            "b.phone, b.status, b.created_at, " +
            "(SELECT COUNT(*) FROM branches br WHERE br.business_id = b.id), " +
            "(SELECT COUNT(*) FROM users u WHERE u.business_id = b.id) " +
            "FROM businesses b ORDER BY b.id ASC",
            null
        );

        try {
            while (c.moveToNext()) {
                BusinessRow row = new BusinessRow();
                row.id = c.getLong(0);
                row.code = c.getString(1);
                row.name = c.getString(2);
                row.address = c.getString(3);
                row.city = c.getString(4);
                row.phone = c.getString(5);
                row.status = c.getString(6);
                row.createdAt = c.getString(7);
                row.branchCount = c.getInt(8);
                row.employeeCount = c.getInt(9);
                list.add(row);
            }
        } finally {
            c.close();
        }

        return list;
    }

    public static long getPrimaryBusinessId(SQLiteDatabase db) {
        Cursor c = db.rawQuery(
            "SELECT id FROM businesses ORDER BY " +
            "CASE WHEN server_business_id IS NOT NULL " +
            "AND server_business_id > 0 THEN 0 ELSE 1 END, id ASC LIMIT 1",
            null
        );
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    public static long getPrimaryBranchId(SQLiteDatabase db, long businessId) {
        Cursor c = db.rawQuery(
            "SELECT id FROM branches WHERE business_id = ? " +
            "ORDER BY id ASC LIMIT 1",
            new String[]{String.valueOf(businessId)}
        );
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    // =====================================================
    // BRANCHES (existing branches table, business scoped)
    // =====================================================

    public static List<BranchRow> getBranches(
        SQLiteDatabase db,
        long businessId
    ) {
        List<BranchRow> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT b.id, b.code, b.name, b.address, b.phone, b.manager, " +
            "(SELECT COUNT(*) FROM warehouses w WHERE w.branch_id = b.id), " +
            "(SELECT COUNT(*) FROM users u WHERE u.branch_id = b.id) " +
            "FROM branches b WHERE b.business_id = ? ORDER BY b.id ASC",
            new String[]{String.valueOf(businessId)}
        );

        try {
            while (c.moveToNext()) {
                BranchRow row = new BranchRow();
                row.id = c.getLong(0);
                row.code = c.getString(1);
                row.name = c.getString(2);
                row.address = c.getString(3);
                row.phone = c.getString(4);
                row.manager = c.getString(5);
                row.warehouseCount = c.getInt(6);
                row.employeeCount = c.getInt(7);
                list.add(row);
            }
        } finally {
            c.close();
        }

        return list;
    }

    public static long addBranch(
        SQLiteDatabase db,
        long businessId,
        String name,
        String address,
        String phone,
        String manager
    ) {
        if (businessId <= 0 || name == null || name.trim().isEmpty()) {
            return -1;
        }

        long next = count(db, "SELECT IFNULL(MAX(id), 0) + 1 FROM branches", null);
        String code;
        int guard = 0;

        do {
            code = "BR-" + businessId + "-" + String.format(
                java.util.Locale.US, "%03d", next++
            );
            guard++;
        } while (codeExists(db, "branches", code) && guard < 10000);

        ContentValues values = new ContentValues();
        values.put("code", code);
        values.put("name", name.trim());
        values.put("business_id", businessId);
        values.put("address", address);
        values.put("phone", phone);
        values.put("manager", manager);
        values.put("is_active", 1);
        values.put("created_at", ActivityLogger.now());

        long id = db.insertOrThrow("branches", null, values);

        ActivityLogger.log(
            db, SessionManager.PRINCIPAL_ADMIN, 0, businessId,
            "BRANCH_CREATED", "branches", id, name.trim()
        );

        return id;
    }

    private static boolean codeExists(
        SQLiteDatabase db,
        String table,
        String code
    ) {
        Cursor c = db.rawQuery(
            "SELECT 1 FROM " + table + " WHERE code = ? LIMIT 1",
            new String[]{code}
        );
        try {
            return c.moveToFirst();
        } finally {
            c.close();
        }
    }

    public static boolean updateBranch(
        SQLiteDatabase db,
        long businessId,
        long branchId,
        String name,
        String address,
        String phone,
        String manager
    ) {
        ContentValues values = new ContentValues();
        values.put("name", name);
        values.put("address", address);
        values.put("phone", phone);
        values.put("manager", manager);

        return db.update(
            "branches", values,
            "id = ? AND business_id = ?",
            new String[]{String.valueOf(branchId), String.valueOf(businessId)}
        ) > 0;
    }

    public static String deleteBranch(
        SQLiteDatabase db,
        long businessId,
        long branchId
    ) {
        int warehouses = count(
            db,
            "SELECT COUNT(*) FROM warehouses WHERE branch_id = ?",
            new String[]{String.valueOf(branchId)}
        );
        if (warehouses > 0) {
            return "Branch has warehouses. Move or delete them first.";
        }

        int employees = count(
            db,
            "SELECT COUNT(*) FROM users WHERE branch_id = ?",
            new String[]{String.valueOf(branchId)}
        );
        if (employees > 0) {
            return "Branch has employees assigned.";
        }

        int deleted = db.delete(
            "branches",
            "id = ? AND business_id = ?",
            new String[]{String.valueOf(branchId), String.valueOf(businessId)}
        );

        return deleted > 0 ? null : "Could not delete branch";
    }

    // =====================================================
    // EMPLOYEES
    // =====================================================

    public static List<EmployeeRow> getEmployees(
        SQLiteDatabase db,
        long businessId,
        String query
    ) {
        List<EmployeeRow> list = new ArrayList<>();

        String search = query == null ? "" : query.trim();
        String like = "%" + search + "%";

        Cursor c = db.rawQuery(
            "SELECT u.id, u.business_id, IFNULL(u.branch_id, 0), " +
            "IFNULL(br.name, ''), u.username, u.display_name, u.phone, " +
            "u.status, IFNULL(u.created_at, ''), " +
            "IFNULL(u.last_login_at, ''), " +
            "IFNULL((SELECT GROUP_CONCAT(r.name, ', ') FROM user_roles ur " +
            "INNER JOIN roles r ON r.id = ur.role_id " +
            "WHERE ur.user_id = u.id), ''), " +
            "IFNULL(u.employee_id, '') " +
            "FROM users u LEFT JOIN branches br ON br.id = u.branch_id " +
            "WHERE u.business_id = ? AND (? = '' OR u.username LIKE ? " +
            "OR u.display_name LIKE ? OR u.employee_id LIKE ?) " +
            "ORDER BY u.id ASC",
            new String[]{
                String.valueOf(businessId), search, like, like, like
            }
        );

        try {
            while (c.moveToNext()) {
                EmployeeRow row = new EmployeeRow();
                row.id = c.getLong(0);
                row.businessId = c.getLong(1);
                row.branchId = c.getLong(2);
                row.branchName = c.getString(3);
                row.username = c.getString(4);
                row.displayName = c.getString(5);
                row.phone = c.getString(6);
                row.status = c.getString(7);
                row.createdAt = c.getString(8);
                row.lastLoginAt = c.getString(9);
                row.roleNames = c.getString(10);
                row.employeeId = c.getString(11);
                list.add(row);
            }
        } finally {
            c.close();
        }

        return list;
    }

    public static long addEmployee(
        SQLiteDatabase db,
        long businessId,
        long branchId,
        String username,
        String displayName,
        String phone,
        String password
    ) {
        return addEmployee(
            db, businessId, branchId, null, username, displayName,
            phone, password, null
        );
    }

    public static long addEmployee(
        SQLiteDatabase db,
        long businessId,
        long branchId,
        String employeeId,
        String username,
        String displayName,
        String phone,
        String password,
        Collection<String> permissions
    ) {
        if (businessId <= 0 || username == null
            || username.trim().length() < 3
            || password == null || password.length() < 6
            || usernameExists(db, username.trim())) {
            return -1;
        }

        String salt = PasswordHasher.newSalt();
        String hash = PasswordHasher.hash(password, salt);
        String now = ActivityLogger.now();

        ContentValues values = new ContentValues();
        values.put("business_id", businessId);
        if (branchId > 0) {
            values.put("branch_id", branchId);
        }
        values.put("username", username.trim());
        if (employeeId != null && !employeeId.trim().isEmpty()) {
            values.put("employee_id", employeeId.trim());
        }
        values.put("display_name", displayName);
        values.put("phone", phone);
        values.put("password_hash", hash);
        values.put("salt", salt);
        values.put("status", ACTIVE);
        if (permissions != null && !permissions.isEmpty()) {
            values.put("permissions", String.join(",", permissions));
        }
        values.put("created_at", now);
        values.put("updated_at", now);

        long id = db.insertOrThrow("users", null, values);

        ActivityLogger.log(
            db, SessionManager.PRINCIPAL_ADMIN, 0, businessId,
            "EMPLOYEE_CREATED", "users", id, username.trim()
        );

        return id;
    }

    public static boolean updateEmployee(
        SQLiteDatabase db,
        long businessId,
        long userId,
        long branchId,
        String displayName,
        String phone
    ) {
        ContentValues values = new ContentValues();
        if (branchId > 0) {
            values.put("branch_id", branchId);
        } else {
            values.putNull("branch_id");
        }
        values.put("display_name", displayName);
        values.put("phone", phone);
        values.put("updated_at", ActivityLogger.now());

        return db.update(
            "users", values,
            "id = ? AND business_id = ?",
            new String[]{String.valueOf(userId), String.valueOf(businessId)}
        ) > 0;
    }

    public static boolean setEmployeeStatus(
        SQLiteDatabase db,
        long businessId,
        long userId,
        String status
    ) {
        ContentValues values = new ContentValues();
        values.put("status", status);
        values.put("updated_at", ActivityLogger.now());

        int updated = db.update(
            "users", values,
            "id = ? AND business_id = ?",
            new String[]{String.valueOf(userId), String.valueOf(businessId)}
        );

        if (updated > 0 && !ACTIVE.equals(status)) {
            SessionManager.revokeAllFor(
                db, SessionManager.PRINCIPAL_EMPLOYEE, userId
            );
        }

        return updated > 0;
    }

    public static boolean resetEmployeePassword(
        SQLiteDatabase db,
        long businessId,
        long userId,
        String newPassword
    ) {
        if (newPassword == null || newPassword.length() < 6) {
            return false;
        }

        String salt = PasswordHasher.newSalt();
        String hash = PasswordHasher.hash(newPassword, salt);

        ContentValues values = new ContentValues();
        values.put("password_hash", hash);
        values.put("salt", salt);
        values.put("failed_attempts", 0);
        values.put("locked_until", 0);
        values.put("updated_at", ActivityLogger.now());

        int updated = db.update(
            "users", values,
            "id = ? AND business_id = ?",
            new String[]{String.valueOf(userId), String.valueOf(businessId)}
        );

        if (updated > 0) {
            SessionManager.revokeAllFor(
                db, SessionManager.PRINCIPAL_EMPLOYEE, userId
            );
        }

        return updated > 0;
    }

    public static boolean assignEmployeeRoles(
        SQLiteDatabase db,
        long businessId,
        long userId,
        Collection<Long> roleIds
    ) {
        int businessRoles = count(
            db,
            "SELECT COUNT(*) FROM roles WHERE business_id = ?",
            new String[]{String.valueOf(businessId)}
        );

        if (businessRoles == 0) {
            return false;
        }

        db.beginTransaction();
        try {
            db.delete(
                "user_roles", "user_id = ?",
                new String[]{String.valueOf(userId)}
            );

            if (roleIds != null) {
                for (Long roleId : roleIds) {
                    Cursor c = db.rawQuery(
                        "SELECT 1 FROM roles WHERE id = ? AND business_id = ?",
                        new String[]{
                            String.valueOf(roleId),
                            String.valueOf(businessId)
                        }
                    );
                    boolean allowed;
                    try {
                        allowed = c.moveToFirst();
                    } finally {
                        c.close();
                    }

                    if (!allowed) {
                        throw new IllegalStateException(
                            "Role does not belong to this business"
                        );
                    }

                    ContentValues values = new ContentValues();
                    values.put("user_id", userId);
                    values.put("role_id", roleId);
                    db.insertOrThrow("user_roles", null, values);
                }
            }

            db.setTransactionSuccessful();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            db.endTransaction();
        }
    }

    public static List<Long> getEmployeeRoleIds(
        SQLiteDatabase db,
        long userId
    ) {
        List<Long> list = new ArrayList<>();
        Cursor c = db.rawQuery(
            "SELECT role_id FROM user_roles WHERE user_id = ?",
            new String[]{String.valueOf(userId)}
        );
        try {
            while (c.moveToNext()) {
                list.add(c.getLong(0));
            }
        } finally {
            c.close();
        }
        return list;
    }

    // =====================================================
    // ROLES & PERMISSIONS
    // =====================================================

    public static List<RoleRow> getRoles(
        SQLiteDatabase db,
        long businessId
    ) {
        List<RoleRow> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT r.id, r.name, r.description, r.is_system, " +
            "(SELECT COUNT(*) FROM user_roles ur WHERE ur.role_id = r.id), " +
            "(SELECT COUNT(*) FROM role_permissions rp " +
            "WHERE rp.role_id = r.id) " +
            "FROM roles r WHERE r.business_id = ? ORDER BY r.id ASC",
            new String[]{String.valueOf(businessId)}
        );

        try {
            while (c.moveToNext()) {
                RoleRow row = new RoleRow();
                row.id = c.getLong(0);
                row.name = c.getString(1);
                row.description = c.getString(2);
                row.system = c.getInt(3) == 1;
                row.userCount = c.getInt(4);
                row.permissionCount = c.getInt(5);
                list.add(row);
            }
        } finally {
            c.close();
        }

        return list;
    }

    public static long createCustomRole(
        SQLiteDatabase db,
        long businessId,
        String name,
        String description
    ) {
        if (businessId <= 0 || name == null || name.trim().isEmpty()) {
            return -1;
        }

        Cursor c = db.rawQuery(
            "SELECT 1 FROM roles WHERE business_id = ? AND name = ? LIMIT 1",
            new String[]{String.valueOf(businessId), name.trim()}
        );
        boolean exists;
        try {
            exists = c.moveToFirst();
        } finally {
            c.close();
        }
        if (exists) {
            return -1;
        }

        ContentValues values = new ContentValues();
        values.put("business_id", businessId);
        values.put("name", name.trim());
        values.put("description", description);
        values.put("is_system", 0);
        values.put("created_at", ActivityLogger.now());

        long id = db.insertOrThrow("roles", null, values);

        ActivityLogger.log(
            db, SessionManager.PRINCIPAL_ADMIN, 0, businessId,
            "ROLE_CREATED", "roles", id, name.trim()
        );

        return id;
    }

    public static String deleteRole(
        SQLiteDatabase db,
        long businessId,
        long roleId
    ) {
        Cursor c = db.rawQuery(
            "SELECT is_system, (SELECT COUNT(*) FROM user_roles " +
            "WHERE role_id = roles.id) FROM roles WHERE id = ? " +
            "AND business_id = ? LIMIT 1",
            new String[]{String.valueOf(roleId), String.valueOf(businessId)}
        );

        boolean system;
        int assigned;
        try {
            if (!c.moveToFirst()) {
                return "Role not found";
            }
            system = c.getInt(0) == 1;
            assigned = c.getInt(1);
        } finally {
            c.close();
        }

        if (system) {
            return "Default roles cannot be deleted";
        }
        if (assigned > 0) {
            return "Role is assigned to employees";
        }

        db.beginTransaction();
        try {
            db.delete(
                "role_permissions", "role_id = ?",
                new String[]{String.valueOf(roleId)}
            );
            db.delete(
                "roles", "id = ? AND business_id = ?",
                new String[]{String.valueOf(roleId), String.valueOf(businessId)}
            );
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        return null;
    }

    public static boolean setRolePermissions(
        SQLiteDatabase db,
        long businessId,
        long roleId,
        Collection<String> permissionCodes
    ) {
        Cursor c = db.rawQuery(
            "SELECT 1 FROM roles WHERE id = ? AND business_id = ?",
            new String[]{String.valueOf(roleId), String.valueOf(businessId)}
        );
        boolean allowed;
        try {
            allowed = c.moveToFirst();
        } finally {
            c.close();
        }

        if (!allowed) {
            return false;
        }

        db.beginTransaction();
        try {
            db.delete(
                "role_permissions", "role_id = ?",
                new String[]{String.valueOf(roleId)}
            );

            if (permissionCodes != null) {
                for (String code : permissionCodes) {
                    db.execSQL(
                        "INSERT OR IGNORE INTO role_permissions " +
                        "(role_id, permission_id) " +
                        "SELECT ?, id FROM permissions WHERE code = ?",
                        new Object[]{roleId, code}
                    );
                }
            }

            db.setTransactionSuccessful();
            return true;
        } finally {
            db.endTransaction();
        }
    }

    public static List<String> getRolePermissionCodes(
        SQLiteDatabase db,
        long roleId
    ) {
        List<String> list = new ArrayList<>();
        Cursor c = db.rawQuery(
            "SELECT p.code FROM role_permissions rp " +
            "INNER JOIN permissions p ON p.id = rp.permission_id " +
            "WHERE rp.role_id = ? ORDER BY p.code",
            new String[]{String.valueOf(roleId)}
        );
        try {
            while (c.moveToNext()) {
                list.add(c.getString(0));
            }
        } finally {
            c.close();
        }
        return list;
    }

    public static List<String> getAllPermissionCodes(SQLiteDatabase db) {
        List<String> list = new ArrayList<>();
        Cursor c = db.rawQuery(
            "SELECT code FROM permissions ORDER BY category, code", null
        );
        try {
            while (c.moveToNext()) {
                list.add(c.getString(0));
            }
        } finally {
            c.close();
        }
        return list;
    }

    // =====================================================
    // DASHBOARD & REPORTS
    // =====================================================

    public static DashboardCounts getDashboardCounts(SQLiteDatabase db) {
        DashboardCounts counts = new DashboardCounts();

        counts.totalAdmins = count(db, "SELECT COUNT(*) FROM admins", null);
        counts.activeAdmins = count(
            db, "SELECT COUNT(*) FROM admins WHERE status = 'ACTIVE'", null
        );
        counts.suspendedAdmins = count(
            db, "SELECT COUNT(*) FROM admins WHERE status = 'SUSPENDED'", null
        );
        counts.totalUsers = count(db, "SELECT COUNT(*) FROM users", null);
        counts.totalBusinesses = count(
            db, "SELECT COUNT(*) FROM businesses", null
        );
        counts.totalBranches = count(db, "SELECT COUNT(*) FROM branches", null);
        counts.totalApplications = count(
            db, "SELECT COUNT(*) FROM registered_devices", null
        );
        counts.activeLicenses = count(
            db,
            "SELECT COUNT(*) FROM licenses WHERE status = 'ACTIVE' " +
            "AND (expiry_date IS NULL OR expiry_date = '' " +
            "OR substr(expiry_date,1,10) >= date('now'))",
            null
        );
        counts.expiredLicenses = count(
            db,
            "SELECT COUNT(*) FROM licenses WHERE " +
            "(status = 'EXPIRED') OR (expiry_date IS NOT NULL " +
            "AND expiry_date != '' AND substr(expiry_date,1,10) < date('now'))",
            null
        );

        return counts;
    }

    public static List<ActivityRow> getActivities(
        SQLiteDatabase db,
        long businessId,
        int limit
    ) {
        List<ActivityRow> list = new ArrayList<>();
        int max = limit <= 0 ? 50 : limit;

        Cursor c = db.rawQuery(
            "SELECT al.id, al.actor_type, al.action, al.entity, " +
            "IFNULL(al.details, ''), al.created_at, IFNULL(b.name, '') " +
            "FROM activity_logs al " +
            "LEFT JOIN businesses b ON b.id = al.business_id " +
            (businessId > 0 ? "WHERE al.business_id = ? " : "") +
            "ORDER BY al.id DESC LIMIT " + max,
            businessId > 0
                ? new String[]{String.valueOf(businessId)}
                : null
        );

        try {
            while (c.moveToNext()) {
                ActivityRow row = new ActivityRow();
                row.id = c.getLong(0);
                row.actorType = c.getString(1);
                row.action = c.getString(2);
                row.entity = c.getString(3);
                row.details = c.getString(4);
                row.createdAt = c.getString(5);
                row.businessName = c.getString(6);
                list.add(row);
            }
        } finally {
            c.close();
        }

        return list;
    }

    public static class BusinessReport {
        public int branches;
        public int employees;
        public int roles;
        public int devices;
        public int salesCount;
        public double salesTotal;
        public int purchasesCount;
        public double purchasesTotal;
        public String licenseStatus;
        public String licenseExpiry;
    }

    public static BusinessReport getBusinessReport(
        SQLiteDatabase db,
        long businessId
    ) {
        BusinessReport report = new BusinessReport();

        report.branches = count(
            db, "SELECT COUNT(*) FROM branches WHERE business_id = ?",
            new String[]{String.valueOf(businessId)}
        );
        report.employees = count(
            db, "SELECT COUNT(*) FROM users WHERE business_id = ?",
            new String[]{String.valueOf(businessId)}
        );
        report.roles = count(
            db, "SELECT COUNT(*) FROM roles WHERE business_id = ?",
            new String[]{String.valueOf(businessId)}
        );
        report.devices = count(
            db,
            "SELECT COUNT(*) FROM registered_devices d " +
            "INNER JOIN admins a ON a.id = d.admin_id " +
            "WHERE a.business_id = ?",
            new String[]{String.valueOf(businessId)}
        );

        Cursor c = db.rawQuery(
            "SELECT (SELECT COUNT(*) FROM sales WHERE business_id = ?), " +
            "(SELECT IFNULL(SUM(total), 0) FROM sales " +
            "WHERE business_id = ?), " +
            "(SELECT COUNT(*) FROM purchases WHERE business_id = ?), " +
            "(SELECT IFNULL(SUM(total), 0) FROM purchases " +
            "WHERE business_id = ?), " +
            "IFNULL((SELECT l.status FROM licenses l " +
            "INNER JOIN admins a ON a.license_id = l.id " +
            "WHERE a.business_id = ? LIMIT 1), 'NONE'), " +
            "IFNULL((SELECT l.expiry_date FROM licenses l " +
            "INNER JOIN admins a ON a.license_id = l.id " +
            "WHERE a.business_id = ? LIMIT 1), '')",
            new String[]{
                String.valueOf(businessId), String.valueOf(businessId),
                String.valueOf(businessId), String.valueOf(businessId),
                String.valueOf(businessId), String.valueOf(businessId)
            }
        );

        try {
            if (c.moveToFirst()) {
                report.salesCount = c.getInt(0);
                report.salesTotal = c.getDouble(1);
                report.purchasesCount = c.getInt(2);
                report.purchasesTotal = c.getDouble(3);
                report.licenseStatus = c.getString(4);
                report.licenseExpiry = c.getString(5);
            }
        } finally {
            c.close();
        }

        return report;
    }

    // =====================================================
    // SYNC OUTBOX
    // =====================================================

    public static void enqueueSync(
        SQLiteDatabase db,
        long businessId,
        String entity,
        long entityId,
        String operation,
        String payload
    ) {
        ContentValues values = new ContentValues();
        values.put("business_id", businessId);
        values.put("entity", entity);
        values.put("entity_id", entityId);
        values.put("operation", operation);
        values.put("payload", payload);
        values.put("created_at", ActivityLogger.now());

        db.insert("sync_outbox", null, values);
    }

    public static int pendingSyncCount(SQLiteDatabase db) {
        return count(
            db, "SELECT COUNT(*) FROM sync_outbox WHERE synced = 0", null
        );
    }
}
