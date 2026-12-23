package com.starpos.enterprise;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * License keys, device registration and installation protection.
 *
 * A license key looks like STAR-XXXX-XXXX-XXXX-CCCC where CCCC is an
 * HMAC checksum of the first three groups, so randomly typed keys are
 * rejected. Keys still have to exist in the licenses table to activate.
 */
public final class LicenseManager {

    private static final String ALPHABET =
        "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private static final String CHECKSUM_SECRET =
        "STARPOS-LICENSE-V1-9f2c41d7a8b3e650";

    public static final String STATUS_UNUSED = "UNUSED";
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_SUSPENDED = "SUSPENDED";
    public static final String STATUS_REVOKED = "REVOKED";
    public static final String STATUS_EXPIRED = "EXPIRED";

    public static final String SETTING_ENFORCE = "license_enforcement";

    private LicenseManager() {
    }

    // =====================================================
    // KEY GENERATION / VALIDATION
    // =====================================================

    public static String generateKey() {
        SecureRandom random = new SecureRandom();
        StringBuilder sb = new StringBuilder("STAR");

        for (int group = 0; group < 3; group++) {
            sb.append("-");
            for (int i = 0; i < 4; i++) {
                sb.append(ALPHABET.charAt(
                    random.nextInt(ALPHABET.length())
                ));
            }
        }

        String body = sb.toString();
        return body + "-" + checksum(body);
    }

