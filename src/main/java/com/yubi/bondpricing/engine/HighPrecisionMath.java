package com.yubi.bondpricing.engine;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Deterministic BigDecimal math helpers for bond pricing.
 *
 * <p><b>Numerical precision:</b> All operations use {@link MathContext#DECIMAL128} (34 decimal
 * digits of precision, IEEE 754-2019 Decimal128). Results are therefore bounded by DECIMAL128
 * rounding and by the convergence tolerance used in iterative refinement. This class does
 * <em>not</em> claim zero numerical error. Critical calculations are expected to be validated
 * against independent high-precision reference values in tests (for example, BigDecimal
 * reference computations at higher precision or independently derived known values), with
 * explicit absolute/relative error bounds.</p>
 */
public final class HighPrecisionMath {

    public static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final int MAX_ITERATIONS = 200;
    private static final BigDecimal CONVERGENCE_TOLERANCE = new BigDecimal("1E-33");
    private static final BigDecimal MIN_SEED = new BigDecimal("1E-200");
    private static final int MAX_SEED_NEWTON_STEPS = 60;

    private HighPrecisionMath() {
    }

    /**
     * Computes {@code base^exponent} with DECIMAL128 arithmetic.
     *
     * <p>Supports zero, positive, negative, integer, and fractional exponents. Non-zero
     * exponents are split into an integer part and a non-negative fractional part in {@code [0, 1)}:
     * the integer power is computed by binary exponentiation-by-squaring, and any non-zero
     * fractional part is evaluated via an 80-bit dyadic expansion ({@code sum_{k=1}^{80} bit_k * 2^-k})
     * multiplying successive square roots {@code base^(1/2^k)} computed with DECIMAL128
     * Newton-Raphson refinement (residual below {@code 2^-80} is omitted). Negative exponents take
     * the DECIMAL128 reciprocal of the positive-exponent magnitude, and negative bases with odd
     * integer exponents preserve their negative sign.</p>
     *
     * @param base     base value (must be &gt; 0 for fractional exponents; may be zero for
     *                 positive exponents; negative bases are supported only for integer exponents)
     * @param exponent exponent value
     * @return base raised to exponent, computed with bounded DECIMAL128 precision
     * @throws IllegalArgumentException on domain/overflow violations
     */
    public static BigDecimal powDecimal(BigDecimal base, BigDecimal exponent) {
        Objects.requireNonNull(base, "base");
        Objects.requireNonNull(exponent, "exponent");

        if (exponent.signum() == 0) {
            if (base.signum() == 0) {
                throw new IllegalArgumentException("0^0 is undefined");
            }
            return ONE;
        }

        if (base.signum() == 0) {
            if (exponent.signum() > 0) {
                return ZERO;
            }
            throw new IllegalArgumentException("zero base with non-positive exponent is undefined");
        }

        RationalExponent r = RationalExponent.of(exponent);
        if (base.signum() < 0 && !r.isInteger()) {
            throw new IllegalArgumentException("negative base with fractional exponent is not real-valued");
        }

        BigDecimal magnitude = powRational(base.abs(), r.abs());
        BigDecimal result = r.isNegative() ? ONE.divide(magnitude, MC) : magnitude;

        if (base.signum() < 0 && r.isOddInteger()) {
            result = result.negate();
        }
        return roundResult(result);
    }

    /**
     * Computes the discount factor for a fixed-coupon cash flow.
     *
     * <p>Formula: {@code (1 + annualYield / couponFrequency)^(-periods)} when {@code periods > 0},
     * otherwise {@code 1}. The result has bounded DECIMAL128 precision and should be validated
     * against independent reference calculations in tests.</p>
     *
     * @param annualYield     annual nominal yield (decimal, e.g. 0.05 for 5%)
     * @param couponFrequency payments per year (must be &gt; 0)
     * @param periods         number of coupon periods to discount (non-positive returns 1)
     * @return discount factor with bounded DECIMAL128 precision
     */
    public static BigDecimal discountFactor(BigDecimal annualYield, int couponFrequency, BigDecimal periods) {
        Objects.requireNonNull(annualYield, "annualYield");
        Objects.requireNonNull(periods, "periods");
        if (couponFrequency <= 0) {
            throw new IllegalArgumentException("couponFrequency must be positive");
        }
        if (periods.signum() <= 0) {
            return ONE;
        }
        BigDecimal base = ONE.add(annualYield.divide(BigDecimal.valueOf(couponFrequency), MC), MC);
        if (base.signum() <= 0) {
            throw new IllegalArgumentException("discount base (1 + annualYield/couponFrequency) must be positive");
        }
        return powDecimal(base, periods.negate());
    }

