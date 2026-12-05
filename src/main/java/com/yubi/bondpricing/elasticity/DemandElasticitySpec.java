package com.yubi.bondpricing.elasticity;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Parameters for a simulated constant-elasticity demand model.
 *
 * <p><b>Simulated model only:</b> this record describes a deterministic, constant-elasticity
 * assumption used for scenario analysis. It is <em>not</em> observed market order flow, not an
 * empirical estimate of investor behavior, and not a market-microstructure model. Real demand
 * can be discontinuous, state-dependent, and constrained by venue/liquidity factors that are
 * outside this model.</p>
 *
 * <p>Elasticity is represented as price elasticity of demand:
 * {@code Ed = (% delta Qd) / (% delta P)}. For typical downward-sloping demand, {@code Ed} is
 * negative (e.g. {@code -0.45}); a positive price change then yields a negative demand change.
 * A zero elasticity models perfectly inelastic demand; a positive elasticity would model an
 * upward-sloping demand curve and is accepted only if explicitly supplied.</p>
 */
public record DemandElasticitySpec(
        BigDecimal baselineDemandUnits,
        BigDecimal elasticity,
        BigDecimal minDemandMultiplier,
        BigDecimal maxDemandMultiplier
) {
    public DemandElasticitySpec {
        baselineDemandUnits = require("baselineDemandUnits", baselineDemandUnits);
        elasticity = require("elasticity", elasticity);
        minDemandMultiplier = require("minDemandMultiplier", minDemandMultiplier);
        maxDemandMultiplier = require("maxDemandMultiplier", maxDemandMultiplier);

        if (baselineDemandUnits.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("baselineDemandUnits must be > 0");
        }
        if (minDemandMultiplier.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("minDemandMultiplier must be >= 0");
        }
        if (maxDemandMultiplier.compareTo(minDemandMultiplier) < 0) {
            throw new IllegalArgumentException("maxDemandMultiplier must be >= minDemandMultiplier");
        }
    }

    private static BigDecimal require(String name, BigDecimal value) {
        return Objects.requireNonNull(value, name);
    }
}
