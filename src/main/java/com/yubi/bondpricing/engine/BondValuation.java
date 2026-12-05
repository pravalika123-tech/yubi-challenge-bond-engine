package com.yubi.bondpricing.engine;

import java.math.BigDecimal;
import java.util.Objects;

public record BondValuation(
        BigDecimal cleanPrice,
        BigDecimal dirtyPrice,
        BigDecimal accruedInterest,
        BigDecimal yieldToMaturity,
        BigDecimal modifiedDuration,
        BigDecimal dv01,
        BigDecimal convexity
) {
    public BondValuation {
        cleanPrice = require("cleanPrice", cleanPrice);
        dirtyPrice = require("dirtyPrice", dirtyPrice);
        accruedInterest = require("accruedInterest", accruedInterest);
        yieldToMaturity = require("yieldToMaturity", yieldToMaturity);
        modifiedDuration = require("modifiedDuration", modifiedDuration);
        dv01 = require("dv01", dv01);
        convexity = require("convexity", convexity);
    }

    private static BigDecimal require(String name, BigDecimal value) {
        return Objects.requireNonNull(value, name);
    }
}
