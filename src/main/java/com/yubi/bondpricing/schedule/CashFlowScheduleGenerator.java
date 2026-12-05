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
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class CashFlowScheduleGenerator {
    private static final MathContext MC = MathContext.DECIMAL128;

    public List<CashFlow> generate(BondTermSheet bond) {
        Objects.requireNonNull(bond, "bond");
        List<LocalDate> nominalDates = mergeCollidingPaymentDates(buildNominalDates(bond), bond.businessDayConvention());
        List<CashFlow> flows = new ArrayList<>(nominalDates.size());

        LocalDate accrualStart = bond.issueDate();
        for (int i = 0; i < nominalDates.size(); i++) {
            LocalDate nominalEnd = nominalDates.get(i);
            LocalDate paymentDate = adjustedPaymentDate(nominalEnd, bond.businessDayConvention());
            if (!paymentDate.isAfter(accrualStart)) {
                throw new IllegalArgumentException("Adjusted payment date must be after accrual start");
            }
            BigDecimal yearFraction = DayCountCalculator.yearFraction(accrualStart, nominalEnd, bond.dayCountBasis());
            if (yearFraction.signum() < 0) {
                throw new IllegalArgumentException("Year fraction must not be negative for each coupon period");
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
        if (bond.firstCouponDate().isPresent()) {
            return buildFromExplicitFirstCoupon(bond, bond.firstCouponDate().get(), monthsPerPeriod);
        }
        return buildBackwardFromMaturity(bond, monthsPerPeriod);
    }

    private static List<LocalDate> buildBackwardFromMaturity(BondTermSheet bond, int monthsPerPeriod) {
        List<LocalDate> backward = new ArrayList<>();
        LocalDate maturity = bond.maturityDate();
        backward.add(maturity);

        int periodsFromMaturity = 1;
        while (true) {
            LocalDate prev = rollBackward(maturity, periodsFromMaturity * monthsPerPeriod, maturity);
            periodsFromMaturity++;
            if (!prev.isAfter(bond.issueDate())) {
                break;
            }
            if (!prev.isBefore(backward.get(backward.size() - 1))) {
                continue;
            }
            backward.add(prev);
            if (backward.size() > 5000) {
                throw new IllegalArgumentException("schedule too large");
            }
        }
        Collections.reverse(backward);
        return backward;
    }

    private static List<LocalDate> buildFromExplicitFirstCoupon(BondTermSheet bond, LocalDate first, int monthsPerPeriod) {
        List<LocalDate> dates = new ArrayList<>();
        dates.add(first);

        int periodsFromFirst = 1;
        while (true) {
            LocalDate next = rollForward(first, periodsFromFirst * monthsPerPeriod, first);
            periodsFromFirst++;
            if (!next.isAfter(dates.get(dates.size() - 1))) {
                continue;
            }
            if (next.isBefore(bond.maturityDate())) {
                dates.add(next);
                if (dates.size() > 5000) {
                    throw new IllegalArgumentException("schedule too large");
                }
                continue;
            }
            if (!dates.get(dates.size() - 1).equals(bond.maturityDate())) {
                dates.add(bond.maturityDate());
            }
            break;
        }
        return dates;
    }

    private static List<LocalDate> mergeCollidingPaymentDates(List<LocalDate> nominalDates, BusinessDayConvention convention) {
        List<LocalDate> mergedDates = new ArrayList<>(nominalDates.size());
        List<LocalDate> mergedPayments = new ArrayList<>(nominalDates.size());
        for (LocalDate nominalEnd : nominalDates) {
            LocalDate paymentDate = adjustedPaymentDate(nominalEnd, convention);
            while (!mergedPayments.isEmpty() && !paymentDate.isAfter(mergedPayments.get(mergedPayments.size() - 1))) {
                // Two nominal periods rolled onto the same (or non-increasing) payment date; merge into the later period.
                mergedDates.remove(mergedDates.size() - 1);
                mergedPayments.remove(mergedPayments.size() - 1);
            }
            mergedDates.add(nominalEnd);
            mergedPayments.add(paymentDate);
        }
        return mergedDates;
    }

    public static LocalDate adjustedPaymentDate(LocalDate nominalEnd, BusinessDayConvention convention) {
        LocalDate paymentDate = adjust(nominalEnd, convention);
        if (paymentDate.isBefore(nominalEnd)) {
            // Never pay before accrual end.
            return nominalEnd;
        }
        return paymentDate;
    }

    private static LocalDate rollForward(LocalDate anchor, int monthsToAdd, LocalDate eomReference) {
        LocalDate base = anchor.plusMonths(monthsToAdd);
        if (isEndOfMonth(eomReference)) {
            return base.withDayOfMonth(base.lengthOfMonth());
        }
        int dom = Math.min(anchor.getDayOfMonth(), base.lengthOfMonth());
        return base.withDayOfMonth(dom);
    }

    private static LocalDate rollBackward(LocalDate anchor, int monthsToSubtract, LocalDate eomReference) {
        LocalDate base = anchor.minusMonths(monthsToSubtract);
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
        LocalDate expectedAccrualStart = bond.issueDate();
        BigDecimal principalTotal = BigDecimal.ZERO;
        for (CashFlow flow : flows) {
            if (!flow.paymentDate().isAfter(prevPayment)) {
                throw new IllegalArgumentException("payment dates must be strictly increasing");
            }
            if (!flow.accrualStart().equals(expectedAccrualStart)) {
                throw new IllegalArgumentException("accrual periods must be contiguous");
            }
            if (!flow.accrualEnd().isAfter(flow.accrualStart())) {
                throw new IllegalArgumentException("accrual periods must be valid");
            }
            if (flow.totalAmount().signum() < 0) {
                throw new IllegalArgumentException("cash flow amounts must not be negative");
            }
            principalTotal = principalTotal.add(flow.principalAmount());
            prevPayment = flow.paymentDate();
            expectedAccrualStart = flow.accrualEnd();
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
