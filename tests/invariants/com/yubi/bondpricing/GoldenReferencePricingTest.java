package com.yubi.bondpricing;

import com.yubi.bondpricing.engine.BondValuation;
import com.yubi.bondpricing.engine.DeterministicBondEngine;
import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.BusinessDayConvention;
import com.yubi.bondpricing.model.CashFlow;
import com.yubi.bondpricing.model.DayCountBasis;
import com.yubi.bondpricing.schedule.CashFlowScheduleGenerator;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoldenReferencePricingTest {
    private static final BigDecimal TOL = new BigDecimal("1E-9");
    private final CashFlowScheduleGenerator generator = new CashFlowScheduleGenerator();
    private final DeterministicBondEngine engine = new DeterministicBondEngine();

    private static void assertClose(String expected, BigDecimal actual, String label) {
        BigDecimal diff = actual.subtract(new BigDecimal(expected)).abs();
        assertTrue(diff.compareTo(TOL) <= 0, label + ": expected " + expected + " but was " + actual + " (diff=" + diff + ")");
    }

    private static BondTermSheet tenYearSemiAnnual6Pct() {
        return new BondTermSheet("GOLD-10Y-6PCT", new BigDecimal("1000"), new BigDecimal("0.06"), 2,
                LocalDate.of(2024, 1, 1), LocalDate.of(2034, 1, 1),
                DayCountBasis.THIRTY_360_US, BusinessDayConvention.UNADJUSTED, (LocalDate) null);
    }

    @Test
    void tenYearSixPercentBondAtFivePercentYieldOnCouponDate() {
        BondTermSheet bond = tenYearSemiAnnual6Pct();
        List<CashFlow> schedule = generator.generate(bond);
        BondValuation v = engine.evaluateAtYield(bond, schedule, LocalDate.of(2024, 1, 1), new BigDecimal("0.05"));
        assertEquals(20, schedule.size());
        assertClose("1077.94581142823404732565601166", v.dirtyPrice(), "dirty");
        assertClose("1077.94581142823404732565601166", v.cleanPrice(), "clean");
        assertEquals(0, v.accruedInterest().compareTo(BigDecimal.ZERO));
    }

    @Test
    void zeroCouponFiveYearAnnualMatchesClosedForm() {
        BondTermSheet bond = new BondTermSheet("GOLD-ZC-5Y", new BigDecimal("1000"), BigDecimal.ZERO, 1,
                LocalDate.of(2024, 1, 1), LocalDate.of(2029, 1, 1),
                DayCountBasis.THIRTY_360_US, BusinessDayConvention.UNADJUSTED, (LocalDate) null);
        List<CashFlow> schedule = generator.generate(bond);
        BigDecimal dirty = engine.dirtyPriceFromYield(bond, schedule, LocalDate.of(2024, 1, 1), new BigDecimal("0.04"));
        assertClose("821.927106759351778783871497712", dirty, "zero-coupon dirty");
    }

    @Test
    void midPeriodSettlementHasCorrectAccruedDirtyAndClean() {
        BondTermSheet bond = tenYearSemiAnnual6Pct();
        List<CashFlow> schedule = generator.generate(bond);
        BondValuation v = engine.evaluateAtYield(bond, schedule, LocalDate.of(2024, 4, 1), new BigDecimal("0.05"));
        assertClose("15", v.accruedInterest(), "accrued");
        assertClose("1091.33695607042729888304801371", v.dirtyPrice(), "dirty");
        assertClose("1076.33695607042729888304801371", v.cleanPrice(), "clean");
    }

    @Test
    void februaryEndOfMonthThirty360BondCouponsAndPrice() {
        BondTermSheet bond = new BondTermSheet("GOLD-FEB-EOM", new BigDecimal("1000"), new BigDecimal("0.06"), 2,
                LocalDate.of(2023, 2, 28), LocalDate.of(2025, 2, 28),
                DayCountBasis.THIRTY_360_US, BusinessDayConvention.UNADJUSTED, (LocalDate) null, true);
        List<CashFlow> schedule = generator.generate(bond);
        assertEquals(4, schedule.size());
        assertEquals(LocalDate.of(2023, 8, 31), schedule.get(0).accrualEnd());
        assertEquals(LocalDate.of(2024, 2, 29), schedule.get(1).accrualEnd());
        assertEquals(LocalDate.of(2024, 8, 31), schedule.get(2).accrualEnd());
        assertEquals(LocalDate.of(2025, 2, 28), schedule.get(3).accrualEnd());
        assertClose("30", schedule.get(0).couponAmount(), "coupon 1");
        assertClose("29.8333333333333333333333333333", schedule.get(1).couponAmount(), "coupon 2");
        assertClose("30", schedule.get(2).couponAmount(), "coupon 3");
        assertClose("29.6666666666666666666666666667", schedule.get(3).couponAmount(), "coupon 4 (excl. principal)");
        BigDecimal dirty = engine.dirtyPriceFromYield(bond, schedule, LocalDate.of(2023, 2, 28), new BigDecimal("0.05"));
        assertClose("1018.34925175908365923374269798", dirty, "dirty");
    }
}
