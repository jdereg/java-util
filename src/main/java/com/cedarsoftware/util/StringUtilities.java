package com.cedarsoftware.util;

import java.io.File;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;


/**
 * Comprehensive utility class for string operations providing enhanced manipulation, comparison,
 * and conversion capabilities with null-safe implementations.
 *
 * <h2>Key Features</h2>
 * <ul>
 *   <li><b>String Comparison:</b>
 *     <ul>
 *       <li>Case-sensitive and case-insensitive equality</li>
 *       <li>Comparison with automatic trimming</li>
 *       <li>Null-safe operations</li>
 *       <li>CharSequence support</li>
 *     </ul>
 *   </li>
 *   <li><b>Content Analysis:</b>
 *     <ul>
 *       <li>Empty and whitespace checking</li>
 *       <li>String length calculations</li>
 *       <li>Character/substring counting</li>
 *       <li>Pattern matching with wildcards</li>
 *     </ul>
 *   </li>
 *   <li><b>String Manipulation:</b>
 *     <ul>
 *       <li>Advanced trimming operations</li>
 *       <li>Quote handling</li>
 *       <li>Encoding conversions</li>
 *       <li>Random string generation</li>
 *     </ul>
 *   </li>
 *   <li><b>Distance Metrics:</b>
 *     <ul>
 *       <li>Levenshtein distance calculation</li>
 *       <li>Damerau-Levenshtein distance calculation</li>
 *     </ul>
 *   </li>
 * </ul>
 *
 * <h2>Security Configuration</h2>
 * <p>StringUtilities provides configurable security controls to prevent various attack vectors.
 * All security features are <strong>disabled by default</strong> for backward compatibility.</p>
 *
 * <p>Security controls can be enabled via system properties:</p>
 * <ul>
 *   <li><code>stringutilities.security.enabled=false</code> &mdash; Master switch for all security features</li>
 *   <li><code>stringutilities.max.hex.decode.size=0</code> &mdash; Max hex string size for decode() (0=disabled)</li>
 *   <li><code>stringutilities.max.wildcard.length=0</code> &mdash; Max wildcard pattern length (0=disabled)</li>
 *   <li><code>stringutilities.max.wildcard.count=0</code> &mdash; Max wildcard characters in pattern (0=disabled)</li>
 *   <li><code>stringutilities.max.levenshtein.string.length=0</code> &mdash; Max string length for Levenshtein distance (0=disabled)</li>
 *   <li><code>stringutilities.max.damerau.levenshtein.string.length=0</code> &mdash; Max string length for Damerau-Levenshtein distance (0=disabled)</li>
 *   <li><code>stringutilities.max.repeat.count=0</code> &mdash; Max repeat count for repeat() method (0=disabled)</li>
 *   <li><code>stringutilities.max.repeat.total.size=0</code> &mdash; Max total size for repeat() result (0=disabled)</li>
 * </ul>
 *
 * <h3>Security Features</h3>
 * <ul>
 *   <li><b>Memory Exhaustion Protection:</b> Limits string sizes to prevent out-of-memory attacks</li>
 *   <li><b>ReDoS Prevention:</b> Limits wildcard pattern complexity to prevent regular expression denial of service</li>
 *   <li><b>Integer Overflow Protection:</b> Prevents arithmetic overflow in size calculations</li>
 * </ul>
 *
 * <h2>Usage Examples</h2>
 *
 * <h3>String Comparison:</h3>
 * <pre>{@code
 * // Case-sensitive and insensitive comparison
 * boolean equals = StringUtilities.equals("text", "text");           // true
 * boolean equals = StringUtilities.equalsIgnoreCase("Text", "text"); // true
 *
 * // Comparison with trimming
 * boolean equals = StringUtilities.equalsWithTrim(" text ", "text"); // true
 * }</pre>
 *
 * <h3>Content Checking:</h3>
 * <pre>{@code
 * // Empty and whitespace checking
 * boolean empty = StringUtilities.isEmpty("   ");      // true
 * boolean empty = StringUtilities.isEmpty(null);       // true
 * boolean hasContent = StringUtilities.hasContent(" text "); // true
 *
 * // Length calculations
 * int len = StringUtilities.length(null);             // 0
 * int len = StringUtilities.trimLength(" text ");     // 4
 * }</pre>
 *
 * <h3>String Manipulation:</h3>
 * <pre>{@code
 * // Trimming operations
 * String result = StringUtilities.trimToEmpty(null);    // ""
 * String result = StringUtilities.trimToNull("  ");     // null
 * String result = StringUtilities.trimEmptyToDefault("  ", "default");  // "default"
 *
 * // Quote handling
 * String result = StringUtilities.removeLeadingAndTrailingQuotes("\"text\"");  // text
 *
 * // Set conversion
 * Set<String> set = StringUtilities.commaSeparatedStringToSet("a,b,c");  // [a, b, c]
 * }</pre>
 *
 * <h3>Distance Calculations:</h3>
 * <pre>{@code
 * // Edit distance metrics
 * int distance = StringUtilities.levenshteinDistance("kitten", "sitting");        // 3
 * int distance = StringUtilities.damerauLevenshteinDistance("book", "back");      // 2
 * }</pre>
 *
 * <h2>Thread Safety</h2>
 * <p>All methods in this class are stateless and thread-safe.</p>
 *
 * @author Ken Partlow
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
public final class StringUtilities {
    public static final String FOLDER_SEPARATOR = File.separator;

    public static final String EMPTY = "";


    // Security configuration - all disabled by default for backward compatibility
    // Read dynamically to allow runtime configuration changes for testing
    private static boolean isSecurityEnabled() {
        return Boolean.parseBoolean(System.getProperty("stringutilities.security.enabled", "false"));
    }

    private static int getIntProperty(String name, int defaultValue) {
        try {
            String value = System.getProperty(name);
            return value == null ? defaultValue : Integer.parseInt(value);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private static int getMaxHexDecodeSize() {
        return getIntProperty("stringutilities.max.hex.decode.size", 0);
    }

    private static int getMaxWildcardLength() {
        return getIntProperty("stringutilities.max.wildcard.length", 0);
    }

    private static int getMaxWildcardCount() {
        return getIntProperty("stringutilities.max.wildcard.count", 0);
    }

    private static int getMaxLevenshteinStringLength() {
        return getIntProperty("stringutilities.max.levenshtein.string.length", 0);
    }

    private static int getMaxDamerauLevenshteinStringLength() {
        return getIntProperty("stringutilities.max.damerau.levenshtein.string.length", 0);
    }

    private static int getMaxRepeatCount() {
        return getIntProperty("stringutilities.max.repeat.count", 0);
    }

    private static int getMaxRepeatTotalSize() {
        return getIntProperty("stringutilities.max.repeat.total.size", 0);
    }

    /**
     * <p>Constructor is declared private since all methods are static.</p>
     */
    private StringUtilities() {
    }

    /**
     * Compares two CharSequences, returning {@code true} if they represent
     * equal sequences of characters.
     *
     * <p>{@code null}s are handled without exceptions. Two {@code null}
     * references are considered to be equal. The comparison is <strong>case-sensitive</strong>.</p>
     *
     * @param cs1 the first CharSequence, may be {@code null}
     * @param cs2 the second CharSequence, may be {@code null}
     * @return {@code true} if the CharSequences are equal (case-sensitive), or both {@code null}
     * @see #equalsIgnoreCase(CharSequence, CharSequence)
     */
    public static boolean equals(CharSequence cs1, CharSequence cs2) {
        if (cs1 == cs2) {
            return true;
        }
        if (cs1 == null || cs2 == null) {
            return false;
        }
        if (cs1.length() != cs2.length()) {
            return false;
        }
        // String.contentEquals() is JVM-optimized and handles StringBuilder efficiently
        if (cs1 instanceof String) {
            return ((String) cs1).contentEquals(cs2);
        }
        if (cs2 instanceof String) {
            return ((String) cs2).contentEquals(cs1);
        }
        // Step-wise comparison for non-String CharSequences
        int length = cs1.length();
        for (int i = 0; i < length; i++) {
            if (cs1.charAt(i) != cs2.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    /**
     * @see StringUtilities#equals(CharSequence, CharSequence)
     */
    public static boolean equals(String s1, String s2) {
        if (s1 == s2) {
            return true;
        }
        if (s1 == null || s2 == null) {
            return false;
        }
        return s1.equals(s2);
    }

    /**
     * Compares two CharSequences, returning {@code true} if they represent
     * equal sequences of characters, ignoring case.
     *
     * <p>{@code null}s are handled without exceptions. Two {@code null}
     * references are considered equal. The comparison is <strong>case insensitive</strong>.</p>
     *
     * @param cs1 the first CharSequence, may be {@code null}
     * @param cs2 the second CharSequence, may be {@code null}
     * @return {@code true} if the CharSequences are equal (case-insensitive), or both {@code null}
     * @see #equals(CharSequence, CharSequence)
     */
    public static boolean equalsIgnoreCase(CharSequence cs1, CharSequence cs2) {
        if (cs1 == cs2) return true;
        if (cs1 == null || cs2 == null) return false;
        final int n = cs1.length();
        if (n != cs2.length()) return false;

        // Let HotSpot's heavily optimized code handle String/String
        if (cs1 instanceof String && cs2 instanceof String) {
            return ((String) cs1).equalsIgnoreCase((String) cs2);
        }
        return regionEqualsIgnoreCase(cs1, 0, cs2, 0, n);
    }

    /**
     * @see StringUtilities#equalsIgnoreCase(CharSequence, CharSequence)
     */
    public static boolean equalsIgnoreCase(String s1, String s2) {
        if (s1 == s2) {
            return true;
        }
        if (s1 == null || s2 == null) {
            return false;
        }
        return s1.equalsIgnoreCase(s2);
    }

    /**
     * Checks if the first string contains the second string, ignoring case considerations.
     * <p>
     * This method uses {@link String#regionMatches(boolean, int, String, int, int)} for optimal performance,
     * avoiding the creation of temporary lowercase strings that would be required with 
     * {@code s1.toLowerCase().contains(s2.toLowerCase())}.
     * </p>
     *
     * @param s1 the string to search within, may be {@code null}
     * @param s2 the substring to search for, may be {@code null}
     * @return {@code true} if s1 contains s2 (case-insensitive), {@code false} otherwise.
     *         Returns {@code false} if either parameter is {@code null}.
     */
    public static boolean containsIgnoreCase(String s1, String s2) {
        if (s1 == null || s2 == null) {
            return false;
        }
        if (s2.isEmpty()) {
            return true;
        }
        if (s1.length() < s2.length()) {
            return false;
        }
        
        int searchLen = s2.length();
        int maxIndex = s1.length() - searchLen;

        // The start of the text first, where a match most often is ("gzip" in "gzip, deflate").
        if (s1.regionMatches(true, 0, s2, 0, searchLen)) {
            return true;
        }

        char first = s2.charAt(0);
        if (first < 128) {
            // An ASCII character of the text that is neither case of the first character sought cannot begin a
            // match, so the compare is not started there. A character outside ASCII may fold to an ASCII letter
            // (the Kelvin sign to k, the long s to s), so the compare always decides for those.
            char lower = first >= 'A' && first <= 'Z' ? (char) (first + 32) : first;
            char upper = first >= 'a' && first <= 'z' ? (char) (first - 32) : first;
            for (int i = 1; i <= maxIndex; i++) {
                char c = s1.charAt(i);
                if (c < 128 && c != lower && c != upper) {
                    continue;
                }
                if (s1.regionMatches(true, i, s2, 0, searchLen)) {
                    return true;
                }
            }
            return false;
        }

        for (int i = 1; i <= maxIndex; i++) {
            if (s1.regionMatches(true, i, s2, 0, searchLen)) {
                return true;
            }
        }
        return false;
    }

    /** Fast, allocation-free case-insensitive region compare. */
    static boolean regionMatches(CharSequence cs, boolean ignoreCase, int thisStart,
                                 CharSequence substring, int start, int length) {
        Convention.throwIfNull(cs, "cs to be processed cannot be null");
        Convention.throwIfNull(substring, "substring cannot be null");

        // Delegate to JDK for String/String — it knows about compact strings, etc.
        if (cs instanceof String && substring instanceof String) {
            return ((String) cs).regionMatches(ignoreCase, thisStart, (String) substring, start, length);
        }

        // Bounds and trivial cases first
        if (thisStart < 0 || start < 0 || length < 0) return false;
        if (cs.length() - thisStart < length || substring.length() - start < length) return false;
        if (length == 0) return true;

        if (!ignoreCase) {
            for (int i = 0; i < length; i++) {
                if (cs.charAt(thisStart + i) != substring.charAt(start + i)) return false;
            }
            return true;
        }
        return regionEqualsIgnoreCase(cs, thisStart, substring, start, length);
    }

    /** ASCII-first path with Unicode fallback; matches String.regionMatches(ignoreCase=true). */
    private static boolean regionEqualsIgnoreCase(CharSequence a, int aOff,
                                                  CharSequence b, int bOff,
                                                  int len) {
        int i = 0;
        // Fast path: ASCII only (no Character.* calls)
        while (i < len) {
            char c1 = a.charAt(aOff + i);
            char c2 = b.charAt(bOff + i);
            if (c1 == c2) { i++; continue; }

            // If either is non-ASCII, fall back once (from here, keeping the regions' starts: a surrogate may pair
            // with the char before it)
            if ( (c1 | c2) >= 128 ) {
                return regionEqualsIgnoreCaseSlow(a, aOff, b, bOff, len, i);
            }

            // Fold ASCII A..Z → a..z
            if (c1 >= 'A' && c1 <= 'Z') c1 += 32;
            if (c2 >= 'A' && c2 <= 'Z') c2 += 32;
            if (c1 != c2) return false;
            i++;
        }
        return true;
    }

    /**
     * Whether this JDK's String.equalsIgnoreCase() folds case by code point, as JDK 16 and later do: the Deseret
     * letters U+10400 and U+10428 are then equal ignoring case. The CharSequence comparisons follow it, so that a
     * StringBuilder and a String with the same text compare alike; they compared char by char.
     */
    private static final boolean FOLDS_CODE_POINTS = "\uD801\uDC00".equalsIgnoreCase("\uD801\uDC28");

    /**
     * Slow path, from index {@code from} of the regions: exact String.regionMatches(ignoreCase=true) semantics.
     * Where two chars differ, a surrogate is taken with its neighbour inside its region as one code point when
     * this JDK's String does (FOLDS_CODE_POINTS) -- the steps of the JDK's StringUTF16.compareToCIImpl().
     */
    private static boolean regionEqualsIgnoreCaseSlow(CharSequence a, int aOff,
                                                      CharSequence b, int bOff,
                                                      int len, int from) {
        final int aEnd = aOff + len;
        final int bEnd = bOff + len;
        for (int k1 = aOff + from, k2 = bOff + from; k1 < aEnd && k2 < bEnd; k1++, k2++) {
            char c1 = a.charAt(k1);
            char c2 = b.charAt(k2);
            if (c1 == c2 || codePointsEqualIgnoreCase(c1, c2)) {
                continue;
            }
            if (!FOLDS_CODE_POINTS) {
                return false;
            }
            int cp1 = codePointIncluding(a, c1, k1, aOff, aEnd);
            if (cp1 < 0) {
                k1++;
                cp1 = -cp1;
            }
            int cp2 = codePointIncluding(b, c2, k2, bOff, bEnd);
            if (cp2 < 0) {
                k2++;
                cp2 = -cp2;
            }
            if (!codePointsEqualIgnoreCase(cp1, cp2)) {
                return false;
            }
        }
        return true;
    }

    /** Equal ignoring case, as String compares two chars or code points: by upper case, then by its lower case. */
    private static boolean codePointsEqualIgnoreCase(int cp1, int cp2) {
        int u1 = Character.toUpperCase(cp1);
        int u2 = Character.toUpperCase(cp2);
        return u1 == u2 || Character.toLowerCase(u1) == Character.toLowerCase(u2);
    }

    /**
     * The code point a char at {@code index} belongs to, within [start, end): a low surrogate with the high one
     * before it, or a high surrogate with the low one after it -- returned negated, since it takes the next char.
     */
    private static int codePointIncluding(CharSequence s, char c, int index, int start, int end) {
        if (!Character.isSurrogate(c)) {
            return c;
        }
        if (Character.isLowSurrogate(c)) {
            if (index > start) {
                char high = s.charAt(index - 1);
                if (Character.isHighSurrogate(high)) {
                    return Character.toCodePoint(high, c);
                }
            }
        } else if (index + 1 < end) {
            char low = s.charAt(index + 1);
            if (Character.isLowSurrogate(low)) {
                return -Character.toCodePoint(c, low);
            }
        }
        return c;
    }

    public static boolean equalsWithTrim(String s1, String s2) {
        if (s1 == null || s2 == null) {
            return s1 == s2;
        }
        return s1.trim().equals(s2.trim());
    }

    public static boolean equalsIgnoreCaseWithTrim(String s1, String s2) {
        if (s1 == null || s2 == null) {
            return s1 == s2;
        }
        return s1.trim().equalsIgnoreCase(s2.trim());
    }

    /**
     * Checks if a CharSequence is empty (""), null, or only whitespace.
     * <p>
     * Whitespace here is what {@link Character#isWhitespace(char)} says it is, as JDK 11's {@code String.isBlank()}
     * judges it: the space, tab and line ends, and the Unicode spaces (the ideographic space U+3000 among them).
     * That is a wider rule than the one {@link #trim(String)}, {@link #trimToEmpty(String)} and
     * {@link #trimLength(String)} follow, which is {@code String.trim()}'s: every character up to the space
     * (U+0020), the control characters included, and no Unicode space. So a string of one ideographic space is
     * empty here and keeps its length when trimmed, and a string of one NUL character has content here and trims
     * to nothing.
     * </p>
     *
     * @param cs the CharSequence to check, may be null
     * @return {@code true} if the CharSequence is null, empty, or whitespace only
     */
    public static boolean isEmpty(CharSequence cs) {
        return isWhitespace(cs);
    }

    /**
     * @see StringUtilities#isEmpty(CharSequence)
     */
    public static boolean isEmpty(String s) {
        return isWhitespace(s);
    }

    /**
     * Checks if a CharSequence is empty (""), null or whitespace only.
     *
     * @param cs the CharSequence to check, may be null
     * @return {@code true} if the CharSequence is null, empty or whitespace only
     */
    public static boolean isWhitespace(CharSequence cs) {
        int strLen = length(cs);
        if (strLen == 0) {
            return true;
        }
        for (int i = 0; i < strLen; i++) {
            if (!Character.isWhitespace(cs.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks if a String is not empty (""), not null and not whitespace only: the opposite of
     * {@link #isEmpty(CharSequence)}, by the same rule for whitespace ({@link Character#isWhitespace(char)}).
     *
     * @param s the CharSequence to check, may be null
     * @return {@code true} if the CharSequence is
     * not empty and not null and not whitespace only
     */
    public static boolean hasContent(String s) {
        return !isWhitespace(s);
    }

    /**
     * Gets a CharSequence length or {@code 0} if the CharSequence is {@code null}.
     *
     * @param cs a CharSequence or {@code null}
     * @return CharSequence length or {@code 0} if the CharSequence is {@code null}.
     */
    public static int length(CharSequence cs) {
        return cs == null ? 0 : cs.length();
    }

    /**
     * @see StringUtilities#length(CharSequence)
     */
    public static int length(String s) {
        return s == null ? 0 : s.length();
    }

    /**
     * Returns the length of the trimmed string.  If the length is
     * null then it returns 0.
     *
     * @param s the string to get the trimmed length of
     * @return the length of the trimmed string, or 0 if the input is null
     */
    public static int trimLength(String s) {
        if (s == null) {
            return 0;
        }
        int start = 0;
        int end = s.length();
        while (start < end && s.charAt(start) <= ' ') {
            start++;
        }
        while (end > start && s.charAt(end - 1) <= ' ') {
            end--;
        }
        return end - start;
    }


    public static int lastIndexOf(String path, char ch) {
        if (path == null) {
            return -1;
        }
        return path.lastIndexOf(ch);
    }

    /**
     * Convert a hexadecimal {@link String} into a byte array.
     *
     * <p>If the input length is odd or contains a character that is not one of the 22 ASCII hex digits
     * ({@code 0-9 a-f A-F}) the method returns {@code null}. Other Unicode digits are not hex digits.</p>
     *
     * @param s the hexadecimal string to decode; {@code null} returns {@code null}
     * @return the decoded bytes or {@code null} if the input is malformed
     */
    public static byte[] decode(String s) {
        if (s == null) {
            return null;
        }

        // Security: Limit input size to prevent memory exhaustion (configurable)
        if (isSecurityEnabled()) {
            int maxSize = getMaxHexDecodeSize();
            if (maxSize > 0 && s.length() > maxSize) {
                throw new IllegalArgumentException("Input string too long for hex decoding (max " + maxSize + "): " + s.length());
            }
        }

        // ByteUtilities' decoder: an ASCII table read with charAt. It allocates the result and nothing else (a copy
        // of the text in a per-thread buffer stayed as large as the longest input ever decoded), and it is the
        // faster one: 24 against 32 ns for 40 characters on JDK 25, 22 against 45 on JDK 8.
        return ByteUtilities.decodeHex(s, 0, s.length());
    }

    /**
     * Convert a byte array into a printable format containing a
     * String of hex digit characters (two per byte).
     *
     * @param bytes array representation
     */
    public static String encode(byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        if (bytes.length > Integer.MAX_VALUE / 2) {
            throw new IllegalArgumentException("Byte array too large to encode: " + bytes.length);
        }
        int len = bytes.length << 1;
        char[] result = new char[len];
        for (int i = 0, j = 0; i < bytes.length; i++) {
            result[j++] = ByteUtilities.toHexChar((bytes[i] >> 4) & 0x0f);
            result[j++] = ByteUtilities.toHexChar(bytes[i] & 0x0f);
        }
        return new String(result);
    }

    public static int count(String s, char c) {
        if (s == null) {
            return 0;
        }

        int answer = 0;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            if (s.charAt(i) == c) {
                answer++;
            }
        }
        return answer;
    }

    /**
     * Count the number of times that 'token' occurs within 'content'.
     *
     * @return int count (0 if it never occurs, null is the source string, or null is the token).
     */
    public static int count(CharSequence content, CharSequence token) {
        if (content == null || token == null) {
            return 0;
        }

        int contentLen = content.length();
        int tokenLen = token.length();

        if (contentLen == 0 || tokenLen == 0) {
            return 0;
        }

        int answer = 0;
        int idx = 0;

        // Use CharSequence comparison instead of converting to String
        while (idx <= contentLen - tokenLen) {
            boolean match = true;
            for (int i = 0; i < tokenLen; i++) {
                if (content.charAt(idx + i) != token.charAt(i)) {
                    match = false;
                    break;
                }
            }
            if (match) {
                answer++;
                idx += tokenLen;
            } else {
                idx++;
            }
        }

        return answer;
    }

    /**
     * Convert strings containing DOS-style '*' or '?' to a regex String, anchored with {@code ^} and {@code $}:
     * {@code "*.txt"} is {@code "^.*\\.txt$"}. '*' is any run of characters and '?' any one character, neither
     * matching a line terminator (they are the regex dot), and every other character is itself. A wildcard with
     * several stars matches in time that grows with the text, not with the stars: the text between two stars is
     * matched at its first place and kept ({@code "a*b*c"} is {@code "^a(?>.*?b).*c$"}), and stars in a row are one.
     *
     * @param wildcard the pattern; not null
     * @return its regex
     * @throws IllegalArgumentException if the pattern is null, or past the configured limits when security is on
     */
    public static String wildcardToRegexString(String wildcard) {
        if (wildcard == null) {
            throw new IllegalArgumentException("Wildcard pattern cannot be null");
        }
        
        // Security: Prevent ReDoS attacks by limiting pattern length and complexity (configurable)
        if (isSecurityEnabled()) {
            int maxLength = getMaxWildcardLength();
            if (maxLength > 0 && wildcard.length() > maxLength) {
                throw new IllegalArgumentException("Wildcard pattern too long (max " + maxLength + " characters): " + wildcard.length());
            }
            
            // Security: Count wildcards to prevent patterns with excessive complexity (configurable)
            int maxCount = getMaxWildcardCount();
            if (maxCount > 0) {
                int wildcardCount = 0;
                for (int i = 0; i < wildcard.length(); i++) {
                    if (wildcard.charAt(i) == '*' || wildcard.charAt(i) == '?') {
                        wildcardCount++;
                        if (wildcardCount > maxCount) {
                            throw new IllegalArgumentException("Too many wildcards in pattern (max " + maxCount + "): " + wildcardCount);
                        }
                    }
                }
            }
        }
        
        int len = wildcard.length();
        StringBuilder s = new StringBuilder(len + 16);
        s.append('^');
        int first = wildcard.indexOf('*');
        if (first < 0) {
            appendWildcardText(s, wildcard, 0, len);
        } else {
            // Each '*' as its own ".*" lets the regex engine try every way of sharing the text among them when the
            // match fails: "*********x" against 40 letters took seconds, and each further star multiplied it. So
            // the text between two stars is matched at its first place and kept -- (?>.*?text), an atomic group, as
            // a glob matcher walks a pattern -- and stars in a row are one star. Only the last star, which has the
            // end of the text to reach, is a plain ".*". What matches is unchanged.
            int last = wildcard.lastIndexOf('*');
            appendWildcardText(s, wildcard, 0, first);
            int start = first + 1;
            while (start <= last) {
                int next = wildcard.indexOf('*', start);
                if (next > start) {
                    s.append("(?>.*?");
                    appendWildcardText(s, wildcard, start, next);
                    s.append(')');
                }
                start = next + 1;
            }
            s.append(".*");
            appendWildcardText(s, wildcard, last + 1, len);
        }
        s.append('$');
        return s.toString();
    }

    /** The star-free part of a wildcard from {@code from} to {@code to}, as regex: '?' any character, the rest itself. */
    private static void appendWildcardText(StringBuilder s, String wildcard, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = wildcard.charAt(i);
            switch (c) {
                case '?':
                    s.append('.');
                    break;

                // escape special regexp-characters
                case '(':
                case ')':
                case '[':
                case ']':
                case '$':
                case '^':
                case '.':
                case '{':
                case '}':
                case '|':
                case '\\':
                case '+':
                    s.append('\\');
                    s.append(c);
                    break;

                default:
                    s.append(c);
                    break;
            }
        }
    }

    /**
     * The Levenshtein distance is a string metric for measuring the difference between two sequences.
     * Informally, the Levenshtein distance between two words is the minimum number of single-character edits
     * (i.e. insertions, deletions or substitutions) required to change one word into the other. The phrase
     * 'edit distance' is often used to refer specifically to Levenshtein distance.
     *
     * @param s String one
     * @param t String two
     * @return the 'edit distance' (Levenshtein distance) between the two strings.
     */
    public static int levenshteinDistance(CharSequence s, CharSequence t) {
        // Security: Prevent memory exhaustion attacks with very long strings (configurable)
        if (isSecurityEnabled()) {
            int maxLength = getMaxLevenshteinStringLength();
            if (maxLength > 0) {
                if (s != null && s.length() > maxLength) {
                    throw new IllegalArgumentException("First string too long for distance calculation (max " + maxLength + "): " + s.length());
                }
                if (t != null && t.length() > maxLength) {
                    throw new IllegalArgumentException("Second string too long for distance calculation (max " + maxLength + "): " + t.length());
                }
            }
        }
        
        // degenerate cases
        if (s == null || s.length() == 0) {
            return t == null || t.length() == 0 ? 0 : t.length();
        } else if (t == null || t.length() == 0) {
            return s.length();
        }

        // create two work vectors of integer distances
        int[] v0 = new int[t.length() + 1];
        int[] v1 = new int[t.length() + 1];

        // initialize v0 (the previous row of distances)
        // this row is A[0][i]: edit distance for an empty s
        // the distance is just the number of characters to delete from t
        for (int i = 0; i < v0.length; i++) {
            v0[i] = i;
        }

        int sLen = s.length();
        int tLen = t.length();

        // t is read sLen times over, so it is copied into a char[] once (a bulk copy for a String): the inner loop
        // is then straight array access. s is read once per row, where it is.
        char[] tBuf = new char[tLen];
        fillCharArray(t, tBuf, tLen);

        for (int i = 0; i < sLen; i++) {
            // calculate v1 (current row distances) from the previous row v0
            // first element of v1 is A[i+1][0]
            //   edit distance is delete (i+1) chars from s to match empty t
            v1[0] = i + 1;
            final char si = s.charAt(i);

            // use formula to fill in the rest of the row
            for (int j = 0; j < tLen; j++) {
                int cost = (si == tBuf[j]) ? 0 : 1;
                int left = v1[j] + 1;
                int up = v0[j + 1] + 1;
                int diagonal = v0[j] + cost;
                v1[j + 1] = Math.min(left, Math.min(up, diagonal));
            }

            // the current row becomes the previous one: the two arrays change places (the row was copied)
            int[] previous = v0;
            v0 = v1;
            v1 = previous;
        }

        return v0[tLen];
    }

    /**
     * Copies the first {@code len} characters of {@code cs} into {@code dest}. For
     * {@link String} inputs the copy delegates to {@link String#getChars(int, int, char[], int)}
     * (JIT intrinsic, SIMD bulk-copy). For other {@link CharSequence} implementations
     * (StringBuilder, CharBuffer, custom wrappers) it falls back to a {@code charAt} loop.
     */
    private static void fillCharArray(CharSequence cs, char[] dest, int len) {
        if (cs instanceof String) {
            ((String) cs).getChars(0, len, dest, 0);
        } else {
            for (int i = 0; i < len; i++) {
                dest[i] = cs.charAt(i);
            }
        }
    }

    /**
     * Calculate the Damerau-Levenshtein Distance between two strings.  The basic difference
     * between this algorithm and the general Levenshtein algorithm is that damerau-Levenshtein
     * counts a swap of two characters next to each other as 1 instead of 2.  It is the restricted form (also
     * called optimal string alignment): a swapped pair is not edited again, so "CA" to "ABC" is 3.  This breaks the
     * 'triangular equality', which makes it unusable for Metric trees.  See Wikipedia pages on
     * both Levenshtein and Damerau-Levenshtein and then make your decision as to which algorithm
     * is appropriate for your situation.
     *
     * @param source Source input string
     * @param target Target input string
     * @return The number of substitutions it would take
     * to make the source string identical to the target
     * string
     */
    public static int damerauLevenshteinDistance(CharSequence source, CharSequence target) {
        // Security: Prevent memory exhaustion attacks with very long strings (configurable)
        if (isSecurityEnabled()) {
            int maxLength = getMaxDamerauLevenshteinStringLength();
            if (maxLength > 0) {
                if (source != null && source.length() > maxLength) {
                    throw new IllegalArgumentException("Source string too long for Damerau-Levenshtein calculation (max " + maxLength + "): " + source.length());
                }
                if (target != null && target.length() > maxLength) {
                    throw new IllegalArgumentException("Target string too long for Damerau-Levenshtein calculation (max " + maxLength + "): " + target.length());
                }
            }
        }
        
        if (source == null || source.length() == 0) {
            return target == null || target.length() == 0 ? 0 : target.length();
        } else if (target == null || target.length() == 0) {
            return source.length();
        }

        int srcLen = source.length();
        int targetLen = target.length();

        // A cell reads the row above it and, for a swap, the row above that: three rows of the target's length
        // hold everything, where the whole (srcLen + 1) x (targetLen + 1) table was 36 MB for two 3,000-character
        // strings. The rows change places after each source character.
        int[] twoBack = new int[targetLen + 1];
        int[] previous = new int[targetLen + 1];
        int[] current = new int[targetLen + 1];
        for (int targetIndex = 0; targetIndex <= targetLen; targetIndex++) {
            previous[targetIndex] = targetIndex;        // row 0: the distance from an empty source
        }

        // The target is read once per source character, so it is copied into a char[] once.
        char[] tgtBuf = new char[targetLen];
        fillCharArray(target, tgtBuf, targetLen);

        char srcPrevChar = 0;                           // only read from the second source character on
        for (int srcIndex = 1; srcIndex <= srcLen; srcIndex++) {
            final char srcChar = source.charAt(srcIndex - 1);
            current[0] = srcIndex;                      // column 0: the distance to an empty target

            for (int targetIndex = 1; targetIndex <= targetLen; targetIndex++) {
                final char tgtChar = tgtBuf[targetIndex - 1];
                int cost = srcChar == tgtChar ? 0 : 1;

                int deleteCost = previous[targetIndex] + 1;
                int insertCost = current[targetIndex - 1] + 1;
                int substituteCost = previous[targetIndex - 1] + cost;
                int distance = Math.min(deleteCost, Math.min(insertCost, substituteCost));

                // transposition check: the current and previous characters switched around (t[se]t and t[es]t)
                if (srcIndex > 1 && targetIndex > 1 && srcChar == tgtBuf[targetIndex - 2] && srcPrevChar == tgtChar) {
                    distance = Math.min(distance, twoBack[targetIndex - 2] + cost);
                }
                current[targetIndex] = distance;
            }

            int[] oldest = twoBack;
            twoBack = previous;
            previous = current;
            current = oldest;
            srcPrevChar = srcChar;
        }

        return previous[targetLen];
    }

    /**
     * Generate a random proper‑case string.
     *
     * @param random Random instance, must not be {@code null}
     * @param minLen minimum number of characters (inclusive)
     * @param maxLen maximum number of characters (inclusive)
     * @return alphabetic string with the first character uppercase
     * @throws NullPointerException     if {@code random} is {@code null}
     * @throws IllegalArgumentException if length parameters are invalid
     */
    public static String getRandomString(Random random, int minLen, int maxLen) {
        if (random == null) {
            throw new NullPointerException("random cannot be null");
        }
        if (minLen < 0 || maxLen < minLen) {
            throw new IllegalArgumentException("minLen must be >= 0 and <= maxLen");
        }

        StringBuilder s = new StringBuilder();
        int len = minLen + random.nextInt(maxLen - minLen + 1);

        for (int i = 0; i < len; i++) {
            s.append(getRandomChar(random, i == 0));
        }
        return s.toString();
    }

    public static char getRandomChar(Random random, boolean upper) {
        int r = random.nextInt(26);
        return upper ? (char) ('A' + r) : (char) ('a' + r);
    }

    /**
     * Convert a String into a byte[] with a particular encoding.
     * Preferable used when the encoding is one of the guaranteed Java types
     * and you don't want to have to catch the UnsupportedEncodingException
     * required by Java
     *
     * @param s        string to encode into bytes
     * @param encoding encoding to use
     */
    public static byte[] getBytes(String s, String encoding) {
        try {
            return s == null ? null : s.getBytes(encoding);
        }
        catch (UnsupportedEncodingException e) {
            throw new IllegalArgumentException(String.format("Encoding (%s) is not supported by your JVM", encoding), e);
        }
    }
    
    /**
     * Convert a byte[] into a UTF-8 encoded String.
     *
     * @param bytes bytes to encode into a string
     */
    public static String createUTF8String(byte[] bytes) {
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    /**
     * Convert a String into a byte[] encoded by UTF-8.
     *
     * @param s string to encode into bytes
     */
    public static byte[] getUTF8Bytes(String s) {
        return s == null ? null : s.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Convert a byte[] into a String with a particular encoding.
     * Preferable used when the encoding is one of the guaranteed Java types
     * and you don't want to have to catch the UnsupportedEncodingException
     * required by Java
     *
     * @param bytes    bytes to encode into a string
     * @param encoding encoding to use
     */
    public static String createString(byte[] bytes, String encoding) {
        try {
            return bytes == null ? null : new String(bytes, encoding);
        }
        catch (UnsupportedEncodingException e) {
            throw new IllegalArgumentException(String.format("Encoding (%s) is not supported by your JVM", encoding), e);
        }
    }

    /**
     * Computes a case-insensitive hash code for a CharSequence.
     * This method is consistent with {@link #equalsIgnoreCase(CharSequence, CharSequence)} semantics.
     *
     * @param cs the CharSequence to hash (can be String, StringBuilder, etc.)
     * @return the case-insensitive hash code, or 0 if cs is null
     */
    public static int hashCodeIgnoreCase(CharSequence cs) {
        // For String, delegate to the optimized String-specific version
        if (cs instanceof String) {
            return hashCodeIgnoreCase((String) cs);
        }

        if (cs == null) return 0;
        
        // Single-pass optimization with ASCII fast path.
        final int n = cs.length();
        int h = 0;
        for (int i = 0; i < n; i++) {
            char c = cs.charAt(i);
            if (Character.isHighSurrogate(c) && i + 1 < n && Character.isLowSurrogate(cs.charAt(i + 1))) {
                // A surrogate pair folds as one code point, as in hashCodeIgnoreCase(String)
                h = hashFoldedCodePoint(h, Character.toCodePoint(c, cs.charAt(++i)));
            } else {
                h = 31 * h + foldCaseForHash(c);
            }
        }
        return h;
    }

    /**
     * Folds one supplementary code point into a case-insensitive hash, as its chars: String.equalsIgnoreCase()
     * compares a surrogate pair as one code point from JDK 16 on (the Deseret letters U+10400 and U+10428 are equal
     * ignoring case), and folding each surrogate alone hashed such a pair apart. Folding by code point is consistent
     * on older JDKs too, where the pair's chars must be equal anyway. A code point with no case hashes as before.
     */
    private static int hashFoldedCodePoint(int h, int codePoint) {
        int folded = Character.toLowerCase(Character.toUpperCase(codePoint));
        if (Character.isBmpCodePoint(folded)) {
            return 31 * h + folded;
        }
        return 31 * (31 * h + Character.highSurrogate(folded)) + Character.lowSurrogate(folded);
    }

    /**
     * Get the hashCode of a String, insensitive to case, without allocating temporary strings.
     * This implementation is consistent with {@link String#equalsIgnoreCase(String)}: chars fold one at a
     * time, and a surrogate pair folds as one code point, as the JDK compares it from JDK 16 on.
     *
     * <p>An ASCII char folds by clearing its case bit ({@code c & 0xDF}), so {@code 'a'} and {@code 'A'} hash alike
     * with no branch on which case the char is in. On keys of mixed case such a branch is mispredicted about half
     * the time, and on large maps that cost more than the rest of the hash. Clearing the bit also joins a few pairs
     * of ASCII symbols ({@code '@'} and {@code '`'}, {@code '['} and <code>'&#123;'</code>, ...): they share a hash, and
     * {@code equalsIgnoreCase()} still tells them apart. Any other char folds as {@code equalsIgnoreCase()} folds
     * it; one that folds to an ASCII letter (KELVIN SIGN to {@code 'k'}, dotless {@code 'ı'} to {@code 'i'}) then
     * has its case bit cleared too, so it hashes as that letter does.</p>
     *
     * <p>The value is not {@code s.toLowerCase().hashCode()}: only consistency with
     * {@code equalsIgnoreCase()} is promised, and the value may differ between releases.</p>
     */
    public static int hashCodeIgnoreCase(String s) {
        if (s == null) return 0;

        final int n = s.length();

        // charAt() directly: copying into a thread-local scratch char[] first cost a ThreadLocal lookup and a copy
        // per call, and measured a third slower (15 vs 10 ns for 15 chars, JDK 21 and JDK 8)
        int h = 0;
        for (int i = 0; i < n; i++) {
            int c = s.charAt(i);
            if (c < 128) {
                c &= 0xDF;          // ASCII: clear the case bit, no branch on case
            } else {
                if (Character.isHighSurrogate((char) c) && i + 1 < n && Character.isLowSurrogate(s.charAt(i + 1))) {
                    // A surrogate pair folds as one code point (see hashFoldedCodePoint)
                    h = hashFoldedCodePoint(h, Character.toCodePoint((char) c, s.charAt(++i)));
                    continue;
                }
                c = Character.toLowerCase(Character.toUpperCase((char) c));
                if (c < 128) {
                    c &= 0xDF;      // KELVIN SIGN folds to 'k', dotless i to 'i': hash as those letters do
                }
            }
            h = 31 * h + c;
        }
        return h;
    }

    /**
     * Case-fold a single character for hashing, as {@link #hashCodeIgnoreCase(String)} folds it.
     * Used by the CharSequence overload of hashCodeIgnoreCase.
     */
    private static char foldCaseForHash(char c) {
        if (c < 128) {
            return (char) (c & 0xDF);
        }
        char folded = Character.toLowerCase(Character.toUpperCase(c));
        return folded < 128 ? (char) (folded & 0xDF) : folded;
    }
    
    /**
     * Removes control characters ({@code char <= 32}) from both
     * ends of this String, handling {@code null} by returning
     * {@code null}.
     *
     * <p>The String is trimmed using {@link String#trim()}.
     * Trim removes start and end characters {@code <= 32}.
     *
     * @param str the String to be trimmed, may be null
     * @return the trimmed string, {@code null} if null String input
     */
    public static String trim(String str) {
        return str == null ? null : str.trim();
    }

    /**
     * Trims a string, its null safe and null will return empty string here..
     *
     * @param value string input
     * @return String trimmed string, if value was null this will be empty
     */
    public static String trimToEmpty(String value) {
        return value == null ? EMPTY : value.trim();
    }

    /**
     * Trims a string as {@link #trim(String)} does, and returns null where nothing but whitespace is left.
     * "Nothing but whitespace" is judged as {@link #isEmpty(CharSequence)} judges it, the wider rule: a string of
     * Unicode spaces, which {@code trim()} leaves as it is, is null here.
     *
     * @param value string input
     * @return the trimmed string, or null if value was null, empty, or whitespace only
     */
    public static String trimToNull(String value) {
        String ts = trim(value);
        return isEmpty(ts) ? null : ts;
    }

    /**
     * Trims a string, If the string trims to empty then we return the default.
     *
     * @param value        string input
     * @param defaultValue value to return on empty or null
     * @return trimmed string, or defaultValue when null or empty
     */
    public static String trimEmptyToDefault(String value, String defaultValue) {
        String trimmed = trimToNull(value);
        return trimmed != null ? trimmed : defaultValue;
    }

    /**
     * Removes all leading and trailing double quotes from a String. Multiple consecutive quotes
     * at the beginning or end of the string will all be removed.
     * <p>
     * Examples:
     * <ul>
     *     <li>"text" → text</li>
     *     <li>""text"" → text</li>
     *     <li>"""text""" → text</li>
     *     <li>"text with "quotes" inside" → text with "quotes" inside</li>
     * </ul>
     *
     * @param input the String from which to remove quotes (may be null)
     * @return the String with all leading and trailing quotes removed, or null if input was null
     */
    public static String removeLeadingAndTrailingQuotes(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        int start = 0;
        int end = input.length();

        while (start < end && input.charAt(start) == '"') {
            start++;
        }
        while (end > start && input.charAt(end - 1) == '"') {
            end--;
        }

        return input.substring(start, end);
    }

    /**
     * Converts a comma-separated string into a {@link Set} of trimmed, non-empty strings.
     *
     * <p>
     * This method splits the provided string by commas, trims whitespace from each resulting substring,
     * filters out any empty strings, and collects the unique strings into a {@link Set}. If the input string
     * is {@code null} or empty after trimming, the method returns an empty set.
     * </p>
     *
     * <p>
     * <b>Usage Example:</b>
     * </p>
     * <pre>{@code
     * String csv = "apple, banana, cherry, apple,  ";
     * Set<String> fruitSet = commaSeparatedStringToSet(csv);
     * // fruitSet contains ["apple", "banana", "cherry"]
     * }</pre>
     *
     * <p>
     * <b>Note:</b> The resulting {@code Set} maintains insertion order as it is a {@link LinkedHashSet}.
     * </p>
     *
     * @param commaSeparatedString the comma-separated string to convert
     * @return a mutable {@link Set} containing the trimmed, unique, non-empty substrings from the input string.
     *         Returns an empty {@link LinkedHashSet} if the input is {@code null}, empty, or contains only whitespace.
     *
     * @throws IllegalArgumentException if the method is modified to disallow {@code null} inputs in the future
     *
     * @see String#split(String)
     * @see Collectors#toSet()
     */
    public static Set<String> commaSeparatedStringToSet(String commaSeparatedString) {
        if (commaSeparatedString == null || commaSeparatedString.trim().isEmpty()) {
            return new LinkedHashSet<>();
        }
        return Arrays.stream(commaSeparatedString.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Convert a {@code snake_case} string to {@code camelCase}.
     *
     * @param snake the snake case string, may be {@code null}
     * @return the camelCase representation or {@code null} if {@code snake} is {@code null}
     */
    public static String snakeToCamel(String snake) {
        if (snake == null) {
            return null;
        }
        int len = snake.length();
        StringBuilder result = new StringBuilder(len);
        boolean upper = false;
        for (int i = 0; i < len; i++) {
            char c = snake.charAt(i);
            if (c == '_') {
                upper = true;
                continue;
            }
            result.append(upper ? Character.toUpperCase(c) : c);
            upper = false;
        }
        return result.toString();
    }

    /**
     * Convert a {@code camelCase} or {@code PascalCase} string to {@code snake_case}.
     *
     * @param camel the camel case string, may be {@code null}
     * @return the snake_case representation or {@code null} if {@code camel} is {@code null}
     */
    public static String camelToSnake(String camel) {
        if (camel == null) {
            return null;
        }
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < camel.length(); i++) {
            char c = camel.charAt(i);
            if (Character.isUpperCase(c) && i > 0) {
                result.append('_');
            }
            result.append(Character.toLowerCase(c));
        }
        return result.toString();
    }

    /**
     * Determine if the supplied string contains only numeric digits.
     * <p>
     * A digit is any decimal digit {@link Character#isDigit(char)} knows, the digits the Converter reads in a number:
     * {@code 0-9}, and those of other scripts in the Basic Multilingual Plane (Arabic-Indic, Devanagari, fullwidth),
     * a set that follows the JDK's Unicode version. Digits outside that plane are not counted. The length is not
     * judged: twenty digits are numeric here and do not fit a long.
     * </p>
     *
     * @param s the string to test, may be {@code null}
     * @return {@code true} if {@code s} is non-empty and consists solely of digits
     */
    public static boolean isNumeric(String s) {
        if (s == null || s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Repeat a string {@code count} times.
     *
     * @param s     the string to repeat, may be {@code null}
     * @param count the number of times to repeat, must be non-negative
     * @return the repeated string or {@code null} if {@code s} is {@code null}
     * @throws IllegalArgumentException if {@code count} is negative
     */
    public static String repeat(String s, int count) {
        if (s == null) {
            return null;
        }
        if (count < 0) {
            throw new IllegalArgumentException("count must be >= 0");
        }
        if (count == 0 || s.isEmpty()) {
            return EMPTY;
        }

        // Always check for integer overflow to prevent negative StringBuilder capacity
        long totalLength = (long) s.length() * count;
        if (totalLength > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Result would be too large: " + totalLength + " characters");
        }

        // Security: Prevent memory exhaustion attacks (configurable)
        if (isSecurityEnabled()) {
            int maxCount = getMaxRepeatCount();
            if (maxCount > 0 && count > maxCount) {
                throw new IllegalArgumentException("count too large (max " + maxCount + "): " + count);
            }

            // Security: Limit total memory allocation to reasonable size
            int maxTotalSize = getMaxRepeatTotalSize();
            if (maxTotalSize > 0 && totalLength > maxTotalSize) {
                throw new IllegalArgumentException("Result too large (max " + maxTotalSize + "): " + totalLength + " characters");
            }
        }

        // One array of the result's length, filled by doubling what is already there: copies of 1, 2, 4, ...
        // repeats. Two StringBuilders and a toString() at each doubling allocated up to 2.5 times the result.
        int length = s.length();
        int total = (int) totalLength;
        char[] chars = new char[total];
        s.getChars(0, length, chars, 0);
        for (int filled = length; filled < total; filled <<= 1) {
            System.arraycopy(chars, 0, chars, filled, Math.min(filled, total - filled));
        }
        return new String(chars);
    }

    /**
     * Reverse the characters of a string.
     *
     * @param s the string to reverse, may be {@code null}
     * @return the reversed string or {@code null} if {@code s} is {@code null}
     */
    public static String reverse(String s) {
        return s == null ? null : new StringBuilder(s).reverse().toString();
    }

    /**
     * Pad the supplied string on the left with spaces until it reaches the specified length.
     * If the string is already longer than {@code length}, the original string is returned.
     *
     * @param s      the string to pad, may be {@code null}
     * @param length desired final length
     * @return the padded string or {@code null} if {@code s} is {@code null}
     */
    public static String padLeft(String s, int length) {
        if (s == null) {
            return null;
        }
        int sLen = s.length();
        if (length <= sLen) {
            return s;
        }
        StringBuilder sb = new StringBuilder(length);
        int padLen = length - sLen;
        for (int i = 0; i < padLen; i++) {
            sb.append(' ');
        }
        sb.append(s);
        return sb.toString();
    }

    /**
     * Pad the supplied string on the right with spaces until it reaches the specified length.
     * If the string is already longer than {@code length}, the original string is returned.
     *
     * @param s      the string to pad, may be {@code null}
     * @param length desired final length
     * @return the padded string or {@code null} if {@code s} is {@code null}
     */
    public static String padRight(String s, int length) {
        if (s == null) {
            return null;
        }
        int sLen = s.length();
        if (length <= sLen) {
            return s;
        }
        StringBuilder sb = new StringBuilder(length);
        sb.append(s);
        int padLen = length - sLen;
        for (int i = 0; i < padLen; i++) {
            sb.append(' ');
        }
        return sb.toString();
    }
}
