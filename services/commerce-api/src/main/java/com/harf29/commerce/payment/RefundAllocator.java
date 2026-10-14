package com.harf29.commerce.payment;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Pure refund arithmetic (BigDecimal only). A stored order line already carries its share of the
 * order-level discount and coupon: {@code gross = original_gross - discount} is the amount the
 * customer actually paid for the whole line. So a partial refund is the paid line amount pro rata
 * to quantity, rounded to kuruş, and the final refund of a line takes the exact remainder so that
 * refunding every unit returns exactly the paid line amount (no cent is lost or invented).
 */
public final class RefundAllocator {
    private static final int SCALE = 2;

    private RefundAllocator() {}

    /**
     * @param lineGross     amount paid for the whole line (after discount/coupon share)
     * @param lineQuantity  ordered quantity of the line
     * @param priorQuantity quantity already covered by active refunds
     * @param priorAmount   amount already covered by active refunds for this line
     * @param quantity      quantity to refund now (0 &lt; quantity &lt;= lineQuantity - priorQuantity)
     */
    public static BigDecimal lineAmount(
        BigDecimal lineGross,
        BigDecimal lineQuantity,
        BigDecimal priorQuantity,
        BigDecimal priorAmount,
        BigDecimal quantity
    ) {
        BigDecimal remainingQuantity = lineQuantity.subtract(priorQuantity);
        if (quantity.signum() <= 0 || quantity.compareTo(remainingQuantity) > 0) {
            throw new IllegalArgumentException("quantity out of range");
        }
        BigDecimal remainingAmount = lineGross.subtract(priorAmount).max(BigDecimal.ZERO);
        if (quantity.compareTo(remainingQuantity) == 0) {
            return remainingAmount.setScale(SCALE, RoundingMode.HALF_UP);
        }
        BigDecimal proRata = lineGross.multiply(quantity).divide(lineQuantity, SCALE, RoundingMode.HALF_UP);
        return proRata.min(remainingAmount);
    }
}
