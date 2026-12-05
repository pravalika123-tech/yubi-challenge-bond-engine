package com.yubi.bondpricing.elasticity;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Result of a simulated constant-elasticity demand evaluation.
 *
 * <p>Values are deterministic outputs of {@link PriceElasticityEngine} given a
 * {@link DemandElasticitySpec}; they represent modeled scenario projections, not observed
 * market demand.</p>
 */
public record SimulatedDemandResult(
        BigDecimal priceDeltaPct,
        BigDecimal rawDemandChangePct,
        BigDecimal clampedDemandChangePct,
        BigDecimal projectedDemandUnits,
        boolean boundaryClamped
) {
    public SimulatedDemandResult {
        priceDeltaPct = require("priceDeltaPct", priceDeltaPct);
        rawDemandChangePct = require("rawDemandChangePct", rawDemandChangePct);
        clampedDemandChangePct = require("clampedDemandChangePct", clampedDemandChangePct);
        projectedDemandUnits = require("projectedDemandUnits", projectedDemandUnits);
    }

    private static BigDecimal require(String name, BigDecimal value) {
        return Objects.requireNonNull(value, name);
    }
}
