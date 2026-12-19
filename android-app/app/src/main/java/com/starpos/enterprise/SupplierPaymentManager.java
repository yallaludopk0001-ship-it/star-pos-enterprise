
package com.starpos.enterprise;

import android.database.sqlite.SQLiteDatabase;

/**
 * STAR POS
 * Supplier Payment Manager
 *
 * Handles supplier payments safely using
 * the existing SupplierLedgerManager.
 */
public final class SupplierPaymentManager {

    private SupplierPaymentManager() {
    }

    public static class PaymentResult {

        public final boolean success;
        public final String message;
        public final long supplierId;
        public final double amount;

        public PaymentResult(
                boolean success,
                String message,
                long supplierId,
                double amount
        ) {
            this.success = success;
            this.message = message;
            this.supplierId = supplierId;
            this.amount = amount;
        }
    }

    /**
     * Saves supplier payment in a database transaction.
     *
     * Do not call this method inside another active transaction.
     */
    public static PaymentResult savePayment(
            SQLiteDatabase db,
            long supplierId,
            double amount,
            String referenceNo,
            String notes
    ) {

        if (db == null || !db.isOpen()) {
            return failure(
                    "Database is not available.",
                    supplierId,
                    amount
            );
        }

        if (db.inTransaction()) {
            return failure(
                    "An existing database transaction is active.",
                    supplierId,
                    amount
            );
        }

        if (supplierId <= 0) {
            return failure(
                    "Invalid supplier.",
                    supplierId,
                    amount
            );
        }

        if (Double.isNaN(amount)
                || Double.isInfinite(amount)
                || amount <= 0) {

            return failure(
                    "Payment amount must be greater than zero.",
                    supplierId,
                    amount
            );
        }

        boolean transactionStarted = false;

        try {

            db.beginTransaction();
            transactionStarted = true;

            boolean saved =
                    SupplierLedgerManager.saveSupplierPayment(
                            db,
                            supplierId,
                            amount,
                            referenceNo,
                            notes
                    );

            if (!saved) {
                return failure(
                        "Payment could not be saved. Check supplier balance.",
                        supplierId,
                        amount
                );
            }

            db.setTransactionSuccessful();

            return new PaymentResult(
                    true,
                    "Supplier payment saved successfully.",
                    supplierId,
                    amount
            );

        } catch (Exception e) {

            return failure(
                    "Payment failed: " + e.getMessage(),
                    supplierId,
                    amount
            );

        } finally {

            if (transactionStarted) {
                db.endTransaction();
            }
        }
    }

    private static PaymentResult failure(
            String message,
            long supplierId,
            double amount
    ) {

        return new PaymentResult(
                false,
                message,
                supplierId,
                amount
        );
    }
}
