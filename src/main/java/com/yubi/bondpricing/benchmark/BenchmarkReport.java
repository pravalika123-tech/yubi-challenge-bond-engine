package com.yubi.bondpricing.benchmark;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Measured benchmark report. All latency/throughput values are computed from actual execution
 * timings in the current run; no values are fabricated or hardcoded.
 */
public record BenchmarkReport(
        int warmupIterations,
        int measurementIterations,
        int bondCount,
        int totalEvaluations,
        long totalElapsedNanos,
        BigDecimal p50LatencyMicros,
        BigDecimal p95LatencyMicros,
        BigDecimal p99LatencyMicros,
        BigDecimal throughputEvaluationsPerSecond,
        String javaVersion,
        int availableProcessors,
        String baselineAssumptions
) {
    public BenchmarkReport {
        if (warmupIterations < 0) throw new IllegalArgumentException("warmupIterations must be >= 0");
        if (measurementIterations <= 0) throw new IllegalArgumentException("measurementIterations must be > 0");
        if (bondCount <= 0) throw new IllegalArgumentException("bondCount must be > 0");
        if (totalEvaluations <= 0) throw new IllegalArgumentException("totalEvaluations must be > 0");
        if (totalElapsedNanos <= 0) throw new IllegalArgumentException("totalElapsedNanos must be > 0");
        Objects.requireNonNull(p50LatencyMicros, "p50LatencyMicros");
        Objects.requireNonNull(p95LatencyMicros, "p95LatencyMicros");
        Objects.requireNonNull(p99LatencyMicros, "p99LatencyMicros");
        Objects.requireNonNull(throughputEvaluationsPerSecond, "throughputEvaluationsPerSecond");
        Objects.requireNonNull(javaVersion, "javaVersion");
        if (availableProcessors <= 0) throw new IllegalArgumentException("availableProcessors must be > 0");
        Objects.requireNonNull(baselineAssumptions, "baselineAssumptions");
    }
}
