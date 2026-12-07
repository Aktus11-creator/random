package dev.aktus.coresmp.core.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * Money is always a {@code long} number of cents. This class is the only place that converts between
 * cents and text or doubles (doubles only exist because the Vault API uses them).
 */
public final class Money {

    /** Largest amount we ever accept from input: 10^15 cents (10 trillion units). Far below Long.MAX_VALUE. */
    public static final long MAX_INPUT = 1_000_000_000_000_000L;

    private Money() {
    }

    /**
     * Parses player or config input into cents.
     * Accepts {@code 12}, {@code 12.5}, {@code 12.50}, {@code 1,234.56}, {@code 1.5k}, {@code 2m}, {@code 1b},
     * optionally starting with {@code $}. Rejects negatives, more than 2 decimals (after the suffix is applied),
     * exponents, NaN and anything above {@link #MAX_INPUT}.
     *
     * @throws IllegalArgumentException if the text is not a valid non-negative amount
     */
    public static long parse(final String input) {
        if (input == null) {
            throw new IllegalArgumentException("empty");
        }
        String s = input.trim().toLowerCase(Locale.ROOT).replace(",", "").replace("_", "");
        if (s.startsWith("$")) {
            s = s.substring(1).trim();
        }
        if (s.isEmpty() || s.length() > 32) {
            throw new IllegalArgumentException("empty or too long");
        }
        int shift = 0;
        final char last = s.charAt(s.length() - 1);
        switch (last) {
            case 'k' -> shift = 3;
            case 'm' -> shift = 6;
            case 'b' -> shift = 9;
            default -> {
            }
        }
        if (shift > 0) {
            s = s.substring(0, s.length() - 1);
        }
        // Only plain digits with an optional single dot: no signs, exponents, spaces, "NaN", "Infinity".
        if (!s.matches("\\d+(\\.\\d+)?|\\.\\d+")) {
            throw new IllegalArgumentException("not a number");
        }
        final BigDecimal value = new BigDecimal(s).movePointRight(shift + 2);
        final BigDecimal cents;
        try {
            cents = value.setScale(0, RoundingMode.UNNECESSARY);
        } catch (final ArithmeticException e) {
            throw new IllegalArgumentException("more than 2 decimals");
        }
        if (cents.compareTo(BigDecimal.valueOf(MAX_INPUT)) > 0) {
            throw new IllegalArgumentException("too large");
        }
        return cents.longValueExact();
    }

    /** Like {@link #parse(String)} but returns -1 instead of throwing. */
    public static long tryParse(final String input) {
        try {
            return parse(input);
        } catch (final IllegalArgumentException e) {
            return -1;
        }
    }

    /** Formats cents as {@code 1,234.56} (always two decimals, comma grouping, leading '-' for negatives). */
    public static String format(final long cents) {
        if (cents == Long.MIN_VALUE) {
            // Cannot be negated; never a real balance, but keep the method total.
            return "-" + formatAbs(BigDecimal.valueOf(cents).negate());
        }
        final String body = formatAbs(BigDecimal.valueOf(Math.abs(cents)));
        return cents < 0 ? "-" + body : body;
    }

    private static String formatAbs(final BigDecimal absCents) {
        final BigDecimal[] parts = absCents.divideAndRemainder(BigDecimal.valueOf(100));
        return String.format(Locale.ROOT, "%,d.%02d", parts[0].toBigInteger(), parts[1].intValue());
    }

    /** Formats cents as a plain machine-readable decimal, e.g. {@code 1234.56}. */
    public static String plain(final long cents) {
        return BigDecimal.valueOf(cents).movePointLeft(2).setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    /** Short form for scoreboards: {@code 950}, {@code 1.2k}, {@code 3.45m}, {@code 7b}. Truncates, never rounds up. */
    public static String compact(final long cents) {
        final long abs = Math.abs(cents / 100);
        final String sign = cents < 0 ? "-" : "";
        if (abs < 1_000) {
            return sign + abs;
        }
        final String[] units = {"k", "m", "b", "t"};
        long divisor = 1_000;
        int unit = 0;
        while (unit < units.length - 1 && abs >= divisor * 1_000) {
            divisor *= 1_000;
            unit++;
        }
        final BigDecimal value = BigDecimal.valueOf(abs).divide(BigDecimal.valueOf(divisor), 2, RoundingMode.DOWN)
            .stripTrailingZeros();
        return sign + value.toPlainString() + units[unit];
    }

    /**
     * Converts a Vault double to cents, rounding half-up to the nearest cent.
     *
     * @throws IllegalArgumentException for NaN, infinities, negatives and absurd values
     */
    public static long fromDouble(final double amount) {
        if (Double.isNaN(amount) || Double.isInfinite(amount) || amount < 0) {
            throw new IllegalArgumentException("invalid amount " + amount);
        }
        // BigDecimal.valueOf uses the shortest decimal representation, so 0.1 becomes exactly 0.1.
        final BigDecimal cents = BigDecimal.valueOf(amount).movePointRight(2).setScale(0, RoundingMode.HALF_UP);
        if (cents.compareTo(BigDecimal.valueOf(MAX_INPUT)) > 0) {
            throw new IllegalArgumentException("too large " + amount);
        }
        return cents.longValueExact();
    }

    /** Converts cents to a double for the Vault API only. Exact for every value below 2^53 cents. */
    public static double toDouble(final long cents) {
        return BigDecimal.valueOf(cents).movePointLeft(2).doubleValue();
    }

    /**
     * Returns {@code basisPoints / 10000} of {@code cents}, rounded down (e.g. a 5% tax is 500 basis points).
     * Rounding down means fees and taxes never take more than the configured share.
     */
    public static long percent(final long cents, final int basisPoints) {
        if (cents < 0 || basisPoints < 0) {
            throw new IllegalArgumentException("negative");
        }
        return BigDecimal.valueOf(cents).multiply(BigDecimal.valueOf(basisPoints))
            .divide(BigDecimal.valueOf(10_000L), 0, RoundingMode.DOWN).longValueExact();
    }
}
