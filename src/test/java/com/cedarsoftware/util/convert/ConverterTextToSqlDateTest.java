package com.cedarsoftware.util.convert;

import java.time.LocalDate;
import java.util.Collections;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Text that names no day of the calendar, "2024-02-30", is refused for java.sql.Date as it is for LocalDate. It became
 * March 1: java.sql.Date.valueOf(String) takes any day up to 31 in any month, and rolls it over.
 */
class ConverterTextToSqlDateTest {
    private final Converter converter = new Converter(new DefaultConverterOptions());

    /** The day {@code text} names for {@code type}, or what it is refused with. */
    private String read(Object text, Class<?> type) {
        Object date;
        try {
            date = converter.convert(text, type);
        } catch (RuntimeException e) {
            return e.getClass().getName() + ": " + e.getMessage();
        }
        return String.valueOf(date instanceof java.sql.Date ? ((java.sql.Date) date).toLocalDate() : date);
    }

    @Test
    void aDayThatIsNotInTheCalendarIsRefused() {
        for (String text : new String[]{"2024-02-30", "2024-02-31", "2023-02-29", "1900-02-29", "2024-04-31",
                " 2024-02-30 "}) {
            assertThrows(RuntimeException.class, () -> converter.convert(text, java.sql.Date.class), text);
            for (String key : new String[]{"sqlDate", "value"}) {
                Map<String, Object> map = Collections.singletonMap(key, text);
                assertThrows(RuntimeException.class, () -> converter.convert(map, java.sql.Date.class), text);
            }
        }
        assertTrue(read("2024-02-30", java.sql.Date.class).contains("Invalid date 'FEBRUARY 30'"));
    }

    @Test
    void everyDayIsReadOrRefusedAsLocalDateReadsIt() {
        int days = 0;
        for (int year : new int[]{1600, 1900, 1969, 1970, 2000, 2023, 2024, 2100, 9999}) {
            for (int month = 0; month <= 13; month++) {
                for (int day = 0; day <= 32; day++) {
                    String text = String.format("%04d-%02d-%02d", year, month, day);
                    String asLocalDate = read(text, LocalDate.class);
                    assertEquals(asLocalDate, read(text, java.sql.Date.class), text);
                    if (asLocalDate.equals(text)) {
                        days++;
                    }
                }
            }
        }
        assertEquals(9 * 365 + 3, days);        // 1600, 2000 and 2024 have a February 29
    }
}
