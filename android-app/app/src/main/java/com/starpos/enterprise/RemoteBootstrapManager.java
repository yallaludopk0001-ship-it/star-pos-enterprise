package com.starpos.enterprise;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Applies central-server bootstrap data to the local SQLite database after a
 * successful central login. POS records are never deleted or overwritten:
 * - the local business row is linked to the server business_id;
 * - only unassigned historic POS rows are attributed to the first business;
 * - platform metadata (branches, warehouses, roles, employees, license) is
 *   refreshed from the server inside the caller's business.
 */
public final class RemoteBootstrapManager {

    private RemoteBootstrapManager() {
    }

    public static class ApplyResult {
        public long businessId;
        public long principalId;
        public String username;
        public String displayName;
    }

    // =====================================================
    // BUSINESS ADMIN BOOTSTRAP
    // =====================================================

    public static ApplyResult applyBusinessBootstrap(
        SQLiteDatabase db,
        long serverBusinessId,
        JSONObject bootstrap,
        String loginUsername
    ) throws Exception {
        JSONObject businessJson = bootstrap.optJSONObject("business");
        if (businessJson == null || serverBusinessId <= 0) {
            throw new IllegalArgumentException("Business bootstrap missing");
        }

        ApplyResult result = new ApplyResult();
        db.beginTransaction();
        try {
            long localBusinessId = ensureLocalBusiness(
                db, serverBusinessId, businessJson
            );
            result.businessId = localBusinessId;

            long localLicenseId = syncLicense(
                db, localBusinessId, bootstrap.optJSONObject("license")
            );

            JSONObject principalJson = bootstrap.optJSONObject("principal");
            String username = loginUsername;
            if (username == null || username.trim().isEmpty()) {
                username = principalJson == null
                    ? "" : principalJson.optString("username", "");
            }
            result.username = username;

            String displayName = principalJson == null
                ? username : principalJson.optString("display_name", username);
            String email = principalJson == null
                ? "" : principalJson.optString("email", "");
            String phone = principalJson == null
                ? "" : principalJson.optString("phone", "");
            result.displayName = displayName == null || displayName.isEmpty()
                ? username : displayName;

            List<String> permissions = new ArrayList<>();
            JSONArray permArray = principalJson == null
                ? null : principalJson.optJSONArray("permissions");
            if (permArray != null) {
                for (int i = 0; i < permArray.length(); i++) {
                    permissions.add(permArray.optString(i));
                }
            }

            long localAdminId = upsertLocalAdmin(
                db, localBusinessId, username, displayName, email, phone,
                localLicenseId, bootstrap.optJSONObject("license"),
                permissions
            );
            result.principalId = localAdminId;

            Map<Long, Long> branchMap = syncBranches(
                db, localBusinessId, bootstrap.optJSONArray("branches")
            );
            syncWarehouses(
                db, localBusinessId, bootstrap.optJSONArray("warehouses"),
                branchMap
            );
            Map<Long, Long> roleMap = syncRoles(
                db, localBusinessId, bootstrap.optJSONArray("roles")
            );
            syncEmployees(
                db, localBusinessId, bootstrap.optJSONArray("employees"),
                branchMap, roleMap
            );

            db.setTransactionSuccessful();
            return result;
        } finally {
            db.endTransaction();
        }
    }

    // =====================================================
    // EMPLOYEE BOOTSTRAP
    // =====================================================

