package com.cedarsoftware.util.convert;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.cedarsoftware.util.geom.Color;
import com.cedarsoftware.util.geom.Dimension;
import com.cedarsoftware.util.geom.Insets;
import com.cedarsoftware.util.geom.Point;
import com.cedarsoftware.util.geom.Rectangle;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * java.awt's Point, Color, Rectangle, Dimension and Insets convert as their stand-ins in com.cedarsoftware.util.geom:
 * to and from the same types, with the same results and the same errors.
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
class AwtConversionsTest {
    private final Converter converter = new Converter(new DefaultConverterOptions());

    // Each java.awt value, and its stand-in
    private static final Object[][] PAIRS = {
            {new java.awt.Point(3, -4), new Point(3, -4)},
            {new java.awt.Color(1, 2, 3, 4), new Color(1, 2, 3, 4)},
            {new java.awt.Color(255, 200, 0), new Color(255, 200, 0)},
            {new java.awt.Rectangle(1, 2, 3, 4), new Rectangle(1, 2, 3, 4)},
            {new java.awt.Dimension(5, 6), new Dimension(5, 6)},
            {new java.awt.Insets(1, 2, 3, 4), new Insets(1, 2, 3, 4)}
    };

    /** The value converted, its error's text up to the value it names, or "no": the conversion is not supported. */
    private String outcome(Object from, Class<?> to) {
        String result = converter.isConversionSupportedFor(from.getClass(), to) ? "yes " : "no ";
        try {
            Object made = converter.convert(from, to);
            assertTrue(made == null || to.isInstance(made), to.getName());
            return result + (made instanceof int[] ? Arrays.toString((int[]) made) : text(made));
        } catch (IllegalArgumentException e) {
            return result + e.getMessage().split("\\[")[0];
        }
    }

    private static String text(Object value) {
        if (value instanceof java.awt.Color) {      // its toString() leaves the alpha out
            java.awt.Color c = (java.awt.Color) value;
            return new Color(c.getRed(), c.getGreen(), c.getBlue(), c.getAlpha()).toString();
        }
        return String.valueOf(value).replace("java.awt.", "");
    }

    @Test
    void toWhatTheStandInConvertsTo() {
        Class<?>[] targets = {String.class, Map.class, TreeMap.class, int[].class, Integer.class, Long.class,
                BigDecimal.class, Point.class, Color.class, Rectangle.class, Dimension.class, Insets.class,
                java.time.LocalDate.class};
        for (Object[] pair : PAIRS) {
            for (Class<?> target : targets) {
                assertEquals(outcome(pair[1], target), outcome(pair[0], target), pair[0] + " to " + target);
            }
        }
        assertEquals("(3,-4)", converter.convert(PAIRS[0][0], String.class));
        assertEquals("#04010203", converter.convert(PAIRS[1][0], String.class));
        assertEquals(1, converter.convert(PAIRS[1][0], Map.class).get("red"));      // {} on Java 17, its fields closed
    }

    @Test
    void fromWhatTheStandInConvertsFrom() {
        Object[] sources = {"3,4", "(3,4)", "#010203", "1,2,3,4", "5x6", "", "nonsense", 7, 7L, new int[]{3, 4},
                new int[]{1, 2, 3}, new int[]{1, 2, 3, 4}, map("x", 3, "y", 4), map("red", 1, "green", 2, "blue", 3),
                map("width", 5, "height", 6), map("x", 1, "y", 2, "width", 3, "height", 4),
                map("top", 1, "left", 2, "bottom", 3, "right", 4), new Point(3, 4), new Color(1, 2, 3, 4),
                new Rectangle(1, 2, 3, 4), new Dimension(5, 6), new Insets(1, 2, 3, 4)};
        for (Object source : sources) {
            for (Object[] pair : PAIRS) {
                assertEquals(outcome(source, pair[1].getClass()), outcome(source, pair[0].getClass()),
                        source + " to " + pair[0].getClass());
            }
        }
        assertEquals(new java.awt.Point(3, 4), converter.convert("3,4", java.awt.Point.class));
    }

