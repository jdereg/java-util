package com.cedarsoftware.util.convert;

import com.cedarsoftware.util.ConcurrentNavigableMapNullSafe;
import com.cedarsoftware.util.ConcurrentNavigableSetNullSafe;
import com.cedarsoftware.util.LRUCache;
import com.cedarsoftware.util.GenericType;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.PriorityBlockingQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a conversion keeps where a comparator, a loop, a null or a conversion of your own is in play. */
class ConverterContainerEdgesTest {
    enum Color {RED, GREEN}

    interface HasCode {
        long code();
    }

    enum Status implements HasCode {
        OPEN, CLOSED {
        };

        @Override
        public long code() {
            return 100 + ordinal();
        }
    }

    static class Task {
        final int priority;

        Task(int priority) {
            this.priority = priority;
        }
    }

    private static Converter newConverter() {
        return new Converter(new DefaultConverterOptions());
    }

    /** A queue's comparator ties for different elements: a set given it took two of one priority for one. */
    @Test
    void aSetOfAPriorityQueueKeepsEveryElement() {
        Converter converter = newConverter();
        List<String> names = Arrays.asList("ann", "bob", "cy");
        PriorityQueue<String> queue = new PriorityQueue<>(Comparator.comparing(String::length));
        queue.addAll(names);
        PriorityBlockingQueue<String> blocking = new PriorityBlockingQueue<>(3, Comparator.comparing(String::length));
        blocking.addAll(names);
        Class<?> wrapper = Collections.unmodifiableNavigableSet(new TreeSet<>()).getClass();
        for (Collection<String> source : Arrays.<Collection<String>>asList(queue, blocking)) {
            for (Class<?> type : new Class<?>[]{TreeSet.class, SortedSet.class, NavigableSet.class,
                    ConcurrentSkipListSet.class, ConcurrentNavigableSetNullSafe.class, wrapper}) {
                assertEquals(names, new ArrayList<>((Collection<?>) converter.convert(source, type)), type.getName());
            }
        }

        PriorityQueue<Task> tasks = new PriorityQueue<>(Comparator.comparing((Task t) -> t.priority));
        tasks.add(new Task(1));
        tasks.add(new Task(1));
        assertThrows(IllegalArgumentException.class, () -> converter.convert(tasks, SortedSet.class));  // no order, no loss
        assertEquals(2, converter.convert(tasks, Set.class).size());
    }

    @Test
    void anotherSortedSetOrQueueKeepsTheComparator() {
        Converter converter = newConverter();
        TreeSet<String> set = new TreeSet<>(Comparator.reverseOrder());
        set.addAll(Arrays.asList("a", "b", "c"));
        assertEquals(Arrays.asList("c", "b", "a"), new ArrayList<>(converter.convert(set, NavigableSet.class)));
        assertEquals("c", converter.convert(set, PriorityQueue.class).peek());
        PriorityQueue<String> queue = new PriorityQueue<>(set);
        assertEquals("c", converter.convert(queue, PriorityBlockingQueue.class).peek());
    }

    /** An enum's number is its ordinal, unless the application says what it is. */
    @Test
    void aConversionOfYourOwnComesBeforeTheOrdinal() {
        for (Class<?> number : new Class<?>[]{Long.class, long.class, Integer.class, int.class, Short.class, Byte.class,
                Double.class, double.class, Float.class, BigInteger.class, BigDecimal.class, Number.class}) {
            Object code = newConverter().convert(101, number);
            Object ordinal = newConverter().convert(1, number);
            assertEquals(ordinal, newConverter().convert(Status.CLOSED, number), number.getName());

            Converter converter = newConverter();
            converter.addConversion((from, c) -> code, HasCode.class, number);
            assertTrue(converter.isConversionSupportedFor(Status.class, number));
            assertEquals(code, converter.convert(Status.CLOSED, number), number.getName());
            assertEquals(ordinal, converter.convert(Color.GREEN, number), number.getName());

            converter = newConverter();
            converter.addConversion((from, c) -> code, Object.class, number);
            assertEquals(code, converter.convert(Status.CLOSED, number), number.getName());
        }
    }

    @Test
    void aDescendingViewKeepsKeysOfDifferentClasses() {
        Converter converter = newConverter();
        ConcurrentNavigableMapNullSafe<Object, Object> map = new ConcurrentNavigableMapNullSafe<>();
        map.put(1, "one");
        map.put("a", "A");
        map.put(null, "none");
        List<Object> descending = new ArrayList<>(map.descendingMap().keySet());
        for (Class<?> type : new Class<?>[]{ConcurrentNavigableMap.class, ConcurrentNavigableMapNullSafe.class}) {
            Map<?, ?> made = (Map<?, ?>) converter.convert(map.descendingMap(), type);
            assertNotSame(map, made);
            assertEquals(descending, new ArrayList<>(made.keySet()), type.getName());
            assertEquals("one", made.get(1));
            assertEquals("none", made.get(null));
        }
        TreeMap<String, Object> reversed = new TreeMap<>(Collections.reverseOrder());
        reversed.put("a", 1);
        reversed.put("b", 2);
        ConcurrentNavigableMap<?, ?> made = converter.convert(reversed, ConcurrentNavigableMap.class);
        assertEquals(Arrays.asList("b", "a"), new ArrayList<>(made.keySet()));
        assertEquals(Collections.reverseOrder(), made.comparator());
    }

