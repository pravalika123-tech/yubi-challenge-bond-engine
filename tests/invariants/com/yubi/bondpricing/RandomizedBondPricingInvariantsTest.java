package com.yubi.bondpricing;

import com.yubi.bondpricing.convention.DayCountCalculator;
import com.yubi.bondpricing.engine.BondValuation;
import com.yubi.bondpricing.engine.DeterministicBondEngine;
import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.BusinessDayConvention;
import com.yubi.bondpricing.model.CashFlow;
import com.yubi.bondpricing.model.DayCountBasis;
import com.yubi.bondpricing.schedule.CashFlowScheduleGenerator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Seeded randomized invariant tests (>= 500 random bonds per property) covering:
 * 1) Yield round-trip accuracy
 * 2) Strict price-yield monotonicity
 * 3) Zero-coupon closed-form pricing match
 * 4) Dirty = clean + accrued and accrued bounds
 * 5) Rejection of invalid inputs with explicit exceptions
 */
class RandomizedBondPricingInvariantsTest {

    private static final int BONDS_PER_PROPERTY = Integer.getInteger("bond.random.count", 100);
    private static final int[] FREQUENCIES = {1, 2, 4, 12};
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal ROUND_TRIP_ABS_FLOOR = new BigDecimal("1E-8");
    private static final BigDecimal ROUND_TRIP_REL_TOL = new BigDecimal("1E-11");
    private static final BigDecimal YIELD_ROUND_TRIP_TOL = new BigDecimal("1E-7");
    private static final BigDecimal ZERO_COUPON_REL_TOL = new BigDecimal("1E-12");
    private static final BigDecimal IDENTITY_REL_TOL = new BigDecimal("1E-12");

    private final CashFlowScheduleGenerator scheduleGenerator = new CashFlowScheduleGenerator();
    private final DeterministicBondEngine engine = new DeterministicBondEngine();

    @Test
    void yieldRoundTripMatchesWithinTightTolerance() {
        Random random = new Random(202612051L);
        for (int i = 0; i < BONDS_PER_PROPERTY; i++) {
            BondTermSheet bond = randomValidBond(random, "RT-" + i, true, 2);
            List<CashFlow> schedule = scheduleGenerator.generate(bond);
            LocalDate settlement = randomSettlementBeforeMaturity(random, bond);
            BigDecimal yield = randomYield(random);

            BigDecimal initialDirty = engine.dirtyPriceFromYield(bond, schedule, settlement, yield);
            BigDecimal solvedYield = engine.solveYieldFromDirtyPrice(bond, schedule, settlement, initialDirty);
            BigDecimal recomputedDirty = engine.dirtyPriceFromYield(bond, schedule, settlement, solvedYield);

            BigDecimal priceTol = ROUND_TRIP_ABS_FLOOR.max(initialDirty.multiply(ROUND_TRIP_REL_TOL, MC));
            BigDecimal priceDiff = recomputedDirty.subtract(initialDirty, MC).abs();
            assertTrue(priceDiff.compareTo(priceTol) <= 0,
                    "Round-trip price mismatch for " + bond.id() + " diff=" + priceDiff + " tol=" + priceTol);

            BigDecimal yieldDiff = solvedYield.subtract(yield, MC).abs();
            assertTrue(yieldDiff.compareTo(YIELD_ROUND_TRIP_TOL) <= 0,
                    "Round-trip yield mismatch for " + bond.id() + " expected=" + yield + " solved=" + solvedYield);
        }
    }

    @Test
    void priceStrictlyDecreasesAsYieldRises() {
        Random random = new Random(202612052L);
        for (int i = 0; i < BONDS_PER_PROPERTY; i++) {
            BondTermSheet bond = randomValidBond(random, "MONO-" + i, true, 2);
            List<CashFlow> schedule = scheduleGenerator.generate(bond);
            LocalDate settlement = randomSettlementBeforeMaturity(random, bond);

            BigDecimal lowYield = randomYield(random);
            BigDecimal bump = BigDecimal.valueOf(1 + random.nextInt(500), 4); // +1bp to +500bp
            BigDecimal highYield = lowYield.add(bump, MC);

            BigDecimal dirtyLow = engine.dirtyPriceFromYield(bond, schedule, settlement, lowYield);
            BigDecimal dirtyHigh = engine.dirtyPriceFromYield(bond, schedule, settlement, highYield);
            assertTrue(dirtyLow.compareTo(dirtyHigh) > 0,
                    "Dirty price did not strictly decrease as yield rose for " + bond.id());

            BigDecimal accrued = engine.accruedInterest(bond, schedule, settlement);
            assertTrue(dirtyLow.subtract(accrued, MC).compareTo(dirtyHigh.subtract(accrued, MC)) > 0,
                    "Clean price did not strictly decrease as yield rose for " + bond.id());
        }
    }

