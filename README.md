# High-Precision Bond Pricing Engine

Deterministic Java 17 bond pricing engine for Yubi (Problem 1). It prices fixed-coupon bonds with explicit day-count and business-day conventions, solves yield and risk metrics using bounded `BigDecimal` (`MathContext.DECIMAL128`) math, and runs a simulated constant-elasticity demand projection.

## Architecture

- `model/` - immutable domain records/enums: `DayCountBasis`, `BusinessDayConvention`, `HolidayCalendar`, `BondTermSheet`, `CashFlow`, `PricingResult`, `BondInput` (input DTO for CLI/benchmark wiring).
- `convention/` - `DayCountCalculator` (`ACT_365_FIXED`, `ACT_360`, `THIRTY_360_US`, `ACT_ACT_ISDA`) using `BigDecimal`. `THIRTY_360_US` implements the full US/NASD rules, including the end-of-February adjustments.
- `schedule/` - `CashFlowScheduleGenerator` builds coupon/principal schedules (freq 1/2/4/12), optional `firstCouponDate` stubs, end-of-month alignment, business-day adjustments with pluggable `HolidayCalendar` support, and schedule conservation/ordering validation.
- `engine/` - `HighPrecisionMath` (bounded DECIMAL128 pow/discount-factor), `DeterministicBondEngine` (accrued, dirty/clean price, safeguarded Newton+bisection YTM, modified duration, DV01, convexity), `BondValuation`.
- `elasticity/` - `DemandElasticitySpec`, `PriceElasticityEngine`, `SimulatedDemandResult` (simulated constant-elasticity scenario model).
- `benchmark/` - `BenchmarkRunner`/`BenchmarkReport` with warm-up + measured latency/throughput (real timings only).
- `Main.java` - CLI entrypoint (`--input`, `--benchmark`) that prices sample bonds and prints a measured benchmark report.

## Pricing Conventions (deliberate design choices)

- **Discounting:** each cash flow is discounted with `DF = (1 + y/f)^-(t * f)`, where `t` is the *day-count year fraction from settlement to the payment date* under the bond's own day-count basis, and `f` is the coupon frequency. This keeps discounting consistent with the instrument's convention and handles stub periods naturally. It differs slightly from the "street" `(n-1+w)` whole-period convention for off-coupon settlement dates; on coupon dates the two coincide.
- **Accrued interest:** the active period's coupon is accrued linearly by day-count fraction (`coupon * accruedFraction / periodFraction`); zero on coupon dates.
- **Risk metrics:** DV01, modified duration and convexity use central finite differences with a 1bp bump. DV01 is reported as a positive price change per +1bp.
- **Payment dates** never fall before accrual end; colliding adjusted payment dates are merged.

## Core Invariants

- Price-yield monotonicity for positive-cash-flow bonds (higher yield => lower dirty price).
- Identity: `dirtyPrice - cleanPrice == accruedInterest` (within tolerance).
- YTM round-trip: `solveYieldFromDirtyPrice(dirtyPriceFromYield(y)) ~= y`.
- Par-bond coupon-date behavior: zero accrued; clean price near face when coupon equals yield under matching coupon convention.
- Bounded numeric checks for `powDecimal`/`discountFactor` against independent high-precision references (no "zero numerical error" claim).
- Concurrency determinism: multi-threaded evaluations match single-threaded results.
- Golden reference prices (`GoldenReferencePricingTest`): fixed literals produced by an independent Python `decimal` implementation (10y 6% bond at 5% yield ~ 107.79 per 100, zero-coupon closed form, mid-period accrued/clean/dirty, and a February end-of-month 30/360 bond).

## Repository Structure

```text
yubi-challenge-bond-engine/
|-- README.md
|-- SUBMISSION.md
|-- Dockerfile
|-- Makefile
|-- pom.xml
|-- .gitignore
|-- src/main/java/com/yubi/bondpricing/
|   |-- model/ convention/ schedule/ engine/ elasticity/ benchmark/ Main.java
|-- src/main/resources/sample_bonds.json
`-- tests/
    |-- unit/         day-count, schedule, elasticity, schedule-generator tests
    |-- invariants/   invariant, randomized, concurrency and golden-reference tests
    `-- test-data/    sample_bonds.json
```

## Run (single command, < 3 minutes)

```bash
make run
```

This builds the Docker image (`yubi-bond-engine`, running all tests during build) and runs the engine end-to-end on sample data (`--benchmark 5`).

For the longer local benchmark (`--benchmark 50` by default):

```bash
make bench
```

Benchmark latency metrics are reported per measured iteration (one iteration = all 5 sample bonds evaluated end to end), not per single bond evaluation. Warm-up is `max(50, iterations / 10)` iterations and is excluded from measurements.

## Tests

```bash
mvn test
```

Expected: **38/38 tests passing** (7 test classes: unit + invariants + golden reference).

The randomized invariant suite uses a fixed seed and **100 random bonds per property by default** (keeps the Docker build fast). For the full sweep:

```bash
mvn test -Dbond.random.count=500
```

## Docker

```bash
docker build -t yubi-bond-engine .
docker run --rm yubi-bond-engine
# or
make docker-build
make docker-run
```

The image runs tests during build and defaults to `--input /app/tests/test-data/sample_bonds.json --benchmark 5`.

## Demand Model Note

Demand elasticity output is a **simulated constant-elasticity model** (`Ed = %dQd / %dP`) used for scenario projection. It is **not observed market order flow** and not empirical investor-behavior data. Boundary multipliers clamp extreme shocks to avoid negative/runaway simulated demand.
