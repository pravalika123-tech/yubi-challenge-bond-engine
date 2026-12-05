package com.yubi.bondpricing;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.yubi.bondpricing.benchmark.BenchmarkReport;
import com.yubi.bondpricing.benchmark.BenchmarkRunner;
import com.yubi.bondpricing.elasticity.DemandElasticitySpec;
import com.yubi.bondpricing.elasticity.PriceElasticityEngine;
import com.yubi.bondpricing.engine.DeterministicBondEngine;
import com.yubi.bondpricing.model.BondInput;
import com.yubi.bondpricing.model.BondTermSheet;
import com.yubi.bondpricing.model.BusinessDayConvention;
import com.yubi.bondpricing.model.DayCountBasis;
import com.yubi.bondpricing.schedule.CashFlowScheduleGenerator;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class Main {

    private static final String DEFAULT_INPUT = "tests/test-data/sample_bonds.json";
    private static final int DEFAULT_BENCHMARK_ITERATIONS = 50;
    private static final int DEFAULT_WARMUP = 50;

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        Args parsed = Args.parse(args);
        List<BondInput> inputs = loadInputs(parsed.inputPath());

        CashFlowScheduleGenerator scheduleGenerator = new CashFlowScheduleGenerator();
        DeterministicBondEngine engine = new DeterministicBondEngine();
        PriceElasticityEngine elasticityEngine = new PriceElasticityEngine();
        BenchmarkRunner runner = new BenchmarkRunner(engine, scheduleGenerator, elasticityEngine);

        System.out.println("=== Yubi Bond Pricing Engine ===");
        System.out.println("Input: " + parsed.inputPath());
        System.out.println("Bonds loaded: " + inputs.size());
        System.out.println();

        for (BondInput input : inputs) {
            BenchmarkRunner.EvaluationResult result = runner.evaluateOne(input);
            printBondResult(result);
        }

        int warmup = Math.min(DEFAULT_WARMUP, Math.max(50, parsed.benchmarkIterations() / 10));
        BenchmarkReport report = runner.run(inputs, warmup, parsed.benchmarkIterations());
        printBenchmarkReport(report);
    }

    private static void printBondResult(BenchmarkRunner.EvaluationResult r) {
        BondTermSheet b = r.input().bond();
        System.out.println("--- " + b.id() + " ---");
        System.out.println("  face=" + b.faceValue() + " coupon=" + b.couponRate() + " freq=" + b.couponFrequencyPerYear()
                + " basis=" + b.dayCountBasis() + " bdc=" + b.businessDayConvention());
        System.out.println("  settlement=" + r.input().settlementDate() + " marketYield=" + r.input().marketYield());
        System.out.println("  cleanPrice=" + scale(r.valuation().cleanPrice()));
        System.out.println("  dirtyPrice=" + scale(r.valuation().dirtyPrice()));
        System.out.println("  accruedInterest=" + scale(r.valuation().accruedInterest()));
        System.out.println("  yieldToMaturity=" + scale(r.valuation().yieldToMaturity(), 8));
        System.out.println("  modifiedDuration=" + scale(r.valuation().modifiedDuration(), 8));
        System.out.println("  dv01=" + scale(r.valuation().dv01(), 8));
        System.out.println("  convexity=" + scale(r.valuation().convexity(), 8));
        System.out.println("  shockedCleanPrice(+1bp yield)=" + scale(r.shockedCleanPrice()));
        System.out.println("  simulatedDemand.elasticity=" + r.input().demandSpec().elasticity());
        System.out.println("  simulatedDemand.priceDeltaPct=" + scale(r.demand().priceDeltaPct(), 10));
        System.out.println("  simulatedDemand.projectedUnits=" + scale(r.demand().projectedDemandUnits(), 4));
        System.out.println("  simulatedDemand.boundaryClamped=" + r.demand().boundaryClamped());
        System.out.println();
    }

    private static void printBenchmarkReport(BenchmarkReport r) {
        System.out.println("=== Benchmark Report (measured) ===");
        System.out.println("  warmupIterations=" + r.warmupIterations());
        System.out.println("  measurementIterations=" + r.measurementIterations());
        System.out.println("  bondCount=" + r.bondCount());
        System.out.println("  totalEvaluations=" + r.totalEvaluations());
        System.out.println("  totalElapsedNanos=" + r.totalElapsedNanos());
        System.out.println("  p50LatencyMicros=" + r.p50LatencyMicros());
        System.out.println("  p95LatencyMicros=" + r.p95LatencyMicros());
        System.out.println("  p99LatencyMicros=" + r.p99LatencyMicros());
        System.out.println("  throughputEvaluationsPerSecond=" + r.throughputEvaluationsPerSecond().setScale(2, RoundingMode.HALF_UP));
        System.out.println("  javaVersion=" + r.javaVersion());
        System.out.println("  availableProcessors=" + r.availableProcessors());
        System.out.println("  baselineAssumptions=" + r.baselineAssumptions());
    }

    private static String scale(BigDecimal value) {
        return scale(value, 6);
    }

    private static String scale(BigDecimal value, int scale) {
        return value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
    }

    static List<BondInput> loadInputs(String inputPath) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());

        RawBond[] raws;
        Path path = Path.of(inputPath);
        if (Files.exists(path)) {
            raws = mapper.readValue(path.toFile(), RawBond[].class);
        } else {
            // Fallback to classpath resource for packaged runs.
            try (InputStream is = Main.class.getResourceAsStream("/sample_bonds.json")) {
                if (is == null) {
                    throw new IOException("Input file not found: " + inputPath + " (and no bundled /sample_bonds.json)");
                }
                raws = mapper.readValue(is, RawBond[].class);
            }
        }

        List<BondInput> inputs = new ArrayList<>(raws.length);
        for (RawBond raw : raws) {
            inputs.add(raw.toBondInput());
        }
        return inputs;
    }

    record Args(String inputPath, int benchmarkIterations) {
        static Args parse(String[] args) {
            String input = DEFAULT_INPUT;
            int benchmark = DEFAULT_BENCHMARK_ITERATIONS;
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--input" -> {
                        if (i + 1 >= args.length) throw new IllegalArgumentException("--input requires a path");
                        input = args[++i];
                    }
                    case "--benchmark" -> {
                        if (i + 1 >= args.length) throw new IllegalArgumentException("--benchmark requires an iteration count");
                        benchmark = Integer.parseInt(args[++i]);
                        if (benchmark <= 0) throw new IllegalArgumentException("--benchmark must be > 0");
                    }
                    case "--help", "-h" -> {
                        System.out.println("Usage: java -jar app.jar [--input <path>] [--benchmark <iterations>]");
                        System.exit(0);
                    }
                    default -> throw new IllegalArgumentException("Unknown argument: " + args[i]);
                }
            }
            return new Args(input, benchmark);
        }
    }

    /**
     * JSON-mappable raw input. Kept separate from domain records so validation stays in the domain layer.
     */
    static final class RawBond {
        public String id;
        public BigDecimal faceValue;
        public BigDecimal couponRate;
        public int couponFrequencyPerYear;
        public LocalDate issueDate;
        public LocalDate maturityDate;
        public DayCountBasis dayCountBasis;
        public BusinessDayConvention businessDayConvention;
        public Boolean endOfMonth;
        public LocalDate firstCouponDate;
        public LocalDate settlementDate;
        public BigDecimal marketYield;
        public RawDemandSpec demandSpec;

        BondInput toBondInput() {
            LocalDate anchor = firstCouponDate != null ? firstCouponDate : maturityDate;
            boolean eom = endOfMonth != null
                    ? endOfMonth
                    : (anchor != null && anchor.getDayOfMonth() == anchor.lengthOfMonth());
            BondTermSheet bond = new BondTermSheet(
                    id,
                    faceValue,
                    couponRate,
                    couponFrequencyPerYear,
                    issueDate,
                    maturityDate,
                    dayCountBasis,
                    businessDayConvention,
                    firstCouponDate,
                    eom
            );
            DemandElasticitySpec spec = new DemandElasticitySpec(
                    demandSpec.baselineDemandUnits,
                    demandSpec.elasticity,
                    demandSpec.minDemandMultiplier,
                    demandSpec.maxDemandMultiplier
            );
            return new BondInput(bond, settlementDate, marketYield, spec);
        }
    }

    static final class RawDemandSpec {
        public BigDecimal baselineDemandUnits;
        public BigDecimal elasticity;
        public BigDecimal minDemandMultiplier;
        public BigDecimal maxDemandMultiplier;
    }
}
