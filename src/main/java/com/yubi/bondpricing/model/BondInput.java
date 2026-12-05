package com.yubi.bondpricing.model;

import com.yubi.bondpricing.elasticity.DemandElasticitySpec;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Input record combining a bond term sheet, valuation as-of date, market yield, and a simulated
 * demand-elasticity specification. This is an application/input DTO; the pricing engine itself
 * remains decoupled and accepts only the values it needs.
 */
public record BondInput(
        BondTermSheet bond,
        LocalDate settlementDate,
        BigDecimal marketYield,
        DemandElasticitySpec demandSpec
) {
    public BondInput {
        Objects.requireNonNull(bond, "bond");
        Objects.requireNonNull(settlementDate, "settlementDate");
        Objects.requireNonNull(marketYield, "marketYield");
        Objects.requireNonNull(demandSpec, "demandSpec");
    }
}
