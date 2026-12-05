package com.yubi.bondpricing;

import com.yubi.bondpricing.convention.DayCountCalculator;
import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.BusinessDayConvention;
import com.yubi.bondpricing.model.CashFlow;
import com.yubi.bondpricing.model.DayCountBasis;
import com.yubi.bondpricing.schedule.CashFlowScheduleGenerator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DayCountAndScheduleTest {

    @Test
    void dayCountAct365FixedKnownValue() {
        BigDecimal yf = DayCountCalculator.yearFraction(
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2024, 7, 1),
                DayCountBasis.ACT_365_FIXED);
        assertEquals(0, yf.compareTo(new BigDecimal("0.498630136986301369863013698630137")));
    }

    @Test
    void dayCountAct360KnownValue() {
        BigDecimal yf = DayCountCalculator.yearFraction(
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2024, 7, 1),
                DayCountBasis.ACT_360);
        assertEquals(0, yf.compareTo(new BigDecimal("0.5055555555555555555555555555555556")));
    }

    @Test
    void dayCountThirty360UsKnownValue() {
        BigDecimal yf = DayCountCalculator.yearFraction(
                LocalDate.of(2024, 1, 31),
                LocalDate.of(2024, 2, 29),
                DayCountBasis.THIRTY_360_US);
        assertEquals(0, yf.compareTo(new BigDecimal("0.08055555555555555555555555555555556")));
    }

    @Test
    void dayCountActActIsdaAcrossLeapBoundary() {
        BigDecimal yf = DayCountCalculator.yearFraction(
                LocalDate.of(2023, 7, 1),
                LocalDate.of(2024, 7, 1),
                DayCountBasis.ACT_ACT_ISDA);
        BigDecimal expected = new BigDecimal("184").divide(new BigDecimal("365"), java.math.MathContext.DECIMAL128)
                .add(new BigDecimal("182").divide(new BigDecimal("366"), java.math.MathContext.DECIMAL128));
        assertTrue(yf.subtract(expected).abs().compareTo(new BigDecimal("0.0000000000000001")) < 0);
    }

    @Test
    void rejectsEndBeforeStart() {
        assertThrows(IllegalArgumentException.class, () ->
                DayCountCalculator.yearFraction(LocalDate.of(2024, 2, 1), LocalDate.of(2024, 1, 1), DayCountBasis.ACT_365_FIXED));
    }

    @Test
    void generatesSemiAnnualScheduleWithoutStub() {
        BondTermSheet bond = new BondTermSheet(
                "BOND-1",
                new BigDecimal("1000"),
                new BigDecimal("0.05"),
                2,
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2026, 1, 1),
                DayCountBasis.ACT_365_FIXED,
                BusinessDayConvention.UNADJUSTED,
                (LocalDate) null);

        List<CashFlow> flows = new CashFlowScheduleGenerator().generate(bond);
        assertEquals(4, flows.size());
        assertEquals(LocalDate.of(2024, 7, 1), flows.get(0).paymentDate());
        assertEquals(LocalDate.of(2026, 1, 1), flows.get(3).paymentDate());
        assertEquals(0, flows.get(0).principalAmount().compareTo(BigDecimal.ZERO));
        assertEquals(0, flows.get(3).principalAmount().compareTo(new BigDecimal("1000")));
        assertTrue(flows.get(0).couponAmount().signum() > 0);
    }

    @Test
    void supportsShortFirstStub() {
        BondTermSheet bond = new BondTermSheet(
                "BOND-STUB",
                new BigDecimal("1000"),
                new BigDecimal("0.06"),
                2,
                LocalDate.of(2024, 1, 1),
                LocalDate.of(2025, 1, 1),
                DayCountBasis.ACT_365_FIXED,
                BusinessDayConvention.UNADJUSTED,
                LocalDate.of(2024, 4, 1));

        List<CashFlow> flows = new CashFlowScheduleGenerator().generate(bond);
        assertEquals(3, flows.size());
        assertEquals(LocalDate.of(2024, 4, 1), flows.get(0).paymentDate());
        assertTrue(flows.get(0).yearFraction().compareTo(flows.get(1).yearFraction()) < 0);
        BigDecimal principal = flows.stream().map(CashFlow::principalAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertEquals(0, principal.compareTo(new BigDecimal("1000")));
    }

    @Test
    void appliesBusinessDayAdjustmentFollowing() {
        BondTermSheet bond = new BondTermSheet(
                "BOND-BD",
                new BigDecimal("1000"),
                new BigDecimal("0.05"),
                2,
                LocalDate.of(2024, 1, 6),
                LocalDate.of(2025, 1, 6),
                DayCountBasis.ACT_365_FIXED,
                BusinessDayConvention.FOLLOWING,
                (LocalDate) null);
        List<CashFlow> flows = new CashFlowScheduleGenerator().generate(bond);
        assertEquals(LocalDate.of(2024, 7, 8), flows.get(0).paymentDate());
    }

    @Test
    void validatesPositiveCouponRateAndFace() {
        assertThrows(IllegalArgumentException.class, () -> new BondTermSheet(
                "BAD", new BigDecimal("-1"), new BigDecimal("0.05"), 2,
                LocalDate.of(2024, 1, 1), LocalDate.of(2025, 1, 1),
                DayCountBasis.ACT_365_FIXED, BusinessDayConvention.UNADJUSTED, (LocalDate) null));
    }
}
