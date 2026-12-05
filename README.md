# High-Precision Bond Pricing Engine

Deterministic Java 17 bond pricing engine for Yubi (Problem 1). It prices fixed-coupon bonds with explicit day-count/convention handling, solves yield/risk metrics using bounded `BigDecimal` (`MathContext.DECIMAL128`) math, and runs a simulated constant-elasticity demand projection.

## Architecture

- `model/` ? immutable domain records/enums: `DayCountBasis`, `BusinessDayConvention`, `BondTermSheet`, `CashFlow`, `PricingResult`, `BondInput` (input DTO for CLI/benchmark wiring).
- `convention/` ? `DayCountCalculator` (`ACT_365_FIXED`, `ACT_360`, `THIRTY_360_US`, `ACT_ACT_ISDA`) using `BigDecimal`.
- `schedule/` ? `CashFlowScheduleGenerator` builds coupon/principal schedules (freq 1/2/4/12), optional `firstCouponDate` stubs, end-of-month alignment, business-day adjustments, and schedule conservation/ordering validation.
- `engine/` ? `HighPrecisionMath` (bounded DECIMAL128 pow/discount-factor), `DeterministicBondEngine` (accrued, dirty/clean price, safeguarded Newton+bisection YTM, modified duration, DV01, convexity), `BondValuation`.
- `elasticity/` ? `DemandElasticitySpec`, `PriceElasticityEngine`, `SimulatedDemandResult` (simulated constant-elasticity scenario model).
- `benchmark/` ? `BenchmarkRunner`/`BenchmarkReport` with warm-up + measured latency/throughput (real timings only).
- `Main.java` ? CLI entrypoint (`--input`, `--benchmark`) that prices sample bonds and prints a measured benchmark report.

## Core Invariants

- Price-yield monotonicity for positive-cash-flow bonds (higher yield => lower dirty price).
- Identity: `dirtyPrice - cleanPrice == accruedInterest` (within tolerance).
- YTM round-trip: `solveYieldFromDirtyPrice(dirtyPriceFromYield(y)) ~= y`.
- Par-bond coupon-date behavior: zero accrued; clean price near face when coupon equals yield under matching coupon convention.
- Bounded numeric checks for `powDecimal`/`discountFactor` against independent high-precision references (no "zero numerical error" claim).
- Concurrency determinism: multi-threaded evaluations match single-threaded results.

## Repository Structure

```text
yubi-challenge-bond-engine/
??? README.md
??? SUBMISSION.md
??? Dockerfile
??? Makefile
??? pom.xml
??? .gitignore
??? src/main/java/com/yubi/bondpricing/
?   ??? model/ convention/ schedule/ engine/ elasticity/ benchmark/ Main.java
??? tests/
    ??? unit/
    ??? integration/
    ??? invariants/
    ??? performance/
    ??? test-data/
```

## Run (single command, < 3 minutes)

```bash
make run
```

This builds/runs the shaded JAR end-to-end on sample data (`--benchmark 50`). Measured on this environment: **~58.26s** for the default JAR run (`--benchmark 50`, Java 17.0.19, 12 processors).

## Tests

```bash
mvn test
```

Expected: **21/21 tests passing** (unit + invariants).

## Docker (once Docker Desktop daemon is running)

```bash
docker build -t yubi-bond-pricing-engine .
docker run --rm yubi-bond-pricing-engine
# or
make docker-build
make docker-run
```

The image runs tests during build and defaults to `--input /app/tests/test-data/sample_bonds.json --benchmark 50`.

## Demand Model Note

Demand elasticity output is a **simulated constant-elasticity model** (`Ed = %?Qd / %?P`) used for scenario projection. It is **not observed market order flow** and not empirical investor-behavior data. Boundary multipliers clamp extreme shocks to avoid negative/runaway simulated demand.
