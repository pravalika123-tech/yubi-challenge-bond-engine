package com.yubi.bondpricing.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

public record CashFlow(
        LocalDate paymentDate,
        LocalDate accrualStart,
        LocalDate accrualEnd,
        BigDecimal couponAmount,
        BigDecimal principalAmount,
        BigDecimal yearFraction
) {
    public CashFlow {
        Objects.requireNonNull(paymentDate, "paymentDate");
        Objects.requireNonNull(accrualStart, "accrualStart");
        Objects.requireNonNull(accrualEnd, "accrualEnd");
        Objects.requireNonNull(couponAmount, "couponAmount");
        Objects.requireNonNull(principalAmount, "principalAmount");
        Objects.requireNonNull(yearFraction, "yearFraction");
        if (!accrualEnd.isAfter(accrualStart)) {
            throw new IllegalArgumentException("accrualEnd must be after accrualStart");
        }
        if (paymentDate.isBefore(accrualEnd)) {
            throw new IllegalArgumentException("paymentDate must be on or after accrualEnd");
        }
        if (couponAmount.signum() < 0) {
            throw new IllegalArgumentException("couponAmount must not be negative");
        }
        if (principalAmount.signum() < 0) {
            throw new IllegalArgumentException("principalAmount must not be negative");
        }
        if (yearFraction.signum() < 0) {
            throw new IllegalArgumentException("yearFraction must not be negative");
        }
    }

    public BigDecimal totalAmount() {
        return couponAmount.add(principalAmount);
    }
}
