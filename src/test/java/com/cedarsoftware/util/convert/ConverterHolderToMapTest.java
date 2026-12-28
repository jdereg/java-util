package com.cedarsoftware.util.convert;

import java.util.AbstractMap;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicMarkableReference;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.atomic.AtomicStampedReference;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A JDK class that holds something converts to a Map of what it holds, on every JDK: it was {} on JDK 9 and later. */
class ConverterHolderToMapTest {
    static class Point {
        int x = 3;
        Point next;
    }

    private final Converter converter = new Converter(new DefaultConverterOptions());

    private static Map<String, Object> map(Object... entries) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < entries.length; i += 2) {
            map.put((String) entries[i], entries[i + 1]);
        }
        return map;
    }

    @Test
    void eachHolder() {
        Object[][] cases = {
                {Optional.of("x"), map("value", "x")}, {Optional.empty(), map()},
                {OptionalInt.of(4), map("value", 4)}, {OptionalInt.empty(), map()},
                {OptionalLong.of(5), map("value", 5L)}, {OptionalLong.empty(), map()},
                {OptionalDouble.of(2.5), map("value", 2.5)}, {OptionalDouble.empty(), map()},
                {new AtomicReference<>("x"), map("value", "x")}, {new AtomicReference<>(), map()},
                {new AtomicIntegerArray(new int[] {1, 2}), map("value", Arrays.asList(1, 2))},
                {new AtomicLongArray(new long[] {1}), map("value", Collections.singletonList(1L))},
                {new AtomicReferenceArray<>(new Object[] {"a", null, 1}), map("value", Arrays.asList("a", null, 1))},
                {new AtomicStampedReference<>("x", 7), map("reference", "x", "stamp", 7)},
                {new AtomicMarkableReference<>(null, true), map("mark", true)},
                {new AbstractMap.SimpleEntry<>("k", 1), map("key", "k", "value", 1)},
                {Collections.singletonMap("k", "v").entrySet().iterator().next(), map("key", "k", "value", "v")},
                {new HashMap<>(Collections.singletonMap("k", "v")).entrySet().iterator().next(),
                        map("key", "k", "value", "v")}};
        for (Object[] each : cases) {
            assertEquals(each[1], converter.convert(each[0], Map.class), each[0].getClass().getName());
            assertTrue(converter.isConversionSupportedFor(each[0].getClass(), Map.class));
            Map<?, ?> tree = converter.convert(each[0], TreeMap.class);
            assertEquals(each[1], tree);
            assertSame(TreeMap.class, tree.getClass());
        }
    }

    /** What is held becomes a Map as an object's field would, and one that leads back to itself is one Map. */
    @Test
    void anObjectHeld() {
        Point point = new Point();
        point.next = point;
        Map<?, ?> held = (Map<?, ?>) converter.convert(new AtomicReference<>(point), Map.class).get("value");
        assertEquals(3, held.get("x"));
        assertSame(held, held.get("next"));
        assertEquals(map("value", Collections.singletonList(Collections.singletonMap("k", 1))),
                converter.convert(Optional.of(new Object[] {Collections.singletonMap("k", 1)}), Map.class));
    }
}