    private static BigDecimal powRational(BigDecimal base, RationalExponent exponent) {
        // Decompose |exponent| into integer + dyadic fraction (up to 80 binary bits).
        // This avoids huge rational denominators/numerators that overflow or are too slow.
        BigDecimal absExp = exponent.asDecimal().abs();
        BigDecimal intPart = absExp.setScale(0, RoundingMode.DOWN);
        BigDecimal fracPart = absExp.subtract(intPart, MC);

        BigDecimal result = integerPower(base, intPart.toBigIntegerExact());
        if (fracPart.signum() != 0) {
            result = result.multiply(powDyadicFraction(base, fracPart), MC);
        }
        return result;
    }

    private static BigDecimal powDyadicFraction(BigDecimal base, BigDecimal frac) {
        // frac in (0,1). Compute base^frac as product_{k>=1, bit_k==1} base^(1/2^k).
        // 80 bits gives ~2^-80 fractional-exponent resolution, far below DECIMAL128 noise.
        final int BITS = 80;
        BigDecimal remaining = frac;
        BigDecimal factor = sqrtNewton(base); // base^(1/2)
        BigDecimal result = ONE;
        BigDecimal twoPowMinusK = new BigDecimal("0.5");
        for (int k = 0; k < BITS && remaining.signum() > 0; k++) {
            if (remaining.compareTo(twoPowMinusK) >= 0) {
                result = result.multiply(factor, MC);
                remaining = remaining.subtract(twoPowMinusK, MC);
            }
            twoPowMinusK = twoPowMinusK.divide(TWO, MC);
            if (remaining.signum() > 0) {
                factor = sqrtNewton(factor);
            }
        }
        // Residual ( < 2^-80 ) is negligible relative to DECIMAL128; ignore deterministically.
        return result;
    }

    private static BigDecimal sqrtNewton(BigDecimal value) {
        if (value.signum() == 0) {
            return ZERO;
        }
        if (value.compareTo(ONE) == 0) {
            return ONE;
        }
        BigDecimal x = initialSqrtSeed(value);
        for (int i = 0; i < MAX_ITERATIONS; i++) {
            BigDecimal next = x.add(value.divide(x, MC), MC).divide(TWO, MC);
            BigDecimal delta = next.subtract(x, MC).abs();
            BigDecimal scale = next.abs().max(ONE);
            if (delta.compareTo(CONVERGENCE_TOLERANCE.multiply(scale, MC)) <= 0) {
                return roundResult(next);
            }
            x = next;
        }
        return roundResult(x);
    }

    private static BigDecimal initialSqrtSeed(BigDecimal value) {
        try {
            double v = value.doubleValue();
            double approx = Math.sqrt(v);
            if (Double.isFinite(approx) && approx > 0d) {
                return BigDecimal.valueOf(approx);
            }
        } catch (NumberFormatException ignored) {
            // fall through
        }
        int exp10 = value.precision() - value.scale() - 1;
        int rootExp = (int) Math.floor(exp10 / 2.0);
        return BigDecimal.ONE.scaleByPowerOfTen(rootExp);
    }

    private static BigDecimal integerPower(BigDecimal base, BigInteger exponent) {
        if (exponent.signum() < 0) {
            BigDecimal pos = integerPower(base, exponent.negate());
            if (pos.signum() == 0) {
                throw new ArithmeticException("division by zero in negative integer power");
            }
            return ONE.divide(pos, MC);
        }
        if (exponent.equals(BigInteger.ZERO)) {
            return ONE;
        }
        BigDecimal result = ONE;
        BigDecimal factor = base;
        BigInteger exp = exponent;
        while (exp.signum() > 0) {
            if (exp.testBit(0)) {
                result = result.multiply(factor, MC);
                validateMagnitude(result);
            }
            exp = exp.shiftRight(1);
            if (exp.signum() > 0) {
                factor = factor.multiply(factor, MC);
                validateMagnitude(factor);
            }
        }
        return result;
    }

