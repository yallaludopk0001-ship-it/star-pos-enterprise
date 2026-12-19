
package com.starpos.enterprise;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * STAR POS - Customer Ledger Manager
 *
 * Uses a separate ledger table in the existing database.
 * All write operations should be called inside a transaction.
 */
public final class CustomerLedgerManager {

    private static final String TABLE = "customer_ledger_entries";
    private static final String CUSTOMERS = "customers";

    private CustomerLedgerManager() {
    }

    public static class LedgerEntry {

        public long id;
        public long customerId;
        public long saleId;
        public String type;
        public String referenceNo;
        public double debit;
        public double credit;
        public double balanceAfter;
        public String notes;
        public String createdAt;

        public LedgerEntry(
                long id,
                long customerId,
                long saleId,
                String type,
                String referenceNo,
                double debit,
                double credit,
                double balanceAfter,
                String notes,
                String createdAt
        ) {
            this.id = id;
            this.customerId = customerId;
            this.saleId = saleId;
            this.type = type;
            this.referenceNo = referenceNo;
            this.debit = debit;
            this.credit = credit;
            this.balanceAfter = balanceAfter;
            this.notes = notes;
            this.createdAt = createdAt;
        }
    }

    /**
     * Creates customer ledger table.
     */
    public static void initialize(SQLiteDatabase db) {

        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE + " (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "customer_id INTEGER NOT NULL, " +
                        "sale_id INTEGER DEFAULT 0, " +
                        "transaction_type TEXT NOT NULL, " +
                        "reference_no TEXT, " +
                        "debit REAL NOT NULL DEFAULT 0, " +
                        "credit REAL NOT NULL DEFAULT 0, " +
                        "balance_after REAL NOT NULL DEFAULT 0, " +
                        "notes TEXT, " +
                        "created_at TEXT NOT NULL, " +
                        "FOREIGN KEY(customer_id) REFERENCES " +
                        CUSTOMERS + "(id) ON DELETE RESTRICT)"
        );

        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_customer_ledger_customer " +
                        "ON " + TABLE + "(customer_id, id)"
        );

        db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "idx_customer_ledger_sale " +
                        "ON " + TABLE +
                        "(sale_id) WHERE sale_id > 0"
        );
    }

    /**
     * Records opening balance.
     *
     * Positive = customer owes the shop.
     * Negative = shop owes the customer.
     */
    public static boolean recordOpeningBalance(
            SQLiteDatabase db,
            long customerId,
            double openingBalance
    ) {

        if (customerId <= 0 || !isValid(openingBalance)) {
            return false;
        }

        initialize(db);

        if (hasEntries(db, customerId)) {
            return false;
        }

        if (openingBalance == 0) {
            return true;
        }

        double debit = openingBalance > 0
                ? openingBalance : 0;

        double credit = openingBalance < 0
                ? Math.abs(openingBalance) : 0;

        return insertEntry(
                db,
                customerId,
                0,
                "OPENING",
                "OPENING-" + customerId,
                debit,
                credit,
                openingBalance,
                "Opening customer balance"
        ) > 0;
    }

    /**
     * Records a credit sale.
     *
     * Call inside the same transaction as saveSale().
     */
    public static boolean recordSaleDue(
            SQLiteDatabase db,
            long customerId,
            long saleId,
            String invoiceNumber,
            double dueAmount
    ) {

        if (customerId <= 0
                || saleId <= 0
                || !isValid(dueAmount)) {
            return false;
        }

        initialize(db);

        if (dueAmount == 0) {
            return true;
        }

        if (saleAlreadyRecorded(db, saleId)) {
            return false;
        }

        double balance = getLedgerBalance(db, customerId);
        double newBalance = balance + dueAmount;

        return insertEntry(
                db,
                customerId,
                saleId,
                "SALE_DUE",
                invoiceNumber,
                dueAmount,
                0,
                newBalance,
                "Credit sale"
        ) > 0;
    }

    /**
     * Records customer payment.
     *
     * Also updates customers.current_balance.
     * Call inside a database transaction.
     */
    public static boolean savePayment(
            SQLiteDatabase db,
            long customerId,
            double amount,
            String referenceNo,
            String notes
    ) {

        if (customerId <= 0 || !isValid(amount) || amount <= 0) {
            return false;
        }

        initialize(db);

        double balance = getLedgerBalance(db, customerId);

        if (amount > balance) {
            return false;
        }

        double newBalance = balance - amount;

        ContentValues values = new ContentValues();
        values.put("current_balance", newBalance);

        int updated = db.update(
                CUSTOMERS,
                values,
                "id = ?",
                new String[]{String.valueOf(customerId)}
        );

        if (updated != 1) {
            return false;
        }

        return insertEntry(
                db,
                customerId,
                0,
                "PAYMENT",
                referenceNo,
                0,
                amount,
                newBalance,
                notes
        ) > 0;
    }

    /**
     * Returns current ledger balance.
     */
    public static double getLedgerBalance(
            SQLiteDatabase db,
            long customerId
    ) {

        double balance = 0;

        try (Cursor cursor = db.rawQuery(
                "SELECT COALESCE(SUM(debit - credit), 0) " +
                        "FROM " + TABLE +
                        " WHERE customer_id = ?",
                new String[]{String.valueOf(customerId)}
        )) {

            if (cursor.moveToFirst()) {
                balance = cursor.getDouble(0);
            }
        }

        return balance;
    }

    /**
     * Returns customer balance as of a date.
     * Date format: yyyy-MM-dd
     */
    public static double getBalanceAsOf(
            SQLiteDatabase db,
            long customerId,
            String date
    ) {

        if (date == null || date.trim().isEmpty()) {
            return getLedgerBalance(db, customerId);
        }

        try (Cursor cursor = db.rawQuery(
                "SELECT COALESCE(SUM(debit - credit), 0) " +
                        "FROM " + TABLE +
                        " WHERE customer_id = ? " +
                        "AND substr(created_at, 1, 10) <= ?",
                new String[]{
                        String.valueOf(customerId),
                        date
                }
        )) {

            if (cursor.moveToFirst()) {
                return cursor.getDouble(0);
            }
        }

        return 0;
    }

    /**
     * Returns complete customer ledger.
     */
    public static List<LedgerEntry> getLedger(
            SQLiteDatabase db,
            long customerId
    ) {

        List<LedgerEntry> result = new ArrayList<>();

        try (Cursor cursor = db.rawQuery(
                "SELECT id, customer_id, sale_id, " +
                        "transaction_type, reference_no, " +
                        "debit, credit, balance_after, " +
                        "notes, created_at " +
                        "FROM " + TABLE +
                        " WHERE customer_id = ? ORDER BY id ASC",
                new String[]{String.valueOf(customerId)}
        )) {

            while (cursor.moveToNext()) {

                result.add(new LedgerEntry(
                        cursor.getLong(0),
                        cursor.getLong(1),
                        cursor.getLong(2),
                        cursor.getString(3),
                        cursor.getString(4),
                        cursor.getDouble(5),
                        cursor.getDouble(6),
                        cursor.getDouble(7),
                        cursor.getString(8),
                        cursor.getString(9)
                ));
            }
        }

        return result;
    }

    private static boolean hasEntries(
            SQLiteDatabase db,
            long customerId
    ) {

        try (Cursor cursor = db.rawQuery(
                "SELECT id FROM " + TABLE +
                        " WHERE customer_id = ? LIMIT 1",
                new String[]{String.valueOf(customerId)}
        )) {
            return cursor.moveToFirst();
        }
    }

    private static boolean saleAlreadyRecorded(
            SQLiteDatabase db,
            long saleId
    ) {

        try (Cursor cursor = db.rawQuery(
                "SELECT id FROM " + TABLE +
                        " WHERE sale_id = ? LIMIT 1",
                new String[]{String.valueOf(saleId)}
        )) {
            return cursor.moveToFirst();
        }
    }

    private static long insertEntry(
            SQLiteDatabase db,
            long customerId,
            long saleId,
            String type,
            String referenceNo,
            double debit,
            double credit,
            double balance,
            String notes
    ) {

        ContentValues values = new ContentValues();

        values.put("customer_id", customerId);
        values.put("sale_id", saleId);
        values.put("transaction_type", type);
        values.put("reference_no", referenceNo);
        values.put("debit", debit);
        values.put("credit", credit);
        values.put("balance_after", balance);
        values.put("notes", notes);
        values.put("created_at", getCurrentDateTime());

        return db.insert(TABLE, null, values);
    }

    private static String getCurrentDateTime() {

        return new SimpleDateFormat(
                "yyyy-MM-dd HH:mm:ss",
                Locale.US
        ).format(new Date());
    }

    private static boolean isValid(double value) {

        return !Double.isNaN(value)
                && !Double.isInfinite(value)
                && value >= 0;
    }
}
