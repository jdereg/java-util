package com.cedarsoftware.util;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NoSuchElementException;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The set in which TrackingMap records the keys read holds them in an array, and many of them in a HashSet. Whatever is
 * read, removed or forgotten, it must hold what a HashSet would: these tests compare the two.
 */
class TrackingMapReadKeysTest {

    /** Keys a hash set can get wrong: null, one hash for several keys, equal keys that are not one object. */
    private static List<Object> keys(int size) {
        List<Object> keys = new ArrayList<>(Arrays.asList(null, "Aa", "BB", "AaAa", "BBBB", "AaBB", "BBAa", "", "state",
                "STATE", 0, 0L, 32, 64, 96, 128, 1 << 20, 1 << 21,
                Arrays.asList(1, 2), Collections.singletonList(1), 'a', 97, true, 1.5d, 1.5f));
        for (int i = keys.size(); i < size; i++) {
            keys.add(i % 2 == 0 ? (Object) ("key" + i) : (Object) (i << 5));
        }
        return keys.subList(0, size);
    }

    private static Object copyOf(Object key) {
        if (key instanceof String) {
            return new String(((String) key).toCharArray());
        }
        return key instanceof List ? new ArrayList<>((List<?>) key) : key;
    }

    @Test
    void holdsWhatAHashSetWould() {
        for (int size : new int[]{5, 12, 16, 17, 18, 40, 65, 66, 110, 300}) {
            for (int seed = 1; seed <= (size < 300 ? 100 : 20); seed++) {
                Random random = new Random(seed * 1000L + size);
                List<Object> keys = new ArrayList<>(keys(size));
                Collections.shuffle(keys, random);
                boolean readsMostly = random.nextBoolean();
                TrackingMap<Object, Object> tracking = new TrackingMap<>(new HashMap<>());
                Map<Object, Object> map = new HashMap<>();
                Set<Object> read = new HashSet<>();
                if (size == 300) {                  // removals would keep the number read below that
                    keys.forEach(tracking::get);
                    read.addAll(keys);
                }
                for (int step = 0; step < 300; step++) {
                    Object key = copyOf(keys.get(random.nextInt(size)));
                    int what = random.nextInt(readsMostly ? 60 : 24);
                    if (what < 3) {
                        assertEquals(map.put(key, step), tracking.put(key, step));
                    } else if (what < 8) {
                        assertEquals(map.remove(key), tracking.remove(key));
                        read.remove(key);
                    } else if (what == 8) {
                        List<Object> more = Arrays.asList(key, keys.get(random.nextInt(size)), key);
                        tracking.informAdditionalUsage(more);
                        read.addAll(more);
                    } else if (what == 9 && random.nextInt(4) == 0) {
                        tracking.clear();
                        map.clear();
                        read.clear();
                    } else if (what == 10 && random.nextInt(4) == 0) {
                        tracking.expungeUnused();
                        map.keySet().retainAll(read);
                        read.retainAll(map.keySet());
                    } else if (what % 2 == 0) {
                        assertEquals(map.get(key), tracking.get(key));
                        read.add(key);
                    } else {
                        assertEquals(map.containsKey(key), tracking.containsKey(key));
                        read.add(key);
                    }
                    String where = "size " + size + ", seed " + seed + ", step " + step;
                    assertSameSet(read, tracking.keysUsed(), keys, where);
                    assertEquals(map, tracking.getWrappedMap());
                }
            }
        }
    }

    private static void assertSameSet(Set<Object> expected, Set<Object> actual, List<Object> keys, String where) {
        assertEquals(expected.size(), actual.size(), where);
        assertEquals(expected.isEmpty(), actual.isEmpty(), where);
        for (Object key : keys) {
            assertEquals(expected.contains(key), actual.contains(key), where + ", key " + key);
        }
        List<Object> walked = new ArrayList<>();
        for (Object key : actual) {
            walked.add(key);
        }
        assertEquals(expected.size(), walked.size(), where);
        assertEquals(expected, new HashSet<>(walked), where);
        assertEquals(expected, actual, where);
        assertEquals(expected.hashCode(), actual.hashCode(), where);
    }

