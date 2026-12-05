package com.yubi.bondpricing.elasticity;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Objects;

/**
 * Evaluates a simulated constant-elasticity demand response to a bond price move.
 *
 * <p><b>Model:</b> constant price elasticity of demand, {@code Ed = (% delta Qd) / (% delta P)}.
 * For a relative price change {@code dP/P}, the raw demand change is {@code Ed * dP/P} and the raw
 * multiplier is {@code 1 + Ed * dP/P}.</p>
 *
 * <p><b>Sign convention:</b> negative {@code Ed} represents downward-sloping demand (typical):
 * a positive price delta produces a negative demand change, and a negative price delta produces a
 * positive demand change. {@code Ed == 0} represents perfectly inelastic demand. Positive
 * {@code Ed} is accepted as an explicit input but represents an upward-sloping demand curve and
 * should be used only when intentionally modeled.</p>
 *
 * <p><b>Boundary clamping:</b> the raw multiplier is clamped to
 * {@code [minDemandMultiplier, maxDemandMultiplier]} from {@link DemandElasticitySpec} so
 * projected demand cannot become negative (floor) or explode under extreme shocks (cap).
 * Clamping is reported via {@link SimulatedDemandResult#boundaryClamped()}.</p>
 *
 * <p><b>Simulated-model distinction:</b> outputs are deterministic scenario projections from the
 * supplied elasticity assumption. They are not observed market order flow, not broker quotes, and
 * not empirical demand measurements.</p>
 */
public final class PriceElasticityEngine {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    public SimulatedDemandResult evaluateFromPrices(BigDecimal basePrice, BigDecimal shockedPrice, DemandElasticitySpec spec) {
        Objects.requireNonNull(basePrice, "basePrice");
        Objects.requireNonNull(shockedPrice, "shockedPrice");
        Objects.requireNonNull(spec, "spec");
        if (basePrice.compareTo(ZERO) <= 0) {
            throw new IllegalArgumentException("basePrice must be > 0");
        }
        if (shockedPrice.compareTo(ZERO) < 0) {
            throw new IllegalArgumentException("shockedPrice must be >= 0");
        }

        BigDecimal priceDeltaPct = shockedPrice.subtract(basePrice, MC).divide(basePrice, MC);
        return evaluateFromPriceDelta(priceDeltaPct, spec);
    }

    public SimulatedDemandResult evaluateFromPriceDelta(BigDecimal priceDeltaPct, DemandElasticitySpec spec) {
        Objects.requireNonNull(priceDeltaPct, "priceDeltaPct");
        Objects.requireNonNull(spec, "spec");

        BigDecimal rawDemandChangePct = spec.elasticity().multiply(priceDeltaPct, MC);
        BigDecimal rawMultiplier = ONE.add(rawDemandChangePct, MC);

        BigDecimal clampedMultiplier = clamp(rawMultiplier, spec.minDemandMultiplier(), spec.maxDemandMultiplier());
        boolean boundaryClamped = clampedMultiplier.compareTo(rawMultiplier) != 0;
        BigDecimal clampedDemandChangePct = clampedMultiplier.subtract(ONE, MC);
        BigDecimal projectedDemandUnits = spec.baselineDemandUnits().multiply(clampedMultiplier, MC);

        return new SimulatedDemandResult(
                priceDeltaPct,
                rawDemandChangePct,
                clampedDemandChangePct,
                projectedDemandUnits,
                boundaryClamped
        );
    }

    private static BigDecimal clamp(BigDecimal value, BigDecimal min, BigDecimal max) {
        if (value.compareTo(min) < 0) {
            return min;
        }
        if (value.compareTo(max) > 0) {
            return max;
        }
        return value;
    }
}
