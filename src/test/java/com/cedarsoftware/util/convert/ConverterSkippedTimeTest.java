package com.cedarsoftware.util.convert;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A date and time that names no zone keeps its reading in the types that hold no zone, whatever zone the Converter is
 * in. It was read in the Converter's zone, which moved a time that zone skipped: 02:30 on the morning New York's clocks
 * go forward became 03:30, and a day Samoa or Kiribati left out crossing the date line became the next one.
 */
class ConverterSkippedTimeTest {

    private static final LocalDateTime SPRING_FORWARD = LocalDateTime.of(2026, 3, 8, 2, 30);
    private static final LocalDateTime SAMOA_SKIPPED = LocalDateTime.of(2011, 12, 30, 13, 5);
    private static final LocalDateTime KIRITIMATI_SKIPPED = LocalDateTime.of(1994, 12, 31, 0, 0);
    private static final LocalDateTime MIDNIGHT_SKIPPED = LocalDateTime.of(2018, 11, 4, 0, 0);

    private static Converter in(String zone) {
        ZoneId zoneId = ZoneId.of(zone);
        return new Converter(new DefaultConverterOptions() {
            @Override
            public ZoneId getZoneId() {
                return zoneId;
            }
        });
    }

    /** Each type that holds no zone, converted from {@code source}, which writes {@code at}. */
    private static void check(Object source, LocalDateTime at, String zone, List<String> wrong) {
        Object[] expected = {at, at.toLocalDate(), at.toLocalTime(), Year.from(at), YearMonth.from(at),
                MonthDay.from(at), java.sql.Date.valueOf(at.toLocalDate())};
        Converter converter = in(zone);
        for (Object each : expected) {
            Object actual = converter.convert(source, each.getClass());
            if (!each.equals(actual)) {
                wrong.add(source.getClass().getSimpleName() + " " + source + " in " + zone + ": " + actual
                        + ", expected " + each);
            }
        }
    }

    private static void checkAll(LocalDateTime at, String zone, List<String> wrong) {
        String date = at.toLocalDate().toString();
        String time = at.toLocalTime().toString();
        check(at, at, zone, wrong);
        List<String> texts = Arrays.asList(at.toString(), date + " " + time, date.replace('-', '/') + " " + time,
                at.getMonthValue() + "/" + at.getDayOfMonth() + "/" + at.getYear() + " " + time,
                at.getMonth() + " " + at.getDayOfMonth() + ", " + at.getYear() + " " + time);
        for (String text : texts) {
            check(text, at, zone, wrong);
            check(new StringBuilder(text), at, zone, wrong);
            check(Collections.singletonMap("value", text), at, zone, wrong);
        }
    }

    @Test
    void aSkippedTimeKeepsItsReading() {
        List<String> wrong = new ArrayList<>();
        checkAll(SPRING_FORWARD, "America/New_York", wrong);
        checkAll(SAMOA_SKIPPED, "Pacific/Apia", wrong);
        checkAll(KIRITIMATI_SKIPPED, "Pacific/Kiritimati", wrong);
        checkAll(MIDNIGHT_SKIPPED, "America/Sao_Paulo", wrong);
        assertTrue(wrong.isEmpty(), wrong.size() + " wrong: " + wrong);
    }

    @Test
    void aSkippedDayKeepsItsReading() {
        List<String> wrong = new ArrayList<>();
        for (Object[] each : new Object[][] {{SAMOA_SKIPPED, "Pacific/Apia"}, {KIRITIMATI_SKIPPED, "Pacific/Kiritimati"},
                {MIDNIGHT_SKIPPED, "America/Sao_Paulo"}}) {
            LocalDateTime start = ((LocalDateTime) each[0]).toLocalDate().atStartOfDay();
            LocalDate day = start.toLocalDate();
            String zone = (String) each[1];
            check(day, start, zone, wrong);
            check(day.toString(), start, zone, wrong);
            check(Collections.singletonMap("value", day.toString()), start, zone, wrong);
            assertEquals(start, in(zone).convert(day.toString().replace("-", ""), LocalDateTime.class));
            assertEquals(day, in(zone).convert(day.toString().replace("-", ""), LocalDate.class));
        }
        assertTrue(wrong.isEmpty(), wrong.size() + " wrong: " + wrong);
    }

    @Test
    void aLocalDateTimeComesBackFromItsMap() {
        Converter converter = in("America/New_York");
        Map<?, ?> map = converter.convert(SPRING_FORWARD, Map.class);
        assertEquals(SPRING_FORWARD, converter.convert(map, LocalDateTime.class));
    }

    /** An instant is a moment: there the Converter's zone counts, and the skipped time moves as java.time moves it. */
    @Test
    void anInstantIsStillReadInTheZone() {
        Converter converter = in("America/New_York");
        Instant moved = Instant.parse("2026-03-08T07:30:00Z");
        assertEquals(moved, converter.convert("2026-03-08T02:30", Instant.class));
        assertEquals(moved, converter.convert(SPRING_FORWARD, Instant.class));
        assertEquals(LocalTime.of(3, 30), converter.convert(SPRING_FORWARD, ZonedDateTime.class).toLocalTime());
    }

    /** Digits that are epoch milliseconds name an instant: its local time is that of the Converter's zone. */
    @Test
    void epochMillisecondsAreStillReadInTheZone() {
        Converter converter = in("America/New_York");
        LocalDateTime expected = LocalDateTime.of(1970, 1, 1, 0, 37, 21, 301_000_000);
        for (String digits : new String[] {"20241301", " 20241301 ", "\u0662\u0660\u0662\u0664\u0661\u0663\u0660\u0661"}) {
            assertEquals(expected, converter.convert(digits, LocalDateTime.class), digits);
        }
        assertEquals(LocalDate.of(1969, 12, 31), converter.convert("00000001", LocalDate.class));
        assertEquals(MonthDay.of(12, 31), converter.convert("00000001", MonthDay.class));
        assertEquals(YearMonth.of(1969, 12), converter.convert("00000001", YearMonth.class));
    }
}