    public static ApplyResult applyEmployeeBootstrap(
        SQLiteDatabase db,
        long serverBusinessId,
        JSONObject bootstrap,
        String loginUsername
    ) throws Exception {
        JSONObject businessJson = bootstrap.optJSONObject("business");
        if (businessJson == null || serverBusinessId <= 0) {
            throw new IllegalArgumentException("Employee bootstrap missing");
        }
        ApplyResult result = new ApplyResult();
        db.beginTransaction();
        try {
            long localBusinessId = ensureLocalBusiness(
                db, serverBusinessId, businessJson
            );
            result.businessId = localBusinessId;
            syncLicense(
                db, localBusinessId, bootstrap.optJSONObject("license")
            );

            Map<Long, Long> branchMap = syncBranches(
                db, localBusinessId, bootstrap.optJSONArray("branches")
            );
            syncWarehouses(
                db, localBusinessId, bootstrap.optJSONArray("warehouses"),
                branchMap
            );

            JSONObject employeeJson = bootstrap.optJSONObject("employee");
            if (employeeJson == null) {
                throw new IllegalArgumentException("Employee profile missing");
            }
            String username = employeeJson.optString("username", loginUsername);
            String displayName = employeeJson.optString(
                "display_name", username
            );
            String employeeCode = employeeJson.optString("employee_id", "");
            long serverBranchId = employeeJson.optLong("branch_id", 0);
            Long localBranch = branchMap.get(serverBranchId);
            long localBranchId = localBranch == null ? 0 : localBranch;

            List<String> permissions = new ArrayList<>();
            JSONArray permArray = bootstrap.optJSONArray("permissions");
            if (permArray != null) {
                for (int i = 0; i < permArray.length(); i++) {
                    permissions.add(permArray.optString(i));
                }
            }

            Map<Long, Long> roleNameMap = new HashMap<>();
            JSONArray roles = bootstrap.optJSONArray("roles");
            if (roles != null) {
                for (int i = 0; i < roles.length(); i++) {
                    JSONObject role = roles.optJSONObject(i);
                    if (role == null) {
                        continue;
                    }
                    long roleId = ensureRole(
                        db, localBusinessId, role.optString("name", ""),
                        role.optString("description", ""), false
                    );
                    roleNameMap.put(role.optLong("id", 0), roleId);
                }
            }

            long userId = upsertEmployee(
                db, localBusinessId, username, employeeCode, displayName,
                employeeJson.optString("phone", ""),
                employeeJson.optString("status", "ACTIVE"),
                localBranchId, permissions, null, roleNameMap
            );
            result.principalId = userId;
            result.username = username;
            result.displayName = displayName;
            db.setTransactionSuccessful();
            return result;
        } finally {
            db.endTransaction();
        }
    }

    // =====================================================
    // BUSINESS / LICENSE
    // =====================================================

    private static long ensureLocalBusiness(
        SQLiteDatabase db,
        long serverBusinessId,
        JSONObject json
    ) {
        Cursor linked = db.rawQuery(
            "SELECT id FROM businesses WHERE server_business_id = ? LIMIT 1",
            new String[]{String.valueOf(serverBusinessId)}
        );
        long existingId = 0;
        try {
            if (linked.moveToFirst()) {
                existingId = linked.getLong(0);
            }
        } finally {
            linked.close();
        }

        String name = json.optString("name", "Business");
        String code = json.optString("business_code", "");
        String address = json.optString("address", "");
        String city = json.optString("city", "");
        String phone = json.optString("phone", "");
        String status = json.optString("status", "ACTIVE");
        String createdAt = json.optString(
            "created_at", ActivityLogger.now()
        );

        if (existingId > 0) {
            ContentValues values = new ContentValues();
            values.put("name", name);
            values.put("address", address);
            values.put("city", city);
            values.put("phone", phone);
            values.put("status", status);
            db.update(
                "businesses", values, "id = ?",
                new String[]{String.valueOf(existingId)}
            );
            return existingId;
        }

        long totalBusinesses = count(db, "SELECT COUNT(*) FROM businesses");
        long unlinked = count(
            db, "SELECT COUNT(*) FROM businesses WHERE " +
                "(server_business_id IS NULL OR server_business_id = 0)"
        );
        long linkedBusinesses = count(
            db, "SELECT COUNT(*) FROM businesses WHERE " +
                "server_business_id IS NOT NULL AND server_business_id > 0"
        );

        long localId = 0;
        if (linkedBusinesses == 0 && totalBusinesses == 0) {
            ContentValues values = new ContentValues();
            if (!code.isEmpty()) {
                values.put("business_code", code);
            } else {
                values.put("business_code", "BIZ-" + serverBusinessId);
            }
            values.put("name", name);
            values.put("address", address);
            values.put("city", city);
            values.put("phone", phone);
            values.put("status", status);
            values.put("server_business_id", serverBusinessId);
            values.put("created_at", createdAt);
            localId = db.insertOrThrow("businesses", null, values);
        } else if (linkedBusinesses == 0 && unlinked == 1) {
            Cursor c = db.rawQuery(
                "SELECT id FROM businesses WHERE " +
                "(server_business_id IS NULL OR server_business_id = 0) " +
                "ORDER BY id LIMIT 1",
                null
            );
            try {
                if (c.moveToFirst()) {
                    localId = c.getLong(0);
                }
            } finally {
                c.close();
            }
            if (localId > 0) {
                ContentValues values = new ContentValues();
                values.put("server_business_id", serverBusinessId);
                values.put("name", name);
                values.put("address", address);
                values.put("city", city);
                values.put("phone", phone);
                values.put("status", status);
                db.update(
                    "businesses", values, "id = ?",
                    new String[]{String.valueOf(localId)}
                );
            }
        } else {
            // Other businesses already exist on this database: create a
            // separate local business record and never mix their records.
            ContentValues values = new ContentValues();
            values.put(
                "business_code",
                (code.isEmpty() ? "BIZ-" + serverBusinessId : code)
                    + "-L" + (System.currentTimeMillis() % 100000)
            );
            values.put("name", name);
            values.put("address", address);
            values.put("city", city);
            values.put("phone", phone);
            values.put("status", status);
            values.put("server_business_id", serverBusinessId);
            values.put("created_at", createdAt);
            localId = db.insertOrThrow("businesses", null, values);
        }

        // Attribute only historic rows that have no business yet.
        if (linkedBusinesses == 0 && localId > 0) {
            claimUnassignedRecords(db, localId);
        }
        return localId;
    }

