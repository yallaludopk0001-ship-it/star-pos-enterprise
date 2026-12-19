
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
 * STAR POS
 * Supplier Ledger Manager
 *
 * Uses the existing STAR POS database.
 * All write methods should be called inside a transaction
 * when they are part of another database operation.
 */
public final class SupplierLedgerManager {

    private static final String TABLE = "supplier_transactions";
    private static final String SUPPLIERS = "suppliers";

    private SupplierLedgerManager() {
    }

    public static class LedgerEntry {

        public long id;
        public long supplierId;
        public long purchaseId;
        public String transactionType;
        public String referenceNo;
        public double debit;
        public double credit;
        public double balanceAfter;
        public String notes;
        public String createdAt;

        public LedgerEntry(
                long id,
                long supplierId,
                long purchaseId,
                String transactionType,
                String referenceNo,
                double debit,
                double credit,
                double balanceAfter,
                String notes,
                String createdAt
        ) {
            this.id = id;
            this.supplierId = supplierId;
            this.purchaseId = purchaseId;
            this.transactionType = transactionType;
            this.referenceNo = referenceNo;
            this.debit = debit;
            this.credit = credit;
            this.balanceAfter = balanceAfter;
            this.notes = notes;
            this.createdAt = createdAt;
        }
    }

    /**
     * Creates supplier ledger table.
     * Safe to call more than once.
     */
    public static void initialize(SQLiteDatabase db) {

        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + TABLE + " (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "supplier_id INTEGER NOT NULL, " +
                        "purchase_id INTEGER DEFAULT 0, " +
                        "transaction_type TEXT NOT NULL, " +
                        "reference_no TEXT, " +
                        "debit REAL NOT NULL DEFAULT 0, " +
                        "credit REAL NOT NULL DEFAULT 0, " +
                        "balance_after REAL NOT NULL DEFAULT 0, " +
                        "notes TEXT, " +
                        "created_at TEXT NOT NULL, " +
                        "FOREIGN KEY(supplier_id) REFERENCES " +
                        SUPPLIERS + "(id) ON DELETE RESTRICT)"
        );

        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_supplier_ledger_supplier " +
                        "ON " + TABLE + "(supplier_id, id)"
        );

        db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS " +
                        "idx_supplier_ledger_purchase " +
                        "ON " + TABLE +
                        "(purchase_id) WHERE purchase_id > 0"
        );
    }

    /**
     * Records the supplier's opening balance once.
     *
     * Positive balance = amount payable to supplier.
     * Negative balance = advance paid to supplier.
     */
    public static boolean recordOpeningBalance(
            SQLiteDatabase db,
            long supplierId,
            double openingBalance
    ) {

        if (supplierId <= 0 || !isValid(openingBalance)) {
            return false;
        }

        initialize(db);

        if (hasAnyTransaction(db, supplierId)) {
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
                supplierId,
                0,
                "OPENING",
                "OPENING-" + supplierId,
                debit,
                credit,
                openingBalance,
                "Opening supplier balance"
        ) > 0;
    }

    /**
     * Records a purchase due.
     *
     * Call this inside the same transaction as savePurchase().
     * A purchase can only be entered once.
     */
    public static boolean recordPurchaseDue(
            SQLiteDatabase db,
            long supplierId,
            long purchaseId,
            String purchaseNumber,
            double dueAmount
    ) {

        if (supplierId <= 0
                || purchaseId <= 0
                || !isValid(dueAmount)) {
            return false;
        }

        initialize(db);

        if (dueAmount == 0) {
            return true;
        }

        if (purchaseAlreadyRecorded(db, purchaseId)) {
            return false;
        }

        double currentBalance = getCurrentLedgerBalance(
                db,
                supplierId
        );

        double newBalance = currentBalance + dueAmount;

        return insertEntry(
                db,
                supplierId,
                purchaseId,
                "PURCHASE",
                purchaseNumber,
                dueAmount,
                0,
                newBalance,
                "Purchase amount due"
        ) > 0;
    }

    /**
     * Records payment made to supplier.
     *
     * This method also updates suppliers.current_balance.
     * Call inside a database transaction.
     */
    public static boolean saveSupplierPayment(
            SQLiteDatabase db,
            long supplierId,
            double amount,
            String referenceNo,
            String notes
    ) {

        if (supplierId <= 0 || !isValid(amount) || amount <= 0) {
            return false;
        }

        initialize(db);

        double currentBalance = getCurrentLedgerBalance(
                db,
                supplierId
        );

        if (amount > currentBalance) {
            return false;
        }

        double newBalance = currentBalance - amount;

        ContentValues supplierValues = new ContentValues();
        supplierValues.put("current_balance", newBalance);

        int updated = db.update(
                SUPPLIERS,
                supplierValues,
                "id = ?",
                new String[]{String.valueOf(supplierId)}
        );

        if (updated != 1) {
            return false;
        }

        long result = insertEntry(
                db,
                supplierId,
                0,
                "PAYMENT",
                referenceNo,
                0,
                amount,
                newBalance,
                notes
        );

        return result > 0;
    }

    /**
     * Returns current ledger balance.
     */
    public static double getCurrentLedgerBalance(
            SQLiteDatabase db,
            long supplierId
    ) {

        double balance = 0;

        try (Cursor cursor = db.rawQuery(
                "SELECT debit, credit FROM " + TABLE +
                        " WHERE supplier_id = ? ORDER BY id ASC",
                new String[]{String.valueOf(supplierId)}
        )) {

            while (cursor.moveToNext()) {
                balance += cursor.getDouble(0);
                balance -= cursor.getDouble(1);
            }
        }

        return balance;
    }

    /**
     * Returns complete supplier ledger.
     */
    public static List<LedgerEntry> getSupplierLedger(
            SQLiteDatabase db,
            long supplierId
    ) {

        List<LedgerEntry> entries = new ArrayList<>();

        try (Cursor cursor = db.rawQuery(
                "SELECT id, supplier_id, purchase_id, " +
                        "transaction_type, reference_no, " +
                        "debit, credit, balance_after, " +
                        "notes, created_at " +
                        "FROM " + TABLE +
                        " WHERE supplier_id = ? ORDER BY id ASC",
                new String[]{String.valueOf(supplierId)}
        )) {

            while (cursor.moveToNext()) {

                entries.add(new LedgerEntry(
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

        return entries;
    }

    /**
     * Returns supplier balance as of a date.
     * Date format: yyyy-MM-dd
     */
    public static double getBalanceAsOf(
            SQLiteDatabase db,
            long supplierId,
            String date
    ) {

        if (date == null || date.trim().isEmpty()) {
            return getCurrentLedgerBalance(db, supplierId);
        }

        double balance = 0;

        try (Cursor cursor = db.rawQuery(
                "SELECT COALESCE(SUM(debit - credit), 0) " +
                        "FROM " + TABLE +
                        " WHERE supplier_id = ? " +
                        "AND substr(created_at, 1, 10) <= ?",
                new String[]{
                        String.valueOf(supplierId),
                        date
                }
        )) {

            if (cursor.moveToFirst()) {
                balance = cursor.getDouble(0);
            }
        }

        return balance;
    }

    private static boolean hasAnyTransaction(
            SQLiteDatabase db,
            long supplierId
    ) {

        try (Cursor cursor = db.rawQuery(
                "SELECT id FROM " + TABLE +
                        " WHERE supplier_id = ? LIMIT 1",
                new String[]{String.valueOf(supplierId)}
        )) {
            return cursor.moveToFirst();
        }
    }

    private static boolean purchaseAlreadyRecorded(
            SQLiteDatabase db,
            long purchaseId
    ) {

        try (Cursor cursor = db.rawQuery(
                "SELECT id FROM " + TABLE +
                        " WHERE purchase_id = ? LIMIT 1",
                new String[]{String.valueOf(purchaseId)}
        )) {
            return cursor.moveToFirst();
        }
    }

    private static long insertEntry(
            SQLiteDatabase db,
            long supplierId,
            long purchaseId,
            String type,
            String referenceNo,
            double debit,
            double credit,
            double balance,
            String notes
    ) {

        ContentValues values = new ContentValues();

        values.put("supplier_id", supplierId);
        values.put("purchase_id", purchaseId);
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
