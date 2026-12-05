package com.yubi.bondpricing.engine;

import com.yubi.bondpricing.convention.DayCountCalculator;
import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.CashFlow;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

public final class DeterministicBondEngine {
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal BPS = new BigDecimal("0.0001");
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final BigDecimal DEFAULT_LOW = new BigDecimal("-0.90");
    private static final BigDecimal DEFAULT_HIGH = new BigDecimal("2.00");
    private static final BigDecimal YIELD_STEP = new BigDecimal("0.25");
    private static final BigDecimal MIN_DERIVATIVE = new BigDecimal("1E-20");
    private static final BigDecimal PRICE_TOLERANCE = new BigDecimal("0.000000000001");
    private static final BigDecimal YIELD_TOLERANCE = new BigDecimal("0.0000000000001");
    private static final int MAX_ITERATIONS = 120;

    public BigDecimal accruedInterest(BondTermSheet bond, List<CashFlow> schedule, LocalDate settlementDate) {
        Objects.requireNonNull(bond, "bond");
        Objects.requireNonNull(schedule, "schedule");
        Objects.requireNonNull(settlementDate, "settlementDate");
        if (schedule.isEmpty()) {
            throw new IllegalArgumentException("schedule must not be empty");
        }
        validateSettlementWithinSchedule(schedule, settlementDate);

        for (CashFlow flow : ordered(schedule)) {
            if (settlementDate.equals(flow.accrualStart()) || settlementDate.equals(flow.accrualEnd())) {
                return ZERO;
            }
            if (settlementDate.isAfter(flow.accrualStart()) && settlementDate.isBefore(flow.accrualEnd())) {
                BigDecimal fullPeriod = DayCountCalculator.yearFraction(flow.accrualStart(), flow.accrualEnd(), bond.dayCountBasis());
                if (fullPeriod.signum() <= 0) {
                    return ZERO;
                }
                BigDecimal accruedPeriod = DayCountCalculator.yearFraction(flow.accrualStart(), settlementDate, bond.dayCountBasis());
                if (accruedPeriod.signum() <= 0) {
                    return ZERO;
                }
                // Accrue this period's coupon linearly by day-count fraction within the active period.
                return flow.couponAmount().multiply(accruedPeriod, MC).divide(fullPeriod, MC);
            }
        }
        return ZERO;
    }

    public BigDecimal dirtyPriceFromYield(BondTermSheet bond, List<CashFlow> schedule, LocalDate settlementDate, BigDecimal annualYield) {
        Objects.requireNonNull(bond, "bond");
        Objects.requireNonNull(schedule, "schedule");
        Objects.requireNonNull(settlementDate, "settlementDate");
        Objects.requireNonNull(annualYield, "annualYield");
        if (schedule.isEmpty()) {
            throw new IllegalArgumentException("schedule must not be empty");
        }
        validateSettlementWithinSchedule(schedule, settlementDate);

        BigDecimal pv = ZERO;
        for (CashFlow flow : ordered(schedule)) {
            if (!flow.paymentDate().isAfter(settlementDate)) {
                continue;
            }
            BigDecimal periods = periodsFromSettlement(bond, settlementDate, flow.paymentDate());
            BigDecimal discount = HighPrecisionMath.discountFactor(annualYield, bond.couponFrequencyPerYear(), periods);
            pv = pv.add(flow.totalAmount().multiply(discount, MC), MC);
        }
        return pv;
    }

    public BigDecimal cleanPriceFromYield(BondTermSheet bond, List<CashFlow> schedule, LocalDate settlementDate, BigDecimal annualYield) {
        BigDecimal dirty = dirtyPriceFromYield(bond, schedule, settlementDate, annualYield);
        BigDecimal accrued = accruedInterest(bond, schedule, settlementDate);
        return dirty.subtract(accrued, MC);
    }

