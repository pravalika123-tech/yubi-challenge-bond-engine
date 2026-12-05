package com.yubi.bondpricing.convention;

import com.yubi.bondpricing.model.DayCountBasis;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.Year;
import java.util.Objects;

public final class DayCountCalculator {
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal DAYS_360 = BigDecimal.valueOf(360L);
    private static final BigDecimal DAYS_365 = BigDecimal.valueOf(365L);
    private static final BigDecimal DAYS_366 = BigDecimal.valueOf(366L);

    private DayCountCalculator() {}

    public static BigDecimal yearFraction(LocalDate start, LocalDate end, DayCountBasis basis) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        Objects.requireNonNull(basis, "basis");
        if (end.isBefore(start)) throw new IllegalArgumentException("end must not be before start");
        if (end.equals(start)) return BigDecimal.ZERO;
        return switch (basis) {
            case ACT_365_FIXED -> BigDecimal.valueOf(daysActual(start, end)).divide(DAYS_365, MC);
            case ACT_360 -> BigDecimal.valueOf(daysActual(start, end)).divide(DAYS_360, MC);
            case THIRTY_360_US -> days30U(start, end).divide(DAYS_360, MC);
            case ACT_ACT_ISDA -> actActIsda(start, end);
        };
    }

    private static long daysActual(LocalDate start, LocalDate end) {
        return java.time.temporal.ChronoUnit.DAYS.between(start, end);
    }

    private static BigDecimal days30U(LocalDate start, LocalDate end) {
        int d1 = start.getDayOfMonth(), d2 = end.getDayOfMonth();
        int m1 = start.getMonthValue(), m2 = end.getMonthValue();
        int y1 = start.getYear(), y2 = end.getYear();
        // 30/360 US (NASD / Bond Basis) end-of-February rules, before day-31 rules.
        boolean d1LastOfFeb = m1 == 2 && d1 == start.lengthOfMonth();
        boolean d2LastOfFeb = m2 == 2 && d2 == end.lengthOfMonth();
        if (d1LastOfFeb && d2LastOfFeb) d2 = 30;
        if (d1LastOfFeb) d1 = 30;
        if (d2 == 31 && d1 >= 30) d2 = 30;
        if (d1 == 31) d1 = 30;
        int days = 360 * (y2 - y1) + 30 * (m2 - m1) + (d2 - d1);
        if (days < 0) throw new IllegalArgumentException("30/360 US produced negative day count");
        return BigDecimal.valueOf(days);
    }

    private static BigDecimal actActIsda(LocalDate start, LocalDate end) {
        if (start.getYear() == end.getYear()) {
            BigDecimal denom = Year.isLeap(start.getYear()) ? DAYS_366 : DAYS_365;
            return BigDecimal.valueOf(daysActual(start, end)).divide(denom, MC);
        }
        BigDecimal fraction = BigDecimal.ZERO;
        LocalDate firstBoundary = LocalDate.of(start.getYear() + 1, 1, 1);
        BigDecimal firstDenom = Year.isLeap(start.getYear()) ? DAYS_366 : DAYS_365;
        fraction = fraction.add(BigDecimal.valueOf(daysActual(start, firstBoundary)).divide(firstDenom, MC));
        for (int year = start.getYear() + 1; year < end.getYear(); year++) fraction = fraction.add(BigDecimal.ONE);
        LocalDate lastBoundary = LocalDate.of(end.getYear(), 1, 1);
        BigDecimal lastDenom = Year.isLeap(end.getYear()) ? DAYS_366 : DAYS_365;
        fraction = fraction.add(BigDecimal.valueOf(daysActual(lastBoundary, end)).divide(lastDenom, MC));
        return fraction;
    }
}
