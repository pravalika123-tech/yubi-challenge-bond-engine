package com.yubi.bondpricing;

import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.BusinessDayConvention;
import com.yubi.bondpricing.model.CashFlow;
import com.yubi.bondpricing.model.DayCountBasis;
import com.yubi.bondpricing.schedule.CashFlowScheduleGenerator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies CashFlowScheduleGenerator succeeds with zero failures and preserves schedule invariants
 * across 20,000 deterministic random valid term sheets.
 */
class ScheduleGeneratorReproductionTest {

    private static final long FIXED_SEED = 20261205L;
    private static final int SAMPLE_SIZE = 20_000;
    private static final int[] FREQUENCIES = {1, 2, 4, 12};
    private static final BigDecimal[] FACE_VALUES = {
            new BigDecimal("100"),
            new BigDecimal("1000"),
            new BigDecimal("5000"),
            new BigDecimal("10000")
    };

    @Test
    void generatesValidSchedulesForAllRandomValidTermSheets() {
        Random random = new Random(FIXED_SEED);
        CashFlowScheduleGenerator generator = new CashFlowScheduleGenerator();

        LocalDate baseDate = LocalDate.of(2000, 1, 1);
        int baseRangeDays = (int) ChronoUnit.DAYS.between(baseDate, LocalDate.of(2030, 12, 31));

        int totalTested = 0;
        int failureCount = 0;

        DayCountBasis[] bases = DayCountBasis.values();
        BusinessDayConvention[] conventions = BusinessDayConvention.values();

        for (int i = 0; i < SAMPLE_SIZE; i++) {
            boolean endOfMonth = random.nextBoolean();
            LocalDate issueDate = baseDate.plusDays(random.nextInt(baseRangeDays + 1));
            if (endOfMonth) {
                issueDate = issueDate.withDayOfMonth(issueDate.lengthOfMonth());
            } else if (issueDate.getDayOfMonth() == issueDate.lengthOfMonth()) {
                issueDate = issueDate.withDayOfMonth(1 + random.nextInt(issueDate.lengthOfMonth() - 1));
            }

            LocalDate maxMaturity = issueDate.plusYears(30);
            int maxSpanDays = (int) ChronoUnit.DAYS.between(issueDate, maxMaturity);
            int maturityOffsetDays = 1 + random.nextInt(maxSpanDays);
            LocalDate maturityDate = issueDate.plusDays(maturityOffsetDays);

            int frequency = FREQUENCIES[random.nextInt(FREQUENCIES.length)];
            DayCountBasis basis = bases[random.nextInt(bases.length)];
            BusinessDayConvention bdc = conventions[random.nextInt(conventions.length)];
            BigDecimal face = FACE_VALUES[random.nextInt(FACE_VALUES.length)];
            BigDecimal coupon = BigDecimal.valueOf(random.nextInt(1201), 4); // 0.0000 to 0.1200

            Optional<LocalDate> firstCouponDate = Optional.empty();
            if (maturityOffsetDays >= 3 && random.nextInt(10) == 0) {
                long fcdOffset = 1 + random.nextInt(maturityOffsetDays - 1);
                firstCouponDate = Optional.of(issueDate.plusDays(fcdOffset));
            }

            BondTermSheet termSheet = new BondTermSheet(
                    "RND-" + i,
                    face,
                    coupon,
                    frequency,
                    issueDate,
                    maturityDate,
                    basis,
                    bdc,
                    firstCouponDate
            );
            totalTested++;

            List<CashFlow> flows;
            try {
                flows = generator.generate(termSheet);
            } catch (RuntimeException ex) {
                failureCount++;
                throw ex;
            }

            assertTrue(flows.size() >= 1, "total periods must be >= 1 for " + termSheet.id());

            Set<LocalDate> seenPaymentDates = new HashSet<>(flows.size() * 2);
            LocalDate prevPayment = termSheet.issueDate();
            LocalDate expectedAccrualStart = termSheet.issueDate();
            for (CashFlow flow : flows) {
                assertTrue(flow.paymentDate().isAfter(prevPayment),
                        "payment dates must be strictly ordered for " + termSheet.id());
                assertTrue(seenPaymentDates.add(flow.paymentDate()),
                        "duplicate payment date for " + termSheet.id());
                assertEquals(expectedAccrualStart, flow.accrualStart(),
                        "accrual periods must be contiguous for " + termSheet.id());
                assertTrue(flow.accrualEnd().isAfter(flow.accrualStart()),
                        "accrual end must be after accrual start for " + termSheet.id());
                prevPayment = flow.paymentDate();
                expectedAccrualStart = flow.accrualEnd();
            }

            CashFlow last = flows.get(flows.size() - 1);
            assertEquals(termSheet.maturityDate(), last.accrualEnd(),
                    "last accrualEnd must equal maturityDate for " + termSheet.id());
            LocalDate expectedRolledMaturity = CashFlowScheduleGenerator.adjustedPaymentDate(
                    termSheet.maturityDate(), termSheet.businessDayConvention());
            assertEquals(expectedRolledMaturity, last.paymentDate(),
                    "last payment date must be rolled maturity for " + termSheet.id());
        }

        System.out.println("=== ScheduleGenerator Verification Report (seed=" + FIXED_SEED + ") ===");
        System.out.printf("Tested: %d, Failures: %d (0.00%%)%n", totalTested, failureCount);
        assertEquals(SAMPLE_SIZE, totalTested);
        assertEquals(0, failureCount);
    }
}
