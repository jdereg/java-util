package com.cedarsoftware.util.convert;

import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import com.cedarsoftware.util.GenericType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An enum class as the target is one constant; a set of them is the type {@code EnumSet<Size>}. (An array, a
 * collection or a map converted to an enum class gave an EnumSet, which is no Size.)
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
class ConverterEnumTargetTest {

    enum Size { S, M, L }

    enum ShirtSize { L, M, S, XL }

    enum Op {
        PLUS { int of(int a, int b) { return a + b; } },
        MINUS { int of(int a, int b) { return a - b; } };

        abstract int of(int a, int b);
    }

    private static final Type SIZES = new GenericType<EnumSet<Size>>() {}.getType();

    private final Converter converter = new Converter(new DefaultConverterOptions());

    private static Map<String, Object> map(Object... entries) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < entries.length; i += 2) {
            map.put((String) entries[i], entries[i + 1]);
        }
        return map;
    }

    @Test
    void oneConstant() {
        for (Object from : new Object[] {"M", " M ", new StringBuilder("M"), new StringBuffer("M"), 'M', (byte) 1,
                (short) 1, 1, 1L, 1f, 1d, BigInteger.ONE, BigDecimal.ONE, new AtomicInteger(1), new AtomicLong(1),
                Size.M, ShirtSize.M, map("name", "M"), map("name", "M", "ordinal", 1), map("value", 1), map("_v", "M")}) {
            Size size = converter.convert(from, Size.class);
            assertSame(Size.M, size, from.getClass().getSimpleName());
            assertTrue(converter.isConversionSupportedFor(from.getClass(), Size.class), from.getClass().getName());
        }
        assertSame(Op.MINUS, converter.convert("MINUS", Op.class));
        assertSame(Op.MINUS, converter.convert(Op.MINUS, Op.class));
    }

    @Test
    void noConstant() {
        for (Object from : new Object[] {null, "", " ", ' ', map("name", null)}) {
            assertNull(converter.convert(from, Size.class));
        }
        for (Object from : new Object[] {"m", "XS", 'X', (char) 1, 3, -1, 1L << 32, Double.NaN, ShirtSize.XL, true,
                map(), map("M", 1), map("name", "XS")}) {
            assertThrows(IllegalArgumentException.class, () -> converter.convert(from, Size.class), "" + from);
        }
    }

    /** Two enums that name the same constants need not list them in the same order. */
    @Test
    void anotherEnumsConstantIsFoundByName() {
        assertSame(Size.L, converter.convert(ShirtSize.L, Size.class));
        assertSame(ShirtSize.L, converter.convert(Size.L, ShirtSize.class));
    }

    @Test
    void severalAreNoConstant_andTheMessageSaysWhatToAskFor() {
        for (Object from : new Object[] {Arrays.asList("S", "M"), Collections.singletonList("S"), new ArrayList<>(),
                EnumSet.of(Size.S), new String[] {"S"}, new int[] {0}, "S".toCharArray(), new Size[] {Size.S}}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> converter.convert(from, Size.class));
            assertTrue(e.getMessage().contains("convert(from, new GenericType<EnumSet<Size>>() {}.getType())"),
                    e.getMessage());
            assertFalse(converter.isConversionSupportedFor(from.getClass(), Size.class));
            assertFalse(Converter.isContainerConversionSupported(from.getClass(), Size.class));
        }
    }

    @Test
    void aSetOfThem() {
        Map<Object, Object> keys = new LinkedHashMap<>();
        keys.put("S", "small");
        keys.put(Size.L, "large");
        for (Object from : new Object[] {Arrays.asList("S", 2), Arrays.asList(null, "S", " ", 'L'),
                Arrays.asList(ShirtSize.S, map("name", "L")), EnumSet.of(Size.S, Size.L), new String[] {"L", "S", "L"},
                new int[] {2, 0}, new char[] {'S', 'L'}, keys, keys.keySet()}) {
            EnumSet<Size> sizes = converter.convert(from, SIZES);
            assertEquals(EnumSet.of(Size.S, Size.L), sizes);
            assertTrue(converter.isConversionSupportedFor((Type) from.getClass(), SIZES));
        }
        EnumSet<Size> none = converter.convert(new ArrayList<>(), SIZES);
        assertTrue(none.isEmpty());
        assertTrue(none.add(Size.M));       // and it is a set of sizes
        EnumSet<Op> ops = converter.convert(Arrays.asList("PLUS", 1), new GenericType<EnumSet<Op>>() {}.getType());
        assertEquals(EnumSet.allOf(Op.class), ops);
    }

    @Test
    void whatIsNoSetOfThem() {
        for (Object from : new Object[] {Arrays.asList("S", "XS"), new int[] {3}, map("XS", 1), "S", 1, Size.S}) {
            assertThrows(IllegalArgumentException.class, () -> converter.convert(from, SIZES));
        }
        assertFalse(converter.isConversionSupportedFor((Type) String.class, SIZES));
        assertThrows(IllegalArgumentException.class, () -> converter.convert(Arrays.asList("S"), EnumSet.class));
    }

    /** A list of them with a null keeps it: only an EnumSet cannot hold one. */
    @Test
    void aListKeepsItsNulls() {
        List<Size> sizes = converter.convert(Arrays.asList("S", null), new GenericType<List<Size>>() {}.getType());
        assertEquals(Arrays.asList(Size.S, null), sizes);
    }

    @Test
    void aConversionOfYoursStillComesFirst() {
        Converter own = new Converter(new DefaultConverterOptions());
        own.addConversion((from, c) -> Size.valueOf(String.valueOf(((List<?>) from).get(0))), List.class, Size.class);
        assertSame(Size.L, own.convert(new ArrayList<>(Arrays.asList("L", "S")), Size.class));
        assertInstanceOf(EnumSet.class, own.convert(Arrays.asList("L", "S"), SIZES));
    }
}
