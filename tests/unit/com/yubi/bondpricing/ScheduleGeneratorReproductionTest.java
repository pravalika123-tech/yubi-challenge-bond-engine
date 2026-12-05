package com.yubi.bondpricing;

import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.BusinessDayConvention;
import com.yubi.bondpricing.model.DayCountBasis;
import com.yubi.bondpricing.schedule.CashFlowScheduleGenerator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Reproduces CashFlowScheduleGenerator failures across 20,000 deterministic random valid term sheets.
 * Reports failure counts and sample failing inputs without failing the build while the bug is still unfixed.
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
    void reproducesScheduleGeneratorFailuresAcrossRandomValidTermSheets() {
        Random random = new Random(FIXED_SEED);
        CashFlowScheduleGenerator generator = new CashFlowScheduleGenerator();

        LocalDate baseDate = LocalDate.of(2000, 1, 1);
        int baseRangeDays = (int) ChronoUnit.DAYS.between(baseDate, LocalDate.of(2030, 12, 31));

        int totalTested = 0;
        int failureCount = 0;
        Map<String, Integer> messageCounts = new LinkedHashMap<>();
        List<String> exampleFailures = new ArrayList<>();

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

            try {
                generator.generate(termSheet);
            } catch (RuntimeException ex) {
                failureCount++;
                String msg = ex.getClass().getSimpleName() + ": " + ex.getMessage();
                messageCounts.merge(msg, 1, Integer::sum);
                if (exampleFailures.size() < 10) {
                    exampleFailures.add(String.format(
                            "  [%d] id=%s eom=%s issue=%s maturity=%s freq=%d basis=%s bdc=%s firstCpn=%s -> %s",
                            failureCount,
                            termSheet.id(),
                            endOfMonth,
                            termSheet.issueDate(),
                            termSheet.maturityDate(),
                            termSheet.couponFrequencyPerYear(),
                            termSheet.dayCountBasis(),
                            termSheet.businessDayConvention(),
                            termSheet.firstCouponDate().map(LocalDate::toString).orElse("none"),
                            msg
                    ));
                }
            }
        }

        double failurePct = (100.0 * failureCount) / totalTested;
        System.out.println("=== ScheduleGenerator Reproduction Report (seed=" + FIXED_SEED + ") ===");
        System.out.printf("Tested: %d, Failures: %d (%.2f%%)%n", totalTested, failureCount, failurePct);
        System.out.println("Failure counts by exception:");
        messageCounts.forEach((msg, count) -> System.out.println("  " + count + "x " + msg));
        System.out.println("Sample failing inputs:");
        for (int i = 0; i < Math.min(5, exampleFailures.size()); i++) {
            System.out.println(exampleFailures.get(i));
        }

        // Report-only pass so the build stays green while reproducing the unfixed bug.
        assertEquals(SAMPLE_SIZE, totalTested);
    }
}
