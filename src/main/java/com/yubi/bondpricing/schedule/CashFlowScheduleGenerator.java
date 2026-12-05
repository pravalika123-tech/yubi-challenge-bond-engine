package com.yubi.bondpricing.schedule;

import com.yubi.bondpricing.convention.DayCountCalculator;
import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.BusinessDayConvention;
import com.yubi.bondpricing.model.CashFlow;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class CashFlowScheduleGenerator {
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    public List<CashFlow> generate(BondTermSheet bond) {
        Objects.requireNonNull(bond, "bond");
        List<LocalDate> nominalDates = buildNominalDates(bond);
        List<CashFlow> flows = new ArrayList<>(nominalDates.size());

        LocalDate accrualStart = bond.issueDate();
        for (int i = 0; i < nominalDates.size(); i++) {
            LocalDate nominalEnd = nominalDates.get(i);
            LocalDate paymentDate = adjust(nominalEnd, bond.businessDayConvention());
            if (paymentDate.isBefore(nominalEnd)) {
                // Safety: never pay before accrual end. (Should not occur with supported conventions.)
                paymentDate = nominalEnd;
            }
            if (!paymentDate.isAfter(accrualStart)) {
                throw new IllegalArgumentException("Adjusted payment date must be after accrual start");
            }
            BigDecimal yearFraction = DayCountCalculator.yearFraction(accrualStart, nominalEnd, bond.dayCountBasis());
            if (yearFraction.signum() <= 0) {
                throw new IllegalArgumentException("Year fraction must be positive for each coupon period");
            }
            BigDecimal couponAmount = bond.faceValue()
                    .multiply(bond.couponRate(), MC)
                    .multiply(yearFraction, MC);
            BigDecimal principal = (i == nominalDates.size() - 1) ? bond.faceValue() : BigDecimal.ZERO;
            flows.add(new CashFlow(paymentDate, accrualStart, nominalEnd, couponAmount, principal, yearFraction));
            accrualStart = nominalEnd;
        }

        validateSchedule(bond, flows);
        return List.copyOf(flows);
    }

    private List<LocalDate> buildNominalDates(BondTermSheet bond) {
        int monthsPerPeriod = 12 / bond.couponFrequencyPerYear();
        List<LocalDate> dates = new ArrayList<>();

        LocalDate first = bond.firstCouponDate()
                .orElseGet(() -> rollForward(bond.issueDate(), monthsPerPeriod, bond.issueDate()));
        if (!first.isAfter(bond.issueDate()) || !first.isBefore(bond.maturityDate())) {
            throw new IllegalArgumentException("first coupon date must fall between issue and maturity");
        }
        dates.add(first);

        LocalDate anchor = bond.firstCouponDate().isPresent() ? bond.firstCouponDate().get() : bond.issueDate();
        int periodsFromAnchor = 1;
        while (true) {
            LocalDate next = rollForward(anchor, periodsFromAnchor * monthsPerPeriod, anchor);
            periodsFromAnchor++;
            if (!next.isAfter(dates.get(dates.size() - 1))) {
                continue;
            }
            if (next.isBefore(bond.maturityDate())) {
                dates.add(next);
                continue;
            }
            if (!dates.get(dates.size() - 1).equals(bond.maturityDate())) {
                dates.add(bond.maturityDate());
            }
            break;
        }
        if (dates.size() > 5000) {
            throw new IllegalArgumentException("schedule too large");
        }
        return dates;
    }

    private static LocalDate rollForward(LocalDate anchor, int monthsToAdd, LocalDate eomReference) {
        LocalDate base = anchor.plusMonths(monthsToAdd);
        if (isEndOfMonth(eomReference)) {
            return base.withDayOfMonth(base.lengthOfMonth());
        }
        int dom = Math.min(anchor.getDayOfMonth(), base.lengthOfMonth());
        return base.withDayOfMonth(dom);
    }

    private static boolean isEndOfMonth(LocalDate date) {
        return date.getDayOfMonth() == date.lengthOfMonth();
    }

    private static LocalDate adjust(LocalDate date, BusinessDayConvention convention) {
        return switch (convention) {
            case UNADJUSTED -> date;
            case FOLLOWING -> nextBusinessDay(date);
            case MODIFIED_FOLLOWING -> {
                LocalDate following = nextBusinessDay(date);
                yield following.getMonth() == date.getMonth() ? following : previousBusinessDay(date);
            }
            case PRECEDING -> previousBusinessDay(date);
        };
    }

    private static LocalDate nextBusinessDay(LocalDate date) {
        LocalDate d = date;
        while (isWeekend(d)) {
            d = d.plusDays(1);
        }
        return d;
    }

    private static LocalDate previousBusinessDay(LocalDate date) {
        LocalDate d = date;
        while (isWeekend(d)) {
            d = d.minusDays(1);
        }
        return d;
    }

    private static boolean isWeekend(LocalDate date) {
        DayOfWeek dow = date.getDayOfWeek();
        return dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY;
    }

    private void validateSchedule(BondTermSheet bond, List<CashFlow> flows) {
        if (flows.isEmpty()) {
            throw new IllegalArgumentException("schedule must not be empty");
        }
        LocalDate prevPayment = bond.issueDate();
        BigDecimal principalTotal = BigDecimal.ZERO;
        for (CashFlow flow : flows) {
            if (!flow.paymentDate().isAfter(prevPayment)) {
                throw new IllegalArgumentException("payment dates must be strictly increasing");
            }
            if (!flow.accrualEnd().isAfter(flow.accrualStart())) {
                throw new IllegalArgumentException("accrual periods must be valid");
            }
            if (flow.totalAmount().signum() < 0) {
                throw new IllegalArgumentException("cash flow amounts must not be negative");
            }
            principalTotal = principalTotal.add(flow.principalAmount());
            prevPayment = flow.paymentDate();
        }
        if (principalTotal.compareTo(bond.faceValue()) != 0) {
            throw new IllegalArgumentException("principal must be repaid exactly once at maturity");
        }
        CashFlow last = flows.get(flows.size() - 1);
        if (!last.accrualEnd().equals(bond.maturityDate())) {
            throw new IllegalArgumentException("final accrual end must equal maturity date");
        }
        if (last.principalAmount().compareTo(bond.faceValue()) != 0) {
            throw new IllegalArgumentException("last cash flow must include full face value principal");
        }
        for (int i = 0; i < flows.size() - 1; i++) {
            if (flows.get(i).principalAmount().signum() != 0) {
                throw new IllegalArgumentException("only final cash flow may contain principal");
            }
        }
        // conservation sanity: coupon total equals face * rate * sum(year fractions)
        BigDecimal couponTotal = flows.stream().map(CashFlow::couponAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal yfTotal = flows.stream().map(CashFlow::yearFraction).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal expected = bond.faceValue().multiply(bond.couponRate(), MC).multiply(yfTotal, MC);
        BigDecimal tolerance = bond.faceValue().multiply(new BigDecimal("0.000000000001"), MC);
        if (couponTotal.subtract(expected).abs().compareTo(tolerance) > 0) {
            throw new IllegalArgumentException("coupon conservation check failed");
        }
    }
}
