package com.cedarsoftware.util.internal;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.Month;
import java.time.Year;
import java.time.ZoneOffset;

/**
 * ISO-8601 text -- {@code 2026-01-15}, {@code 2026-01-15T10:30}, {@code 2026-01-15 10:30:05.123},
 * {@code 2026-01-15T10:30:05Z}, {@code 2026-01-15T10:30:05-05:00[America/New_York]} -- read by position, digit by digit:
 * about ten times as fast as {@code java.time} parses it. {@link #read} takes the forms programs write and answers null
 * for all other text, valid or not, so its caller's own parser decides that, and words the errors. What a zone in
 * brackets names, and what counts where it and the offset disagree, is the caller's to say too.
 * <p>
 * Internal: for java-util and json-io.
 *
 * @author John DeRegnaucourt (jdereg@gmail.com)
 *         <br>
 *         Copyright (c) Cedar Software LLC
 *         <br><br>
 *         Licensed under the Apache License, Version 2.0 (the "License");
 *         you may not use this file except in compliance with the License.
 *         You may obtain a copy of the License at
 *         <br><br>
 *         <a href="http://www.apache.org/licenses/LICENSE-2.0">License</a>
 *         <br><br>
 *         Unless required by applicable law or agreed to in writing, software
 *         distributed under the License is distributed on an "AS IS" BASIS,
 *         WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *         See the License for the specific language governing permissions and
 *         limitations under the License.
 */
public final class IsoDateTime {
    /** The date and time as written; midnight where the text is a date alone. */
    public final LocalDateTime local;
    /** The offset, or null where the text has none. */
    public final ZoneOffset offset;
    /** The offset is written {@code Z}, not {@code +00:00}. */
    public final boolean zulu;
    /** The name in the brackets, which may be no zone's, or null where there are none. */
    public final String region;

    private IsoDateTime(LocalDateTime local, ZoneOffset offset, boolean zulu, String region) {
        this.local = local;
        this.offset = offset;
        this.zulu = zulu;
        this.region = region;
    }

    /**
     * Reads {@code yyyy-MM-dd}, alone or followed by {@code T} or a space and a time ({@link #readTime}), that followed
     * by {@code Z} or {@code +hh:mm} or nothing, and an offset by a zone's name in brackets or nothing.
     *
     * @param s the text, not null, without blanks around it
     * @return its parts, or null where the text has another form or names no date or time (February 30, 24:00)
     */
    public static IsoDateTime read(String s) {
        int len = s.length();
        if (len != 10 && len < 16 || s.charAt(4) != '-' || s.charAt(7) != '-') {
            return null;
        }
        int century = two(s, 0);
        int year = two(s, 2);
        int month = two(s, 5);
        int day = two(s, 8);
        if ((century | year | month | day) < 0 || month < 1 || month > 12 || day < 1) {
            return null;
        }
        year += century * 100;
        if (day > 28 && day > Month.of(month).length(Year.isLeap(year))) {
            return null;
        }
        if (len == 10) {
            return new IsoDateTime(LocalDateTime.of(year, month, day, 0, 0), null, false, null);
        }
        char separator = s.charAt(10);
        if (separator != 'T' && separator != ' ') {
            return null;
        }
        int end = 16;
        while (end < len && isTimeCharacter(s.charAt(end))) {
            end++;
        }
        LocalTime time = readTime(s, 11, end);
        if (time == null) {
            return null;
        }
        LocalDateTime local = LocalDateTime.of(LocalDate.of(year, month, day), time);
        if (end == len) {
            return new IsoDateTime(local, null, false, null);
        }
        boolean zulu = s.charAt(end) == 'Z';
        ZoneOffset offset = zulu ? ZoneOffset.UTC : readOffset(s, end);
        if (offset == null) {
            return null;
        }
        end += zulu ? 1 : 6;
        if (end == len) {
            return new IsoDateTime(local, offset, zulu, null);
        }
        return isRegion(s, end, len) ? new IsoDateTime(local, offset, zulu, s.substring(end + 1, len - 1)) : null;
    }

    /** A zone's name in brackets is all there is from {@code i} on: "[America/New_York]", "[UTC]", not "[+05:00]". */
    private static boolean isRegion(String s, int i, int end) {
        int length = end - i - 2;
        if (length < 2 || length > 50 || s.charAt(i) != '[' || s.charAt(end - 1) != ']' || !isLetter(s.charAt(i + 1))) {
            return false;
        }
        for (int k = i + 2; k < end - 1; k++) {
            char c = s.charAt(k);
            if (!isLetter(c) && (c < '-' || c > '9') && c != '_' && c != '+') {       // '-' '.' '/' and the digits
                return false;
            }
        }
        return true;
    }

    private static boolean isLetter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    /**
     * Reads {@code HH:mm}, {@code HH:mm:ss} or {@code HH:mm:ss} with a fraction of one to nine digits.
     *
     * @param s the text, not null, without blanks around it
     * @return the time, or null where the text has another form or names no time (25:00)
     */
    public static LocalTime readTime(String s) {
        return readTime(s, 0, s.length());
    }

    private static LocalTime readTime(String s, int i, int end) {
        int length = end - i;
        if (length != 5 && length != 8 && (length < 10 || length > 18) || s.charAt(i + 2) != ':') {
            return null;
        }
        int hour = two(s, i);
        int minute = two(s, i + 3);
        if ((hour | minute) < 0 || hour > 23 || minute > 59) {
            return null;
        }
        if (length == 5) {
            return LocalTime.of(hour, minute);
        }
        int second = two(s, i + 6);
        if (s.charAt(i + 5) != ':' || second < 0 || second > 59) {
            return null;
        }
        int nanos = 0;
        if (length > 8) {
            if (s.charAt(i + 8) != '.') {
                return null;
            }
            for (int k = i + 9; k < i + 18; k++) {
                int digit = k < end ? s.charAt(k) - '0' : 0;
                if (digit < 0 || digit > 9) {
                    return null;
                }
                nanos = nanos * 10 + digit;
            }
        }
        return LocalTime.of(hour, minute, second, nanos);
    }

    private static boolean isTimeCharacter(char c) {
        return c >= '0' && c <= ':' || c == '.';        // ':' follows '9'
    }

    /** The offset {@code +hh:mm} at {@code i}, or null where it is none, or is one of 18 hours. */
    private static ZoneOffset readOffset(String s, int i) {
        int sign = s.charAt(i) == '+' ? 1 : s.charAt(i) == '-' ? -1 : 0;
        if (sign == 0 || i + 6 > s.length() || s.charAt(i + 3) != ':') {
            return null;
        }
        int hours = two(s, i + 1);
        int minutes = two(s, i + 4);
        return (hours | minutes) < 0 || hours > 17 || minutes > 59 ? null
                : ZoneOffset.ofTotalSeconds(sign * (hours * 3600 + minutes * 60));
    }

    /** The two digits at {@code i} as a number, or a negative number where either is not one. */
    private static int two(String s, int i) {
        int tens = s.charAt(i) - '0';
        int ones = s.charAt(i + 1) - '0';
        return (tens | ones | 9 - tens | 9 - ones) < 0 ? -1 : tens * 10 + ones;
    }
}
