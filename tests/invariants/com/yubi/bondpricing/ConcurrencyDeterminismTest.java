package com.yubi.bondpricing;

import com.yubi.bondpricing.benchmark.BenchmarkRunner;
import com.yubi.bondpricing.elasticity.DemandElasticitySpec;
import com.yubi.bondpricing.elasticity.PriceElasticityEngine;
import com.yubi.bondpricing.engine.DeterministicBondEngine;
import com.yubi.bondpricing.model.BondInput;
import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.BusinessDayConvention;
import com.yubi.bondpricing.model.DayCountBasis;
import com.yubi.bondpricing.schedule.CashFlowScheduleGenerator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ConcurrencyDeterminismTest {

    @Test
    void concurrentEvaluationMatchesSingleThreadedResults() throws Exception {
        List<BondInput> inputs = sampleInputs();
        CashFlowScheduleGenerator scheduleGenerator = new CashFlowScheduleGenerator();
        DeterministicBondEngine engine = new DeterministicBondEngine();
        PriceElasticityEngine elasticityEngine = new PriceElasticityEngine();
        BenchmarkRunner runner = new BenchmarkRunner(engine, scheduleGenerator, elasticityEngine);

        List<String> serial = new ArrayList<>();
        for (BondInput input : inputs) {
            serial.add(snapshot(runner, input));
        }

        int threads = Math.max(4, Runtime.getRuntime().availableProcessors());
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<String>> tasks = new ArrayList<>();
            // Interleave many evaluations across threads to surface race conditions.
            for (int round = 0; round < 50; round++) {
                for (BondInput input : inputs) {
                    tasks.add(() -> snapshot(runner, input));
                }
            }
            List<Future<String>> futures = pool.invokeAll(tasks);
            pool.shutdown();
            assertTrue(pool.awaitTermination(60, TimeUnit.SECONDS), "executor did not terminate");

            int i = 0;
            for (int round = 0; round < 50; round++) {
                for (int b = 0; b < inputs.size(); b++) {
                    String actual = futures.get(i++).get();
                    assertEquals(serial.get(b), actual,
                            "Concurrent result diverged from single-threaded result at round=" + round + " bondIndex=" + b);
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static String snapshot(BenchmarkRunner runner, BondInput input) {
        BenchmarkRunner.EvaluationResult r = runner.evaluateOne(input);
        // String snapshot avoids floating formatting ambiguity and compares exact BigDecimal values.
        return input.bond().id()
                + "|clean=" + r.valuation().cleanPrice()
                + "|dirty=" + r.valuation().dirtyPrice()
                + "|accrued=" + r.valuation().accruedInterest()
                + "|ytm=" + r.valuation().yieldToMaturity()
                + "|modDur=" + r.valuation().modifiedDuration()
                + "|dv01=" + r.valuation().dv01()
                + "|convexity=" + r.valuation().convexity()
                + "|shockClean=" + r.shockedCleanPrice()
                + "|demandPct=" + r.demand().priceDeltaPct()
                + "|demandUnits=" + r.demand().projectedDemandUnits()
                + "|clamped=" + r.demand().boundaryClamped();
    }

    private static List<BondInput> sampleInputs() {
        List<BondInput> list = new ArrayList<>();
        list.add(new BondInput(
                new BondTermSheet("C1", new BigDecimal("1000"), new BigDecimal("0.05"), 2,
                        LocalDate.of(2024, 1, 1), LocalDate.of(2029, 1, 1),
                        DayCountBasis.ACT_365_FIXED, BusinessDayConvention.UNADJUSTED, (LocalDate) null),
                LocalDate.of(2024, 6, 1), new BigDecimal("0.052"),
                new DemandElasticitySpec(new BigDecimal("10000"), new BigDecimal("-0.45"), new BigDecimal("0"), new BigDecimal("5"))));
        list.add(new BondInput(
                new BondTermSheet("C2", new BigDecimal("100"), new BigDecimal("0.0375"), 2,
                        LocalDate.of(2022, 7, 1), LocalDate.of(2032, 7, 1),
                        DayCountBasis.ACT_ACT_ISDA, BusinessDayConvention.PRECEDING, (LocalDate) null),
                LocalDate.of(2024, 7, 1), new BigDecimal("0.039"),
                new DemandElasticitySpec(new BigDecimal("25000"), new BigDecimal("-0.50"), new BigDecimal("0"), new BigDecimal("5"))));
        list.add(new BondInput(
                new BondTermSheet("C3", new BigDecimal("1000"), new BigDecimal("0.06"), 2,
                        LocalDate.of(2024, 1, 15), LocalDate.of(2027, 1, 15),
                        DayCountBasis.THIRTY_360_US, BusinessDayConvention.MODIFIED_FOLLOWING, LocalDate.of(2024, 4, 15)),
                LocalDate.of(2024, 2, 15), new BigDecimal("0.058"),
                new DemandElasticitySpec(new BigDecimal("3000"), new BigDecimal("-0.80"), new BigDecimal("0"), new BigDecimal("6"))));
        return list;
    }
}
