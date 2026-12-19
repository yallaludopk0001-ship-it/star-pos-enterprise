
package com.starpos.enterprise;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * STAR POS
 * Report Calculator
 *
 * Calculates financial report summaries.
 * This class does not access the database directly.
 */
public final class ReportCalculator {

    private ReportCalculator() {
    }

    public static class ReportSummary {

        public final double totalSales;
        public final double totalPurchases;
        public final double totalReceived;
        public final double totalDue;
        public final double totalProfit;
        public final double netIncome;
        public final double profitMargin;
        public final double collectionRate;

        public ReportSummary(
                double totalSales,
                double totalPurchases,
                double totalReceived,
                double totalDue,
                double totalProfit,
                double netIncome,
                double profitMargin,
                double collectionRate
        ) {
            this.totalSales = totalSales;
            this.totalPurchases = totalPurchases;
            this.totalReceived = totalReceived;
            this.totalDue = totalDue;
            this.totalProfit = totalProfit;
            this.netIncome = netIncome;
            this.profitMargin = profitMargin;
            this.collectionRate = collectionRate;
        }
    }

    /**
     * Builds a report from database totals.
     *
     * totalProfit must be the actual profit calculated
     * after deducting product cost and applicable tax.
     */
    public static ReportSummary calculate(
            double totalSales,
            double totalPurchases,
            double totalReceived,
            double totalDue,
            double totalProfit
    ) {

        validate(totalSales);
        validate(totalPurchases);
        validate(totalReceived);
        validate(totalDue);
        validate(totalProfit);

        double netIncome = totalSales - totalPurchases;

        double profitMargin = totalSales > 0
                ? (totalProfit / totalSales) * 100.0
                : 0;

        double collectionRate = totalSales > 0
                ? (totalReceived / totalSales) * 100.0
                : 0;

        return new ReportSummary(
                money(totalSales),
                money(totalPurchases),
                money(totalReceived),
                money(totalDue),
                money(totalProfit),
                money(netIncome),
                money(profitMargin),
                money(collectionRate)
        );
    }

    /**
     * Returns profit or loss status.
     */
    public static String getProfitStatus(double profit) {

        validate(profit);

        if (profit > 0) {
            return "PROFIT";
        }

        if (profit < 0) {
            return "LOSS";
        }

        return "BREAK EVEN";
    }

    /**
     * Calculates remaining amount.
     */
    public static double calculateDue(
            double totalAmount,
            double paidAmount
    ) {

        validate(totalAmount);
        validate(paidAmount);

        if (paidAmount > totalAmount) {
            throw new IllegalArgumentException(
                    "Paid amount cannot exceed total amount."
            );
        }

        return money(totalAmount - paidAmount);
    }

    /**
     * Calculates percentage safely.
     */
    public static double percentage(
            double part,
            double total
    ) {

        validate(part);
        validate(total);

        if (total == 0) {
            return 0;
        }

        return money((part / total) * 100.0);
    }

    private static void validate(double value) {

        if (Double.isNaN(value)
                || Double.isInfinite(value)
                || value < 0) {

            throw new IllegalArgumentException(
                    "Invalid report amount."
            );
        }
    }

    private static double money(double value) {

        return BigDecimal.valueOf(value)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