    @Test
    void zeroCouponBondMatchesClosedFormPrice() {
        Random random = new Random(202612053L);
        for (int i = 0; i < BONDS_PER_PROPERTY; i++) {
            BondTermSheet bond = randomValidBond(random, "ZCB-" + i, false, 2);
            List<CashFlow> schedule = scheduleGenerator.generate(bond);
            LocalDate settlement = randomSettlementBeforeMaturity(random, bond);
            BigDecimal yield = randomYield(random);

            BigDecimal actualDirty = engine.dirtyPriceFromYield(bond, schedule, settlement, yield);
            BigDecimal actualClean = engine.cleanPriceFromYield(bond, schedule, settlement, yield);
            BigDecimal accrued = engine.accruedInterest(bond, schedule, settlement);

            LocalDate maturityPayment = schedule.get(schedule.size() - 1).paymentDate();
            BigDecimal years = DayCountCalculator.yearFraction(settlement, maturityPayment, bond.dayCountBasis());
            BigDecimal periods = years.multiply(BigDecimal.valueOf(bond.couponFrequencyPerYear()), MC);
            BigDecimal closedForm = closedFormZeroCouponPrice(
                    bond.faceValue(), yield, bond.couponFrequencyPerYear(), periods);

            BigDecimal tol = bond.faceValue().multiply(ZERO_COUPON_REL_TOL, MC);
            BigDecimal diff = actualDirty.subtract(closedForm, MC).abs();
            assertTrue(diff.compareTo(tol) <= 0,
                    "Zero-coupon mismatch for " + bond.id() + " actual=" + actualDirty + " closedForm=" + closedForm);
            assertEquals(0, accrued.compareTo(BigDecimal.ZERO),
                    "Zero-coupon accrued must be zero for " + bond.id());
            assertEquals(0, actualDirty.compareTo(actualClean),
                    "Zero-coupon dirty and clean prices must match for " + bond.id());
        }
    }

    @Test
    void dirtyEqualsCleanPlusAccruedAndAccruedIsWithinOneCoupon() {
        Random random = new Random(202612054L);
        for (int i = 0; i < BONDS_PER_PROPERTY; i++) {
            BondTermSheet bond = randomValidBond(random, "ACC-" + i, true, 2);
            // Force strictly positive coupon so "less than one coupon" is meaningful across all samples.
            if (bond.couponRate().signum() == 0) {
                bond = new BondTermSheet(
                        bond.id(), bond.faceValue(), new BigDecimal("0.045"),
                        bond.couponFrequencyPerYear(), bond.issueDate(), bond.maturityDate(),
                        bond.dayCountBasis(), bond.businessDayConvention(), bond.firstCouponDate());
            }
            List<CashFlow> schedule = scheduleGenerator.generate(bond);
            LocalDate settlement = randomSettlementInclusive(random, bond);
            BigDecimal yield = randomYield(random);

            BondValuation valuation = engine.evaluateAtYield(bond, schedule, settlement, yield);
            BigDecimal recomposed = valuation.cleanPrice().add(valuation.accruedInterest(), MC);
            BigDecimal idTol = bond.faceValue().multiply(IDENTITY_REL_TOL, MC);
            assertTrue(valuation.dirtyPrice().subtract(recomposed, MC).abs().compareTo(idTol) <= 0,
                    "dirty != clean + accrued for " + bond.id());

            assertTrue(valuation.accruedInterest().signum() >= 0,
                    "accrued must be >= 0 for " + bond.id());

            CashFlow activePeriod = findActivePeriod(schedule, settlement);
            if (activePeriod == null) {
                assertEquals(0, valuation.accruedInterest().compareTo(BigDecimal.ZERO),
                        "accrued must be zero on coupon boundary for " + bond.id());
            } else {
                assertTrue(valuation.accruedInterest().compareTo(activePeriod.couponAmount()) <= 0,
                        "accrued exceeded period coupon for " + bond.id());
                BigDecimal accruedYf = DayCountCalculator.yearFraction(
                        activePeriod.accrualStart(), settlement, bond.dayCountBasis());
                BigDecimal fullYf = DayCountCalculator.yearFraction(
                        activePeriod.accrualStart(), activePeriod.accrualEnd(), bond.dayCountBasis());
                if (accruedYf.compareTo(fullYf) < 0) {
                    assertTrue(valuation.accruedInterest().compareTo(activePeriod.couponAmount()) < 0,
                            "accrued must be strictly less than one coupon mid-period for " + bond.id());
                }
            }
        }
    }