    private static String checksum(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(
                CHECKSUM_SECRET.getBytes(
                    java.nio.charset.StandardCharsets.UTF_8
                ),
                "HmacSHA256"
            ));
            byte[] out = mac.doFinal(
                body.getBytes(java.nio.charset.StandardCharsets.UTF_8)
            );

            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                int index = (out[i] & 0xFF) % ALPHABET.length();
                sb.append(ALPHABET.charAt(index));
            }
            return sb.toString();

        } catch (Exception e) {
            throw new IllegalStateException("License checksum failed", e);
        }
    }

    public static boolean isValidKeyFormat(String key) {
        if (key == null) {
            return false;
        }
        String value = key.trim().toUpperCase(Locale.US);
        if (!value.matches("STAR(-[A-Z0-9]{4}){4}")) {
            return false;
        }
        String body = value.substring(0, value.length() - 5);
        return checksum(body).equals(value.substring(value.length() - 4));
    }

    // =====================================================
    // LICENSE RECORDS
    // =====================================================

    public static long createLicense(
        SQLiteDatabase db,
        String expiryDate,
        int maxDevices,
        String notes
    ) {
        String key = generateKey();
        String now = ActivityLogger.now();

        ContentValues values = new ContentValues();
        values.put("license_key", key);
        values.put("status", STATUS_UNUSED);
        values.put("expiry_date", expiryDate);
        values.put("max_devices", maxDevices <= 0 ? 1 : maxDevices);
        values.put("notes", notes);
        values.put("created_at", now);
        values.put("updated_at", now);

        return db.insertOrThrow("licenses", null, values);
    }

    public static boolean assignLicense(
        SQLiteDatabase db,
        long licenseId,
        long adminId,
        long businessId,
        String expiryDate
    ) {
        ContentValues values = new ContentValues();
        values.put("admin_id", adminId);
        values.put("business_id", businessId);
        values.put("status", STATUS_ACTIVE);
        values.put("activation_date", ActivityLogger.now());
        if (expiryDate != null && !expiryDate.trim().isEmpty()) {
            values.put("expiry_date", expiryDate.trim());
        }
        values.put("updated_at", ActivityLogger.now());

        int updated = db.update(
            "licenses", values, "id = ?",
            new String[]{String.valueOf(licenseId)}
        );

        if (updated > 0) {
            ContentValues adminValues = new ContentValues();
            adminValues.put("license_id", licenseId);
            if (expiryDate != null && !expiryDate.trim().isEmpty()) {
                adminValues.put("expiry_date", expiryDate.trim());
            } else {
                adminValues.putNull("expiry_date");
            }
            adminValues.put("updated_at", ActivityLogger.now());
            db.update(
                "admins", adminValues, "id = ?",
                new String[]{String.valueOf(adminId)}
            );
        }

        return updated > 0;
    }

    public static boolean unassignLicense(
        SQLiteDatabase db,
        long adminId
    ) {
        Cursor c = db.rawQuery(
            "SELECT license_id FROM admins WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(adminId)}
        );
        long licenseId = 0;
        try {
            if (c.moveToFirst()) {
                licenseId = c.getLong(0);
            }
        } finally {
            c.close();
        }

        if (licenseId > 0) {
            ContentValues values = new ContentValues();
            values.putNull("admin_id");
            values.putNull("business_id");
            values.put("status", STATUS_UNUSED);
            values.put("updated_at", ActivityLogger.now());
            db.update(
                "licenses", values, "id = ?",
                new String[]{String.valueOf(licenseId)}
            );
        }

        ContentValues adminValues = new ContentValues();
        adminValues.putNull("license_id");
        adminValues.putNull("expiry_date");
        adminValues.put("updated_at", ActivityLogger.now());

        return db.update(
            "admins", adminValues, "id = ?",
            new String[]{String.valueOf(adminId)}
        ) > 0;
    }

    public static boolean setLicenseStatus(
        SQLiteDatabase db,
        long licenseId,
        String status
    ) {
        ContentValues values = new ContentValues();
        values.put("status", status);
        values.put("updated_at", ActivityLogger.now());

        return db.update(
            "licenses", values, "id = ?",
            new String[]{String.valueOf(licenseId)}
        ) > 0;
    }

    public static boolean isExpired(String expiryDate) {
        if (expiryDate == null || expiryDate.trim().isEmpty()) {
            return false;
        }

        String date = expiryDate.trim();
        if (date.length() > 10) {
            date = date.substring(0, 10);
        }

        String today = ActivityLogger.now().substring(0, 10);
        return date.compareTo(today) < 0;
    }

    /**
     * Returns an error message when an Admin may not log in, or null.
     * Licenses are optional until one is assigned; once assigned, they are
     * enforced (active + not expired). Hard enforcement for unlicensed
     * installs is controlled by the license_enforcement global setting.
     */
    public static String checkAdminLicense(
        SQLiteDatabase db,
        long adminId,
        String expiryDate,
        long licenseId
    ) {
        if (isExpired(expiryDate)) {
            return "License expired. Contact your Super Admin.";
        }

        if (licenseId <= 0) {
            if (isEnforcementEnabled(db)) {
                return "No license assigned. Contact your Super Admin.";
            }
            return null;
        }

        Cursor c = db.rawQuery(
            "SELECT status, expiry_date FROM licenses WHERE id = ? LIMIT 1",
            new String[]{String.valueOf(licenseId)}
        );

        String status;
        String licenseExpiry;
        try {
            if (!c.moveToFirst()) {
                return "License not found. Contact your Super Admin.";
            }
            status = c.getString(0);
            licenseExpiry = c.getString(1);
        } finally {
            c.close();
        }

        if (STATUS_REVOKED.equals(status)) {
            return "License revoked. Contact your Super Admin.";
        }
        if (STATUS_SUSPENDED.equals(status)) {
            return "License suspended. Contact your Super Admin.";
        }
        if (isExpired(licenseExpiry)) {
            return "License expired. Contact your Super Admin.";
        }

        return null;
    }

    // =====================================================
    // ENFORCEMENT SETTING
    // =====================================================

    public static boolean isEnforcementEnabled(SQLiteDatabase db) {
        return "1".equals(getSetting(db, SETTING_ENFORCE, "0"));
    }

    public static void setEnforcementEnabled(
        SQLiteDatabase db,
        boolean enabled
    ) {
        setSetting(db, SETTING_ENFORCE, enabled ? "1" : "0");
    }

    public static String getSetting(
        SQLiteDatabase db,
        String key,
        String defaultValue
    ) {
        Cursor c = db.rawQuery(
            "SELECT setting_value FROM platform_settings " +
            "WHERE setting_key = ? LIMIT 1",
            new String[]{key}
        );
        try {
            return c.moveToFirst() ? c.getString(0) : defaultValue;
        } finally {
            c.close();
        }
    }

    public static void setSetting(
        SQLiteDatabase db,
        String key,
        String value
    ) {
        db.execSQL(
            "INSERT OR REPLACE INTO platform_settings " +
            "(setting_key, setting_value) VALUES (?, ?)",
            new Object[]{key, value}
        );
    }

    // =====================================================
    // DEVICE REGISTRATION
    // =====================================================

    /**
     * Registers this device for an Admin login. Returns an error message
     * when the device is blocked or the license device limit is reached.
     */
    public static String registerDevice(
        Context context,
        SQLiteDatabase db,
        long adminId,
        long licenseId
    ) {
        String deviceId = DeviceIdentity.deviceId(context);
        String now = ActivityLogger.now();

        Cursor c = db.rawQuery(
            "SELECT id, status, admin_id FROM registered_devices " +
            "WHERE device_id = ? LIMIT 1",
            new String[]{deviceId}
        );

        long deviceRowId = 0;
        String status = null;
        long boundAdmin = 0;

        try {
            if (c.moveToFirst()) {
                deviceRowId = c.getLong(0);
                status = c.getString(1);
                boundAdmin = c.getLong(2);
            }
        } finally {
            c.close();
        }

        if (deviceRowId > 0) {
            if ("BLOCKED".equals(status) || "REVOKED".equals(status)) {
                return "This device is " + status.toLowerCase()
                    + ". Contact your Super Admin.";
            }

            if (boundAdmin > 0 && boundAdmin != adminId) {
                return "This device is registered to another Admin.";
            }

            ContentValues values = new ContentValues();
            values.put("admin_id", adminId);
            if (licenseId > 0) {
                values.put("license_id", licenseId);
            }
            values.put("app_version", DeviceIdentity.appVersion(context));
            values.put("last_seen_at", now);

            db.update(
                "registered_devices", values, "id = ?",
                new String[]{String.valueOf(deviceRowId)}
            );
            return null;
        }

        if (licenseId > 0) {
            Cursor limitCursor = db.rawQuery(
                "SELECT l.max_devices, " +
                "(SELECT COUNT(*) FROM registered_devices d " +
                "WHERE d.license_id = l.id AND d.status = 'ACTIVE') " +
                "FROM licenses l WHERE l.id = ? LIMIT 1",
                new String[]{String.valueOf(licenseId)}
            );

            int maxDevices = 1;
            int activeDevices = 0;

            try {
                if (limitCursor.moveToFirst()) {
                    maxDevices = limitCursor.getInt(0);
                    activeDevices = limitCursor.getInt(1);
                }
            } finally {
                limitCursor.close();
            }

            if (activeDevices >= maxDevices) {
                return "Device limit reached for this license ("
                    + maxDevices + "). Contact your Super Admin.";
            }
        }

        ContentValues values = new ContentValues();
        values.put("device_id", deviceId);
        values.put("admin_id", adminId);
        values.put("license_id", licenseId > 0 ? licenseId : null);
        values.put("device_name", DeviceIdentity.deviceName());
        values.put("app_version", DeviceIdentity.appVersion(context));
        values.put("status", "ACTIVE");
        values.put("registered_at", now);
        values.put("last_seen_at", now);

        db.insertWithOnConflict(
            "registered_devices", null, values,
            SQLiteDatabase.CONFLICT_IGNORE
        );

        return null;
    }

    public static boolean setDeviceStatus(
        SQLiteDatabase db,
        long deviceRowId,
        String status
    ) {
        ContentValues values = new ContentValues();
        values.put("status", status);
        values.put("last_seen_at", ActivityLogger.now());

        return db.update(
            "registered_devices", values, "id = ?",
            new String[]{String.valueOf(deviceRowId)}
        ) > 0;
    }

    // =====================================================
    // LISTING
    // =====================================================

    public static class LicenseRow {
        public long id;
        public String key;
        public String status;
        public String activationDate;
        public String expiryDate;
        public int maxDevices;
        public long adminId;
        public String adminName;
        public String businessName;
        public String notes;
    }

    public static List<LicenseRow> getLicenses(SQLiteDatabase db) {
        List<LicenseRow> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT l.id, l.license_key, l.status, l.activation_date, " +
            "l.expiry_date, l.max_devices, IFNULL(l.admin_id, 0), " +
            "IFNULL(a.display_name, ''), IFNULL(b.name, ''), " +
            "IFNULL(l.notes, '') " +
            "FROM licenses l " +
            "LEFT JOIN admins a ON a.id = l.admin_id " +
            "LEFT JOIN businesses b ON b.id = l.business_id " +
            "ORDER BY l.id DESC",
            null
        );

        try {
            while (c.moveToNext()) {
                LicenseRow row = new LicenseRow();
                row.id = c.getLong(0);
                row.key = c.getString(1);
                row.status = c.getString(2);
                row.activationDate = c.getString(3);
                row.expiryDate = c.getString(4);
                row.maxDevices = c.getInt(5);
                row.adminId = c.getLong(6);
                row.adminName = c.getString(7);
                row.businessName = c.getString(8);
                row.notes = c.getString(9);

                if (STATUS_ACTIVE.equals(row.status)
                    && isExpired(row.expiryDate)) {
                    row.status = STATUS_EXPIRED;
                }

                list.add(row);
            }
        } finally {
            c.close();
        }

        return list;
    }

    public static class DeviceRow {
        public long id;
        public String deviceId;
        public String deviceName;
        public String appVersion;
        public String status;
        public String registeredAt;
        public String lastSeenAt;
        public String adminName;
    }

    public static List<DeviceRow> getDevices(SQLiteDatabase db) {
        List<DeviceRow> list = new ArrayList<>();

        Cursor c = db.rawQuery(
            "SELECT d.id, d.device_id, IFNULL(d.device_name, ''), " +
            "IFNULL(d.app_version, ''), d.status, " +
            "IFNULL(d.registered_at, ''), IFNULL(d.last_seen_at, ''), " +
            "IFNULL(a.display_name, '') " +
            "FROM registered_devices d " +
            "LEFT JOIN admins a ON a.id = d.admin_id " +
            "ORDER BY d.id DESC",
            null
        );

        try {
            while (c.moveToNext()) {
                DeviceRow row = new DeviceRow();
                row.id = c.getLong(0);
                row.deviceId = c.getString(1);
                row.deviceName = c.getString(2);
                row.appVersion = c.getString(3);
                row.status = c.getString(4);
                row.registeredAt = c.getString(5);
                row.lastSeenAt = c.getString(6);
                row.adminName = c.getString(7);
                list.add(row);
            }
        } finally {
            c.close();
        }

        return list;
    }
}
