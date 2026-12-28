package com.cedarsoftware.util.convert;

import java.lang.reflect.Type;
import java.time.LocalDate;
import java.util.AbstractMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.PriorityBlockingQueue;

import com.cedarsoftware.util.CaseInsensitiveSet;
import com.cedarsoftware.util.CompactSet;
import com.cedarsoftware.util.ConcurrentNavigableSetNullSafe;
import com.cedarsoftware.util.ConcurrentSet;
import com.cedarsoftware.util.GenericType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * One container made from another is of the class asked for and holds all the other does, in the order it had; what
 * cannot be is an IllegalArgumentException that says why.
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
class ContainerConversionContentsTest {
    private static final List<Integer> NUMBERS = Arrays.asList(3, 1, 2);
    private final Converter converter = new Converter(new DefaultConverterOptions());

    enum Color {
        RED, GREEN {
            @Override
            public String toString() {
                return "g";
            }
        }
    }

    public static class Person {
        public String name = "Ann";
        public int age = 30;
    }

    public static class EmptyBoardMap extends LinkedHashMap<Object, Object> {
        public EmptyBoardMap() { }
    }

    public static class ByOrder extends TreeMap<Object, Object> {
        public ByOrder() { }

        public ByOrder(Comparator<Object> order) {
            super(order);
        }
    }

    public Iterable<LocalDate> dates;
    public EnumMap<Color, Integer> byColor;
    public Deque<Integer> deque;
    public Set<List<Integer>> lists;
    public PriorityQueue<Integer> queue;

    private static Type field(String name) throws Exception {
        return ContainerConversionContentsTest.class.getField(name).getGenericType();
    }

    @Test
    void aSetOfListsHoldsEveryOne() {
        List<List<String>> lists = Arrays.asList(Arrays.asList("a", "b"), Arrays.asList("c"), Arrays.asList("d"),
                new ArrayList<>());
        Object[] arrays = {new String[]{"a", "b"}, new String[]{"c"}, new String[]{"d"}, new String[0]};
        for (Object source : new Object[]{lists, new LinkedHashSet<>(lists), new ArrayDeque<>(lists), arrays}) {
            for (Class<?> type : new Class<?>[]{Set.class, HashSet.class, LinkedHashSet.class, CompactSet.class,
                    CaseInsensitiveSet.class, ConcurrentSet.class, CopyOnWriteArraySet.class,
                    Collections.unmodifiableSet(new HashSet<>()).getClass(),
                    Collections.synchronizedSet(new HashSet<>()).getClass()}) {
                Set<?> made = (Set<?>) converter.convert(source, type);
                assertInstanceOf(type, made);
                assertEquals(4, made.size(), () -> source.getClass() + " to " + type);
                List<Integer> sizes = new ArrayList<>();
                for (Object element : made) {
                    assertTrue(made.contains(element));
                    assertInstanceOf(Set.class, element);
                    sizes.add(((Set<?>) element).size());
                }
                if (type == LinkedHashSet.class) {
                    assertEquals(Arrays.asList(2, 1, 1, 0), sizes);     // in the source's order
                }
            }
        }
    }

    @Test
    void asDeepAsTheyGoAndSharedOnesStayShared() {
        List<Object> shared = new ArrayList<>(Arrays.asList(1, 2));
        List<Object> source = Arrays.asList(Arrays.asList(shared, Arrays.asList(3)), shared,
                Arrays.asList(Arrays.asList(4)));
        Set<?> made = converter.convert(source, Set.class);
        assertEquals(new HashSet<>(Arrays.asList(
                new HashSet<>(Arrays.asList(new HashSet<>(Arrays.asList(1, 2)), new HashSet<>(Arrays.asList(3)))),
                new HashSet<>(Arrays.asList(1, 2)),
                new HashSet<>(Arrays.asList(new HashSet<>(Arrays.asList(4)))))), made);
        List<?> list = converter.convert(source, LinkedList.class);
        assertSame(((List<?>) list.get(0)).get(0), list.get(1));

        assertEquals(Arrays.asList(1, Arrays.asList(2, 3), 4, Arrays.asList(5)),
                converter.convert(new Object[]{1, new int[]{2, 3}, 4, new Object[]{5}}, LinkedList.class));

        // Unmodifiable all the way down
        Collection<?> locked = (Collection<?>) converter.convert(new Object[][]{{1}, {2}},
                Collections.unmodifiableList(new ArrayList<>()).getClass());
        for (Object nested : locked) {
            assertThrows(UnsupportedOperationException.class, () -> ((Collection<?>) nested).clear());
        }
    }

    @Test
    void oneThatHoldsItselfIsKeptOrRefused() {
        List<Object> loop = new ArrayList<>();
        loop.add("a");
        loop.add(loop);
        List<?> list = converter.convert(loop, LinkedList.class);
        assertSame(list, list.get(1));
        List<?> locked = (List<?>) converter.convert(loop, Collections.unmodifiableList(new ArrayList<>()).getClass());
        assertSame(locked, locked.get(1));

        List<Object> root = new ArrayList<>();
        root.add(new ArrayList<>(Collections.singletonList(root)));
        root.add(new ArrayList<>(Arrays.asList(root, 1)));
        assertThrows(IllegalArgumentException.class, () -> converter.convert(root, HashSet.class));
    }

