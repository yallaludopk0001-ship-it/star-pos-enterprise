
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
 * Sale Payment Manager
 *
 * Handles payments received against existing sale invoices.
 *
 * IMPORTANT:
 * Call savePayment() inside a database transaction.
 */
public final class SalePaymentManager {

    private static final String SALES = "sales";
    private static final String PAYMENTS = "sale_payments";

    private SalePaymentManager() {
    }

    public static class Payment {

        public long id;
        public long saleId;
        public double amount;
        public String referenceNo;
        public String notes;
        public String createdAt;

        public Payment(
                long id,
                long saleId,
                double amount,
                String referenceNo,
                String notes,
                String createdAt
        ) {
            this.id = id;
            this.saleId = saleId;
            this.amount = amount;
            this.referenceNo = referenceNo;
            this.notes = notes;
            this.createdAt = createdAt;
        }
    }

    public static class PaymentResult {

        public final boolean success;
        public final String message;
        public final double paidAmount;
        public final double dueAmount;
        public final String paymentStatus;

        public PaymentResult(
                boolean success,
                String message,
                double paidAmount,
                double dueAmount,
                String paymentStatus
        ) {
            this.success = success;
            this.message = message;
            this.paidAmount = paidAmount;
            this.dueAmount = dueAmount;
            this.paymentStatus = paymentStatus;
        }
    }

    /**
     * Creates payment history table.
     * Safe to call multiple times.
     */
    public static void initialize(SQLiteDatabase db) {

        db.execSQL(
                "CREATE TABLE IF NOT EXISTS " + PAYMENTS + " (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "sale_id INTEGER NOT NULL, " +
                        "amount REAL NOT NULL CHECK(amount > 0), " +
                        "reference_no TEXT, " +
                        "notes TEXT, " +
                        "created_at TEXT NOT NULL, " +
                        "FOREIGN KEY(sale_id) REFERENCES " +
                        SALES + "(id) ON DELETE RESTRICT)"
        );

        db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_sale_payments_sale " +
                        "ON " + PAYMENTS + "(sale_id, id)"
        );
    }

    /**
     * Records payment against an existing sale.
     *
     * The caller must start a transaction before calling this method.
     * The caller must commit only if result.success is true.
     */
    public static PaymentResult savePayment(
            SQLiteDatabase db,
            long saleId,
            double amount,
            String referenceNo,
            String notes
    ) {

        if (saleId <= 0) {
            return failure("Invalid invoice ID.");
        }

        if (!isValid(amount) || amount <= 0) {
            return failure("Payment amount must be greater than zero.");
        }

        initialize(db);

        double oldPaid;
        double oldDue;

        try (Cursor cursor = db.rawQuery(
                "SELECT paid_amount, due_amount " +
                        "FROM " + SALES + " WHERE id = ?",
                new String[]{String.valueOf(saleId)}
        )) {

            if (!cursor.moveToFirst()) {
                return failure("Invoice not found.");
            }

            oldPaid = cursor.getDouble(0);
            oldDue = cursor.getDouble(1);
        }

        if (oldDue <= 0) {
            return failure("This invoice has no outstanding balance.");
        }

        if (amount > oldDue + 0.001) {
            return failure("Payment cannot be greater than outstanding balance.");
        }

        double newPaid = roundMoney(oldPaid + amount);
        double newDue = roundMoney(oldDue - amount);

        if (newDue < 0.01) {
            newDue = 0;
        }

        String status = newDue == 0 ? "PAID" : "PARTIAL";

        ContentValues paymentValues = new ContentValues();
        paymentValues.put("sale_id", saleId);
        paymentValues.put("amount", amount);
        paymentValues.put("reference_no", referenceNo);
        paymentValues.put("notes", notes);
        paymentValues.put("created_at", getCurrentDateTime());

        long paymentId = db.insert(
                PAYMENTS,
                null,
                paymentValues
        );

        if (paymentId <= 0) {
            return failure("Could not save payment history.");
        }

        ContentValues saleValues = new ContentValues();
        saleValues.put("paid_amount", newPaid);
        saleValues.put("due_amount", newDue);
        saleValues.put("payment_status", status);

        int updated = db.update(
                SALES,
                saleValues,
                "id = ?",
                new String[]{String.valueOf(saleId)}
        );

        if (updated != 1) {
            return failure("Could not update invoice.");
        }

        return new PaymentResult(
                true,
                "Payment saved successfully.",
                newPaid,
                newDue,
                status
        );
    }

    /**
     * Returns all payments for an invoice.
     */
    public static List<Payment> getPayments(
            SQLiteDatabase db,
            long saleId
    ) {

        List<Payment> result = new ArrayList<>();

        initialize(db);

        try (Cursor cursor = db.rawQuery(
                "SELECT id, sale_id, amount, reference_no, " +
                        "notes, created_at FROM " + PAYMENTS +
                        " WHERE sale_id = ? ORDER BY id ASC",
                new String[]{String.valueOf(saleId)}
        )) {

            while (cursor.moveToNext()) {

                result.add(new Payment(
                        cursor.getLong(0),
                        cursor.getLong(1),
                        cursor.getDouble(2),
                        cursor.getString(3),
                        cursor.getString(4),
                        cursor.getString(5)
                ));
            }
        }

        return result;
    }

    /**
     * Returns total amount received after invoice creation.
     */
    public static double getTotalPayments(
            SQLiteDatabase db,
            long saleId
    ) {

        initialize(db);

        try (Cursor cursor = db.rawQuery(
                "SELECT COALESCE(SUM(amount), 0) " +
                        "FROM " + PAYMENTS +
                        " WHERE sale_id = ?",
                new String[]{String.valueOf(saleId)}
        )) {

            if (cursor.moveToFirst()) {
                return cursor.getDouble(0);
            }
        }

        return 0;
    }

    private static PaymentResult failure(String message) {

        return new PaymentResult(
                false,
                message,
                0,
                0,
                "ERROR"
        );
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
                && value > 0;
    }

    private static double roundMoney(double value) {

        return Math.round(value * 100.0) / 100.0;
    }
}