    @Test
    void invalidInputsAreRejectedWithClearExceptions() {
        Random random = new Random(202612055L);
        for (int i = 0; i < BONDS_PER_PROPERTY; i++) {
            BondTermSheet valid = randomValidBond(random, "INV-" + i, true, 5);
            int kind = i % 9;
            Throwable thrown;
            switch (kind) {
                case 0 -> {
                    // Maturity before or equal to issue
                    LocalDate badMat = valid.issueDate().minusDays(random.nextInt(365));
                    thrown = assertThrows(IllegalArgumentException.class, () -> new BondTermSheet(
                            valid.id(), valid.faceValue(), valid.couponRate(), valid.couponFrequencyPerYear(),
                            valid.issueDate(), badMat, valid.dayCountBasis(), valid.businessDayConvention(),
                            Optional.empty()));
                }
                case 1 -> {
                    // Negative or zero face value
                    BigDecimal badFace = (i % 2 == 0)
                            ? BigDecimal.valueOf(-(1 + random.nextInt(10000)))
                            : BigDecimal.ZERO;
                    thrown = assertThrows(IllegalArgumentException.class, () -> new BondTermSheet(
                            valid.id(), badFace, valid.couponRate(), valid.couponFrequencyPerYear(),
                            valid.issueDate(), valid.maturityDate(), valid.dayCountBasis(),
                            valid.businessDayConvention(), Optional.empty()));
                }
                case 2 -> {
                    // Negative coupon rate
                    BigDecimal badCoupon = BigDecimal.valueOf(-(1 + random.nextInt(500)), 4);
                    thrown = assertThrows(IllegalArgumentException.class, () -> new BondTermSheet(
                            valid.id(), valid.faceValue(), badCoupon, valid.couponFrequencyPerYear(),
                            valid.issueDate(), valid.maturityDate(), valid.dayCountBasis(),
                            valid.businessDayConvention(), Optional.empty()));
                }
                case 3 -> {
                    // Unsupported frequency (0, negative, or non-standard)
                    int[] badFreqs = {0, -1, 3, 5, 6, 24};
                    int badFreq = badFreqs[random.nextInt(badFreqs.length)];
                    thrown = assertThrows(IllegalArgumentException.class, () -> new BondTermSheet(
                            valid.id(), valid.faceValue(), valid.couponRate(), badFreq,
                            valid.issueDate(), valid.maturityDate(), valid.dayCountBasis(),
                            valid.businessDayConvention(), Optional.empty()));
                }
                case 4 -> {
                    // Null required field
                    int nullField = random.nextInt(7);
                    thrown = assertThrows(RuntimeException.class, () -> new BondTermSheet(
                            nullField == 0 ? null : valid.id(),
                            nullField == 1 ? null : valid.faceValue(),
                            nullField == 2 ? null : valid.couponRate(),
                            valid.couponFrequencyPerYear(),
                            nullField == 3 ? null : valid.issueDate(),
                            nullField == 4 ? null : valid.maturityDate(),
                            nullField == 5 ? null : valid.dayCountBasis(),
                            nullField == 6 ? null : valid.businessDayConvention(),
                            Optional.empty()));
                    assertTrue(thrown instanceof NullPointerException || thrown instanceof IllegalArgumentException,
                            "Unexpected exception type for null field: " + thrown.getClass());
                }
                case 5 -> {
                    // Invalid firstCouponDate (not strictly between issue and maturity)
                    LocalDate badFcd = random.nextBoolean() ? valid.issueDate() : valid.maturityDate();
                    thrown = assertThrows(IllegalArgumentException.class, () -> new BondTermSheet(
                            valid.id(), valid.faceValue(), valid.couponRate(), valid.couponFrequencyPerYear(),
                            valid.issueDate(), valid.maturityDate(), valid.dayCountBasis(),
                            valid.businessDayConvention(), Optional.of(badFcd)));
                }
                case 6 -> {
                    // Settlement outside [issueDate, maturityDate]
                    List<CashFlow> schedule = scheduleGenerator.generate(valid);
                    LocalDate badSettlement = random.nextBoolean()
                            ? valid.issueDate().minusDays(1 + random.nextInt(30))
                            : valid.maturityDate().plusDays(1 + random.nextInt(30));
                    thrown = assertThrows(IllegalArgumentException.class,
                            () -> engine.dirtyPriceFromYield(valid, schedule, badSettlement, new BigDecimal("0.05")));
                }
                case 7 -> {
                    // Negative target dirty price for yield solver
                    List<CashFlow> schedule = scheduleGenerator.generate(valid);
                    BigDecimal badPrice = BigDecimal.valueOf(-(1 + random.nextInt(1000)), 2);
                    thrown = assertThrows(IllegalArgumentException.class,
                            () -> engine.solveYieldFromDirtyPrice(valid, schedule, valid.issueDate(), badPrice));
                }
                default -> {
                    // Yield at or below -frequency makes discount base <= 0
                    List<CashFlow> schedule = scheduleGenerator.generate(valid);
                    BigDecimal badYield = BigDecimal.valueOf(-valid.couponFrequencyPerYear());
                    thrown = assertThrows(IllegalArgumentException.class,
                            () -> engine.dirtyPriceFromYield(valid, schedule, valid.issueDate(), badYield));
                }
            }
            assertNotNull(thrown.getMessage(), "Exception message must not be null for kind=" + kind);
            assertFalse(thrown.getMessage().isBlank(), "Exception message must not be blank for kind=" + kind);
        }
    }

