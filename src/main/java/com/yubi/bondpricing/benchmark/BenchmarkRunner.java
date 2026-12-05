package com.yubi.bondpricing.benchmark;

import com.yubi.bondpricing.elasticity.PriceElasticityEngine;
import com.yubi.bondpricing.elasticity.SimulatedDemandResult;
import com.yubi.bondpricing.engine.BondValuation;
import com.yubi.bondpricing.engine.DeterministicBondEngine;
import com.yubi.bondpricing.model.BondInput;
import com.yubi.bondpricing.model.CashFlow;
import com.yubi.bondpricing.schedule.CashFlowScheduleGenerator;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Runs an isolated end-to-end benchmark over a fixed set of bond inputs.
 *
 * <p>Warm-up iterations are executed before measurement to absorb JIT/class-loading noise.
 * Measurement iterations record per-iteration latency (nanoseconds) for the full pricing + risk +
 * simulated elasticity evaluation over the loaded bond set. Reported percentiles/throughput are
 * computed from actual measured timings only.</p>
 */
public final class BenchmarkRunner {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal NANOS_PER_MICRO = new BigDecimal("1000");
    private static final BigDecimal NANOS_PER_SECOND = new BigDecimal("1000000000");
    private static final BigDecimal ONE_BP = new BigDecimal("0.0001");

    private final DeterministicBondEngine engine;
    private final CashFlowScheduleGenerator scheduleGenerator;
    private final PriceElasticityEngine elasticityEngine;

    public BenchmarkRunner(DeterministicBondEngine engine,
                           CashFlowScheduleGenerator scheduleGenerator,
                           PriceElasticityEngine elasticityEngine) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.scheduleGenerator = Objects.requireNonNull(scheduleGenerator, "scheduleGenerator");
        this.elasticityEngine = Objects.requireNonNull(elasticityEngine, "elasticityEngine");
    }

    public BenchmarkReport run(List<BondInput> inputs, int warmupIterations, int measurementIterations) {
        Objects.requireNonNull(inputs, "inputs");
        if (inputs.isEmpty()) {
            throw new IllegalArgumentException("inputs must not be empty");
        }
        if (warmupIterations < 0) {
            throw new IllegalArgumentException("warmupIterations must be >= 0");
        }
        if (measurementIterations <= 0) {
            throw new IllegalArgumentException("measurementIterations must be > 0");
        }

        // Warm-up: exercise the same code path but do not record timings.
        for (int i = 0; i < warmupIterations; i++) {
            blackhole(evaluateAll(inputs));
        }

        // Measurement: batch evaluations per sample so each sample has measurable latency.
        final int evalsPerSample = Math.max(1, 25 / Math.max(1, inputs.size()));
        long[] samplesNanos = new long[measurementIterations];
        long totalElapsed = 0L;
        for (int i = 0; i < measurementIterations; i++) {
            long start = System.nanoTime();
            BigDecimal sink = BigDecimal.ZERO;
            for (int j = 0; j < evalsPerSample; j++) {
                sink = sink.add(evaluateAll(inputs), MC);
            }
            long elapsed = System.nanoTime() - start;
            samplesNanos[i] = elapsed;
            totalElapsed += elapsed;
            if (sink.signum() == Integer.MIN_VALUE) {
                System.out.println("unreachable");
            }
        }

        Arrays.sort(samplesNanos);
        int totalEvaluations = measurementIterations * evalsPerSample * inputs.size();

        BigDecimal p50 = percentileMicros(samplesNanos, 50);
        BigDecimal p95 = percentileMicros(samplesNanos, 95);
        BigDecimal p99 = percentileMicros(samplesNanos, 99);
        BigDecimal throughput = BigDecimal.valueOf(totalEvaluations)
                .multiply(NANOS_PER_SECOND, MC)
                .divide(BigDecimal.valueOf(totalElapsed), MC);

        String javaVersion = System.getProperty("java.version", "unknown") + " (" + System.getProperty("java.vendor", "unknown") + ")";
        int cpus = Runtime.getRuntime().availableProcessors();
        String assumptions = "Per-iteration latency measures end-to-end evaluateAll() over " + inputs.size()
                + " bond(s): schedule generation + dirty/clean/YTM/risk valuation + 1bp yield-shock demand projection. "
                + "Warm-up is excluded from measured latencies/throughput. Single JVM process; no network/IO in timed loop.";

        return new BenchmarkReport(
                warmupIterations,
                measurementIterations,
                inputs.size(),
                totalEvaluations,
                totalElapsed,
                p50,
                p95,
                p99,
                throughput,
                javaVersion,
                cpus,
                assumptions
        );
    }

    /**
     * Evaluates all inputs end-to-end and returns a checksum-like sink value to keep work observable.
     */
    public BigDecimal evaluateAll(List<BondInput> inputs) {
        BigDecimal sink = BigDecimal.ZERO;
        for (BondInput input : inputs) {
            EvaluationResult r = evaluateOne(input);
            sink = sink.add(r.valuation().dirtyPrice(), MC).add(r.demand().projectedDemandUnits(), MC);
        }
        return sink;
    }

    public EvaluationResult evaluateOne(BondInput input) {
        List<CashFlow> schedule = scheduleGenerator.generate(input.bond());
        BondValuation valuation = engine.evaluateAtYield(input.bond(), schedule, input.settlementDate(), input.marketYield());

        // Simulated demand projection: apply a +1bp yield shock, reprice, map relative clean-price change to demand.
        BigDecimal shockedYield = input.marketYield().add(ONE_BP, MC);
        BigDecimal shockedClean = engine.cleanPriceFromYield(input.bond(), schedule, input.settlementDate(), shockedYield);
        BigDecimal baseClean = valuation.cleanPrice();
        if (baseClean.signum() == 0) {
            baseClean = valuation.dirtyPrice();
        }
        if (baseClean.signum() == 0) {
            baseClean = BigDecimal.ONE;
        }
        SimulatedDemandResult demand = elasticityEngine.evaluateFromPrices(baseClean, shockedClean, input.demandSpec());
        return new EvaluationResult(input, schedule, valuation, shockedClean, demand);
    }

    private static BigDecimal percentileMicros(long[] sortedNanos, int percentile) {
        if (sortedNanos.length == 0) {
            return BigDecimal.ZERO;
        }
        int rank = (int) Math.ceil((percentile / 100.0d) * sortedNanos.length) - 1;
        rank = Math.max(0, Math.min(rank, sortedNanos.length - 1));
        return BigDecimal.valueOf(sortedNanos[rank]).divide(NANOS_PER_MICRO, 3, RoundingMode.HALF_UP);
    }

    private static void blackhole(BigDecimal value) {
        // trivial sink; value is observed by the caller loop
        if (value == null) {
            throw new IllegalStateException("unexpected null");
        }
    }

    public record EvaluationResult(
            BondInput input,
            List<CashFlow> schedule,
            BondValuation valuation,
            BigDecimal shockedCleanPrice,
            SimulatedDemandResult demand
    ) { }
}
