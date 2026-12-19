
package com.starpos.enterprise;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

/**
 * STAR POS
 * Database Migration Manager
 *
 * Creates new modular ledger tables and migrates
 * legacy supplier/customer balances safely.
 *
 * IMPORTANT:
 * Run migrate() inside the database upgrade transaction.
 */
public final class DatabaseMigrationManager {

    private DatabaseMigrationManager() {
    }

    /**
     * Main migration entry point.
     */
    public static void migrate(SQLiteDatabase db) {

        if (db == null || !db.isOpen()) {
            throw new IllegalArgumentException(
                    "Database is not available."
            );
        }

        SupplierLedgerManager.initialize(db);
        CustomerLedgerManager.initialize(db);
        SalePaymentManager.initialize(db);

        migrateSupplierOpeningBalances(db);
        migrateCustomerOpeningBalances(db);
        migrateExistingCustomerSaleDues(db);
    }

    /**
     * Migrates current supplier balances as opening entries.
     * Existing ledger entries are not duplicated.
     */
    private static void migrateSupplierOpeningBalances(
            SQLiteDatabase db
    ) {

        try (Cursor cursor = db.rawQuery(
                "SELECT id, current_balance FROM suppliers",
                null
        )) {

            while (cursor.moveToNext()) {

                long supplierId = cursor.getLong(0);
                double balance = cursor.getDouble(1);

                SupplierLedgerManager.recordOpeningBalance(
                        db,
                        supplierId,
                        balance
                );
            }
        }
    }

    /**
     * Migrates current customer balances as opening entries.
     *
     * If customer already has ledger entries, no opening
     * entry is added.
     */
    private static void migrateCustomerOpeningBalances(
            SQLiteDatabase db
    ) {

        try (Cursor cursor = db.rawQuery(
                "SELECT id, current_balance FROM customers",
                null
        )) {

            while (cursor.moveToNext()) {

                long customerId = cursor.getLong(0);
                double balance = cursor.getDouble(1);

                CustomerLedgerManager.recordOpeningBalance(
                        db,
                        customerId,
                        balance
                );
            }
        }
    }

    /**
     * Migrates old credit sales into the new customer ledger.
     *
     * Sale IDs are protected by a unique index in the ledger.
     */
    private static void migrateExistingCustomerSaleDues(
            SQLiteDatabase db
    ) {

        String sql =
                "SELECT id, customer_id, invoice_no, due_amount " +
                        "FROM sales " +
                        "WHERE customer_id > 0 AND due_amount > 0";

        try (Cursor cursor = db.rawQuery(sql, null)) {

            while (cursor.moveToNext()) {

                long saleId = cursor.getLong(0);
                long customerId = cursor.getLong(1);
                String invoiceNo = cursor.getString(2);
                double due = cursor.getDouble(3);

                if (saleAlreadyMigrated(db, saleId)) {
                    continue;
                }

                CustomerLedgerManager.recordSaleDue(
                        db,
                        customerId,
                        saleId,
                        invoiceNo,
                        due
                );
            }
        }
    }

    private static boolean saleAlreadyMigrated(
            SQLiteDatabase db,
            long saleId
    ) {

        try (Cursor cursor = db.rawQuery(
                "SELECT id FROM customer_ledger_entries " +
                        "WHERE sale_id = ? LIMIT 1",
                new String[]{String.valueOf(saleId)}
        )) {
            return cursor.moveToFirst();
        }
    }
}
