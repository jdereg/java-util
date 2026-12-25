package com.cedarsoftware.util;

import java.math.BigDecimal;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An empty CompactMap takes the entries of another map in one step where it can. What it then holds is what a put() for
 * each entry leaves: the same keys, spelled and ordered alike, the same values, and the same kind of storage.
 */
class CompactMapFillTest {

    /** A legacy subclass, sorted: in its map 1.0 and 1.00 are one key. */
    static class SortedCompact extends CompactMap<Object, Object> {
        @Override protected Map<Object, Object> getNewMap() { return new TreeMap<>(); }
        @Override protected int compactSize() { return 6; }
    }

    static class SmallCaseInsensitive extends CompactCILinkedMap<Object, Object> {
        @Override protected int compactSize() { return 4; }
    }

    static class CountsPuts extends CompactLinkedMap<Object, Object> {
        int puts;
        @Override public Object put(Object key, Object value) { puts++; return super.put(key, "<" + value + ">"); }
    }

    static class ShowsOneEntry extends CompactLinkedMap<Object, Object> {
        @Override public Set<Entry<Object, Object>> entrySet() {
            return Collections.<Object, Object>singletonMap("only", 1).entrySet();
        }
    }

    private static Map<Object, Object> built(boolean caseSensitive, int size, String ordering, Class<? extends Map> type) {
        CompactMap.Builder<Object, Object> builder = CompactMap.<Object, Object>builder().caseSensitive(caseSensitive).compactSize(size);
        if (type != null) {
            builder.mapType(type);
        }
        return "sorted".equals(ordering) ? builder.sortedOrder().build() : "reverse".equals(ordering)
                ? builder.reverseOrder().build() : "insertion".equals(ordering) ? builder.insertionOrder().build() : builder.build();
    }

    private static Map<String, Supplier<Map<Object, Object>>> compactMaps() {
        Map<String, Supplier<Map<Object, Object>>> kinds = new LinkedHashMap<>();
        kinds.put("CompactMap", CompactMap::new);
        kinds.put("CompactLinkedMap", CompactLinkedMap::new);
        kinds.put("CompactCILinkedMap", CompactCILinkedMap::new);
        kinds.put("CompactCIHashMap", CompactCIHashMap::new);
        kinds.put("SortedCompact", SortedCompact::new);
        kinds.put("SmallCaseInsensitive", SmallCaseInsensitive::new);
        kinds.put("CountsPuts", CountsPuts::new);
        kinds.put("insertion, 5", () -> built(true, 5, "insertion", null));
        kinds.put("insertion, no case, 5", () -> built(false, 5, "insertion", null));
        kinds.put("sorted, 5", () -> built(true, 5, "sorted", null));
        kinds.put("reverse, no case, 5", () -> built(false, 5, "reverse", null));
        kinds.put("unordered, 2", () -> built(true, 2, null, HashMap.class));
        kinds.put("refuses nulls", () -> built(true, 6, null, ConcurrentHashMap.class));
        return kinds;
    }

    /** Gives its entries as they are listed, repeated keys too, and any size. */
    private static final class Listed extends AbstractMap<Object, Object> {
        final List<Entry<Object, Object>> entries = new ArrayList<>();
        int off;

        @Override public int size() { return Math.max(1, entries.size() + off); }

        @Override public Set<Entry<Object, Object>> entrySet() {
            return new AbstractSet<Entry<Object, Object>>() {
                @Override public Iterator<Entry<Object, Object>> iterator() { return entries.iterator(); }
                @Override public int size() { return Listed.this.size(); }
            };
        }
    }

    private static Map<String, Supplier<Map<Object, Object>>> sources() {
        Map<String, Supplier<Map<Object, Object>>> kinds = new LinkedHashMap<>();
        kinds.put("HashMap", HashMap::new);
        kinds.put("LinkedHashMap", LinkedHashMap::new);
        kinds.put("ConcurrentHashMap", ConcurrentHashMap::new);
        kinds.put("IdentityHashMap", IdentityHashMap::new);
        kinds.put("CaseInsensitiveMap", CaseInsensitiveMap::new);
        kinds.put("CaseInsensitiveMap, concurrent",
                () -> new CaseInsensitiveMap<>(Collections.emptyMap(), new ConcurrentHashMap<>()));
        kinds.putAll(compactMaps());
        kinds.put("Listed", Listed::new);
        return kinds;
    }

