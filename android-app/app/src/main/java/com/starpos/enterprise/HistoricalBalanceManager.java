
package com.starpos.enterprise;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

/**
 * STAR POS
 * Historical Balance Manager
 *
 * Calculates supplier and customer balances
 * for a selected historical date.
 */
public final class HistoricalBalanceManager {

    private static final String SUPPLIER_LEDGER =
            "supplier_transactions";

    private static final String CUSTOMER_LEDGER =
            "customer_ledger_entries";

    private HistoricalBalanceManager() {
    }

    public static class BalanceResult {

        public final long accountId;
        public final String accountType;
        public final String date;
        public final double debit;
        public final double credit;
        public final double balance;

        public BalanceResult(
                long accountId,
                String accountType,
                String date,
                double debit,
                double credit,
                double balance
        ) {
            this.accountId = accountId;
            this.accountType = accountType;
            this.date = date;
            this.debit = debit;
            this.credit = credit;
            this.balance = balance;
        }
    }

    /**
     * Supplier balance on a selected date.
     * Date format: yyyy-MM-dd
     *
     * Positive balance means payable to supplier.
     */
    public static BalanceResult getSupplierBalance(
            SQLiteDatabase db,
            long supplierId,
            String date
    ) {

        validate(db, supplierId, date);

        return calculate(
                db,
                SUPPLIER_LEDGER,
                "supplier_id",
                supplierId,
                "SUPPLIER",
                date
        );
    }

    /**
     * Customer balance on a selected date.
     * Date format: yyyy-MM-dd
     *
     * Positive balance means customer owes the shop.
     */
    public static BalanceResult getCustomerBalance(
            SQLiteDatabase db,
            long customerId,
            String date
    ) {

        validate(db, customerId, date);

        return calculate(
                db,
                CUSTOMER_LEDGER,
                "customer_id",
                customerId,
                "CUSTOMER",
                date
        );
    }

    /**
     * Calculates total debit, credit and closing balance.
     */
    private static BalanceResult calculate(
            SQLiteDatabase db,
            String table,
            String accountColumn,
            long accountId,
            String accountType,
            String date
    ) {

        double debit = 0;
        double credit = 0;

        String sql =
                "SELECT " +
                        "COALESCE(SUM(debit), 0), " +
                        "COALESCE(SUM(credit), 0) " +
                        "FROM " + table +
                        " WHERE " + accountColumn + " = ?" +
                        " AND substr(created_at, 1, 10) <= ?";

        try (Cursor cursor = db.rawQuery(
                sql,
                new String[]{
                        String.valueOf(accountId),
                        date
                }
        )) {

            if (cursor.moveToFirst()) {
                debit = cursor.getDouble(0);
                credit = cursor.getDouble(1);
            }
        }

        double balance = debit - credit;

        return new BalanceResult(
                accountId,
                accountType,
                date,
                money(debit),
                money(credit),
                money(balance)
        );
    }

    /**
     * Returns total supplier outstanding on a date.
     */
    public static double getTotalSupplierOutstanding(
            SQLiteDatabase db,
            String date
    ) {

        return getTotalOutstanding(
                db,
                SUPPLIER_LEDGER,
                date
        );
    }

    /**
     * Returns total customer outstanding on a date.
     */
    public static double getTotalCustomerOutstanding(
            SQLiteDatabase db,
            String date
    ) {

        return getTotalOutstanding(
                db,
                CUSTOMER_LEDGER,
                date
        );
    }

    private static double getTotalOutstanding(
            SQLiteDatabase db,
            String table,
            String date
    ) {

        validateDate(date);

        String sql =
                "SELECT COALESCE(SUM(debit - credit), 0) " +
                        "FROM " + table +
                        " WHERE substr(created_at, 1, 10) <= ?";

        try (Cursor cursor = db.rawQuery(
                sql,
                new String[]{date}
        )) {

            if (cursor.moveToFirst()) {
                return money(cursor.getDouble(0));
            }
        }

        return 0;
    }

    private static void validate(
            SQLiteDatabase db,
            long accountId,
            String date
    ) {

        if (db == null || !db.isOpen()) {
            throw new IllegalArgumentException(
                    "Database is not available."
            );
        }

        if (accountId <= 0) {
            throw new IllegalArgumentException(
                    "Invalid account ID."
            );
        }

        validateDate(date);
    }

    private static void validateDate(String date) {

        if (date == null
                || !date.matches("\\d{4}-\\d{2}-\\d{2}")) {

            throw new IllegalArgumentException(
                    "Date must use yyyy-MM-dd format."
            );
        }

        try {

            java.text.SimpleDateFormat format =
                    new java.text.SimpleDateFormat(
                            "yyyy-MM-dd",
                            java.util.Locale.US
                    );

            format.setLenient(false);

            java.util.Date parsed = format.parse(date);

            if (parsed == null) {
                throw new IllegalArgumentException(
                        "Invalid date."
                );
            }

        } catch (java.text.ParseException e) {

            throw new IllegalArgumentException(
                    "Invalid calendar date."
            );
        }
    }

    private static double money(double value) {

        return Math.round(value * 100.0) / 100.0;
    }
}
