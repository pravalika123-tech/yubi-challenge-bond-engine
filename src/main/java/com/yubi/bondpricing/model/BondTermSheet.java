package com.yubi.bondpricing.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public record BondTermSheet(
        String id,
        BigDecimal faceValue,
        BigDecimal couponRate,
        int couponFrequencyPerYear,
        LocalDate issueDate,
        LocalDate maturityDate,
        DayCountBasis dayCountBasis,
        BusinessDayConvention businessDayConvention,
        Optional<LocalDate> firstCouponDate,
        boolean endOfMonth
) {
    private static final Set<Integer> SUPPORTED_FREQUENCIES = Set.of(1, 2, 4, 12);

    public BondTermSheet {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        Objects.requireNonNull(faceValue, "faceValue");
        Objects.requireNonNull(couponRate, "couponRate");
        Objects.requireNonNull(issueDate, "issueDate");
        Objects.requireNonNull(maturityDate, "maturityDate");
        Objects.requireNonNull(dayCountBasis, "dayCountBasis");
        Objects.requireNonNull(businessDayConvention, "businessDayConvention");
        Objects.requireNonNull(firstCouponDate, "firstCouponDate");

        if (faceValue.signum() <= 0) {
            throw new IllegalArgumentException("faceValue must be positive");
        }
        if (couponRate.signum() < 0) {
            throw new IllegalArgumentException("couponRate must not be negative");
        }
        if (!SUPPORTED_FREQUENCIES.contains(couponFrequencyPerYear)) {
            throw new IllegalArgumentException("couponFrequencyPerYear must be one of 1,2,4,12");
        }
        if (!maturityDate.isAfter(issueDate)) {
            throw new IllegalArgumentException("maturityDate must be after issueDate");
        }
        firstCouponDate.ifPresent(fcd -> {
            if (!fcd.isAfter(issueDate)) {
                throw new IllegalArgumentException("firstCouponDate must be after issueDate");
            }
            if (!fcd.isBefore(maturityDate)) {
                throw new IllegalArgumentException("firstCouponDate must be before maturityDate");
            }
        });
    }

    public BondTermSheet(String id,
                         BigDecimal faceValue,
                         BigDecimal couponRate,
                         int couponFrequencyPerYear,
                         LocalDate issueDate,
                         LocalDate maturityDate,
                         DayCountBasis dayCountBasis,
                         BusinessDayConvention businessDayConvention,
                         Optional<LocalDate> firstCouponDate) {
        this(id, faceValue, couponRate, couponFrequencyPerYear, issueDate, maturityDate,
                dayCountBasis, businessDayConvention, firstCouponDate,
                inferEndOfMonth(maturityDate, firstCouponDate));
    }

    public BondTermSheet(String id,
                         BigDecimal faceValue,
                         BigDecimal couponRate,
                         int couponFrequencyPerYear,
                         LocalDate issueDate,
                         LocalDate maturityDate,
                         DayCountBasis dayCountBasis,
                         BusinessDayConvention businessDayConvention,
                         LocalDate firstCouponDate) {
        this(id, faceValue, couponRate, couponFrequencyPerYear, issueDate, maturityDate,
                dayCountBasis, businessDayConvention, Optional.ofNullable(firstCouponDate));
    }

    public BondTermSheet(String id,
                         BigDecimal faceValue,
                         BigDecimal couponRate,
                         int couponFrequencyPerYear,
                         LocalDate issueDate,
                         LocalDate maturityDate,
                         DayCountBasis dayCountBasis,
                         BusinessDayConvention businessDayConvention,
                         LocalDate firstCouponDate,
                         boolean endOfMonth) {
        this(id, faceValue, couponRate, couponFrequencyPerYear, issueDate, maturityDate,
                dayCountBasis, businessDayConvention, Optional.ofNullable(firstCouponDate), endOfMonth);
    }

    private static boolean inferEndOfMonth(LocalDate maturityDate, Optional<LocalDate> firstCouponDate) {
        LocalDate anchor = (firstCouponDate != null && firstCouponDate.isPresent())
                ? firstCouponDate.get()
                : maturityDate;
        return anchor != null && anchor.getDayOfMonth() == anchor.lengthOfMonth();
    }
}