    private static void claimUnassignedRecords(
        SQLiteDatabase db,
        long localBusinessId
    ) {
        try {
            db.execSQL(
                "UPDATE sales SET business_id = ? WHERE business_id IS NULL",
                new Object[]{localBusinessId}
            );
        } catch (Exception ignored) {
        }
        try {
            db.execSQL(
                "UPDATE purchases SET business_id = ? " +
                "WHERE business_id IS NULL",
                new Object[]{localBusinessId}
            );
        } catch (Exception ignored) {
        }
        try {
            db.execSQL(
                "UPDATE branches SET business_id = ? " +
                "WHERE business_id IS NULL",
                new Object[]{localBusinessId}
            );
        } catch (Exception ignored) {
        }
        try {
            db.execSQL(
                "UPDATE warehouses SET business_id = ? " +
                "WHERE business_id IS NULL",
                new Object[]{localBusinessId}
            );
        } catch (Exception ignored) {
        }
        try {
            db.execSQL(
                "UPDATE sync_outbox SET business_id = ? " +
                "WHERE business_id IS NULL OR business_id = 0",
                new Object[]{localBusinessId}
            );
        } catch (Exception ignored) {
        }
    }

    private static long syncLicense(
        SQLiteDatabase db,
        long localBusinessId,
        JSONObject license
    ) {
        if (license == null || license.optString("license_key", "").isEmpty()) {
            return 0;
        }
        String key = license.optString("license_key");
        Cursor c = db.rawQuery(
            "SELECT id FROM licenses WHERE license_key = ? LIMIT 1",
            new String[]{key}
        );
        long id = 0;
        try {
            if (c.moveToFirst()) {
                id = c.getLong(0);
            }
        } finally {
            c.close();
        }
        ContentValues values = new ContentValues();
        values.put("license_key", key);
        values.put("business_id", localBusinessId);
        values.put("status", license.optString("status", "ACTIVE"));
        values.put("activation_date", license.optString(
            "activation_date", ActivityLogger.now()
        ));
        String expiry = license.optString("expiry_date", "");
        if (expiry.isEmpty()) {
            values.putNull("expiry_date");
        } else {
            values.put("expiry_date", expiry);
        }
        values.put("max_devices", Math.max(1, license.optInt("max_devices", 1)));
        values.put("updated_at", ActivityLogger.now());
        if (id > 0) {
            db.update(
                "licenses", values, "id = ?",
                new String[]{String.valueOf(id)}
            );
            return id;
        }
        values.put("created_at", ActivityLogger.now());
        return db.insertOrThrow("licenses", null, values);
    }

    // =====================================================
    // ADMIN / EMPLOYEES
    // =====================================================