    @Test
    void aNullKeyIsKeptWhereTheComparatorTakesOne() {
        Converter converter = newConverter();
        TreeMap<String, Object> map = new TreeMap<>(Comparator.nullsFirst(Comparator.naturalOrder()));
        map.put(null, 1);
        map.put("a", 2);
        Class<?> wrapper = Collections.unmodifiableNavigableMap(new TreeMap<>()).getClass();
        for (Class<?> type : new Class<?>[]{SortedMap.class, NavigableMap.class, TreeMap.class, wrapper}) {
            assertEquals(map, converter.convert(map, type), type.getName());
        }
        Map<String, Object> unsorted = new HashMap<>(map);
        for (Class<?> type : new Class<?>[]{SortedMap.class, TreeMap.class, wrapper}) {
            assertEquals(Collections.singletonMap("a", 2), converter.convert(unsorted, type), type.getName());
        }
    }

    @Test
    void anEnumMapLeavesOutANullKeyAndCopiesAnEmptyOne() {
        Converter converter = newConverter();
        Type type = new GenericType<EnumMap<Color, Integer>>() {
        }.getType();
        for (Object none : new Object[]{null, "", "  "}) {
            Map<Object, Object> source = new LinkedHashMap<>();
            source.put("RED", "1");
            source.put(none, "2");
            Object made = converter.convert(source, type);
            assertEquals(EnumMap.class, made.getClass());
            assertEquals(Collections.singletonMap(Color.RED, 1), made);
        }
        EnumMap<Color, Object> empty = new EnumMap<>(Color.class);
        EnumMap<Color, Object> made = converter.convert(empty, EnumMap.class);
        assertNotSame(empty, made);
        made.put(Color.GREEN, 1);
        assertTrue(empty.isEmpty());
    }

    /** What a set cannot hash is refused; the collection converted may hold itself. */
    @Test
    void aLoopOfLists() {
        Converter converter = newConverter();
        List<Object> self = new ArrayList<>();
        self.add("q");
        self.add(self);
        Set<?> made = converter.convert(self, Set.class);
        assertEquals(2, made.size());
        assertTrue(made.stream().anyMatch(element -> element == made));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> converter.convert(Arrays.asList(self, "z"), Set.class));
        assertTrue(e.getMessage().contains("hold each other"), e.getMessage());
    }

    /** The answer before the first conversion is the answer after it. */
    @Test
    void isConversionSupportedForDoesNotChangeItsAnswer() {
        class Point {
            final int x = 1;
        }
        Class<?> singleton = Collections.singletonMap(1, 1).getClass();
        for (Class<?> type : new Class<?>[]{LRUCache.class, singleton}) {
            Converter converter = newConverter();
            assertTrue(converter.isConversionSupportedFor(Point.class, type), type.getName());
            assertEquals(1, ((Map<?, ?>) converter.convert(new Point(), type)).get("x"));
            assertTrue(converter.isConversionSupportedFor(Point.class, type), type.getName());
        }
    }

    /** The map's value is itself, or its keys do not compare with text: neither holds a value. */
    @Test
    void aMapWithoutAValueIsRefused() {
        Converter converter = newConverter();
        Map<String, Object> self = new HashMap<>();
        self.put("value", self);
        Map<String, Object> ring = new HashMap<>();
        ring.put("value", Collections.singletonMap("_v", ring));
        Map<String, Object> toRing = Collections.singletonMap("value", ring);
        Map<Object, Object> numbered = new TreeMap<>(Collections.singletonMap(5, 1));
        for (Map<?, ?> map : Arrays.<Map<?, ?>>asList(self, ring, toRing, numbered)) {
            for (Class<?> type : new Class<?>[]{Color.class, Long.class, BigDecimal.class}) {
                assertThrows(IllegalArgumentException.class, () -> converter.convert(map, type), type.getName());
            }
        }
        Object nested = "GREEN";
        for (int i = 0; i < 100; i++) {
            nested = Collections.singletonMap(i % 2 == 0 ? "value" : "_v", nested);
        }
        assertSame(Color.GREEN, converter.convert(nested, Color.class));
        assertNull(converter.convert(Collections.singletonMap("value", null), Long.class));
    }
}