    private static final Object[] TEXTS = {"a", "A", "b", "B", "key", "KEY", "Key", "stra\u00dfe", "STRASSE", "", "z1", "z2", "z3"};
    private static final Object[] NUMBERS = {new BigDecimal("1.0"), new BigDecimal("1.00"), new BigDecimal("2"),
            new BigDecimal("3.5"), new BigDecimal("3.50"), new BigDecimal("4"), new BigDecimal("5"), new BigDecimal("6")};

    private static Object key(Random random, boolean numbers) {
        Object key = numbers ? NUMBERS[random.nextInt(NUMBERS.length)] : TEXTS[random.nextInt(TEXTS.length)];
        return key instanceof String && random.nextBoolean() ? new String((String) key) : key;
    }

    private static String filled(Map<Object, Object> map, Runnable fill) {
        String thrown = "";
        try {
            fill.run();
        } catch (RuntimeException e) {
            thrown = e.getClass().getSimpleName();
        }
        StringBuilder text = new StringBuilder(thrown);
        for (Map.Entry<Object, Object> entry : map.entrySet()) {
            text.append(' ').append(entry.getKey()).append('@').append(System.identityHashCode(entry.getKey()))
                    .append('=').append(entry.getValue());
        }
        return text.toString();
    }

    private static String storage(Map<Object, Object> map) {
        Object val = ((CompactMap<Object, Object>) map).val;
        return val instanceof Object[] ? "array of " + ((Object[]) val).length : val instanceof Map ? "map" : "one or none";
    }

    @Test
    void aCopyIsWhatAPutForEachEntryLeaves() {
        Random random = new Random(20_261_224L);
        int oneStep = 0;
        for (Map.Entry<String, Supplier<Map<Object, Object>>> to : compactMaps().entrySet()) {
            for (Map.Entry<String, Supplier<Map<Object, Object>>> from : sources().entrySet()) {
                for (int round = 0; round < 150; round++) {
                    Map<Object, Object> source = from.getValue().get();
                    boolean numbers = random.nextInt(4) == 0;
                    for (int i = random.nextInt(9); i > 0; i--) {
                        Object key = random.nextInt(25) == 0 ? null : key(random, numbers);
                        Object value = random.nextInt(25) == 0 ? null : (Object) i;
                        if (source instanceof Listed) {
                            ((Listed) source).entries.add(new AbstractMap.SimpleEntry<>(key, value));
                            ((Listed) source).off = random.nextInt(5) - 2;
                        } else {
                            try {
                                source.put(key, value);
                            } catch (NullPointerException e) {
                                // this source has no nulls
                            }
                        }
                    }
                    Map<Object, Object> expected = to.getValue().get();
                    Map<Object, Object> actual = to.getValue().get();
                    // first of all: a sorted legacy map sorts its array when something iterates it
                    String copied = filled(actual, () -> actual.putAll(source));
                    String what = from.getKey() + " -> " + to.getKey() + ", " + source;
                    String byPut = filled(expected, () -> {
                        for (Map.Entry<Object, Object> entry : source.entrySet()) {
                            expected.put(entry.getKey(), entry.getValue());
                        }
                    });
                    String before = source.toString();
                    boolean arrayHoldsIt = source.size() <= ((CompactMap<Object, Object>) actual).compactSize();
                    if (!arrayHoldsIt && byPut.startsWith("NullPointerException")) {
                        // what a refused null leaves of a larger source is not a put() each: it never was
                        assertTrue(copied.startsWith("NullPointerException"), what);
                        continue;
                    }
                    if (arrayHoldsIt || !to.getKey().matches("CompactMap|CompactCIHashMap|unordered.*|refuses.*")) {
                        assertEquals(byPut, copied, what);
                    } else {
                        assertEquals(expected, actual, what);       // a hash map's order is its own
                    }
                    if (arrayHoldsIt) {
                        assertEquals(storage(expected), storage(actual), what);
                        oneStep += storage(actual).startsWith("array") ? 1 : 0;
                    }
                    for (Object key : numbers ? NUMBERS : TEXTS) {
                        assertEquals(expected.get(key), actual.get(key), what);
                        assertEquals(expected.containsKey(key), actual.containsKey(key), what);
                    }
                    // and the two share nothing that a change to one could show in the other
                    actual.replaceAll((k, v) -> "changed");
                    actual.put(numbers ? BigDecimal.TEN : "another", 1);
                    actual.remove(numbers ? NUMBERS[0] : "a");
                    assertEquals(before, source.toString(), what);
                }
            }
        }
        assertTrue(oneStep > 10_000, "most copies are of a size an array holds: " + oneStep);
    }