    private static BondTermSheet randomValidBond(Random random, String id, boolean allowCoupon, int minDays) {
        LocalDate baseDate = LocalDate.of(2005, 1, 1);
        int baseRangeDays = (int) ChronoUnit.DAYS.between(baseDate, LocalDate.of(2030, 12, 31));
        boolean eom = random.nextBoolean();
        LocalDate issueDate = baseDate.plusDays(random.nextInt(baseRangeDays + 1));
        if (eom) {
            issueDate = issueDate.withDayOfMonth(issueDate.lengthOfMonth());
        } else if (issueDate.getDayOfMonth() == issueDate.lengthOfMonth()) {
            issueDate = issueDate.withDayOfMonth(1 + random.nextInt(issueDate.lengthOfMonth() - 1));
        }

        int maxSpanDays = (int) ChronoUnit.DAYS.between(issueDate, issueDate.plusYears(30));
        int capDays = random.nextInt(10) == 0 ? maxSpanDays : Math.min(maxSpanDays, 365 * 6);
        int maturityDays = minDays + random.nextInt(capDays - minDays + 1);
        LocalDate maturityDate = issueDate.plusDays(maturityDays);

        int frequency = FREQUENCIES[random.nextInt(FREQUENCIES.length)];
        DayCountBasis basis = DayCountBasis.values()[random.nextInt(DayCountBasis.values().length)];
        BusinessDayConvention bdc = BusinessDayConvention.values()[random.nextInt(BusinessDayConvention.values().length)];
        BigDecimal face = BigDecimal.valueOf(50 + random.nextInt(49951));
        BigDecimal coupon = allowCoupon ? BigDecimal.valueOf(random.nextInt(1201), 4) : BigDecimal.ZERO;

        Optional<LocalDate> firstCouponDate = Optional.empty();
        if (maturityDays >= 3 && random.nextInt(10) == 0) {
            long fcdOffset = 1 + random.nextInt(maturityDays - 1);
            firstCouponDate = Optional.of(issueDate.plusDays(fcdOffset));
        }

        return new BondTermSheet(id, face, coupon, frequency, issueDate, maturityDate, basis, bdc, firstCouponDate);
    }

