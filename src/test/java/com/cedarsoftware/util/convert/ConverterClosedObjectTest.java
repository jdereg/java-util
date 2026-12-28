package com.cedarsoftware.util.convert;

import com.cedarsoftware.util.SystemUtilities;
import org.junit.jupiter.api.Test;

import java.lang.ref.WeakReference;
import java.util.AbstractMap;
import java.util.Arrays;
import java.util.Collections;
import java.util.IntSummaryStatistics;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import java.util.Scanner;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An object whose fields Java does not let be read has no Map: it became an empty one, and nothing said so. */
class ConverterClosedObjectTest {
    private static final boolean CLOSED = SystemUtilities.isJavaVersionAtLeast(9, 0);

    static class Dice extends Random {
    }

    static class Job extends Thread {
        final int number = 7;
    }

    static class Pair extends AbstractMap.SimpleEntry<String, Object> {
        Pair(String key, Object value) {
            super(key, value);
        }
    }

    static class Setting extends AtomicReference<String> {
        Setting(String value) {
            super(value);
        }
    }

    static class Nothing {
    }

    static class NothingYet {
        String name;
        transient int passing = 1;
    }

    static class Worker {
        final String name = "w";
        final Thread thread = new Thread("t");
        final Random random = new Random(1);
        final ReentrantLock lock = new ReentrantLock();
    }

    private static Converter newConverter() {
        return new Converter(new DefaultConverterOptions());
    }

    @Test
    void whatCannotBeReadIsRefused() throws Exception {
        for (Object object : Arrays.asList(new Thread("t"), new Scanner("text"), new Random(1), new Dice(),
                new WeakReference<>("x"), new IntSummaryStatistics(), Arrays.asList(1, 2).iterator(), Stream.of(1),
                new ReentrantLock(), Object.class.getMethod("hashCode"), getClass().getClassLoader())) {
            Class<?> c = object.getClass();
            for (Class<?> type : new Class<?>[]{Map.class, LinkedHashMap.class, TreeMap.class}) {
                Converter converter = newConverter();
                assertEquals(!CLOSED, converter.isConversionSupportedFor(c, type), c.getName());
                if (CLOSED) {
                    IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                            () -> converter.convert(object, type), c.getName());
                    assertTrue(e.getMessage().contains("does not let the fields of " + c.getName()), e.getMessage());
                } else if (type == Map.class) {
                    assertFalse(converter.convert(object, Map.class).isEmpty(), c.getName());     // JDK 8: its internals
                }
                assertEquals(!CLOSED, converter.isConversionSupportedFor(c, type), c.getName());
            }
        }
        assertThrows(IllegalArgumentException.class,
                () -> newConverter().convert(Collections.reverseOrder(), Map.class));    // no field to read, on any JDK
    }

    /** Empty, and truly so. */
    @Test
    void anObjectWithNothingInItIsAnEmptyMap() {
        for (Object object : Arrays.asList(new Object(), new Nothing(), new NothingYet())) {
            assertTrue(newConverter().isConversionSupportedFor(object.getClass(), Map.class));
            assertEquals(Collections.emptyMap(), newConverter().convert(object, Map.class));
        }
    }

    @Test
    void aSubclassGivesWhatItAddsOrHolds() {
        assertEquals(7, newConverter().convert(new Job(), Map.class).get("number"));
        assertTrue(newConverter().isConversionSupportedFor(Pair.class, Map.class));
        Map<?, ?> pair = newConverter().convert(new Pair("k", "v"), Map.class);
        assertEquals("k", pair.get("key"));
        assertEquals("v", pair.get("value"));
        assertTrue(newConverter().isConversionSupportedFor(Setting.class, Map.class));
        assertEquals(Collections.singletonMap("value", "on"), newConverter().convert(new Setting("on"), Map.class));
    }

    /** Inside another object it stays what it is, as before, so an object with a lock still converts. */
    @Test
    void insideAnObjectItStaysItself() {
        Worker worker = new Worker();
        Map<?, ?> map = newConverter().convert(worker, Map.class);
        assertEquals("w", map.get("name"));
        assertSame(worker.thread, map.get("thread"));
        assertSame(worker.random, map.get("random"));
        assertSame(worker.lock, map.get("lock"));
    }
}