    public BigDecimal solveYieldFromDirtyPrice(BondTermSheet bond, List<CashFlow> schedule, LocalDate settlementDate, BigDecimal targetDirtyPrice) {
        Objects.requireNonNull(targetDirtyPrice, "targetDirtyPrice");
        if (targetDirtyPrice.signum() < 0) {
            throw new IllegalArgumentException("targetDirtyPrice must not be negative");
        }

        BigDecimal low = DEFAULT_LOW;
        BigDecimal high = DEFAULT_HIGH;
        BigDecimal fLow = dirtyPriceFromYield(bond, schedule, settlementDate, low).subtract(targetDirtyPrice, MC);
        BigDecimal fHigh = dirtyPriceFromYield(bond, schedule, settlementDate, high).subtract(targetDirtyPrice, MC);

        int expandAttempts = 0;
        while (fLow.signum() == fHigh.signum() && expandAttempts < 40) {
            if (fLow.signum() > 0 && fHigh.signum() > 0) {
                high = high.add(YIELD_STEP, MC);
                fHigh = dirtyPriceFromYield(bond, schedule, settlementDate, high).subtract(targetDirtyPrice, MC);
            } else {
                low = low.subtract(YIELD_STEP, MC);
                BigDecimal minBase = new BigDecimal("-0.9999");
                if (low.compareTo(minBase) < 0) {
                    low = minBase;
                }
                fLow = dirtyPriceFromYield(bond, schedule, settlementDate, low).subtract(targetDirtyPrice, MC);
                if (low.compareTo(minBase) == 0 && fLow.signum() == fHigh.signum()) {
                    break;
                }
            }
            expandAttempts++;
        }

        if (fLow.signum() == 0) return low;
        if (fHigh.signum() == 0) return high;
        if (fLow.signum() == fHigh.signum()) {
            throw new IllegalArgumentException("unable to bracket yield for target dirty price");
        }

        BigDecimal y = initialYieldGuess(bond, schedule, settlementDate, targetDirtyPrice, low, high);
        BigDecimal fY = dirtyPriceFromYield(bond, schedule, settlementDate, y).subtract(targetDirtyPrice, MC);

        for (int i = 0; i < MAX_ITERATIONS; i++) {
            if (fY.abs().compareTo(PRICE_TOLERANCE) <= 0) {
                return y;
            }
            BigDecimal derivative = derivativeDirtyPriceDy(bond, schedule, settlementDate, y);
            boolean newtonStepTaken = false;
            if (derivative.abs().compareTo(MIN_DERIVATIVE) > 0) {
                BigDecimal newton = y.subtract(fY.divide(derivative, MC), MC);
                if (newton.compareTo(low) > 0 && newton.compareTo(high) < 0) {
                    BigDecimal fNewton = dirtyPriceFromYield(bond, schedule, settlementDate, newton).subtract(targetDirtyPrice, MC);
                    y = newton;
                    fY = fNewton;
                    newtonStepTaken = true;
                }
            }
            if (!newtonStepTaken) {
                BigDecimal mid = low.add(high, MC).divide(TWO, MC);
                BigDecimal fMid = dirtyPriceFromYield(bond, schedule, settlementDate, mid).subtract(targetDirtyPrice, MC);
                y = mid;
                fY = fMid;
            }

            if (fY.signum() == 0) {
                return y;
            }
            if (fLow.signum() != fY.signum()) {
                high = y;
                fHigh = fY;
            } else {
                low = y;
                fLow = fY;
            }
            if (high.subtract(low, MC).abs().compareTo(YIELD_TOLERANCE) <= 0) {
                return low.add(high, MC).divide(TWO, MC);
            }
        }

        return low.add(high, MC).divide(TWO, MC);
    }