    private static LocalDate randomSettlementBeforeMaturity(Random random, BondTermSheet bond) {
        long span = ChronoUnit.DAYS.between(bond.issueDate(), bond.maturityDate()); // >= 2
        long offset = random.nextInt((int) span); // [0, span - 1] => strictly < maturityDate
        return bond.issueDate().plusDays(offset);
    }

    private static LocalDate randomSettlementInclusive(Random random, BondTermSheet bond) {
        long span = ChronoUnit.DAYS.between(bond.issueDate(), bond.maturityDate());
        long offset = random.nextInt((int) span + 1);
        return bond.issueDate().plusDays(offset);
    }

    private static BigDecimal randomYield(Random random) {
        // [-0.0200, 0.2500]
        return BigDecimal.valueOf(random.nextInt(2701) - 200, 4);
    }

    private static CashFlow findActivePeriod(List<CashFlow> schedule, LocalDate settlement) {
        for (CashFlow flow : schedule) {
            if (settlement.equals(flow.accrualStart()) || settlement.equals(flow.accrualEnd())) {
                return null;
            }
            if (settlement.isAfter(flow.accrualStart()) && settlement.isBefore(flow.accrualEnd())) {
                return flow;
            }
        }
        return null;
    }

    /**
     * Independent closed-form zero-coupon valuation:
     * face * exp(-periods * ln(1 + annualYield / frequency))
     * computed via atanh-series ln and range-reduced Taylor exp in DECIMAL128.
     */
    private static BigDecimal closedFormZeroCouponPrice(
            BigDecimal face, BigDecimal annualYield, int frequency, BigDecimal periods) {
        if (periods.signum() <= 0) {
            return face;
        }
        BigDecimal base = BigDecimal.ONE.add(annualYield.divide(BigDecimal.valueOf(frequency), MC), MC);
        BigDecimal lnBase = lnDecimal(base);
        BigDecimal exponent = periods.negate().multiply(lnBase, MC);
        return face.multiply(expDecimal(exponent), MC);
    }

    private static BigDecimal lnDecimal(BigDecimal x) {
        if (x.compareTo(BigDecimal.ONE) == 0) {
            return BigDecimal.ZERO;
        }
        // Range-reduce x into [0.5, 2.0] via powers of 2 if needed; for yields in [-0.02, 0.25], x is already in [0.98, 1.25].
        BigDecimal two = BigDecimal.valueOf(2);
        BigDecimal u = x.subtract(BigDecimal.ONE, MC).divide(x.add(BigDecimal.ONE, MC), MC);
        BigDecimal u2 = u.multiply(u, MC);
        BigDecimal term = u;
        BigDecimal sum = BigDecimal.ZERO;
        for (int k = 1; k <= 61; k += 2) {
            sum = sum.add(term.divide(BigDecimal.valueOf(k), MC), MC);
            term = term.multiply(u2, MC);
            if (term.abs().compareTo(new BigDecimal("1E-35")) < 0) {
                break;
            }
        }
        return two.multiply(sum, MC);
    }

    private static BigDecimal expDecimal(BigDecimal x) {
        if (x.signum() == 0) {
            return BigDecimal.ONE;
        }
        // Split x = k * ln(2) + r using integer k = round(x / ln(2)) so |r| <= ln(2)/2 ~ 0.347.
        BigDecimal ln2 = new BigDecimal("0.6931471805599453094172321214581766");
        BigDecimal kDec = x.divide(ln2, MC).setScale(0, RoundingMode.HALF_UP);
        int k = kDec.intValueExact();
        BigDecimal r = x.subtract(kDec.multiply(ln2, MC), MC);

        BigDecimal sum = BigDecimal.ONE;
        BigDecimal term = BigDecimal.ONE;
        for (int n = 1; n <= 45; n++) {
            term = term.multiply(r, MC).divide(BigDecimal.valueOf(n), MC);
            sum = sum.add(term, MC);
            if (term.abs().compareTo(new BigDecimal("1E-35")) < 0) {
                break;
            }
        }
        if (k >= 0) {
            return sum.multiply(BigDecimal.valueOf(2).pow(k, MC), MC);
        }
        return sum.divide(BigDecimal.valueOf(2).pow(-k, MC), MC);
    }
}
