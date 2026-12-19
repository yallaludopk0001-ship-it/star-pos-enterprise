
package com.starpos.enterprise;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * STAR POS
 * Profit Calculator
 *
 * Calculates actual profit, cost and margin.
 * Uses TaxCalculator for tax-aware profit.
 */
public final class ProfitCalculator {

    private ProfitCalculator() {
    }

    public static class ProfitResult {

        public final double totalPurchaseCost;
        public final double totalSaleAmount;
        public final double netRevenue;
        public final double taxAmount;
        public final double profit;
        public final double profitMargin;
        public final double markupPercentage;

        public ProfitResult(
                double totalPurchaseCost,
                double totalSaleAmount,
                double netRevenue,
                double taxAmount,
                double profit,
                double profitMargin,
                double markupPercentage
        ) {
            this.totalPurchaseCost = totalPurchaseCost;
            this.totalSaleAmount = totalSaleAmount;
            this.netRevenue = netRevenue;
            this.taxAmount = taxAmount;
            this.profit = profit;
            this.profitMargin = profitMargin;
            this.markupPercentage = markupPercentage;
        }
    }

    /**
     * Calculates profit for one product or sale line.
     */
    public static ProfitResult calculate(
            double purchasePrice,
            double salePrice,
            int quantity,
            double salesTax,
            double additionalTax,
            double advanceTax,
            boolean applyAdvanceTax,
            double taxPerUnit,
            String taxMode
    ) {

        TaxCalculator.Result tax =
                TaxCalculator.calculate(
                        purchasePrice,
                        salePrice,
                        quantity,
                        salesTax,
                        additionalTax,
                        advanceTax,
                        applyAdvanceTax,
                        taxPerUnit,
                        taxMode
                );

        double profit = money(tax.profit);

        double margin = tax.netRevenue > 0
                ? (profit / tax.netRevenue) * 100.0
                : 0;

        double markup = tax.purchaseCost > 0
                ? (profit / tax.purchaseCost) * 100.0
                : 0;

        return new ProfitResult(
                money(tax.purchaseCost),
                money(tax.finalAmount),
                money(tax.netRevenue),
                money(tax.taxAmount),
                profit,
                money(margin),
                money(markup)
        );
    }

    /**
     * Calculates profit from already known amounts.
     *
     * Use this when tax has already been calculated.
     */
    public static ProfitResult calculateFromAmounts(
            double purchaseCost,
            double netRevenue,
            double taxAmount,
            double finalSaleAmount
    ) {

        validate(purchaseCost);
        validate(netRevenue);
        validate(taxAmount);
        validate(finalSaleAmount);

        double profit = netRevenue - purchaseCost;

        double margin = netRevenue > 0
                ? (profit / netRevenue) * 100.0
                : 0;

        double markup = purchaseCost > 0
                ? (profit / purchaseCost) * 100.0
                : 0;

        return new ProfitResult(
                money(purchaseCost),
                money(finalSaleAmount),
                money(netRevenue),
                money(taxAmount),
                money(profit),
                money(margin),
                money(markup)
        );
    }

    /**
     * Calculates total profit from multiple sale lines.
     */
    public static double calculateTotalProfit(
            ProfitResult[] items
    ) {

        if (items == null) {
            throw new IllegalArgumentException(
                    "Items cannot be null."
            );
        }

        double total = 0;

        for (ProfitResult item : items) {

            if (item == null) {
                continue;
            }

            total += item.profit;
        }

        return money(total);
    }

    /**
     * Returns profit or loss as a readable label.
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

    private static void validate(double value) {

        if (Double.isNaN(value)
                || Double.isInfinite(value)) {

            throw new IllegalArgumentException(
                    "Invalid amount."
            );
        }
    }

    private static double money(double value) {

        return BigDecimal.valueOf(value)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
