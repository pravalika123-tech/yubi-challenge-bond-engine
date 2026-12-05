package com.yubi.bondpricing;

import com.yubi.bondpricing.elasticity.DemandElasticitySpec;
import com.yubi.bondpricing.elasticity.PriceElasticityEngine;
import com.yubi.bondpricing.elasticity.SimulatedDemandResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class PriceElasticityTest {

    private final PriceElasticityEngine engine = new PriceElasticityEngine();

    @Test
    void negativeElasticityReducesDemandWhenPriceIncreases() {
        DemandElasticitySpec spec = new DemandElasticitySpec(
                new BigDecimal("1000"),
                new BigDecimal("-0.50"),
                new BigDecimal("0.00"),
                new BigDecimal("5.00"));

        SimulatedDemandResult result = engine.evaluateFromPrices(
                new BigDecimal("100"),
                new BigDecimal("102"),
                spec);

        assertEquals(0, result.priceDeltaPct().compareTo(new BigDecimal("0.02")));
        assertEquals(0, result.rawDemandChangePct().compareTo(new BigDecimal("-0.01")));
        assertFalse(result.boundaryClamped());
        assertEquals(0, result.projectedDemandUnits().compareTo(new BigDecimal("990.00")));
    }

    @Test
    void negativeElasticityIncreasesDemandWhenPriceDecreases() {
        DemandElasticitySpec spec = new DemandElasticitySpec(
                new BigDecimal("1000"),
                new BigDecimal("-0.50"),
                new BigDecimal("0.00"),
                new BigDecimal("5.00"));

        SimulatedDemandResult result = engine.evaluateFromPrices(
                new BigDecimal("100"),
                new BigDecimal("98"),
                spec);

        assertEquals(0, result.priceDeltaPct().compareTo(new BigDecimal("-0.02")));
        assertEquals(0, result.rawDemandChangePct().compareTo(new BigDecimal("0.01")));
        assertFalse(result.boundaryClamped());
        assertEquals(0, result.projectedDemandUnits().compareTo(new BigDecimal("1010.00")));
    }

    @Test
    void zeroPriceShockLeavesDemandUnchanged() {
        DemandElasticitySpec spec = new DemandElasticitySpec(
                new BigDecimal("750"),
                new BigDecimal("-1.25"),
                new BigDecimal("0.10"),
                new BigDecimal("3.00"));

        SimulatedDemandResult result = engine.evaluateFromPriceDelta(new BigDecimal("0"), spec);

        assertEquals(0, result.priceDeltaPct().compareTo(BigDecimal.ZERO));
        assertEquals(0, result.rawDemandChangePct().compareTo(BigDecimal.ZERO));
        assertEquals(0, result.clampedDemandChangePct().compareTo(BigDecimal.ZERO));
        assertEquals(0, result.projectedDemandUnits().compareTo(new BigDecimal("750")));
        assertFalse(result.boundaryClamped());
    }

    @Test
    void clampsAtMinDemandMultiplierUnderLargePriceIncrease() {
        DemandElasticitySpec spec = new DemandElasticitySpec(
                new BigDecimal("1000"),
                new BigDecimal("-2.00"),
                new BigDecimal("0.00"),
                new BigDecimal("5.00"));

        SimulatedDemandResult result = engine.evaluateFromPrices(
                new BigDecimal("100"),
                new BigDecimal("200"), // +100% price, raw multiplier = 1 + (-2*1) = -1
                spec);

        assertTrue(result.boundaryClamped());
        assertEquals(0, result.clampedDemandChangePct().compareTo(new BigDecimal("-1")));
        assertEquals(0, result.projectedDemandUnits().compareTo(new BigDecimal("0.00")));
    }

    @Test
    void clampsAtMaxDemandMultiplierUnderLargePriceDecrease() {
        DemandElasticitySpec spec = new DemandElasticitySpec(
                new BigDecimal("1000"),
                new BigDecimal("-2.00"),
                new BigDecimal("0.00"),
                new BigDecimal("1.50"));

        SimulatedDemandResult result = engine.evaluateFromPrices(
                new BigDecimal("100"),
                new BigDecimal("50"), // -50% price, raw multiplier = 1 + (-2*-0.5) = 2.0
                spec);

        assertTrue(result.boundaryClamped());
        assertEquals(0, result.clampedDemandChangePct().compareTo(new BigDecimal("0.5")));
        assertEquals(0, result.projectedDemandUnits().compareTo(new BigDecimal("1500.0")));
    }

    @Test
    void rejectsInvalidParameters() {
        assertThrows(IllegalArgumentException.class, () -> new DemandElasticitySpec(
                new BigDecimal("0"), new BigDecimal("-0.5"), new BigDecimal("0"), new BigDecimal("2")));
        assertThrows(IllegalArgumentException.class, () -> new DemandElasticitySpec(
                new BigDecimal("100"), new BigDecimal("-0.5"), new BigDecimal("-1"), new BigDecimal("2")));
        assertThrows(IllegalArgumentException.class, () -> new DemandElasticitySpec(
                new BigDecimal("100"), new BigDecimal("-0.5"), new BigDecimal("1"), new BigDecimal("0.5")));

        DemandElasticitySpec spec = new DemandElasticitySpec(
                new BigDecimal("100"), new BigDecimal("-0.5"), new BigDecimal("0"), new BigDecimal("2"));

        assertThrows(IllegalArgumentException.class, () -> engine.evaluateFromPrices(new BigDecimal("0"), new BigDecimal("100"), spec));
        assertThrows(IllegalArgumentException.class, () -> engine.evaluateFromPrices(new BigDecimal("-1"), new BigDecimal("100"), spec));
        assertThrows(IllegalArgumentException.class, () -> engine.evaluateFromPrices(new BigDecimal("100"), new BigDecimal("-1"), spec));
        assertThrows(NullPointerException.class, () -> engine.evaluateFromPriceDelta(null, spec));
    }
}
