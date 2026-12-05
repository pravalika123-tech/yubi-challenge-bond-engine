package com.yubi.bondpricing.schedule;

import com.yubi.bondpricing.convention.DayCountCalculator;
import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.BusinessDayConvention;
import com.yubi.bondpricing.model.CashFlow;
import com.yubi.bondpricing.model.HolidayCalendar;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class CashFlowScheduleGenerator {
    private static final MathContext MC = MathContext.DECIMAL128;

    public List<CashFlow> generate(BondTermSheet bond) {
        return generate(bond, HolidayCalendar.weekendOnly());
    }

    public List<CashFlow> generate(BondTermSheet bond, HolidayCalendar calendar) {
        Objects.requireNonNull(bond, "bond");
        Objects.requireNonNull(calendar, "calendar");
        List<LocalDate> nominalDates = mergeCollidingPaymentDates(buildNominalDates(bond), bond.businessDayConvention(), calendar);
        List<CashFlow> flows = new ArrayList<>(nominalDates.size());
        LocalDate accrualStart = bond.issueDate();
        for (int i = 0; i < nominalDates.size(); i++) {
            LocalDate nominalEnd = nominalDates.get(i);
            LocalDate paymentDate = adjustedPaymentDate(nominalEnd, bond.businessDayConvention(), calendar);
            if (!paymentDate.isAfter(accrualStart)) throw new IllegalArgumentException("Adjusted payment date must be after accrual start");
            BigDecimal yearFraction = DayCountCalculator.yearFraction(accrualStart, nominalEnd, bond.dayCountBasis());
            if (yearFraction.signum() < 0) throw new IllegalArgumentException("Year fraction must not be negative for each coupon period");
            BigDecimal couponAmount = bond.faceValue().multiply(bond.couponRate(), MC).multiply(yearFraction, MC);
            BigDecimal principal = (i == nominalDates.size() - 1) ? bond.faceValue() : BigDecimal.ZERO;
            flows.add(new CashFlow(paymentDate, accrualStart, nominalEnd, couponAmount, principal, yearFraction));
            accrualStart = nominalEnd;
        }
        validateSchedule(bond, flows);
        return List.copyOf(flows);
    }

    private List<LocalDate> buildNominalDates(BondTermSheet bond) {
        int monthsPerPeriod = 12 / bond.couponFrequencyPerYear();
        if (bond.firstCouponDate().isPresent()) return buildFromExplicitFirstCoupon(bond, bond.firstCouponDate().get(), monthsPerPeriod);
        return buildBackwardFromMaturity(bond, monthsPerPeriod);
    }

    private static List<LocalDate> buildBackwardFromMaturity(BondTermSheet bond, int monthsPerPeriod) {
        List<LocalDate> backward = new ArrayList<>();
        LocalDate maturity = bond.maturityDate();
        backward.add(maturity);
        int periodsFromMaturity = 1;
        while (true) {
            LocalDate prev = rollBackward(maturity, periodsFromMaturity * monthsPerPeriod, bond.endOfMonth());
            periodsFromMaturity++;
            if (!prev.isAfter(bond.issueDate())) break;
            if (!prev.isBefore(backward.get(backward.size() - 1))) continue;
            backward.add(prev);
            if (backward.size() > 5000) throw new IllegalArgumentException("schedule too large");
        }
        Collections.reverse(backward);
        return backward;
    }

    private static List<LocalDate> buildFromExplicitFirstCoupon(BondTermSheet bond, LocalDate first, int monthsPerPeriod) {
        List<LocalDate> dates = new ArrayList<>();
        dates.add(first);
        int periodsFromFirst = 1;
        while (true) {
            LocalDate next = rollForward(first, periodsFromFirst * monthsPerPeriod, bond.endOfMonth());
            periodsFromFirst++;
            if (!next.isAfter(dates.get(dates.size() - 1))) continue;
            if (next.isBefore(bond.maturityDate())) {
                dates.add(next);
                if (dates.size() > 5000) throw new IllegalArgumentException("schedule too large");
                continue;
            }
            if (!dates.get(dates.size() - 1).equals(bond.maturityDate())) dates.add(bond.maturityDate());
            break;
        }
        return dates;
    }

    private static List<LocalDate> mergeCollidingPaymentDates(List<LocalDate> nominalDates, BusinessDayConvention convention, HolidayCalendar calendar) {
        List<LocalDate> mergedDates = new ArrayList<>(nominalDates.size());
        List<LocalDate> mergedPayments = new ArrayList<>(nominalDates.size());
        for (LocalDate nominalEnd : nominalDates) {
            LocalDate paymentDate = adjustedPaymentDate(nominalEnd, convention, calendar);
            while (!mergedPayments.isEmpty() && !paymentDate.isAfter(mergedPayments.get(mergedPayments.size() - 1))) {
                mergedDates.remove(mergedDates.size() - 1);
                mergedPayments.remove(mergedPayments.size() - 1);
            }
            mergedDates.add(nominalEnd);
            mergedPayments.add(paymentDate);
        }
        return mergedDates;
    }

    public static LocalDate adjustedPaymentDate(LocalDate nominalEnd, BusinessDayConvention convention) {
        return adjustedPaymentDate(nominalEnd, convention, HolidayCalendar.weekendOnly());
    }

    public static LocalDate adjustedPaymentDate(LocalDate nominalEnd, BusinessDayConvention convention, HolidayCalendar calendar) {
        Objects.requireNonNull(nominalEnd, "nominalEnd");
        Objects.requireNonNull(convention, "convention");
        Objects.requireNonNull(calendar, "calendar");
        LocalDate paymentDate = adjust(nominalEnd, convention, calendar);
        return paymentDate.isBefore(nominalEnd) ? nominalEnd : paymentDate;
    }

    private static LocalDate rollForward(LocalDate anchor, int monthsToAdd, boolean endOfMonth) {
        LocalDate base = anchor.plusMonths(monthsToAdd);
        if (endOfMonth) return base.withDayOfMonth(base.lengthOfMonth());
        return base.withDayOfMonth(Math.min(anchor.getDayOfMonth(), base.lengthOfMonth()));
    }

    private static LocalDate rollBackward(LocalDate anchor, int monthsToSubtract, boolean endOfMonth) {
        LocalDate base = anchor.minusMonths(monthsToSubtract);
        if (endOfMonth) return base.withDayOfMonth(base.lengthOfMonth());
        return base.withDayOfMonth(Math.min(anchor.getDayOfMonth(), base.lengthOfMonth()));
    }

    private static LocalDate adjust(LocalDate date, BusinessDayConvention convention, HolidayCalendar calendar) {
        return switch (convention) {
            case UNADJUSTED -> date;
            case FOLLOWING -> nextBusinessDay(date, calendar);
            case MODIFIED_FOLLOWING -> {
                LocalDate following = nextBusinessDay(date, calendar);
                yield following.getMonth() == date.getMonth() ? following : previousBusinessDay(date, calendar);
            }
            case PRECEDING -> previousBusinessDay(date, calendar);
        };
    }

    private static LocalDate nextBusinessDay(LocalDate date, HolidayCalendar calendar) {
        LocalDate d = date;
        while (!calendar.isBusinessDay(d)) d = d.plusDays(1);
        return d;
    }

    private static LocalDate previousBusinessDay(LocalDate date, HolidayCalendar calendar) {
        LocalDate d = date;
        while (!calendar.isBusinessDay(d)) d = d.minusDays(1);
        return d;
    }

    private void validateSchedule(BondTermSheet bond, List<CashFlow> flows) {
        if (flows.isEmpty()) throw new IllegalArgumentException("schedule must not be empty");
        LocalDate prevPayment = bond.issueDate();
        LocalDate expectedAccrualStart = bond.issueDate();
        BigDecimal principalTotal = BigDecimal.ZERO;
        for (CashFlow flow : flows) {
            if (!flow.paymentDate().isAfter(prevPayment)) throw new IllegalArgumentException("payment dates must be strictly increasing");
            if (!flow.accrualStart().equals(expectedAccrualStart)) throw new IllegalArgumentException("accrual periods must be contiguous");
            if (!flow.accrualEnd().isAfter(flow.accrualStart())) throw new IllegalArgumentException("accrual periods must be valid");
            if (flow.totalAmount().signum() < 0) throw new IllegalArgumentException("cash flow amounts must not be negative");
            principalTotal = principalTotal.add(flow.principalAmount());
            prevPayment = flow.paymentDate();
            expectedAccrualStart = flow.accrualEnd();
        }
        if (principalTotal.compareTo(bond.faceValue()) != 0) throw new IllegalArgumentException("principal must be repaid exactly once at maturity");
        CashFlow last = flows.get(flows.size() - 1);
        if (!last.accrualEnd().equals(bond.maturityDate())) throw new IllegalArgumentException("final accrual end must equal maturity date");
        if (last.principalAmount().compareTo(bond.faceValue()) != 0) throw new IllegalArgumentException("last cash flow must include full face value principal");
        for (int i = 0; i < flows.size() - 1; i++) if (flows.get(i).principalAmount().signum() != 0) throw new IllegalArgumentException("only final cash flow may contain principal");
        BigDecimal couponTotal = flows.stream().map(CashFlow::couponAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal yfTotal = flows.stream().map(CashFlow::yearFraction).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal expected = bond.faceValue().multiply(bond.couponRate(), MC).multiply(yfTotal, MC);
        BigDecimal tolerance = bond.faceValue().multiply(new BigDecimal("0.000000000001"), MC);
        if (couponTotal.subtract(expected).abs().compareTo(tolerance) > 0) throw new IllegalArgumentException("coupon conservation check failed");
    }
}
