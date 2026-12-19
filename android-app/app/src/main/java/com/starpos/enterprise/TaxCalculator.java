
package com.starpos.enterprise;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * STAR POS - Tax Calculator
 * Handles included and excluded sales taxes.
 */
public final class TaxCalculator {

    private TaxCalculator() {
        // Utility class
    }

    public static final String INCLUDED = "INCLUDED";
    public static final String EXCLUDED = "EXCLUDED";

    public static class Result {

        public final double grossAmount;
        public final double taxAmount;
        public final double netRevenue;
        public final double purchaseCost;
        public final double profit;
        public final double finalAmount;

        public Result(
                double grossAmount,
                double taxAmount,
                double netRevenue,
                double purchaseCost,
                double profit,
                double finalAmount
        ) {
            this.grossAmount = grossAmount;
            this.taxAmount = taxAmount;
            this.netRevenue = netRevenue;
            this.purchaseCost = purchaseCost;
            this.profit = profit;
            this.finalAmount = finalAmount;
        }
    }

    /**
     * Calculates product tax and actual profit.
     *
     * INCLUDED:
     * Sale price already contains tax.
     *
     * EXCLUDED:
     * Tax is added on top of sale price.
     */
    public static Result calculate(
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

        if (!isValid(purchasePrice)
                || !isValid(salePrice)
                || !isValid(salesTax)
                || !isValid(additionalTax)
                || !isValid(advanceTax)
                || !isValid(taxPerUnit)) {

            throw new IllegalArgumentException(
                    "Invalid negative or non-finite amount."
            );
        }

        if (quantity <= 0) {
            throw new IllegalArgumentException(
                    "Quantity must be greater than zero."
            );
        }

        if (taxMode == null) {
            throw new IllegalArgumentException(
                    "Tax mode cannot be null."
            );
        }

        double percentage = salesTax + additionalTax;

        if (applyAdvanceTax) {
            percentage += advanceTax;
        }

        if (percentage < 0 || percentage >= 100000) {
            throw new IllegalArgumentException(
                    "Invalid total tax percentage."
            );
        }

        double gross = salePrice * quantity;
        double cost = purchasePrice * quantity;
        double fixedTax = taxPerUnit * quantity;

        double taxAmount;
        double netRevenue;
        double finalAmount;

        if (INCLUDED.equalsIgnoreCase(taxMode)) {

            if (fixedTax > gross) {
                throw new IllegalArgumentException(
                        "Fixed tax cannot exceed the sale amount."
                );
            }

            double taxableAmount = gross - fixedTax;

            netRevenue = taxableAmount
                    / (1.0 + percentage / 100.0);

            taxAmount = gross - netRevenue;
            finalAmount = gross;

        } else if (EXCLUDED.equalsIgnoreCase(taxMode)) {

            double percentageTax = gross
                    * percentage / 100.0;

            taxAmount = percentageTax + fixedTax;
            netRevenue = gross;
            finalAmount = gross + taxAmount;

        } else {

            throw new IllegalArgumentException(
                    "Unknown tax mode: " + taxMode
            );
        }

        double profit = netRevenue - cost;

        return new Result(
                money(gross),
                money(taxAmount),
                money(netRevenue),
                money(cost),
                money(profit),
                money(finalAmount)
        );
    }

    private static boolean isValid(double value) {
        return !Double.isNaN(value)
                && !Double.isInfinite(value)
                && value >= 0;
    }

    private static double money(double value) {
        return BigDecimal.valueOf(value)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
