package com.starpos.enterprise;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

/**
 * Authentication, lockout protection and role-based permission checks for
 * Super Admin, Admin and Employee accounts.
 */
public class AuthManager {

    public static final String PREFS = "STAR_POS_SESSION";
    private static final String KEY_TOKEN = "session_token";

    private static final int MAX_ATTEMPTS = 5;
    private static final long LOCK_MILLIS = 15L * 60L * 1000L;

    private final Context context;

    public AuthManager(Context context) {
        this.context = context.getApplicationContext();
    }

    public static class LoginResult {
        public boolean success;
        public String message;
        public String principalType;
        public long principalId;
        public long businessId;
        public String displayName;
    }

    // =====================================================
    // SUPER ADMIN SETUP (exactly one)
    // =====================================================

    public boolean isSuperAdminConfigured(SQLiteDatabase db) {
        Cursor c = null;
        try {
            c = db.rawQuery("SELECT COUNT(*) FROM super_admin", null);
            return c.moveToFirst() && c.getInt(0) > 0;
        } catch (android.database.SQLException e) {
            // The local super_admin table is created by the central-server
            // bootstrap flow. On a fresh install it does not exist yet, so
            // the Super Admin is not configured.
            return false;
        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    public String setupSuperAdmin(
        SQLiteDatabase db,
        String username,
        String password
    ) {
        if (username == null || username.trim().length() < 3) {
            return "Username must be at least 3 characters";
        }
        if (password == null || password.length() < 6) {
            return "Password must be at least 6 characters";
        }
        if (isSuperAdminConfigured(db)) {
            return "Super Admin already exists. Only one is allowed.";
        }

        String salt = PasswordHasher.newSalt();
        String hash = PasswordHasher.hash(password, salt);
        String now = ActivityLogger.now();

        db.execSQL(
            "INSERT INTO super_admin (id, username, password_hash, salt, " +
            "created_at, updated_at) VALUES (1, ?, ?, ?, ?, ?)",
            new Object[]{username.trim(), hash, salt, now, now}
        );

        ActivityLogger.log(
            db, SessionManager.PRINCIPAL_SUPER_ADMIN, 1, 0,
            "SUPER_ADMIN_CREATED", "super_admin", 1,
            "Owner account initialized"
        );

        return null;
    }

    // =====================================================
    // LOGIN
    // =====================================================

    /**
     * Role-scoped login: each app only authenticates its own account type.
     * superadmin app -> super_admin table (SUPER_ADMIN)
     * business app   -> admins table     (ADMIN / Business Admin)
     * employee app   -> users table      (EMPLOYEE)
     */
    public LoginResult login(
        SQLiteDatabase db,
        String username,
        String password,
        String appType
    ) {
        LoginResult result = new LoginResult();

        if (username == null || username.trim().isEmpty()
            || password == null || password.isEmpty()) {
            result.message = "Enter username and password";
            return result;
        }

        final String table;
        final String principalType;
        final String appLabel;

        if ("superadmin".equals(appType)) {
            table = "super_admin";
            principalType = SessionManager.PRINCIPAL_SUPER_ADMIN;
            appLabel = "STAR POS SUPER ADMIN";
        } else if ("business".equals(appType)) {
            table = "admins";
            principalType = SessionManager.PRINCIPAL_ADMIN;
            appLabel = "STAR POS BUSINESS";
        } else if ("employee".equals(appType)) {
            table = "users";
            principalType = SessionManager.PRINCIPAL_EMPLOYEE;
            appLabel = "STAR POS EMPLOYEE";
        } else {
            result.message = "This app type is not supported";
            return result;
        }

        username = username.trim();

        // Only the table belonging to this app is checked. Other account
        // types can never create a session in this app.
        if (tryLogin(db, table, principalType, username, password, result)) {
            return result;
        }

        String otherRole = findOtherRole(db, username, table);
        if (otherRole != null) {
            String otherApp = "STAR POS SUPER ADMIN";
            if ("Business Admin".equals(otherRole)) {
                otherApp = "STAR POS BUSINESS";
            } else if ("Employee".equals(otherRole)) {
                otherApp = "STAR POS EMPLOYEE";
            }
            result.message = "This is a " + otherRole
                + " account and cannot sign in to the " + appLabel
                + " app. Use the " + otherApp + " app instead.";
            return result;
        }

        result.message = "Invalid username or password";
        return result;
    }

    private String findOtherRole(
        SQLiteDatabase db,
        String username,
        String allowedTable
    ) {
        String[][] accounts = {
            {"super_admin", "Super Admin"},
            {"admins", "Business Admin"},
            {"users", "Employee"}
        };

        for (String[] account : accounts) {
            if (account[0].equals(allowedTable)) {
                continue;
            }
            Cursor c = db.rawQuery(
                "SELECT 1 FROM " + account[0] +
                " WHERE username = ? LIMIT 1",
                new String[]{username}
            );
            try {
                if (c.moveToFirst()) {
                    return account[1];
                }
            } finally {
                c.close();
            }
        }
        return null;
    }

    private boolean tryLogin(
        SQLiteDatabase db,
        String table,
        String principalType,
        String username,
        String password,
        LoginResult result
    ) {
        boolean isSuper = "super_admin".equals(table);

        Cursor c = db.rawQuery(
            "SELECT id, password_hash, salt, failed_attempts, locked_until" +
            (isSuper ? "" : (", status" + ("admins".equals(table)
                ? ", business_id, expiry_date, license_id"
                : ", business_id"))) +
            " FROM " + table + " WHERE username = ? LIMIT 1",
            new String[]{username}
        );

        long id;
        String hash;
        String salt;
        int attempts;
        long lockedUntil;
        String status = "ACTIVE";
        long businessId = 0;
        String expiry = null;
        long licenseId = 0;

        try {
            if (!c.moveToFirst()) {
                return false;
            }

            id = c.getLong(0);
            hash = c.getString(1);
            salt = c.getString(2);
            attempts = c.getInt(3);
            lockedUntil = c.getLong(4);

            if (!isSuper) {
                status = c.getString(5);
                businessId = c.getLong(6);

                if ("admins".equals(table)) {
                    expiry = c.getString(7);
                    licenseId = c.getLong(8);
                }
            }

        } finally {
            c.close();
        }

        if (lockedUntil > System.currentTimeMillis()) {
            long minutes = (lockedUntil - System.currentTimeMillis())
                / 60000L + 1;
            result.message = "Account locked. Try again in "
                + minutes + " minute(s).";
            return true;
        }

        if (!"ACTIVE".equalsIgnoreCase(status)) {
            result.message = "Account is " + status.toLowerCase();
            return true;
        }

        if ("admins".equals(table)) {
            String licenseError = LicenseManager.checkAdminLicense(
                db, id, expiry, licenseId
            );
            if (licenseError != null) {
                result.message = licenseError;
                return true;
            }
        }

        if (!PasswordHasher.verify(password, salt, hash)) {
            int newAttempts = attempts + 1;
            long newLockedUntil = 0;

            if (newAttempts >= MAX_ATTEMPTS) {
                newLockedUntil = System.currentTimeMillis() + LOCK_MILLIS;
                newAttempts = 0;
            }

            db.execSQL(
                "UPDATE " + table + " SET failed_attempts = ?, " +
                "locked_until = ? WHERE id = ?",
                new Object[]{newAttempts, newLockedUntil, id}
            );

            db.execSQL(
                "INSERT INTO login_attempts (username, principal_type, " +
                "success, device_id, created_at) VALUES (?, ?, 0, ?, ?)",
                new Object[]{
                    username, principalType,
                    DeviceIdentity.deviceId(context),
                    ActivityLogger.now()
                }
            );

            ActivityLogger.login(
                db, principalType, id, businessId, false, username
            );

            result.message = newLockedUntil > 0
                ? "Too many attempts. Account locked for 15 minutes."
                : "Invalid username or password";
            return true;
        }

        // Success
        if ("admins".equals(table)) {
            String deviceError = LicenseManager.registerDevice(
                context, db, id, licenseId
            );
            if (deviceError != null) {
                result.message = deviceError;
                return true;
            }
        }

        db.execSQL(
            "UPDATE " + table + " SET failed_attempts = 0, " +
            "locked_until = 0" +
            (isSuper
                ? ""
                : ", last_login_at = '" + ActivityLogger.now() + "'") +
            " WHERE id = ?",
            new Object[]{id}
        );

        db.execSQL(
            "INSERT INTO login_attempts (username, principal_type, " +
            "success, device_id, created_at) VALUES (?, ?, 1, ?, ?)",
            new Object[]{
                username, principalType,
                DeviceIdentity.deviceId(context),
                ActivityLogger.now()
            }
        );

        SessionManager.Session session = SessionManager.create(
            db, principalType, id, businessId,
            DeviceIdentity.deviceId(context)
        );

        saveToken(session.rawToken);

        ActivityLogger.login(
            db, principalType, id, businessId, true, username
        );

        result.success = true;
        result.message = "Login successful";
        result.principalType = principalType;
        result.principalId = id;
        result.businessId = businessId;
        result.displayName = username;
        return true;
    }

    /**
     * Verifies an employee against this Business device's local users table.
     * This method deliberately does not create or save a session token:
     * the LAN server must create the session using the REMOTE employee
     * device ID after successful verification.
     */
    public LoginResult authenticateEmployeeForLan(
        SQLiteDatabase db,
        String username,
        String password,
        String remoteDeviceId,
        long expectedBusinessId
    ) {
        LoginResult result = new LoginResult();
        if (username == null || username.trim().isEmpty()
            || password == null || password.isEmpty()
            || remoteDeviceId == null || remoteDeviceId.trim().isEmpty()
            || expectedBusinessId <= 0) {
            result.message = "Enter valid employee credentials and device";
            return result;
        }

        Cursor c = db.rawQuery(
            "SELECT id, business_id, password_hash, salt, status, " +
            "failed_attempts, locked_until, display_name " +
            "FROM users WHERE username = ? AND business_id = ? LIMIT 1",
            new String[]{username.trim(), String.valueOf(expectedBusinessId)}
        );

        long id;
        long businessId;
        String hash;
        String salt;
        String status;
        String displayName;
        int attempts;
        long lockedUntil;
        try {
            if (!c.moveToFirst()) {
                result.message = "Invalid username or password";
                return result;
            }
            id = c.getLong(0);
            businessId = c.getLong(1);
            hash = c.getString(2);
            salt = c.getString(3);
            status = c.getString(4);
            attempts = c.getInt(5);
            lockedUntil = c.getLong(6);
            displayName = c.getString(7);
        } finally {
            c.close();
        }

        if (!"ACTIVE".equalsIgnoreCase(status)) {
            result.message = "Account is " + status.toLowerCase();
            return result;
        }
        long now = System.currentTimeMillis();
        if (lockedUntil > now) {
            result.message = "Account locked. Try again in " +
                ((lockedUntil - now) / 60000L + 1) + " minute(s).";
            return result;
        }

        if (!PasswordHasher.verify(password, salt, hash)) {
            int nextAttempts = attempts + 1;
            long nextLockedUntil = 0;
            if (nextAttempts >= MAX_ATTEMPTS) {
                nextAttempts = 0;
                nextLockedUntil = now + LOCK_MILLIS;
            }
            db.execSQL(
                "UPDATE users SET failed_attempts = ?, locked_until = ? WHERE id = ?",
                new Object[]{nextAttempts, nextLockedUntil, id}
            );
            db.execSQL(
                "INSERT INTO login_attempts (username, principal_type, success, device_id, created_at) " +
                "VALUES (?, ?, 0, ?, ?)",
                new Object[]{username.trim(), SessionManager.PRINCIPAL_EMPLOYEE,
                    remoteDeviceId, ActivityLogger.now()}
            );
            ActivityLogger.login(db, SessionManager.PRINCIPAL_EMPLOYEE,
                id, businessId, false, username.trim());
            result.message = nextLockedUntil > 0
                ? "Too many attempts. Account locked for 15 minutes."
                : "Invalid username or password";
            return result;
        }

        db.execSQL(
            "UPDATE users SET failed_attempts = 0, locked_until = 0, last_login_at = ? WHERE id = ?",
            new Object[]{ActivityLogger.now(), id}
        );
        db.execSQL(
            "INSERT INTO login_attempts (username, principal_type, success, device_id, created_at) " +
            "VALUES (?, ?, 1, ?, ?)",
            new Object[]{username.trim(), SessionManager.PRINCIPAL_EMPLOYEE,
                remoteDeviceId, ActivityLogger.now()}
        );
        ActivityLogger.login(db, SessionManager.PRINCIPAL_EMPLOYEE,
            id, businessId, true, username.trim());

        result.success = true;
        result.message = "Login successful";
        result.principalType = SessionManager.PRINCIPAL_EMPLOYEE;
        result.principalId = id;
        result.businessId = businessId;
        result.displayName = displayName == null || displayName.trim().isEmpty()
            ? username.trim() : displayName;
        return result;
    }

    // =====================================================
    // CENTRAL SERVER SESSION (server already authenticated)
    // =====================================================

    /**
     * Creates a local session only after the central server has verified
     * credentials, role/app_type, business/admin status, license and device.
     * The local session token stays hashed in SQLite.
     */
    public SessionManager.Session completeCentralSession(
        SQLiteDatabase db,
        String principalType,
        long principalId,
        long businessId
    ) {
        SessionManager.revokeAllFor(db, principalType, principalId);
        SessionManager.Session session = SessionManager.create(
            db, principalType, principalId, businessId,
            DeviceIdentity.deviceId(context)
        );
        saveToken(session.rawToken);
        ActivityLogger.log(
            db, principalType, principalId, businessId,
            "LOGIN_SUCCESS", "auth", principalId, "central server auth"
        );
        return session;
    }

    /** Mirrors the central Super Admin username locally for display/setup. */
    public void upsertLocalSuperAdmin(
        SQLiteDatabase db,
        String username,
        String password
    ) {
        String salt = PasswordHasher.newSalt();
        String hash = PasswordHasher.hash(password, salt);
        String now = ActivityLogger.now();
        db.execSQL(
            "INSERT OR REPLACE INTO super_admin (id, username, " +
            "password_hash, salt, failed_attempts, locked_until, " +
            "created_at, updated_at) VALUES (1, ?, ?, ?, 0, 0, ?, ?)",
            new Object[]{
                username.trim(), hash, salt, now, now
            }
        );
    }

    /**
     * Change the Super Admin username and password.
     * Requires the current password to be provided for verification.
     * Updates the existing Super Admin record (id=1) with new credentials.
     * Invalidates all local sessions after the change.
     *
     * @param db               SQLiteDatabase instance
     * @param currentPassword  The existing Super Admin password (for verification)
     * @param newUsername      The new username (3+ characters)
     * @param newPassword      The new password (6+ characters)
     * @return Error message if failed, null if successful
     */
    public String changeSuperAdminCredentials(
        SQLiteDatabase db,
        String currentPassword,
        String newUsername,
        String newPassword
    ) {
        // Validate new username
        if (newUsername == null || newUsername.trim().length() < 3) {
            return "Username must be at least 3 characters";
        }

        // Validate new password
        if (newPassword == null || newPassword.length() < 6) {
            return "Password must be at least 6 characters";
        }

        // Read current Super Admin record
        Cursor c = db.rawQuery(
            "SELECT password_hash, salt FROM super_admin WHERE id = 1 LIMIT 1",
            null
        );

        String newHash = null;
        String newSalt = null;

        try {
            if (!c.moveToFirst()) {
                return "Super Admin account not found";
            }

            // Verify current password
            String currentHash = c.getString(0);
            String currentSalt = c.getString(1);

            if (!PasswordHasher.verify(currentPassword, currentHash, currentSalt)) {
                return "Current password is incorrect";
            }

            // Generate new password hash
            newSalt = PasswordHasher.newSalt();
            newHash = PasswordHasher.hash(newPassword, newSalt);

            // Update the existing Super Admin record (id=1 only)
            String now = ActivityLogger.now();
            db.execSQL(
                "UPDATE super_admin SET username = ?, password_hash = ?, salt = ?, updated_at = ? WHERE id = 1",
                new Object[]{
                    newUsername.trim(), newHash, newSalt, now
                }
            );

            // Invalidate all existing local sessions for Super Admin
            SessionManager.revokeAllByPrincipalType(
                db, SessionManager.PRINCIPAL_SUPER_ADMIN
            );

            // Clear the saved token so the user must re-authenticate
            saveToken(null);

            return null; // Success

        } finally {
            if (c != null) {
                c.close();
            }
        }
    }

    // =====================================================
    // CURRENT SESSION
    // =====================================================

    private SharedPreferences prefs() {
        return context.getSharedPreferences(
            PREFS, Context.MODE_PRIVATE
        );
    }

    private void saveToken(String token) {
        prefs().edit().putString(KEY_TOKEN, token).apply();
    }

    public String getToken() {
        return prefs().getString(KEY_TOKEN, null);
    }

    public SessionManager.Session getCurrentSession(SQLiteDatabase db) {
        String token = getToken();
        if (token == null) {
            return null;
        }

        SessionManager.Session session =
            SessionManager.validate(db, token);

        if (session == null) {
            prefs().edit().remove(KEY_TOKEN).apply();
        }

        return session;
    }

    public void logout(SQLiteDatabase db) {
        SessionManager.Session session = getCurrentSession(db);
        if (session != null) {
            SessionManager.revoke(db, session.id);
            ActivityLogger.log(
                db, session.principalType, session.principalId,
                session.businessId, "LOGOUT", "auth",
                session.principalId, null
            );
        }
        prefs().edit().remove(KEY_TOKEN).apply();
    }

    /**
     * Revokes every local session of a role and removes the saved token.
     * Used when the Business app launches (fresh Admin login every launch)
     * and when the Employee login screen is shown. License activation is
     * stored separately and is intentionally not touched here.
     */
    public void clearSessionsForRole(SQLiteDatabase db, String principalType) {
        db.execSQL(
            "UPDATE sessions SET revoked = 1 WHERE principal_type = ?",
            new Object[]{principalType}
        );
        prefs().edit().remove(KEY_TOKEN).apply();
    }

    public void clearBusinessAdminSessions(SQLiteDatabase db) {
        clearSessionsForRole(db, SessionManager.PRINCIPAL_ADMIN);
    }

    public void clearEmployeeSessions(SQLiteDatabase db) {
        clearSessionsForRole(db, SessionManager.PRINCIPAL_EMPLOYEE);
    }

    // =====================================================
    // PERMISSIONS
    // =====================================================

    public static String[] allBusinessPermissionCodes() {
        String[] codes = new String[PlatformSchema.PERMISSIONS.length];
        for (int i = 0; i < PlatformSchema.PERMISSIONS.length; i++) {
            codes[i] = PlatformSchema.PERMISSIONS[i][0];
        }
        return codes;
    }

    public boolean hasPermission(
        SQLiteDatabase db,
        SessionManager.Session session,
        String permissionCode
    ) {
        if (session == null || permissionCode == null) {
            return false;
        }

        if (SessionManager.PRINCIPAL_SUPER_ADMIN
            .equals(session.principalType)) {
            return true;
        }

        if (SessionManager.PRINCIPAL_ADMIN.equals(session.principalType)) {
            return adminHasPermission(db, session.principalId, permissionCode);
        }

        if (SessionManager.PRINCIPAL_EMPLOYEE
            .equals(session.principalType)) {
            return employeeHasPermission(
                db, session.principalId, permissionCode
            );
        }

        return false;
    }

    private boolean adminHasPermission(
        SQLiteDatabase db,
        long adminId,
        String permissionCode
    ) {
        Cursor c = db.rawQuery(
            "SELECT permissions FROM admins WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(adminId)}
        );

        String permissions = null;
        try {
            if (c.moveToFirst()) {
                permissions = c.getString(0);
            }
        } finally {
            c.close();
        }

        // No explicit restriction: an Admin has the full business set.
        if (permissions == null || permissions.trim().isEmpty()) {
            return true;
        }

        for (String code : permissions.split(",")) {
            if (code.trim().equals(permissionCode)) {
                return true;
            }
        }
        return false;
    }

    private boolean employeeHasPermission(
        SQLiteDatabase db,
        long userId,
        String permissionCode
    ) {
        Cursor c = db.rawQuery(
            "SELECT COUNT(*) FROM user_roles ur " +
            "INNER JOIN role_permissions rp ON rp.role_id = ur.role_id " +
            "INNER JOIN permissions p ON p.id = rp.permission_id " +
            "WHERE ur.user_id = ? AND p.code = ?",
            new String[]{String.valueOf(userId), permissionCode}
        );
        try {
            if (c.moveToFirst() && c.getInt(0) > 0) {
                return true;
            }
        } finally {
            c.close();
        }

        Cursor direct = db.rawQuery(
            "SELECT permissions FROM users WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(userId)}
        );
        try {
            if (!direct.moveToFirst()) {
                return false;
            }
            String value = direct.getString(0);
            if (value == null) {
                return false;
            }
            for (String code : value.split(",")) {
                if (code.trim().equals(permissionCode)) {
                    return true;
                }
            }
            return false;
        } finally {
            direct.close();
        }
    }
}