    private static long upsertLocalAdmin(
        SQLiteDatabase db,
        long businessId,
        String username,
        String displayName,
        String email,
        String phone,
        long licenseId,
        JSONObject license,
        List<String> permissions
    ) {
        String localUsername = username;
        long existing = findAdminId(db, businessId, localUsername);

        if (existing == 0) {
            Cursor other = db.rawQuery(
                "SELECT id, business_id FROM admins WHERE username = ? " +
                "LIMIT 1",
                new String[]{localUsername}
            );
            long otherId = 0;
            long otherBusiness = 0;
            try {
                if (other.moveToFirst()) {
                    otherId = other.getLong(0);
                    otherBusiness = other.getLong(1);
                }
            } finally {
                other.close();
            }
            if (otherId > 0 && (otherBusiness == 0
                || otherBusiness == businessId)) {
                existing = otherId;
            } else if (otherId > 0) {
                localUsername = username + "_b" + businessId;
                existing = findAdminId(db, businessId, localUsername);
            }
        }

        ContentValues values = new ContentValues();
        values.put("username", localUsername);
        values.put("display_name", displayName);
        values.put("email", email);
        values.put("phone", phone);
        values.put("status", "ACTIVE");
        values.put("role", "BUSINESS_ADMIN");
        values.put("app_type", "business");
        values.put("business_id", businessId);
        if (licenseId > 0) {
            values.put("license_id", licenseId);
        } else {
            values.putNull("license_id");
        }
        if (license != null && !license.optString("expiry_date", "").isEmpty()) {
            values.put("expiry_date", license.optString("expiry_date"));
        }
        String permissionValue = permissions == null || permissions.isEmpty()
            ? null : join(permissions, ",");
        if (permissionValue == null) {
            values.putNull("permissions");
        } else {
            values.put("permissions", permissionValue);
        }
        values.put("updated_at", ActivityLogger.now());

        if (existing > 0) {
            db.update(
                "admins", values, "id = ?",
                new String[]{String.valueOf(existing)}
            );
            return existing;
        }

        String salt = PasswordHasher.newSalt();
        values.put(
            "password_hash",
            PasswordHasher.hash(
                "central-only-" + PasswordHasher.randomToken(), salt
            )
        );
        values.put("salt", salt);
        values.put("created_at", ActivityLogger.now());
        return db.insertOrThrow("admins", null, values);
    }

