Submission Header: Problem 1 - High-Precision Bond Pricing Engine
Candidate Name: Attipatla Pravalika
Institution & Roll Identifier: VIT-AP University | 23BCE7939
GitHub Repository Link: https://github.com/pravalika123-tech/yubi-challenge-bond-engine
Target Commit Hash: ac7a3f4272b92a0d6f96528a0d719e9af70d4033

## 1. Problem Definition
Build a deterministic bond pricing engine that converts term sheets and market inputs into reproducible cash flows, clean/dirty prices, yield, and risk metrics with explicit conventions. The solution must also support a bounded simulated demand-elasticity scenario and report measured performance without fabricated numbers.

## 2. Solution Approach with Use Case
- User provides bond JSON (`--input`) and benchmark count (`--benchmark`); CLI validates and loads inputs.
- System generates convention-aware schedules (stubs/EOM/business-day rules), then computes accrued, dirty/clean price, YTM, duration, DV01, convexity.
- System applies a +1bp yield shock, reprices, and projects simulated demand change; prints per-bond results and measured benchmark report.
- Decision trade-off & rationale: chose DECIMAL128 `BigDecimal` + deterministic solvers over floating-point speed for auditability and reproducible financial math.

## 3. User Interface Design
A CLI (`Main.java`) accepts `--input <path>` and `--benchmark <iterations>`. Output is structured text: per-bond clean/dirty price, accrued interest, YTM, modified duration, DV01, convexity, shocked clean price, simulated demand delta/units/clamp flag, then benchmark report. Default `make run` builds and runs the Docker image (`--benchmark 5`); `make bench` runs the longer local benchmark (`--benchmark 50`).

## 4. System Architecture & Technical Approach
- Domain formulation: discount cash flows by day-count year fractions; solve YTM where `PV(y)=dirty price`; compute DV01/convexity by finite differences; demand as `Ed*(dP/P)` with clamping.
- `model/`: immutable records/enums (`BondTermSheet`, `CashFlow`, `PricingResult`, `BondInput`).
- `convention/`: `DayCountCalculator` (ACT/365F, ACT/360, 30/360 US incl. end-of-February rules, ACT/ACT ISDA).
- `schedule/`: schedule generator (freq 1/2/4/12, stubs, EOM, BDC adjustments, conservation checks).
- `engine/`: DECIMAL128 math, dyadic Newton-Raphson root refinement, discounting, safeguarded Newton+bisection YTM, risk metrics.
- `elasticity/`/`benchmark/`: simulated bounded demand model; warmup+measured p50/p95/p99/throughput.

## 5. Invariants, Concurrency & Edge Conditions
Invariants (tested): price-yield monotonicity for positive cash flows; `dirtyPrice-cleanPrice==accruedInterest` within tolerance; YTM round-trip accuracy; par coupon-date behavior (zero accrued, near-par clean price under matching convention). Numeric checks compare DECIMAL128 `powDecimal`/discount factors to independent high-precision references (bounded error, never "zero error"). Concurrency test verifies multi-threaded evaluations match single-threaded snapshots (no shared mutable state). Golden reference prices (fixed literals from an independent 60-digit Python `decimal` implementation) cover a 10y 6% bond at 5% yield (~107.79 per 100), a zero-coupon closed form, mid-period accrued/clean/dirty, and a February end-of-month 30/360 bond; dedicated tests cover the 30/360 US February and day-31 rules. Edge cases: invalid dates/frequencies/amounts, settlement bounds, negative/zero base price, zero shock, demand clamp boundaries.

## 6. Empirical Benchmarks & Performance Metrics
Command: `docker run --rm yubi-bond-engine --input /app/tests/test-data/sample_bonds.json --benchmark 50` (warm-up = 50 iterations, excluded from timing). Measured: `measurementIterations=50`, `bondCount=5`, `totalEvaluations=1250`, `p50LatencyMicros=238521.502`, `p95LatencyMicros=268647.992`, `p99LatencyMicros=276293.353`, `throughputEvaluationsPerSecond=103.67`, `totalElapsedNanos=12057537347`. One latency sample = one iteration = all 5 sample bonds end to end (schedule, dirty/clean/YTM/risk, +1bp yield-shock demand projection), i.e. roughly 48 ms per bond. Environment: Windows laptop, Docker Desktop (Linux container), 12 logical processors, Java 17.0.21.1 (Temurin), single JVM, no network/IO in the timed loop. Clean Docker build including all 35 tests took about 38 s. Absolute numbers depend on hardware; reproduce with the command above.

## 7. Trade-Off Analysis & Scalability Limits
Execution is CPU-bound due to DECIMAL128 `BigDecimal` arithmetic, dyadic Newton-Raphson root refinement for fractional discounting, and nested YTM solving with repeated repricing/finite-difference risk passes. This favors determinism and auditability over raw speed. At 10x scale, I would cache schedules/discount factors, reduce repeated full repricing in solver/derivative paths, cut `BigDecimal` allocations, parallelize independent bonds, and add a calibrated binary64 fast path with DECIMAL128 verification for high-volume scenarios.

## 8. AI Assistance Audit Log
Used OpenCode (LLM coding agent) for scaffolding, implementation, and test execution. I reviewed outputs and fixed real issues: stripped UTF-8 BOMs from PowerShell writes; replaced exact-rational exponent decomposition (overflow on 34-scale ACT/365 fractions) with bounded dyadic Newton-Raphson refinement; guarded `paymentDate` vs `accrualEnd` in `CashFlowScheduleGenerator`; aligned par-bond test to `THIRTY_360_US` (did not alter ACT/365 math); set default `--benchmark` to 50 so default runs finish under 3 minutes while preserving real 2000-iteration measurements. A later review pass (Claude) found and I then fixed: missing 30/360 US end-of-February rules in `DayCountCalculator` (reproduced with failing cases before the fix, now covered by dedicated tests); a benchmark warm-up formula bug in `Main` (`min` instead of `max`); an over-long default randomized test run (now 100 seeded bonds/property by default, 500 via `-Dbond.random.count=500`); README inaccuracies; and added independent golden reference pricing tests.
Clean-clone testing also exposed a malformed `pom.xml` (missing `</executions>`) introduced by a sync commit, and a test calling `intValueExact()` on a 34-digit year fraction (28/360 x 360 is not exactly 28); I closed the tag and rounded the test before the final submission.