    @Test
    void toItselfAndBackAndFromAClassThatExtendsOne() {
        for (Object[] pair : PAIRS) {
            assertSame(pair[0], converter.convert(pair[0], pair[0].getClass()));
            assertEquals(pair[1], converter.convert(pair[0], pair[1].getClass()));
            assertEquals(pair[0], converter.convert(pair[1], pair[0].getClass()));
        }
        java.awt.Color accent = new java.awt.Color(9, 8, 7, 6) { };
        assertEquals("#06090807", converter.convert(accent, String.class));
        assertEquals(new Color(9, 8, 7, 6), converter.convert(accent, Color.class));
        // The other classes of java.awt are what they were
        assertFalse(converter.isConversionSupportedFor(java.awt.Font.class, String.class));
        assertThrows(IllegalArgumentException.class, () -> converter.convert("Dialog", java.awt.Font.class));
    }

    @Test
    void amongTheElementsOfAnArrayAndAList() throws Exception {
        java.awt.Point[] points = {new java.awt.Point(1, 2), null, new java.awt.Point(3, 4)};
        Point[] standIns = {new Point(1, 2), null, new Point(3, 4)};
        assertArrayEquals(standIns, converter.convert(points, Point[].class));
        assertArrayEquals(points, converter.convert(standIns, java.awt.Point[].class));
        assertArrayEquals(new String[]{"(1,2)", null, "(3,4)"}, converter.convert(points, String[].class));
        Object typed = converter.convert(Arrays.asList(standIns), Holder.class.getDeclaredField("points").getGenericType());
        assertEquals(Arrays.asList(points), typed);
    }

    static class Holder {
        List<java.awt.Point> points;
    }

    /** A conversion of the caller's own comes first. */
    @Test
    void aConversionYouAddComesFirst() {
        Converter own = new Converter(new DefaultConverterOptions());
        own.addConversion((from, c) -> "mine", java.awt.Point.class, String.class);
        assertEquals("mine", own.convert(new java.awt.Point(1, 2), String.class));
        assertEquals("(1,2)", converter.convert(new java.awt.Point(1, 2), String.class));
    }

    /** On a Java runtime without the module java.desktop, as one made for a server can be. */
    @Test
    void whereThereIsNoJavaAwt() throws Exception {
        assumeTrue(!System.getProperty("java.version").startsWith("1."), "JDK 8 has no modules to leave out");
        Process process = new ProcessBuilder(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java",
                "--limit-modules", "java.base,java.logging,java.sql,java.xml", "-cp", System.getProperty("java.class.path")
                + File.pathSeparator + location(Converter.class) + File.pathSeparator + location(WithoutAwt.class),
                WithoutAwt.class.getName()).redirectErrorStream(true).start();
        String last = null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                last = line;
            }
        }
        assertEquals("no java.awt: Point[x=3,y=4] {x=3, y=4} true", last);
        assertEquals(0, process.waitFor());
    }

    private static String location(Class<?> c) throws Exception {
        return new File(c.getProtectionDomain().getCodeSource().getLocation().toURI()).getPath();
    }

    public static class WithoutAwt {
        public static void main(String[] args) {
            String awt;
            try {
                awt = Class.forName("java.awt.Point").getName();
            } catch (ClassNotFoundException e) {
                awt = "no java.awt";
            }
            Converter converter = new Converter(new DefaultConverterOptions());
            Point point = converter.convert("3,4", Point.class);
            System.out.println(awt + ": " + point + " " + converter.convert(point, Map.class) + " "
                    + converter.isConversionSupportedFor(Point.class, String.class));
        }
    }

    private static Map<String, Object> map(Object... entries) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < entries.length; i += 2) {
            map.put((String) entries[i], entries[i + 1]);
        }
        return Collections.unmodifiableMap(map);
    }
}