    private static long findAdminId(
        SQLiteDatabase db,
        long businessId,
        String username
    ) {
        Cursor c = db.rawQuery(
            "SELECT id FROM admins WHERE business_id = ? AND username = ? " +
            "LIMIT 1",
            new String[]{String.valueOf(businessId), username}
        );
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    private static long upsertEmployee(
        SQLiteDatabase db,
        long businessId,
        String username,
        String employeeId,
        String displayName,
        String phone,
        String status,
        long branchId,
        List<String> permissions,
        Map<Long, Long> roleMap,
        Map<Long, Long> roleNameMap
    ) {
        long existing = 0;
        Cursor c = db.rawQuery(
            "SELECT id, business_id FROM users WHERE username = ? LIMIT 1",
            new String[]{username}
        );
        try {
            if (c.moveToFirst() && c.getLong(1) == businessId) {
                existing = c.getLong(0);
            }
        } finally {
            c.close();
        }

        ContentValues values = new ContentValues();
        values.put("business_id", businessId);
        if (branchId > 0) {
            values.put("branch_id", branchId);
        } else {
            values.putNull("branch_id");
        }
        if (employeeId != null && !employeeId.isEmpty()) {
            values.put("employee_id", employeeId);
        } else {
            values.putNull("employee_id");
        }
        values.put("display_name", displayName);
        values.put("phone", phone);
        values.put("status", status == null || status.isEmpty()
            ? "ACTIVE" : status);
        if (permissions != null && !permissions.isEmpty()) {
            values.put("permissions", join(permissions, ","));
        } else {
            values.putNull("permissions");
        }
        values.put("updated_at", ActivityLogger.now());

        long userId;
        if (existing > 0) {
            db.update(
                "users", values, "id = ?",
                new String[]{String.valueOf(existing)}
            );
            userId = existing;
        } else {
            String salt = PasswordHasher.newSalt();
            values.put("username", username);
            values.put(
                "password_hash",
                PasswordHasher.hash(
                    "central-only-" + PasswordHasher.randomToken(), salt
                )
            );
            values.put("salt", salt);
            values.put("created_at", ActivityLogger.now());
            userId = db.insertOrThrow("users", null, values);
        }

        if (roleMap != null) {
            db.delete(
                "user_roles", "user_id = ?",
                new String[]{String.valueOf(userId)}
            );
            for (Long roleId : roleMap.values()) {
                ContentValues link = new ContentValues();
                link.put("user_id", userId);
                link.put("role_id", roleId);
                db.insertWithOnConflict(
                    "user_roles", null, link,
                    SQLiteDatabase.CONFLICT_IGNORE
                );
            }
        } else if (roleNameMap != null) {
            db.delete(
                "user_roles", "user_id = ?",
                new String[]{String.valueOf(userId)}
            );
            for (Long roleId : roleNameMap.values()) {
                ContentValues link = new ContentValues();
                link.put("user_id", userId);
                link.put("role_id", roleId);
                db.insertWithOnConflict(
                    "user_roles", null, link,
                    SQLiteDatabase.CONFLICT_IGNORE
                );
            }
        }
        return userId;
    }

    private static void syncEmployees(
        SQLiteDatabase db,
        long businessId,
        JSONArray employees,
        Map<Long, Long> branchMap,
        Map<Long, Long> roleMap
    ) {
        if (employees == null) {
            return;
        }
        for (int i = 0; i < employees.length(); i++) {
            JSONObject employee = employees.optJSONObject(i);
            if (employee == null) {
                continue;
            }
            long serverBranch = employee.optLong("branch_id", 0);
            Long localBranch = branchMap.get(serverBranch);
            List<Long> localRoleIds = new ArrayList<>();
            JSONArray roleIds = employee.optJSONArray("role_ids");
            if (roleIds != null) {
                for (int r = 0; r < roleIds.length(); r++) {
                    long serverRole = roleIds.optLong(r, 0);
                    Long localRole = roleMap.get(serverRole);
                    if (localRole != null) {
                        localRoleIds.add(localRole);
                    }
                }
            }
            Map<Long, Long> employeeRoles = new HashMap<>();
            for (Long roleId : localRoleIds) {
                employeeRoles.put(roleId, roleId);
            }
            List<String> directPermissions = new ArrayList<>();
            JSONArray perms = employee.optJSONArray("permissions");
            if (perms != null) {
                for (int p = 0; p < perms.length(); p++) {
                    directPermissions.add(perms.optString(p));
                }
            }
            upsertEmployee(
                db,
                businessId,
                employee.optString("username", ""),
                employee.optString("employee_id", ""),
                employee.optString("display_name", ""),
                employee.optString("phone", ""),
                employee.optString("status", "ACTIVE"),
                localBranch == null ? 0 : localBranch,
                directPermissions,
                employeeRoles,
                null
            );
        }
    }

    // =====================================================
    // BRANCHES / WAREHOUSES / ROLES
    // =====================================================

    private static Map<Long, Long> syncBranches(
        SQLiteDatabase db,
        long businessId,
        JSONArray branches
    ) {
        Map<Long, Long> map = new HashMap<>();
        if (branches == null) {
            return map;
        }
        for (int i = 0; i < branches.length(); i++) {
            JSONObject branch = branches.optJSONObject(i);
            if (branch == null) {
                continue;
            }
            long serverId = branch.optLong("id", 0);
            String code = branch.optString("code", "");
            String name = branch.optString("name", "");
            long localId = findBranch(db, businessId, code, name);
            ContentValues values = new ContentValues();
            values.put("business_id", businessId);
            values.put("name", name);
            values.put("address", branch.optString("address", ""));
            values.put("phone", branch.optString("phone", ""));
            values.put("manager", branch.optString("manager", ""));
            values.put("is_active", branch.optInt("is_active", 1));
            if (localId > 0) {
                db.update(
                    "branches", values, "id = ?",
                    new String[]{String.valueOf(localId)}
                );
            } else {
                if (!code.isEmpty()) {
                    values.put("code", code);
                }
                values.put("created_at", branch.optString(
                    "created_at", ActivityLogger.now()
                ));
                localId = db.insertOrThrow("branches", null, values);
            }
            if (serverId > 0) {
                map.put(serverId, localId);
            }
        }
        return map;
    }

    private static long findBranch(
        SQLiteDatabase db,
        long businessId,
        String code,
        String name
    ) {
        if (!code.isEmpty()) {
            Cursor c = db.rawQuery(
                "SELECT id FROM branches WHERE code = ? LIMIT 1",
                new String[]{code}
            );
            try {
                if (c.moveToFirst()) {
                    return c.getLong(0);
                }
            } finally {
                c.close();
            }
        }
        Cursor c = db.rawQuery(
            "SELECT id FROM branches WHERE business_id = ? AND name = ? " +
            "LIMIT 1",
            new String[]{String.valueOf(businessId), name}
        );
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    private static void syncWarehouses(
        SQLiteDatabase db,
        long businessId,
        JSONArray warehouses,
        Map<Long, Long> branchMap
    ) {
        if (warehouses == null) {
            return;
        }
        for (int i = 0; i < warehouses.length(); i++) {
            JSONObject warehouse = warehouses.optJSONObject(i);
            if (warehouse == null) {
                continue;
            }
            String code = warehouse.optString("code", "");
            String name = warehouse.optString("name", "");
            long serverBranch = warehouse.optLong("branch_id", 0);
            Long localBranch = branchMap.get(serverBranch);
            long branchId = localBranch == null ? 0 : localBranch;

            long localId = 0;
            Cursor c = db.rawQuery(
                "SELECT id FROM warehouses WHERE code = ? LIMIT 1",
                new String[]{code}
            );
            try {
                if (c.moveToFirst()) {
                    localId = c.getLong(0);
                }
            } finally {
                c.close();
            }

            ContentValues values = new ContentValues();
            values.put("name", name);
            values.put("branch_id", branchId);
            values.put("location", warehouse.optString("location", ""));
            values.put("manager", warehouse.optString("manager", ""));
            values.put("phone", warehouse.optString("phone", ""));
            values.put("is_active", warehouse.optInt("is_active", 1));
            try {
                values.put("business_id", businessId);
            } catch (Exception ignored) {
            }
            if (localId > 0) {
                db.update(
                    "warehouses", values, "id = ?",
                    new String[]{String.valueOf(localId)}
                );
            } else {
                values.put("code", code.isEmpty()
                    ? "WH-" + businessId + "-" + (i + 1) : code);
                values.put("created_at", warehouse.optString(
                    "created_at", ActivityLogger.now()
                ));
                db.insertOrThrow("warehouses", null, values);
            }
        }
    }

    private static Map<Long, Long> syncRoles(
        SQLiteDatabase db,
        long businessId,
        JSONArray roles
    ) {
        Map<Long, Long> map = new HashMap<>();
        if (roles == null) {
            return map;
        }
        for (int i = 0; i < roles.length(); i++) {
            JSONObject role = roles.optJSONObject(i);
            if (role == null) {
                continue;
            }
            long localRoleId = ensureRole(
                db,
                businessId,
                role.optString("name", ""),
                role.optString("description", ""),
                role.optInt("is_system", 0) == 1
            );
            long serverRoleId = role.optLong("id", 0);
            if (serverRoleId > 0) {
                map.put(serverRoleId, localRoleId);
            }
            JSONArray perms = role.optJSONArray("permissions");
            if (perms != null) {
                db.delete(
                    "role_permissions", "role_id = ?",
                    new String[]{String.valueOf(localRoleId)}
                );
                for (int p = 0; p < perms.length(); p++) {
                    String code = perms.optString(p);
                    db.execSQL(
                        "INSERT OR IGNORE INTO role_permissions " +
                        "(role_id, permission_id) " +
                        "SELECT ?, id FROM permissions WHERE code = ?",
                        new Object[]{localRoleId, code}
                    );
                }
            }
        }
        return map;
    }

    private static long ensureRole(
        SQLiteDatabase db,
        long businessId,
        String name,
        String description,
        boolean system
    ) {
        if (name == null || name.trim().isEmpty()) {
            name = "Custom Role";
        }
        Cursor c = db.rawQuery(
            "SELECT id FROM roles WHERE business_id = ? AND name = ? LIMIT 1",
            new String[]{String.valueOf(businessId), name}
        );
        try {
            if (c.moveToFirst()) {
                return c.getLong(0);
            }
        } finally {
            c.close();
        }
        ContentValues values = new ContentValues();
        values.put("business_id", businessId);
        values.put("name", name);
        values.put("description", description);
        values.put("is_system", system ? 1 : 0);
        values.put("created_at", ActivityLogger.now());
        return db.insertOrThrow("roles", null, values);
    }

    // =====================================================
    // HELPERS
    // =====================================================

    private static long count(SQLiteDatabase db, String sql) {
        Cursor c = db.rawQuery(sql, null);
        try {
            return c.moveToFirst() ? c.getLong(0) : 0;
        } finally {
            c.close();
        }
    }

    private static String join(List<String> values, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(sep);
            }
            sb.append(values.get(i));
        }
        return sb.toString();
    }
}