    /** A key that equals another, which does not equal it: which of the two is read first decides, as in a HashSet. */
    @Test
    void oneSidedEqualityIsAskedOfTheNewKey() {
        Object wrapped = CaseInsensitiveMap.CaseInsensitiveString.of("state");
        assertTrue(wrapped.equals("state"));
        assertFalse("state".equals(wrapped));
        for (List<Object> order : Arrays.asList(Arrays.asList(wrapped, "state", "STATE", "other"),
                Arrays.asList("state", wrapped, "STATE", "other"), Arrays.asList("STATE", "other", wrapped, "state"))) {
            TrackingMap<Object, Object> tracking = new TrackingMap<>(new HashMap<>());
            Set<Object> expected = new HashSet<>();
            for (Object key : order) {
                tracking.get(key);
                expected.add(key);
                assertEquals(expected.size(), tracking.keysUsed().size(), order + " up to " + key);
                for (Object each : order) {
                    assertEquals(expected.contains(each), tracking.keysUsed().contains(each), order + ", " + each);
                }
            }
        }
        // "nAMe" and its wrapped form have different hashes: two keys, also where they meet in the search for a slot
        Random random = new Random(1);
        for (int i = 0; i < 300; i++) {
            TrackingMap<Object, Object> tracking = new TrackingMap<>(new HashMap<>());
            Set<Object> expected = new HashSet<>();
            for (int k = 0; k < 6; k++) {
                StringBuilder letters = new StringBuilder();
                for (int c = 0; c < 6; c++) {
                    letters.append((char) ((random.nextBoolean() ? 'a' : 'A') + random.nextInt(26)));
                }
                String name = letters.toString();
                for (Object key : Arrays.asList(name, CaseInsensitiveMap.CaseInsensitiveString.of(name))) {
                    tracking.get(key);
                    expected.add(key);
                }
            }
            assertEquals(expected.size(), tracking.keysUsed().size(), "round " + i + ": " + expected);
        }
    }

    /** Clearing a view forgets the reads of the keys it holds, one by one, and leaves the others. */
    @Test
    void clearingAViewForgetsItsReadsOnly() {
        for (int reads : new int[]{3, 15, 16, 17, 40, 64, 65, 70, 255, 256, 257, 300}) {
            for (int from = 0; from < reads; from += 1 + reads / 15) {
                for (int to = from; to <= reads; to += 1 + reads / 25) {
                    NavigableMap<Integer, Integer> map = new TreeMap<>();
                    for (int i = 0; i < reads; i++) {
                        map.put(i * 32, i);
                    }
                    TrackingMap<Integer, Integer> tracking = new TrackingMap<>(map);
                    Set<Object> expected = new HashSet<>();
                    for (int i = 0; i < reads; i++) {
                        tracking.get(i * 32);
                        if (i < from || i >= to) {
                            expected.add(i * 32);
                        }
                    }
                    ((TrackingMap<Integer, Integer>) tracking.subMap(from * 32, to * 32)).clear();
                    assertEquals(expected, tracking.keysUsed(), reads + " read, " + from + " to " + to + " cleared");
                    assertEquals(expected.size(), tracking.size());
                }
            }
        }
    }

    /** An iterator over the keys used ends as a HashSet's does when a key is read for the first time meanwhile. */
    @Test
    void anIteratorNoticesANewKey() {
        for (int reads : new int[]{2, 15, 16, 17, 30, 63, 64, 65, 90, 255, 256, 257, 300}) {
            TrackingMap<Integer, Integer> tracking = new TrackingMap<>(new LinkedHashMap<>());
            for (int i = 0; i < reads; i++) {
                tracking.get(i);
            }
            Iterator<Object> it = tracking.keysUsed().iterator();
            it.next();
            tracking.get(0);
            tracking.containsKey(reads - 1);
            it.next();                                              // keys read before: nothing has changed
            tracking.get(1000);
            assertThrows(ConcurrentModificationException.class, it::next, reads + " keys");

            int walked = 0;
            for (it = tracking.keysUsed().iterator(); it.hasNext(); it.next()) {
                walked++;
            }
            assertEquals(reads + 1, walked);
            assertThrows(NoSuchElementException.class, it::next);
        }
        assertFalse(new TrackingMap<>(new HashMap<>()).keysUsed().iterator().hasNext());
    }

    /** The keys used are seen through the set handed out before they were read, and it cannot be written through. */
    @Test
    void theSetHandedOutIsLiveAndReadOnly() {
        TrackingMap<String, Integer> tracking = new TrackingMap<>(new HashMap<>());
        Set<Object> used = tracking.keysUsed();
        for (int i = 1; i <= 300; i++) {
            tracking.get("key" + i);
            assertEquals(i, used.size());
            assertTrue(used.contains("key" + i));
        }
        assertThrows(UnsupportedOperationException.class, () -> used.remove("key1"));
        assertThrows(UnsupportedOperationException.class, () -> used.add("other"));
        tracking.clear();
        assertTrue(used.isEmpty());
    }

    /** Any release can read the stream: it names no class that is private to this one. */
    @Test
    void theSetHandedOutIsSerializedAsAHashSet() throws Exception {
        for (int reads : new int[]{0, 2, 17, 300}) {
            TrackingMap<Object, Object> tracking = new TrackingMap<>(new HashMap<>());
            Set<Object> read = new HashSet<>();
            for (int i = 0; i < reads; i++) {
                Object key = i == 1 ? null : "key" + i;
                tracking.get(key);
                read.add(key);
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
                out.writeObject(tracking.keysUsed());
            }
            assertFalse(new String(bytes.toByteArray(), StandardCharsets.ISO_8859_1).contains("cedarsoftware"));
            try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                assertEquals(read, in.readObject(), reads + " read");
            }
        }
    }
}
