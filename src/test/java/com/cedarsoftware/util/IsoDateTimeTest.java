package com.cedarsoftware.util;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Random;

import com.cedarsoftware.util.internal.IsoDateTime;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ISO text read by position ({@link IsoDateTime}) is what the two parsers it stands in front of read: java.time, and
 * DateUtilities' flexible path. Texts come from a fixed seed: valid ones, and ones with a field out of range, a
 * character changed, or a part left out.
 */
class IsoDateTimeTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final String[] OFFSETS = {"", "", "Z", "Z", "+00:00", "-00:00", "+05:30", "-04:00", "-05:00", "+01:00",
            "+17:59", "+18:00", "+18:01", "-18:00", "+05:60", "+0530", "+05", "+05:3", "+05:53:28", "z", " +05:30"};
    private static final String[] REGIONS = {"America/New_York", "Europe/Berlin", "Africa/Monrovia", "Etc/GMT+5", "UTC",
            "GMT", "EST", "EDT", "CET", "Z", "", "+05:00", "UTC+05:00", "Nowhere/City", "A]", " UTC"};

    /** A date, mostly with a time, an offset and a zone in brackets; about one in eight damaged. */
    private static String text(Random random) {
        boolean clocksChange = random.nextInt(12) == 0;     // 2026-03-08 and 2026-11-01, around 02:00
        int year = clocksChange ? 2026 : random.nextInt(10) == 0 ? random.nextInt(10_000) : 1880 + random.nextInt(170);
        int month = clocksChange ? (random.nextBoolean() ? 3 : 11) : almost(random, 1, 12);
        int day = clocksChange ? (month == 3 ? 8 : 1) : almost(random, 1, 31);
        StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "%04d-%02d-%02d", year, month, day));
        if (random.nextInt(8) != 0) {
            text.append(random.nextInt(4) == 0 ? ' ' : 'T');
            text.append(String.format(Locale.ROOT, "%02d:%02d", clocksChange ? random.nextInt(4) : almost(random, 0, 23),
                    almost(random, 0, 59)));
            if (random.nextInt(5) != 0) {
                text.append(String.format(Locale.ROOT, ":%02d", almost(random, 0, 59)));
                if (random.nextBoolean()) {
                    text.append('.');
                    for (int i = random.nextInt(11); i > 0; i--) {
                        text.append(random.nextInt(10));
                    }
                }
            }
            text.append(OFFSETS[random.nextInt(OFFSETS.length)]);
            if (random.nextInt(3) == 0) {
                text.append('[').append(REGIONS[random.nextInt(REGIONS.length)]).append(']');
            }
        }
        if (random.nextInt(8) == 0) {
            int at = random.nextInt(text.length());
            if (random.nextBoolean()) {
                text.setCharAt(at, "0179:-.TZ[ x\u0663".charAt(random.nextInt(13)));
            } else {
                text.deleteCharAt(at);
            }
        }
        return text.toString().trim();
    }

    /** From {@code low} to {@code high}, now and then one past either end. */
    private static int almost(Random random, int low, int high) {
        return random.nextInt(20) == 0 ? (random.nextBoolean() ? high + 1 : Math.max(0, low - 1))
                : low + random.nextInt(high - low + 1);
    }

    private static Object flexible(String text) {
        try {
            return DateUtilities.parseFlexible(text, NEW_YORK, true);
        } catch (RuntimeException e) {
            return e.getClass() + ": " + e.getMessage();
        }
    }

    private static Object parsed(String text) {
        try {
            return DateUtilities.parseDate(text, NEW_YORK, true);
        } catch (RuntimeException e) {
            return e.getClass() + ": " + e.getMessage();
        }
    }

    @Test
    void whatItReadsIsWhatTheFlexiblePathReads() {
        Random random = new Random(20_261_224L);
        int[] read = new int[4];        // no offset, Z, an offset, a zone in brackets
        int left = 0;
        for (int i = 0; i < 60_000; i++) {
            String text = text(random);
            IsoDateTime iso = IsoDateTime.read(text);
            if (iso == null) {
                left++;
                continue;
            }
            assertEquals(flexible(text), parsed(text), text);
            read[iso.region != null ? 3 : iso.offset == null ? 0 : iso.zulu ? 1 : 2]++;
        }
        for (int count : read) {
            assertTrue(count > 2_000, "each form is compared often: " + read[0] + ", " + read[1] + ", " + read[2] + ", "
                    + read[3] + "; left to the flexible path: " + left);
        }
        assertTrue(left > 10_000, "and so is text it does not read: " + left);
    }

    /** Both ways: what java.time reads of these forms it reads, and equal; what java.time refuses it does not read. */
    @Test
    void itReadsWhatJavaTimeReads() {
        Random random = new Random(20_261_225L);
        int same = 0;
        for (int i = 0; i < 60_000; i++) {
            String text = text(random);
            if (text.length() < 11 || text.charAt(10) != 'T' || text.indexOf('[') >= 0) {
                continue;       // java.time has no space there, and rules of its own for the brackets
            }
            LocalDateTime local = null;
            ZoneOffset offset = null;
            try {
                OffsetDateTime expected = OffsetDateTime.parse(text);
                local = expected.toLocalDateTime();
                offset = expected.getOffset();
            } catch (DateTimeException noOffset) {
                try {
                    local = LocalDateTime.parse(text);
                } catch (DateTimeException neither) {
                    // not a date and time
                }
            }
            IsoDateTime iso = IsoDateTime.read(text);
            if (iso != null) {
                assertEquals(local, iso.local, text);
                assertEquals(offset, iso.offset, text);
                same++;
            } else if (local != null) {
                assertTrue(text.matches(".*([+-]18:00|[+-]\\d\\d:\\d\\d:\\d\\d|[+-]\\d\\d|\\.Z?|\\.[+-].*|T24:00.*|z)"),
                        "java.time reads " + text);
            }
        }
        assertTrue(same > 9_000, "compared: " + same);
    }

    @Test
    void aTimeOfDayIsReadAsJavaTimeReadsIt() {
        Random random = new Random(20_261_226L);
        int read = 0;
        for (int i = 0; i < 40_000; i++) {
            String date = text(random);
            String text = date.length() < 12 ? date : date.substring(11);
            LocalTime expected;
            try {
                expected = LocalTime.parse(text);
            } catch (DateTimeException e) {
                expected = null;
            }
            LocalTime actual = IsoDateTime.readTime(text);
            assertTrue(expected == null ? actual == null : expected.equals(actual) || actual == null && text.endsWith("."),
                    text + ": " + actual + ", java.time " + expected);
            read += actual == null ? 0 : 1;
        }
        assertTrue(read > 1_500, "read: " + read);
    }

    @Test
    void itsParts() {
        IsoDateTime iso = IsoDateTime.read("2025-11-02T01:30:00.5-05:00[America/New_York]");
        assertNotNull(iso);
        assertEquals(LocalDateTime.of(2025, 11, 2, 1, 30, 0, 500_000_000), iso.local);
        assertEquals(ZoneOffset.ofHours(-5), iso.offset);
        assertEquals("America/New_York", iso.region);
        iso = IsoDateTime.read("2024-02-29");
        assertNotNull(iso);
        assertEquals(LocalDate.of(2024, 2, 29).atStartOfDay(), iso.local);
        assertNull(iso.offset);
        assertNull(iso.region);
        for (String other : new String[] {"", "2024", "2023-02-29", "2024-01-15T", "2024-01-15T10", "2024-01-15T10:30[UTC]",
                "2024-01-15T10:30Z[]", "2024-01-15T10:30Z[Z]", "2024-01-15T10:30Z[UTC", "2024-01-15T10:30Z ", "+2024-01-15",
                "2024-01-15T10:30:00.1234567891", "2024-01-15T24:00", "20240115", "1/15/2024"}) {
            assertNull(IsoDateTime.read(other), other);
        }
    }

    /** The hour a fall-back repeats: the offset says which of the two times it is. */
    @Test
    void theOffsetSaysWhichOfTheTwoTimesItIs() {
        ZonedDateTime first = ZonedDateTime.ofInstant(Instant.parse("2025-11-02T05:30:00Z"), NEW_YORK);
        ZonedDateTime second = first.plusHours(1);
        assertEquals(first, DateUtilities.parseDate(first.toString(), ZoneOffset.UTC, true));
        assertEquals(second, DateUtilities.parseDate(second.toString(), ZoneOffset.UTC, true));
        assertEquals(second, Converter.convert(second.toString(), ZonedDateTime.class));
    }
}