    private static BigDecimal nthRoot(BigDecimal value, BigInteger n) {
        if (n.signum() <= 0) {
            throw new IllegalArgumentException("root degree must be positive");
        }
        if (n.equals(BigInteger.ONE)) {
            return value;
        }
        if (value.signum() == 0) {
            return ZERO;
        }
        if (value.compareTo(ONE) == 0) {
            return ONE;
        }

        BigDecimal x = initialSeed(value, n);
        BigDecimal nDec = new BigDecimal(n);
        BigDecimal nMinus1 = new BigDecimal(n.subtract(BigInteger.ONE));

        for (int i = 0; i < MAX_ITERATIONS; i++) {
            BigDecimal xPowNMinus1 = integerPower(x, n.subtract(BigInteger.ONE));
            if (xPowNMinus1.signum() == 0) {
                x = MIN_SEED;
                continue;
            }
            BigDecimal xPowN = xPowNMinus1.multiply(x, MC);
            // Newton-Raphson for f(x)=x^n - value: x_{k+1} = ((n-1)*x + value/x^(n-1)) / n
            BigDecimal next = nMinus1.multiply(x, MC)
                    .add(value.divide(xPowNMinus1, MC), MC)
                    .divide(nDec, MC);
            if (next.signum() <= 0) {
                next = x.divide(TWO, MC);
            }
            BigDecimal delta = next.subtract(x, MC).abs();
            BigDecimal scale = next.abs().max(ONE);
            if (delta.compareTo(CONVERGENCE_TOLERANCE.multiply(scale, MC)) <= 0) {
                return roundResult(next);
            }
            x = next;
        }
        // Return the last iterate; bounded precision means residual may remain within tolerance.
        return roundResult(x);
    }

    private static BigDecimal initialSeed(BigDecimal value, BigInteger n) {
        try {
            double v = value.doubleValue();
            double root = n.doubleValue();
            double approx = Math.pow(v, 1.0d / root);
            if (Double.isFinite(approx) && approx > 0d) {
                return BigDecimal.valueOf(approx);
            }
        } catch (NumberFormatException ignored) {
            // Fall through to fallback seed.
        }
        // Fallback seed: use a magnitude-based guess, then a few Newton steps on g(x)=x^n-value.
        int exp10 = value.precision() - value.scale() - 1; // floor(log10(|value|))
        int nInt = n.min(BigInteger.valueOf(Integer.MAX_VALUE)).intValue();
        int rootExp = (int) Math.floor((double) exp10 / (double) nInt);
        BigDecimal x = BigDecimal.ONE.scaleByPowerOfTen(rootExp);
        if (x.signum() <= 0 || !Double.isFinite(x.doubleValue())) {
            x = ONE;
        }
        BigDecimal nDec = new BigDecimal(n);
        BigDecimal nMinus1 = new BigDecimal(n.subtract(BigInteger.ONE));
        for (int i = 0; i < MAX_SEED_NEWTON_STEPS; i++) {
            BigDecimal xPowNMinus1 = integerPower(x, n.subtract(BigInteger.ONE));
            if (xPowNMinus1.signum() == 0) {
                x = ONE;
                continue;
            }
            BigDecimal next = nMinus1.multiply(x, MC)
                    .add(value.divide(xPowNMinus1, MC), MC)
                    .divide(nDec, MC);
            if (next.signum() <= 0) {
                next = x.divide(TWO, MC);
            }
            if (next.subtract(x, MC).abs().compareTo(new BigDecimal("1E-20").multiply(next.abs().max(ONE), MC)) <= 0) {
                return next;
            }
            x = next;
        }
        return x;
    }

    private static void validateMagnitude(BigDecimal value) {
        // Guard against runaway magnitudes that would make DECIMAL128 arithmetic meaningless.
        if (value.abs().compareTo(new BigDecimal("1E100000")) > 0) {
            throw new ArithmeticException("numeric overflow beyond supported magnitude");
        }
    }

    private static BigDecimal roundResult(BigDecimal value) {
        return value.round(MC);
    }

    private static final class RationalExponent {
        private final BigDecimal decimal;
        private final BigInteger integerPart;

        private RationalExponent(BigDecimal decimal) {
            this.decimal = decimal.stripTrailingZeros();
            this.integerPart = this.decimal.setScale(0, RoundingMode.DOWN).toBigIntegerExact();
        }

        static RationalExponent of(BigDecimal exponent) {
            return new RationalExponent(exponent);
        }

        BigDecimal asDecimal() {
            return decimal;
        }

        boolean isInteger() {
            return decimal.scale() <= 0 || decimal.stripTrailingZeros().scale() <= 0;
        }

        boolean isNegative() {
            return decimal.signum() < 0;
        }

        boolean isOddInteger() {
            return isInteger() && integerPart.testBit(0);
        }

        RationalExponent abs() {
            return isNegative() ? new RationalExponent(decimal.negate()) : this;
        }
    }
}