    @Test
    void aSubclassSeesItsPutCalled() {
        Map<Object, Object> source = new LinkedHashMap<>();
        for (int i = 0; i < 5; i++) {
            source.put("k" + i, i);
        }
        CountsPuts counts = new CountsPuts();
        counts.putAll(source);
        assertEquals(5, counts.puts);
        assertEquals("<3>", counts.get("k3"));
    }

    @Test
    void aSourceIsReadThroughItsOwnEntrySet() {
        ShowsOneEntry source = new ShowsOneEntry();
        for (int i = 0; i < 100; i++) {
            source.put("k" + i, i);
            CompactMap<Object, Object> copy = new CompactMap<>();
            copy.putAll(source);
            assertEquals(Collections.singletonMap("only", 1), copy, "at " + source.size());
        }
    }

    /** Copied from map to map, a key keeps the wrapper it was given, its hash with it. */
    @Test
    void aLargeCaseInsensitiveCopySharesTheKeysNotTheMap() {
        CompactCILinkedMap<String, Object> source = new SmallCaseInsensitive2();
        for (int i = 0; i < 50; i++) {
            source.put("Key" + i, i);
        }
        CompactCILinkedMap<String, Object> copy = new SmallCaseInsensitive2();
        copy.putAll(source);
        assertEquals(source, copy);
        assertEquals(new ArrayList<>(source.keySet()), new ArrayList<>(copy.keySet()));
        assertNotSame(source.val, copy.val);
        Object wrapped = ((CaseInsensitiveMap<?, ?>) source.val).getWrappedMap().keySet().iterator().next();
        assertSame(wrapped, ((CaseInsensitiveMap<?, ?>) copy.val).getWrappedMap().keySet().iterator().next());
        copy.remove("KEY7");
        assertEquals(7, source.get("key7"));
        assertEquals(Arrays.asList(50, 49), Arrays.asList(source.size(), copy.size()));
    }

    static class SmallCaseInsensitive2 extends CompactCILinkedMap<String, Object> {
        @Override protected int compactSize() { return 8; }
    }

    /** Keeps what was used last at the end, in a backing map of its own. */
    static class OwnBackingMap extends SmallCaseInsensitive {
        @Override protected Map<Object, Object> getNewMap() {
            return new CaseInsensitiveMap<>(Collections.emptyMap(), new LinkedHashMap<>(16, 0.75f, true));
        }
    }

    static class InheritsOwnBackingMap extends OwnBackingMap {
        @Override protected int compactSize() { return 3; }
    }

    /** More entries than the array takes go to a map made for their number, but for a class that makes its own map. */
    @Test
    void aBackingMapOfItsOwnIsKeptTo() {
        List<Supplier<CompactMap<Object, Object>>> kinds = Arrays.asList(CompactCILinkedMap::new,
                SmallCaseInsensitive::new, CompactCIHashMap::new, OwnBackingMap::new, InheritsOwnBackingMap::new);
        for (int size : new int[]{4, 5, 11, 12, 13, 51, 90}) {
            Map<Object, Object> source = new LinkedHashMap<>();
            for (int i = 0; i < size; i++) {
                source.put(i % 5 == 0 ? (Object) i : "Key" + i, i);
            }
            for (Supplier<CompactMap<Object, Object>> kind : kinds) {
                for (int held = 0; held < 4; held++) {
                    CompactMap<Object, Object> filled = kind.get();
                    CompactMap<Object, Object> put = kind.get();
                    for (int i = 0; i < held; i++) {
                        filled.put("held" + i, i);
                        put.put("held" + i, i);
                    }
                    filled.putAll(source);
                    source.forEach(put::put);
                    String where = filled.getClass().getSimpleName() + ", " + size + " entries to " + held;
                    assertEquals(put.getLogicalValueType(), filled.getLogicalValueType(), where);
                    for (CompactMap<Object, Object> each : Arrays.asList(put, filled)) {
                        each.get("KEY1");
                        each.put("KEY2", "new");
                    }
                    assertEquals(new ArrayList<>(put.keySet()), new ArrayList<>(filled.keySet()), where);
                    assertEquals(new ArrayList<>(put.values()), new ArrayList<>(filled.values()), where);
                }
            }
        }
    }
}