    @Test
    void whatTheTypeCannotHoldIsSaid() {
        List<Integer> withNull = Arrays.asList(3, null, 1);
        for (Class<?> type : new Class<?>[]{ArrayDeque.class, TreeSet.class, PriorityQueue.class}) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> converter.convert(new ArrayList<>(withNull), type));
            assertEquals("Cannot convert ArrayList to " + type.getSimpleName() + ", which cannot hold null",
                    e.getMessage());
        }
        assertEquals(withNull, new ArrayList<>(converter.convert(withNull, Deque.class)));      // one that does
        assertThrows(IllegalArgumentException.class, () -> converter.convert(Arrays.asList(1, "a"), TreeSet.class));
        assertThrows(IllegalArgumentException.class, () -> converter.convert(new Object[]{1, "a"}, SortedSet.class));
    }

    @Test
    void anEmptyOneToo() throws Exception {
        for (Class<?> type : new Class<?>[]{PriorityQueue.class, PriorityBlockingQueue.class, TreeSet.class}) {
            assertTrue(((Collection<?>) converter.convert(new ArrayList<>(), type)).isEmpty());
            assertTrue(((Collection<?>) converter.convert(new int[0], type)).isEmpty());
        }
        Collection<?> made = converter.convert(new ArrayList<>(), field("queue"));
        assertInstanceOf(PriorityQueue.class, made);
    }

    @Test
    void theOrderOfASortedOneIsKept() {
        SortedSet<Integer> down = new TreeSet<>(Comparator.reverseOrder());
        down.addAll(NUMBERS);
        for (Class<?> type : new Class<?>[]{SortedSet.class, NavigableSet.class, TreeSet.class,
                ConcurrentSkipListSet.class, ConcurrentNavigableSetNullSafe.class,
                Collections.unmodifiableSortedSet(new TreeSet<>()).getClass(),
                Collections.synchronizedNavigableSet(new TreeSet<>()).getClass()}) {
            SortedSet<?> made = (SortedSet<?>) converter.convert(down, type);
            assertEquals(Arrays.asList(3, 2, 1), new ArrayList<>(made), type::getName);
            assertNotNull(made.comparator());
        }
        PriorityQueue<Integer> queue = new PriorityQueue<>(Comparator.reverseOrder());
        queue.addAll(NUMBERS);
        assertEquals(3, converter.convert(queue, PriorityQueue.class).peek());
        assertEquals(3, converter.convert(queue, PriorityBlockingQueue.class).peek());
        PriorityBlockingQueue<Integer> blocking = new PriorityBlockingQueue<>(3, Comparator.reverseOrder());
        blocking.addAll(NUMBERS);
        assertEquals(3, converter.convert(blocking, PriorityQueue.class).peek());

        SortedMap<Integer, String> map = new TreeMap<>(Comparator.reverseOrder());
        map.put(1, "a");
        map.put(2, "b");
        for (Class<?> type : new Class<?>[]{ConcurrentNavigableMap.class, ByOrder.class, TreeMap.class,
                Collections.unmodifiableSortedMap(new TreeMap<>()).getClass()}) {
            assertEquals(Arrays.asList(2, 1), new ArrayList<>(((Map<?, ?>) converter.convert(map, type)).keySet()));
        }
    }

    @Test
    void theWrapperAskedFor() {
        List<Integer> array = new ArrayList<>(NUMBERS);
        List<Integer> linked = new LinkedList<>(NUMBERS);
        for (List<Integer> to : Arrays.asList(array, linked)) {
            for (Object wrapper : new Object[]{Collections.unmodifiableList(to), Collections.synchronizedList(to),
                    Collections.checkedList(to, Integer.class)}) {
                for (Object from : new Object[]{array, linked, new LinkedHashSet<>(NUMBERS), new Integer[]{3, 1, 2}}) {
                    Object made = converter.convert(from, wrapper.getClass());
                    assertInstanceOf(wrapper.getClass(), made);
                    assertEquals(NUMBERS, made);
                }
            }
        }
        Object set = converter.convert(EnumSet.allOf(Color.class),
                Collections.unmodifiableSet(new HashSet<>()).getClass());
        assertThrows(UnsupportedOperationException.class, () -> ((Collection<?>) set).clear());
        assertEquals(EnumSet.allOf(Color.class), set);
        Object checked = converter.convert(Arrays.asList(Color.GREEN, Color.RED),
                Collections.checkedList(array, Integer.class).getClass());
        assertEquals(Arrays.asList(Color.GREEN, Color.RED), checked);

        assertInstanceOf(Collections.singletonList(1).getClass(),
                converter.convert(Arrays.asList(1), Collections.singletonList(1).getClass()));
        assertInstanceOf(Collections.singleton(1).getClass(),
                converter.convert(new int[]{1}, Collections.singleton(1).getClass()));
        assertEquals(array, converter.convert(array, (Class<?>) Collections.singletonList(1).getClass()));
    }

    @Test
    void theMapAskedFor() {
        TreeMap<String, Integer> none = new TreeMap<>();
        Map<String, Integer> source = new LinkedHashMap<>();
        source.put("b", 1);
        source.put("a", 2);
        for (Map<?, ?> wrapper : Arrays.asList(Collections.unmodifiableSortedMap(none),
                Collections.unmodifiableNavigableMap(none), Collections.synchronizedSortedMap(none),
                Collections.synchronizedNavigableMap(none),
                Collections.checkedSortedMap(none, String.class, Integer.class),
                Collections.checkedNavigableMap(none, String.class, Integer.class))) {
            Object made = converter.convert(source, wrapper.getClass());
            assertInstanceOf(wrapper.getClass(), made);
            assertEquals(Arrays.asList("a", "b"), new ArrayList<>(((Map<?, ?>) made).keySet()));
        }
        Object empty = converter.convert(source, Collections.emptyNavigableMap().getClass());
        assertInstanceOf(Collections.emptyNavigableMap().getClass(), empty);

        // A class of the caller's own is not one of java.util.Collections', whatever its name
        Object board = converter.convert(source, EmptyBoardMap.class);
        assertInstanceOf(EmptyBoardMap.class, board);
        assertEquals(source, board);
    }

    @Test
    void anObjectIsAMapOfAnyKind() {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("name", "Ann");
        fields.put("age", 30);
        for (Class<?> type : new Class<?>[]{Map.class, AbstractMap.class, TreeMap.class, SortedMap.class,
                ConcurrentHashMap.class, EmptyBoardMap.class}) {
            Object made = converter.convert(new Person(), type);
            assertInstanceOf(type, made);
            assertEquals(fields, made);
        }
    }

    @Test
    void mapsByAnEnum() throws Exception {
        Map<Color, Integer> constants = new LinkedHashMap<>();
        constants.put(Color.GREEN, 2);
        constants.put(Color.RED, 1);
        Object made = converter.convert(constants, EnumMap.class);
        assertInstanceOf(EnumMap.class, made);
        assertEquals(constants, made);
        Map<Color, Integer> named = converter.convert(Collections.singletonMap("GREEN", "2"), field("byColor"));
        assertInstanceOf(EnumMap.class, named);
        assertEquals(2, named.get(Color.GREEN));
        Map<Color, Integer> none = converter.convert(new LinkedHashMap<>(), field("byColor"));
        assertTrue(none.isEmpty());
        Map<Object, Integer> mixed = new LinkedHashMap<>();
        mixed.put("BLUE", 1);
        mixed.put(Color.RED, 2);
        assertThrows(IllegalArgumentException.class, () -> converter.convert(mixed, EnumMap.class));
    }

    @Test
    void setsOfAnEnum() {
        Type colors = new GenericType<EnumSet<Color>>() {}.getType();
        Object source = Arrays.asList("RED", " ", null, Collections.singletonMap("name", "GREEN"));
        assertEquals(EnumSet.allOf(Color.class), converter.convert(source, colors));
        assertThrows(IllegalArgumentException.class, () -> converter.convert(Arrays.asList("BLUE"), colors));
        assertThrows(IllegalArgumentException.class,
                () -> converter.convert(Arrays.asList(Collections.singletonMap("RED", 1)), colors));
    }

    @Test
    void anIterableIsAListOfItsElements() throws Exception {
        Iterable<?> made = converter.convert(new String[]{"2026-01-15"}, field("dates"));
        assertEquals(LocalDate.of(2026, 1, 15), made.iterator().next());
        made = converter.convert(Arrays.asList("2026-01-15"), field("dates"));
        assertEquals(LocalDate.of(2026, 1, 15), made.iterator().next());
        Iterable<String> own = () -> Arrays.asList("2026-01-15").iterator();
        made = converter.convert(own, field("dates"));
        assertEquals(LocalDate.of(2026, 1, 15), made.iterator().next());
        assertEquals(Arrays.asList(1, 2), converter.convert(new int[]{1, 2}, Iterable.class));
        assertTrue(converter.isConversionSupportedFor(short[].class, Iterable.class));
        assertTrue(converter.isConversionSupportedFor(ArrayDeque.class, field("dates")));
        assertFalse(converter.isConversionSupportedFor(Person[].class, field("dates")));
    }

    @Test
    void theElementsOfAGenericTypeAsWell() throws Exception {
        Collection<?> made = converter.convert(new int[][]{{1, 2}, {3}}, field("lists"));
        assertEquals(new HashSet<>(Arrays.asList(Arrays.asList(1, 2), Arrays.asList(3))), made);
        made = converter.convert(Arrays.asList("1", null), field("deque"));
        assertInstanceOf(Deque.class, made);
        assertArrayEquals(new Object[]{1, null}, made.toArray());
    }
}
