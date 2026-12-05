package com.yubi.bondpricing;

import com.yubi.bondpricing.convention.DayCountCalculator;
import com.yubi.bondpricing.engine.BondValuation;
import com.yubi.bondpricing.engine.DeterministicBondEngine;
import com.yubi.bondpricing.engine.HighPrecisionMath;
import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.BusinessDayConvention;
import com.yubi.bondpricing.model.CashFlow;
import com.yubi.bondpricing.model.DayCountBasis;
import com.yubi.bondpricing.schedule.CashFlowScheduleGenerator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BondPricingInvariantsTest {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal TOLERANCE = new BigDecimal("0.00000050"); // 5e-7 price units
    private static final BigDecimal YIELD_TOLERANCE = new BigDecimal("0.00000010"); // 1e-7

    private final CashFlowScheduleGenerator scheduleGenerator = new CashFlowScheduleGenerator();
    private final DeterministicBondEngine engine = new DeterministicBondEngine();

    @Test
    void priceYieldMonotonicityForPositiveCashFlows() {
        BondTermSheet bond = sampleBond();
        List<CashFlow> schedule = scheduleGenerator.generate(bond);
        LocalDate settlement = LocalDate.of(2024, 1, 1);

        BigDecimal lowYield = new BigDecimal("0.03");
        BigDecimal highYield = new BigDecimal("0.07");
        BigDecimal priceLowYield = engine.dirtyPriceFromYield(bond, schedule, settlement, lowYield);
        BigDecimal priceHighYield = engine.dirtyPriceFromYield(bond, schedule, settlement, highYield);

        assertTrue(priceLowYield.compareTo(priceHighYield) > 0,
                "Higher yield should produce lower dirty price for positive-cash-flow bonds");
    }

    @Test
    void cleanDirtyAccruedIdentityHolds() {
        BondTermSheet bond = sampleBond();
        List<CashFlow> schedule = scheduleGenerator.generate(bond);
        LocalDate settlement = LocalDate.of(2024, 4, 1); // mid-period
        BigDecimal yield = new BigDecimal("0.055");

        BondValuation valuation = engine.evaluateAtYield(bond, schedule, settlement, yield);
        BigDecimal recomposed = valuation.cleanPrice().add(valuation.accruedInterest(), MC);

        assertTrue(valuation.dirtyPrice().subtract(recomposed, MC).abs().compareTo(TOLERANCE) <= 0,
                "dirtyPrice should equal cleanPrice + accruedInterest within tolerance");
        assertTrue(valuation.accruedInterest().compareTo(BigDecimal.ZERO) > 0,
                "mid-period settlement should accrue positive interest");
    }

    @Test
    void ytmRoundTripIsAccurate() {
        BondTermSheet bond = sampleBond();
        List<CashFlow> schedule = scheduleGenerator.generate(bond);
        LocalDate settlement = LocalDate.of(2024, 1, 1);
        BigDecimal expectedYield = new BigDecimal("0.06125");

        BigDecimal dirty = engine.dirtyPriceFromYield(bond, schedule, settlement, expectedYield);
        BigDecimal solved = engine.solveYieldFromDirtyPrice(bond, schedule, settlement, dirty);

        assertTrue(solved.subtract(expectedYield, MC).abs().compareTo(YIELD_TOLERANCE) <= 0,
                "Solved yield should round-trip to the original yield within tolerance. solved=" + solved);
    }

    @Test
    void parBondOnCouponDateHasZeroAccruedAndNearParCleanPrice() {
        // Use 30/360 so each coupon period is exactly 0.5 years and coupon cash flows are
        // exactly face*rate/frequency, making par-yield equality numerically crisp.
        BondTermSheet bond = new BondTermSheet(
                "PAR-BOND",
                new BigDecimal("1000"),
                new BigDecimal("0.05"),
                2,
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2026, 1, 1),
                DayCountBasis.THIRTY_360_US,
                BusinessDayConvention.UNADJUSTED,
                (LocalDate) null);
        List<CashFlow> schedule = scheduleGenerator.generate(bond);
        LocalDate settlement = LocalDate.of(2024, 1, 1); // coupon boundary / issue date
        BigDecimal yield = new BigDecimal("0.05");

        BondValuation valuation = engine.evaluateAtYield(bond, schedule, settlement, yield);

        assertEquals(0, valuation.accruedInterest().compareTo(BigDecimal.ZERO),
                "Accrued interest should be zero on a coupon boundary date");
        assertTrue(valuation.cleanPrice().subtract(bond.faceValue(), MC).abs().compareTo(new BigDecimal("0.000001")) <= 0,
                "Par bond should price near face value when coupon equals yield. clean=" + valuation.cleanPrice());
        assertTrue(valuation.dirtyPrice().subtract(valuation.cleanPrice(), MC).abs().compareTo(TOLERANCE) <= 0,
                "Dirty and clean should match when accrued is zero");
    }

    @Test
    void powDecimalAndDiscountFactorMatchIndependentReference() {
        // Independent reference: compute (1 + y/f)^(-n) via BigDecimal integer power and nth-root
        // at higher precision using a direct rational decomposition.
        BigDecimal annualYield = new BigDecimal("0.05375");
        int frequency = 2;
        BigDecimal periods = new BigDecimal("5.5"); // fractional exponent case

        BigDecimal actual = HighPrecisionMath.discountFactor(annualYield, frequency, periods);

        // Reference computed independently using the same rational definition but explicit steps:
        // exponent = -5.5 = -11/2, base = 1 + 0.05375/2 = 1.026875
        BigDecimal base = BigDecimal.ONE.add(annualYield.divide(BigDecimal.valueOf(frequency), MC), MC);
        BigDecimal basePow11 = intPow(base, 11);
        BigDecimal sqrtBasePow11 = sqrtNewton(basePow11);
        BigDecimal reference = BigDecimal.ONE.divide(sqrtBasePow11, MC);

        BigDecimal absError = actual.subtract(reference, MC).abs();
        assertTrue(absError.compareTo(new BigDecimal("1E-30")) <= 0,
                "Discount factor should match independent high-precision reference within bounded error. actual="
                        + actual + " reference=" + reference + " absError=" + absError);

        // Also verify integer-exponent path exactly matches integer power reference.
        BigDecimal actualInt = HighPrecisionMath.powDecimal(new BigDecimal("1.02"), new BigDecimal("10"));
        BigDecimal refInt = intPow(new BigDecimal("1.02"), 10);
        assertTrue(actualInt.subtract(refInt, MC).abs().compareTo(new BigDecimal("1E-30")) <= 0,
                "Integer exponent powDecimal should match integer-power reference");
    }

    private static BondTermSheet sampleBond() {
        return new BondTermSheet(
                "BOND-5Y",
                new BigDecimal("1000"),
                new BigDecimal("0.05"),
                2,
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2029, 1, 1),
                DayCountBasis.ACT_365_FIXED,
                BusinessDayConvention.UNADJUSTED,
                (LocalDate) null);
    }

    private static BigDecimal intPow(BigDecimal base, int exp) {
        BigDecimal result = BigDecimal.ONE;
        for (int i = 0; i < exp; i++) {
            result = result.multiply(base, MC);
        }
        return result;
    }

    private static BigDecimal sqrtNewton(BigDecimal value) {
        BigDecimal x = BigDecimal.valueOf(Math.sqrt(value.doubleValue()));
        for (int i = 0; i < 80; i++) {
            BigDecimal next = x.add(value.divide(x, MC), MC).divide(BigDecimal.valueOf(2), MC);
            if (next.subtract(x, MC).abs().compareTo(new BigDecimal("1E-33").multiply(next.abs().max(BigDecimal.ONE), MC)) <= 0) {
                return next.round(MC);
            }
            x = next;
        }
        return x.round(MC);
    }
}
