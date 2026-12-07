package dev.aktus.coresmp.core.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MoneyTest {

    @ParameterizedTest
    @CsvSource({
        "0, 0",
        "1, 100",
        "12.5, 1250",
        "12.50, 1250",
        "0.01, 1",
        ".5, 50",
        "'1,234.56', 123456",
        "$7, 700",
        "1k, 100000",
        "1.5k, 150000",
        "2.25M, 225000000",
        "1b, 100000000000",
        "0.001k, 100",
        "' 3.10 ', 310",
    })
    void parsesValidAmounts(final String input, final long expectedCents) {
        assertEquals(expectedCents, Money.parse(input));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "-1", "+1", "1.234", "0.000001k", "1e5", "NaN", "Infinity", "abc", "1..2",
        "1.", "1 000", "k", "10000000000000.01", "99999999999999999999"})
    void rejectsInvalidAmounts(final String input) {
        assertThrows(IllegalArgumentException.class, () -> Money.parse(input));
        assertEquals(-1, Money.tryParse(input));
    }

    @Test
    void parseRejectsNull() {
        assertThrows(IllegalArgumentException.class, () -> Money.parse(null));
    }

    @Test
    void maxInputIsAccepted() {
        assertEquals(Money.MAX_INPUT, Money.parse("10000000000000"));
    }

    @ParameterizedTest
    @CsvSource({
        "0, 0.00",
        "1, 0.01",
        "99, 0.99",
        "100, 1.00",
        "123456789, '1,234,567.89'",
        "-150, -1.50",
    })
    void formats(final long cents, final String expected) {
        assertEquals(expected, Money.format(cents));
    }

    @Test
    void formatHandlesExtremes() {
        assertEquals("92,233,720,368,547,758.07", Money.format(Long.MAX_VALUE));
        assertEquals("-92,233,720,368,547,758.08", Money.format(Long.MIN_VALUE));
    }

    @Test
    void plainAndCompact() {
        assertEquals("1234.56", Money.plain(123456));
        assertEquals("0.05", Money.plain(5));
        assertEquals("950", Money.compact(95_000));
        assertEquals("1.2k", Money.compact(120_000));
        assertEquals("1.99k", Money.compact(199_999)); // truncates, never rounds up
        assertEquals("3.45m", Money.compact(345_000_000));
        assertEquals("-2b", Money.compact(-200_000_000_000L));
    }

    @Test
    void doubleConversionRoundsToNearestCent() {
        assertEquals(10, Money.fromDouble(0.1));
        assertEquals(30, Money.fromDouble(0.1 + 0.2)); // 0.30000000000000004
        assertEquals(1, Money.fromDouble(0.005));
        assertEquals(0, Money.fromDouble(0.004));
        assertEquals(123456, Money.fromDouble(1234.56));
        assertEquals(1234.56, Money.toDouble(123456));
        assertThrows(IllegalArgumentException.class, () -> Money.fromDouble(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> Money.fromDouble(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> Money.fromDouble(-0.01));
        assertThrows(IllegalArgumentException.class, () -> Money.fromDouble(1e300));
    }

    @Test
    void roundTripThroughDoubleIsExact() {
        for (long cents = 0; cents < 100_000; cents += 7) {
            assertEquals(cents, Money.fromDouble(Money.toDouble(cents)));
        }
    }

    @Test
    void percentRoundsDown() {
        assertEquals(50, Money.percent(1000, 500));     // 5% of 10.00 = 0.50
        assertEquals(0, Money.percent(19, 500));        // 5% of 0.19 = 0.0095 -> 0
        assertEquals(333, Money.percent(3333, 1000));   // 10% of 33.33 = 3.333 -> 3.33
        assertEquals(Money.MAX_INPUT, Money.percent(Money.MAX_INPUT, 10_000));
        assertThrows(IllegalArgumentException.class, () -> Money.percent(-1, 100));
    }
}