    public BondValuation evaluateAtYield(BondTermSheet bond, List<CashFlow> schedule, LocalDate settlementDate, BigDecimal annualYield) {
        BigDecimal accrued = accruedInterest(bond, schedule, settlementDate);
        BigDecimal dirty = dirtyPriceFromYield(bond, schedule, settlementDate, annualYield);
        BigDecimal clean = dirty.subtract(accrued, MC);

        BigDecimal upYield = annualYield.add(BPS, MC);
        BigDecimal downYield = annualYield.subtract(BPS, MC);
        BigDecimal priceUp = dirtyPriceFromYield(bond, schedule, settlementDate, upYield);
        BigDecimal priceDown = dirtyPriceFromYield(bond, schedule, settlementDate, downYield);

        BigDecimal dv01 = priceDown.subtract(priceUp, MC).divide(TWO, MC).abs();
        BigDecimal modifiedDuration = ZERO;
        if (dirty.signum() != 0) {
            // 1 bp = 0.0001 in yield units; DV01 is absolute price change for +1bp.
            modifiedDuration = dv01.divide(dirty.multiply(BPS, MC), MC);
        }

        BigDecimal convexity = ZERO;
        if (dirty.signum() != 0) {
            BigDecimal numerator = priceUp.add(priceDown, MC).subtract(TWO.multiply(dirty, MC), MC);
            BigDecimal denominator = dirty.multiply(BPS.multiply(BPS, MC), MC);
            if (denominator.signum() != 0) {
                convexity = numerator.divide(denominator, MC);
            }
        }

        return new BondValuation(clean, dirty, accrued, annualYield, modifiedDuration, dv01, convexity);
    }

    private BigDecimal derivativeDirtyPriceDy(BondTermSheet bond, List<CashFlow> schedule, LocalDate settlementDate, BigDecimal yield) {
        BigDecimal up = dirtyPriceFromYield(bond, schedule, settlementDate, yield.add(BPS, MC));
        BigDecimal down = dirtyPriceFromYield(bond, schedule, settlementDate, yield.subtract(BPS, MC));
        return up.subtract(down, MC).divide(TWO.multiply(BPS, MC), MC);
    }

    private BigDecimal initialYieldGuess(BondTermSheet bond, List<CashFlow> schedule, LocalDate settlementDate,
                                         BigDecimal targetDirtyPrice, BigDecimal low, BigDecimal high) {
        // Coupon-rate guess is a stable starting point for plain fixed-coupon bonds.
        BigDecimal guess = bond.couponRate();
        if (guess.compareTo(low) <= 0 || guess.compareTo(high) >= 0) {
            guess = low.add(high, MC).divide(TWO, MC);
        }
        // Keep guess on the valid side if target implies extreme pricing.
        if (targetDirtyPrice.compareTo(bond.faceValue()) > 0 && guess.compareTo(ZERO) > 0) {
            return guess.min(high.subtract(BPS, MC));
        }
        return guess;
    }

    private BigDecimal periodsFromSettlement(BondTermSheet bond, LocalDate settlementDate, LocalDate paymentDate) {
        // Use day-count based elapsed time in years * frequency. This keeps discounting consistent
        // with the instrument's day-count convention and supports stub periods.
        BigDecimal years = DayCountCalculator.yearFraction(settlementDate, paymentDate, bond.dayCountBasis());
        if (years.signum() < 0) {
            throw new IllegalArgumentException("paymentDate must not be before settlementDate");
        }
        return years.multiply(BigDecimal.valueOf(bond.couponFrequencyPerYear()), MC);
    }

    private void validateSettlementWithinSchedule(List<CashFlow> schedule, LocalDate settlementDate) {
        List<CashFlow> ordered = ordered(schedule);
        LocalDate firstAccrualStart = ordered.get(0).accrualStart();
        LocalDate maturity = ordered.get(ordered.size() - 1).accrualEnd();
        if (settlementDate.isBefore(firstAccrualStart) || settlementDate.isAfter(maturity)) {
            throw new IllegalArgumentException("settlementDate must be between issue/accrual start and maturity");
        }
    }

    private List<CashFlow> ordered(List<CashFlow> schedule) {
        return schedule.stream()
                .sorted(Comparator.comparing(CashFlow::paymentDate).thenComparing(CashFlow::accrualEnd))
                .toList();
    }
}
