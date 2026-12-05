Submission Header: Problem 1 - High-Precision Bond Pricing Engine
Candidate Name: Attipatla Pravalika
Institution & Roll Identifier: VIT-AP University | 23BCE7939
GitHub Repository Link: https://github.com/pravalika123-tech/yubi-challenge-bond-engine
Target Commit Hash: 3acda8d17207d366f00ae3f0bf2645def053fbd4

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
- `convention/`: `DayCountCalculator` (ACT/365F, ACT/360, 30/360 US, ACT/ACT ISDA).
- `schedule/`: schedule generator (freq 1/2/4/12, stubs, EOM, BDC adjustments, conservation checks).
- `engine/`: DECIMAL128 math, dyadic Newton-Raphson root refinement, discounting, safeguarded Newton+bisection YTM, risk metrics.
- `elasticity/`/`benchmark/`: simulated bounded demand model; warmup+measured p50/p95/p99/throughput.

## 5. Invariants, Concurrency & Edge Conditions
Invariants (tested): price-yield monotonicity for positive cash flows; `dirtyPrice-cleanPrice==accruedInterest` within tolerance; YTM round-trip accuracy; par coupon-date behavior (zero accrued, near-par clean price under matching convention). Numeric checks compare DECIMAL128 `powDecimal`/discount factors to independent high-precision references (bounded error, never "zero error"). Concurrency test verifies multi-threaded evaluations match single-threaded snapshots (no shared mutable state). Edge cases: invalid dates/frequencies/amounts, settlement bounds, negative/zero base price, zero shock, demand clamp boundaries.

## 6. Empirical Benchmarks & Performance Metrics
Measured run (real): `p50LatencyMicros=866338.499`, `p95LatencyMicros=915309.400`, `p99LatencyMicros=976402.000`, `throughputEvaluationsPerSecond=25.79`, `totalElapsedNanos=1938721711587` (32m 19s measured phase), `warmupIterations=200`, `measurementIterations=2000`, `bondCount=5`, `totalEvaluations=50000`. Environment: Java 17.0.19 (Eclipse Adoptium), 12 processors. Baseline assumptions: end-to-end schedule + dirty/clean/YTM/risk valuation + 1bp yield-shock simulated demand projection; warmup excluded; single JVM; no network/IO in timed loop. Default `--benchmark 50` run completed in ~58.26s, within the 3-minute window.

## 7. Trade-Off Analysis & Scalability Limits
Execution is CPU-bound due to DECIMAL128 `BigDecimal` arithmetic, dyadic Newton-Raphson root refinement for fractional discounting, and nested YTM solving with repeated repricing/finite-difference risk passes. This favors determinism and auditability over raw speed. At 10x scale, I would cache schedules/discount factors, reduce repeated full repricing in solver/derivative paths, cut `BigDecimal` allocations, parallelize independent bonds, and add a calibrated binary64 fast path with DECIMAL128 verification for high-volume scenarios.

## 8. AI Assistance Audit Log
Used OpenCode (LLM coding agent) for scaffolding, implementation, and test execution. I reviewed outputs and fixed real issues: stripped UTF-8 BOMs from PowerShell writes; replaced exact-rational exponent decomposition (overflow on 34-scale ACT/365 fractions) with bounded dyadic Newton-Raphson refinement; guarded `paymentDate` vs `accrualEnd` in `CashFlowScheduleGenerator`; aligned par-bond test to `THIRTY_360_US` (did not alter ACT/365 math); set default `--benchmark` to 50 so default runs finish under 3 minutes while preserving real 2000-iteration measurements.
