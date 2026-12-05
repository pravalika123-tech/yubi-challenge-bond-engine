package com.yubi.bondpricing.model;

import java.math.BigDecimal;
import java.util.Objects;

public record PricingResult(
        BigDecimal dirtyPrice,
        BigDecimal cleanPrice,
        BigDecimal accruedInterest,
        BigDecimal yieldToMaturity,
        BigDecimal macaulayDuration,
        BigDecimal modifiedDuration,
        BigDecimal dv01,
        BigDecimal convexity
) {
    public PricingResult {
        requireNonNull(dirtyPrice, "dirtyPrice");
        requireNonNull(cleanPrice, "cleanPrice");
        requireNonNull(accruedInterest, "accruedInterest");
        requireNonNull(yieldToMaturity, "yieldToMaturity");
        requireNonNull(macaulayDuration, "macaulayDuration");
        requireNonNull(modifiedDuration, "modifiedDuration");
        requireNonNull(dv01, "dv01");
        requireNonNull(convexity, "convexity");
        if (dirtyPrice.signum() < 0) throw new IllegalArgumentException("dirtyPrice must not be negative");
        if (cleanPrice.signum() < 0) throw new IllegalArgumentException("cleanPrice must not be negative");
        if (accruedInterest.signum() < 0) throw new IllegalArgumentException("accruedInterest must not be negative");
        if (macaulayDuration.signum() < 0) throw new IllegalArgumentException("macaulayDuration must not be negative");
        if (modifiedDuration.signum() < 0) throw new IllegalArgumentException("modifiedDuration must not be negative");
        if (dv01.signum() < 0) throw new IllegalArgumentException("dv01 must not be negative");
        if (convexity.signum() < 0) throw new IllegalArgumentException("convexity must not be negative");
    }

    private static void requireNonNull(BigDecimal value, String name) {
        Objects.requireNonNull(value, name);
    }
}
