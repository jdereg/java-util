package com.cedarsoftware.util;

import java.io.Serializable;
import java.util.AbstractSet;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ConcurrentNavigableMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * A wrapper around a {@link Map} that tracks which keys have been accessed via {@code get} or {@code containsKey} methods.
 * This is useful for scenarios where it's necessary to monitor usage patterns of keys in a map,
 * such as identifying unused entries or optimizing memory usage by expunging rarely accessed keys.
 *
 * <p>
 * <b>Usage Example:</b>
 * </p>
 * <pre>{@code
 * Map<String, Integer> originalMap = new HashMap<>();
 * originalMap.put("apple", 1);
 * originalMap.put("banana", 2);
 * originalMap.put("cherry", 3);
 *
 * TrackingMap<String, Integer> trackingMap = new TrackingMap<>(originalMap);
 *
 * // Access some keys
 * trackingMap.get("apple");
 * trackingMap.containsKey("banana");
 *
 * // Expunge unused keys
 * trackingMap.expungeUnused();
 *
 * // Now, "cherry" has been removed as it was not accessed
 * LOG.info(trackingMap.keySet()); // Outputs: [apple, banana]
 * }</pre>
 *
 * <p>
 * <b>Thread Safety:</b> This class is thread-safe when wrapping concurrent map implementations 
 * ({@link ConcurrentMap}, {@link ConcurrentNavigableMap}). The thread safety is provided by using
 * a concurrent tracking set and delegating all operations to the underlying concurrent map. 
 * When wrapping non-concurrent maps, external synchronization is required. {@link #expungeUnused()} must not
 * run while other threads read: a {@code get()} running during it can return a value whose entry it then
 * removes.
 * </p>
 * 
 * <p>
 * <b>Concurrent Operations:</b> When wrapping a {@link ConcurrentMap} or {@link ConcurrentNavigableMap},
 * this class provides additional methods that leverage the concurrent semantics of the backing map:
 * {@code putIfAbsent()}, {@code replace()}, {@code compute*()}, {@code merge()}, and navigation methods.
 * These operations maintain both the concurrent guarantees and the access tracking functionality.
 * </p>
 *
 * <p>
 * <b>Note:</b> The {@link #expungeUnused()} method removes the entries whose keys have not been read (by
 * {@link #get(Object)}, {@link #containsKey(Object)} or the other reading methods) since the map was created
 * or since they were last removed. Entries that survive stay marked as read: a second {@code expungeUnused()}
 * with no reads in between removes nothing. Removing an entry through {@link #keySet()}, {@link #entrySet()}
 * or {@link #values()} does not forget its read, as {@link #remove(Object)} does, so if its key is put back and
 * not read again, {@code expungeUnused()} keeps it.
 * </p>
 *
 * @param <K> the type of keys maintained by this map
 * @param <V> the type of mapped values
 *
 * @author
 *         Sean Kellner - original version
 *         John DeRegnaucourt - correct ConcurrentMap and ConcurrentNavigableMap support when wrapped.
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
public class TrackingMap<K, V> implements Map<K, V> {
    private static final int PRESIZE_LIMIT = 1024;
    private final Map<K, V> internalMap;
    /**
     * Tracks all keys that were read via {@link #get(Object)} or
     * {@link #containsKey(Object)}. Stored as {@code Object} to avoid
     * {@link ClassCastException} if callers supply a key of a different type.
     */
    private final Set<Object> readKeys;
    private final Set<Object> unmodifiableReadKeys;
    // True for a subMap/headMap/tailMap view: it shares its parent's readKeys, so it may forget only reads of
    // keys it holds.
    private final boolean view;

    // Cached interface references to avoid repeated instanceof checks and casts
    private final NavigableMap<K, V> asNavigable;
    private final SortedMap<K, V> asSorted;

    /**
     * Wraps the provided {@code Map} with a {@code TrackingMap}.
     *
     * @param map the {@code Map} to be wrapped and tracked
     * @throws IllegalArgumentException if the provided {@code map} is {@code null}
     */
    public TrackingMap(Map<K, V> map) {
        if (map == null) {
            throw new IllegalArgumentException("Cannot construct a TrackingMap() with null");
        }
        internalMap = map;
        view = false;

        // Cache interface references for performance
        asNavigable = (map instanceof NavigableMap) ? (NavigableMap<K, V>) map : null;
        asSorted = (map instanceof SortedMap) ? (SortedMap<K, V>) map : null;

        readKeys = newReadKeys(map);
        unmodifiableReadKeys = Collections.unmodifiableSet(readKeys);
    }

    /**
     * The set that records read keys, matching keys as {@code map} does where a hash set would not, and taking
     * null wherever the map may. An IdentityHashMap matches by identity, which cannot be recovered later. A
     * concurrent map needs a thread-safe set; java-util's ConcurrentSet also takes null, as
     * ConcurrentHashMapNullSafe, ConcurrentNavigableMapNullSafe and CaseInsensitiveMap do. A sorted map's
     * matching is applied when {@link #expungeUnused()} runs (see keysMatchingReads), so reads stay O(1).
     */
    private static Set<Object> newReadKeys(Map<?, ?> map) {
        if (map instanceof IdentityHashMap) {
            return Collections.newSetFromMap(new IdentityHashMap<>());
        }
        if (map instanceof ConcurrentMap) {
            return new ConcurrentSet<>();
        }
        return new ReadKeys(map.size());
    }

    /**
     * Private constructor for creating sub-maps that share the parent's readKeys.
     */
    private TrackingMap(Map<K, V> map, Set<Object> sharedReadKeys) {
        internalMap = map;
        view = true;
        readKeys = sharedReadKeys;
        unmodifiableReadKeys = Collections.unmodifiableSet(readKeys);
        asNavigable = (map instanceof NavigableMap) ? (NavigableMap<K, V>) map : null;
        asSorted = (map instanceof SortedMap) ? (SortedMap<K, V>) map : null;
    }

    /**
     * Records a read of {@code key}. A key already recorded in a concurrent set is only looked up: its add() writes
     * (locking a hash bin) even when the key is present, and re-reads of the same keys are the common case.
     */
    private void markRead(Object key) {
        if (readKeys instanceof ReadKeys || !readKeys.contains(key)) {
            readKeys.add(key);
        }
    }

    /**
     * Retrieves the value associated with the specified key and marks the key as accessed.
     *
     * @param key the key whose associated value is to be returned
     * @return the value associated with the specified key, or {@code null} if no mapping exists
     */
    public V get(Object key) {
        V value = internalMap.get(key);
        markRead(key);
        return value;
    }

    /**
     * Associates the specified value with the specified key in this map.
     *
     * @param key   key with which the specified value is to be associated
     * @param value value to be associated with the specified key
     * @return the previous value associated with {@code key}, or {@code null} if there was no mapping
     */
    public V put(K key, V value)
    {
        return internalMap.put(key, value);
    }

    /**
     * Returns {@code true} if this map contains a mapping for the specified key.
     * Marks the key as accessed.
     *
     * @param key key whose presence in this map is to be tested
     * @return {@code true} if this map contains a mapping for the specified key
     */
    public boolean containsKey(Object key) {
        boolean containsKey = internalMap.containsKey(key);
        markRead(key);
        return containsKey;
    }

    /**
     * Copies all the mappings from the specified map to this map.
     *
     * @param m mappings to be stored in this map
     * @throws NullPointerException if the specified map is {@code null}
     */
    public void putAll(Map<? extends K, ? extends V> m) {
        internalMap.putAll(m);
    }

    /**
     * Removes the mapping for a key from this map if it is present.
     * Also removes the key from the set of accessed keys.
     *
     * @param key key whose mapping is to be removed from the map
     * @return the previous value associated with {@code key}, or {@code null} if there was no mapping
     */
    public V remove(Object key) {
        readKeys.remove(key);
        return internalMap.remove(key);
    }

    /**
     * @return the number of key-value mappings in this map
     */
    public int size() {
        return internalMap.size();
    }

    /**
     * @return {@code true} if this map contains no key-value mappings
     */
    public boolean isEmpty() {
        return internalMap.isEmpty();
    }

    /**
     * Compares the specified object with this map for equality.
     * <p>
     * Another {@code TrackingMap} is compared by its wrapped map, so the comparison records no reads in it.
     * A plain map's {@code equals(trackingMap)} reads this map through {@link #get(Object)}, which records them.
     * </p>
     *
     * @param other object to be compared for equality with this map
     * @return {@code true} if the specified object is equal to this map
     */
    public boolean equals(Object other) {
        if (other instanceof TrackingMap) {
            other = ((TrackingMap<?, ?>) other).internalMap;
        }
        return other instanceof Map && internalMap.equals(other);
    }

    /**
     * @return the hash code value for this map
     */
    public int hashCode() {
        return internalMap.hashCode();
    }

    /**
     * @return a string representation of this map
     */
    public String toString() {
        return CycleSafeToString.map(this, internalMap);
    }

    /**
     * Removes all the mappings from this map. The map will be empty after this call returns.
     * Also clears the set of accessed keys; on a {@code subMap}/{@code headMap}/{@code tailMap} view,
     * which shares its parent's accessed keys, only those of the keys the view holds.
     */
    public void clear() {
        if (view) {
            readKeys.removeIf(this::viewHolds);
        } else {
            readKeys.clear();
        }
        internalMap.clear();
    }

    /** Whether this view holds {@code key} (false for a key it cannot even compare). */
    private boolean viewHolds(Object key) {
        try {
            return internalMap.containsKey(key);
        } catch (ClassCastException | NullPointerException e) {
            return false;
        }
    }

    /**
     * Returns {@code true} if this map maps one or more keys to the specified value.
     *
     * @param value value whose presence in this map is to be tested
     * @return {@code true} if this map maps one or more keys to the specified value
     */
    public boolean containsValue(Object value) {
        return internalMap.containsValue(value);
    }

    /**
     * @return a {@link Collection} view of the values contained in this map (removing through it does not forget
     *         the removed keys' reads; see the class notes)
     */
    public Collection<V> values() {
        return internalMap.values();
    }

    /**
     * @return a {@link Set} view of the keys contained in this map (removing through it does not forget the
     *         removed keys' reads; see the class notes)
     */
    public Set<K> keySet() {
        return internalMap.keySet();
    }

    /**
     * @return a {@link Set} view of the mappings contained in this map (removing through it does not forget the
     *         removed keys' reads; see the class notes)
     */
    public Set<Entry<K, V>> entrySet() {
        return internalMap.entrySet();
    }

    /**
     * Remove the entries whose keys have not been read (by {@code get()}, {@code containsKey()} or the other
     * reading methods) since the map was created or since they were last removed. Survivors stay marked as read.
     * Not to be run while other threads read: see the class notes.
     */
    public void expungeUnused() {
        Set<K> keys = internalMap.keySet();
        keys.retainAll(asNavigable != null ? keysMatchingReads() : readKeys);
        if (view) {
            return;     // the keys it removed were unread; the shared set also holds the parent's other reads
        }

        // Use the smaller collection as the cleanup source.
        if (readKeys.size() > keys.size()) {
            readKeys.clear();
            readKeys.addAll(keys);
        } else {
            readKeys.retainAll(keys);
        }
    }

    /**
     * The wrapped sorted map's own key objects that its ordering matches to a read key. A read records the
     * caller's key, but a sorted map matches keys that equals() may not (a case-insensitive comparator; BigDecimal
     * 2.00 against a stored 2.0), so the entries to keep are found by asking the map: its floor entry for each
     * read key, kept if the map's ordering finds the two equal.
     */
    @SuppressWarnings("unchecked")
    private Set<Object> keysMatchingReads() {
        Comparator<Object> order = (Comparator<Object>) asNavigable.comparator();
        Set<Object> matched = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object read : readKeys) {
            Map.Entry<K, V> floor;
            try {
                floor = asNavigable.floorEntry((K) read);
            } catch (ClassCastException | NullPointerException e) {
                continue;                           // a key this map cannot order: the read was a miss
            }
            if (floor != null && sameKey(order, floor.getKey(), read)) {
                matched.add(floor.getKey());
            }
        }
        return matched;
    }

    @SuppressWarnings("unchecked")
    private static boolean sameKey(Comparator<Object> order, Object key, Object read) {
        if (key == null || read == null) {
            return key == read;
        }
        return order != null ? order.compare(key, read) == 0 : ((Comparable<Object>) key).compareTo(read) == 0;
    }

    /**
     * Adds the accessed keys from another {@code TrackingMap} to this map's set of accessed keys.
     * This can be useful when merging usage information from multiple tracking maps.
     *
     * @param additional another {@code TrackingMap} whose accessed keys are to be added
     */
    public void informAdditionalUsage(Collection<K> additional) {
        readKeys.addAll(additional);
    }

    /**
     * Add the used keys from the passed in TrackingMap to this TrackingMap's keysUsed.  This can
     * cause the readKeys to include entries that are not in wrapped Maps keys.
     * @param additional TrackingMap whose used keys are to be added to this map's used keys.
     */
    public void informAdditionalUsage(TrackingMap<K, V> additional) {
        readKeys.addAll(additional.readKeys);
    }

    /**
     * Returns an unmodifiable view of the keys that have been accessed via
     * {@code get()} or {@code containsKey()}.
     * <p>
     * The returned set may contain objects that are not of type {@code K} if
     * callers queried the map using keys of a different type.
     *
     * @return unmodifiable set of accessed keys
     */
    public Set<Object> keysUsed() { return unmodifiableReadKeys; }

    /**
     * Returns the underlying {@link Map} that this {@code TrackingMap} wraps.
     *
     * @return the wrapped {@link Map}
     */
    public Map<K, V> getWrappedMap() { return internalMap; }

    /**
     * Replace all contents of the wrapped map with those from the provided map.
     * The underlying map instance remains the same. {@code map} may be this map, its wrapped map,
     * or a view of either: their contents are copied before this map is cleared.
     *
     * @param map map providing new contents; must not be {@code null}
     */
    @SuppressWarnings("unchecked")
    public void replaceContents(Map<K, V> map) {
        Convention.throwIfNull(map, "Cannot replace contents with null");
        if (map instanceof TrackingMap) {
            map = ((TrackingMap<K, V>) map).internalMap;
        }
        if (map == internalMap || (asNavigable != null && map instanceof SortedMap && !isWholeMap(map))) {
            map = copyOf(map);      // this map, or perhaps a view of it, which clear() would empty
        }
        clear();
        internalMap.putAll(map);
    }

    /** A TreeMap or ConcurrentSkipListMap itself, never a view of another map (their views are other classes). */
    private static boolean isWholeMap(Map<?, ?> map) {
        return map.getClass() == TreeMap.class || map.getClass() == ConcurrentSkipListMap.class;
    }

    /** A copy that keeps {@code map}'s key matching; a sorted copy builds, and is put back, in linear time. */
    private static <K, V> Map<K, V> copyOf(Map<K, V> map) {
        if (map instanceof SortedMap) {
            return new TreeMap<>((SortedMap<K, V>) map);
        }
        return map instanceof IdentityHashMap ? new IdentityHashMap<>(map) : new LinkedHashMap<>(map);
    }

    // ===== ConcurrentMap methods (the wrapped map's own, through the Map defaults where not overridden) =====
    
    /**
     * If the specified key is not already associated with a value,
     * associate it with the given value.
     * <p>
     * Does not mark the key as accessed since this is a write operation.
     * Delegates to the wrapped map's own method, so it is as atomic as that map makes it.
     *
     * @param key key with which the specified value is to be associated
     * @param value value to be associated with the specified key
     * @return the previous value associated with the specified key, or {@code null}
     *         if there was no mapping for the key
     * @throws UnsupportedOperationException if the wrapped map does not support it
     */
    public V putIfAbsent(K key, V value) {
        return internalMap.putIfAbsent(key, value);
    }

    /**
     * Removes the entry for a key only if currently mapped to a given value.
     * Also removes the key from the set of accessed keys if removal succeeds.
     * Delegates to the wrapped map's own method, so it is as atomic as that map makes it.
     *
     * @param key key with which the specified value is associated
     * @param value value expected to be associated with the specified key
     * @return {@code true} if the value was removed
     * @throws UnsupportedOperationException if the wrapped map does not support it
     */
    public boolean remove(Object key, Object value) {
        boolean removed = internalMap.remove(key, value);
        if (removed) {
            readKeys.remove(key);
        }
        return removed;
    }

    /**
     * Replaces the entry for a key only if currently mapped to a given value.
     * Delegates to the wrapped map's own method, so it is as atomic as that map makes it.
     *
     * @param key key with which the specified value is associated
     * @param oldValue value expected to be associated with the specified key
     * @param newValue value to be associated with the specified key
     * @return {@code true} if the value was replaced
     * @throws UnsupportedOperationException if the wrapped map does not support it
     */
    public boolean replace(K key, V oldValue, V newValue) {
        return internalMap.replace(key, oldValue, newValue);
    }

    /**
     * Replaces the entry for a key only if currently mapped to some value.
     * Delegates to the wrapped map's own method, so it is as atomic as that map makes it.
     *
     * @param key key with which the specified value is associated
     * @param value value to be associated with the specified key
     * @return the previous value associated with the specified key, or {@code null}
     *         if there was no mapping for the key
     * @throws UnsupportedOperationException if the wrapped map does not support it
     */
    public V replace(K key, V value) {
        return internalMap.replace(key, value);
    }

    // ===== Java 8+ Map methods with tracking =====
    
    /**
     * If the specified key is not already associated with a value,
     * attempts to compute its value using the given mapping function
     * and enters it into this map unless null.
     * Marks the key as accessed since this involves reading the current value.
     *
     * @param key key with which the specified value is to be associated
     * @param mappingFunction the function to compute a value
     * @return the current (existing or computed) value associated with
     *         the specified key, or null if the computed value is null
     */
    public V computeIfAbsent(K key, Function<? super K, ? extends V> mappingFunction) {
        V result = internalMap.computeIfAbsent(key, mappingFunction);
        markRead(key);
        return result;
    }

    /**
     * If the value for the specified key is present and non-null, attempts to
     * compute a new mapping given the key and its current mapped value.
     * Only marks the key as accessed if it was actually present in the map.
     *
     * @param key key with which the specified value is to be associated
     * @param remappingFunction the function to compute a value
     * @return the new value associated with the specified key, or null if none
     */
    public V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        final boolean[] remapped = {false};
        V result = internalMap.computeIfPresent(key, (k, v) -> {
            remapped[0] = true;
            return remappingFunction.apply(k, v);
        });
        if (remapped[0] || internalMap.containsKey(key)) {
            markRead(key);
        }
        return result;
    }

    /**
     * Attempts to compute a mapping for the specified key and its current
     * mapped value (or null if there is no current mapping).
     * Marks the key as accessed since this involves reading the current value.
     *
     * @param key key with which the specified value is to be associated
     * @param remappingFunction the function to compute a value
     * @return the new value associated with the specified key, or null if none
     */
    public V compute(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        V result = internalMap.compute(key, remappingFunction);
        markRead(key);
        return result;
    }

    /**
     * If the specified key is not already associated with a value or is
     * associated with null, associates it with the given non-null value.
     * Otherwise, replaces the associated value with the results of the given
     * remapping function, or removes if the result is null.
     * Marks the key as accessed since this involves reading the current value.
     *
     * @param key key with which the resulting value is to be associated
     * @param value the non-null value to be merged with the existing value
     * @param remappingFunction the function to recompute a value if present
     * @return the new value associated with the specified key, or null if no
     *         value is associated with the key
     */
    public V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
        V result = internalMap.merge(key, value, remappingFunction);
        markRead(key);
        return result;
    }

    /**
     * Returns the value to which the specified key is mapped, or
     * {@code defaultValue} if this map contains no mapping for the key.
     * Marks the key as accessed.
     *
     * @param key the key whose associated value is to be returned
     * @param defaultValue the default mapping of the key
     * @return the value to which the specified key is mapped, or
     *         {@code defaultValue} if this map contains no mapping for the key
     */
    public V getOrDefault(Object key, V defaultValue) {
        V result = internalMap.getOrDefault(key, defaultValue);
        markRead(key);
        return result;
    }

    /**
     * Performs the given action for each entry in this map until all entries
     * have been processed or the action throws an exception.
     *
     * @param action The action to be performed for each entry
     */
    public void forEach(BiConsumer<? super K, ? super V> action) {
        internalMap.forEach(action);
    }

    /**
     * Replaces each entry's value with the result of invoking the given
     * function on that entry until all entries have been processed or the
     * function throws an exception.
     *
     * @param function the function to apply to each entry
     */
    public void replaceAll(BiFunction<? super K, ? super V, ? extends V> function) {
        internalMap.replaceAll(function);
    }

    // ===== NavigableMap methods (available when backing map supports them) =====
    
    /**
     * Returns a key-value mapping associated with the greatest key strictly less
     * than the given key, or null if there is no such key.
     * Marks the returned key as accessed if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param key the key
     * @return an entry with the greatest key less than key, or null if no such key
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public Map.Entry<K, V> lowerEntry(K key) {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        Map.Entry<K, V> entry = asNavigable.lowerEntry(key);
        if (entry != null) {
            markRead(entry.getKey());
        }
        return entry;
    }

    /**
     * Returns the greatest key strictly less than the given key, or null if no such key.
     * Marks the returned key as accessed if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param key the key
     * @return the greatest key less than key, or null if no such key
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public K lowerKey(K key) {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        K result = asNavigable.lowerKey(key);
        if (result != null) {
            markRead(result);
        }
        return result;
    }

    /**
     * Returns a key-value mapping associated with the greatest key less than or
     * equal to the given key, or null if there is no such key.
     * Marks the returned key as accessed if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param key the key
     * @return an entry with the greatest key less than or equal to key, or null if no such key
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public Map.Entry<K, V> floorEntry(K key) {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        Map.Entry<K, V> entry = asNavigable.floorEntry(key);
        if (entry != null) {
            markRead(entry.getKey());
        }
        return entry;
    }

    /**
     * Returns the greatest key less than or equal to the given key, or null if no such key.
     * Marks the returned key as accessed if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param key the key
     * @return the greatest key less than or equal to key, or null if no such key
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public K floorKey(K key) {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        K result = asNavigable.floorKey(key);
        if (result != null) {
            markRead(result);
        }
        return result;
    }

    /**
     * Returns a key-value mapping associated with the least key greater than or
     * equal to the given key, or null if there is no such key.
     * Marks the returned key as accessed if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param key the key
     * @return an entry with the least key greater than or equal to key, or null if no such key
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public Map.Entry<K, V> ceilingEntry(K key) {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        Map.Entry<K, V> entry = asNavigable.ceilingEntry(key);
        if (entry != null) {
            markRead(entry.getKey());
        }
        return entry;
    }

    /**
     * Returns the least key greater than or equal to the given key, or null if no such key.
     * Marks the returned key as accessed if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param key the key
     * @return the least key greater than or equal to key, or null if no such key
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public K ceilingKey(K key) {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        K result = asNavigable.ceilingKey(key);
        if (result != null) {
            markRead(result);
        }
        return result;
    }

    /**
     * Returns a key-value mapping associated with the least key strictly greater
     * than the given key, or null if there is no such key.
     * Marks the returned key as accessed if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param key the key
     * @return an entry with the least key greater than key, or null if no such key
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public Map.Entry<K, V> higherEntry(K key) {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        Map.Entry<K, V> entry = asNavigable.higherEntry(key);
        if (entry != null) {
            markRead(entry.getKey());
        }
        return entry;
    }

    /**
     * Returns the least key strictly greater than the given key, or null if no such key.
     * Marks the returned key as accessed if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param key the key
     * @return the least key greater than key, or null if no such key
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public K higherKey(K key) {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        K result = asNavigable.higherKey(key);
        if (result != null) {
            markRead(result);
        }
        return result;
    }

    /**
     * Returns a key-value mapping associated with the least key in this map,
     * or null if the map is empty.
     * Marks the returned key as accessed if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @return an entry with the least key, or null if this map is empty
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public Map.Entry<K, V> firstEntry() {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        Map.Entry<K, V> entry = asNavigable.firstEntry();
        if (entry != null) {
            markRead(entry.getKey());
        }
        return entry;
    }

    /**
     * Returns a key-value mapping associated with the greatest key in this map,
     * or null if the map is empty.
     * Marks the returned key as accessed if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @return an entry with the greatest key, or null if this map is empty
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public Map.Entry<K, V> lastEntry() {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        Map.Entry<K, V> entry = asNavigable.lastEntry();
        if (entry != null) {
            markRead(entry.getKey());
        }
        return entry;
    }

    /**
     * Removes and returns a key-value mapping associated with the least key
     * in this map, or null if the map is empty.
     * Removes the key from tracked keys if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @return the removed first entry of this map, or null if this map is empty
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public Map.Entry<K, V> pollFirstEntry() {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        Map.Entry<K, V> entry = asNavigable.pollFirstEntry();
        if (entry != null) {
            readKeys.remove(entry.getKey());
        }
        return entry;
    }

    /**
     * Removes and returns a key-value mapping associated with the greatest key
     * in this map, or null if the map is empty.
     * Removes the key from tracked keys if present.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @return the removed last entry of this map, or null if this map is empty
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public Map.Entry<K, V> pollLastEntry() {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        Map.Entry<K, V> entry = asNavigable.pollLastEntry();
        if (entry != null) {
            readKeys.remove(entry.getKey());
        }
        return entry;
    }

    /**
     * Returns a NavigableSet view of the keys contained in this map.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @return a navigable set view of the keys in this map
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public NavigableSet<K> navigableKeySet() {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        return asNavigable.navigableKeySet();
    }

    /**
     * Returns a reverse order NavigableSet view of the keys contained in this map.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @return a reverse order navigable set view of the keys in this map
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public NavigableSet<K> descendingKeySet() {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        return asNavigable.descendingKeySet();
    }

    /**
     * Returns a view of the portion of this map whose keys range from fromKey to toKey.
     * Available when the backing map is a {@link ConcurrentNavigableMap}.
     *
     * @param fromKey low endpoint of the keys in the returned map
     * @param fromInclusive true if the low endpoint is to be included in the returned view
     * @param toKey high endpoint of the keys in the returned map
     * @param toInclusive true if the high endpoint is to be included in the returned view
     * @return a view of the portion of this map whose keys range from fromKey to toKey
     * @throws UnsupportedOperationException if the wrapped map doesn't support ConcurrentNavigableMap operations
     */
    public TrackingMap<K, V> subMap(K fromKey, boolean fromInclusive, K toKey, boolean toInclusive) {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        NavigableMap<K, V> subMap = asNavigable.subMap(fromKey, fromInclusive, toKey, toInclusive);
        return new TrackingMap<>(subMap, readKeys);
    }

    /**
     * Returns a view of the portion of this map whose keys are less than (or
     * equal to, if inclusive is true) toKey.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param toKey high endpoint of the keys in the returned map
     * @param inclusive true if the high endpoint is to be included in the returned view
     * @return a view of the portion of this map whose keys are less than toKey
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public TrackingMap<K, V> headMap(K toKey, boolean inclusive) {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        NavigableMap<K, V> headMap = asNavigable.headMap(toKey, inclusive);
        return new TrackingMap<>(headMap, readKeys);
    }

    /**
     * Returns a view of the portion of this map whose keys are greater than (or
     * equal to, if inclusive is true) fromKey.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param fromKey low endpoint of the keys in the returned map
     * @param inclusive true if the low endpoint is to be included in the returned view
     * @return a view of the portion of this map whose keys are greater than fromKey
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public TrackingMap<K, V> tailMap(K fromKey, boolean inclusive) {
        if (asNavigable == null) {
            throw new UnsupportedOperationException("Wrapped map does not support NavigableMap operations");
        }
        NavigableMap<K, V> tailMap = asNavigable.tailMap(fromKey, inclusive);
        return new TrackingMap<>(tailMap, readKeys);
    }

    // ===== SortedMap methods =====
    
    /**
     * Returns the comparator used to order the keys in this map, or null
     * if this map uses the natural ordering of its keys.
     * Available when the backing map is a {@link SortedMap}.
     *
     * @return the comparator used to order the keys in this map, or null
     * @throws UnsupportedOperationException if the wrapped map doesn't support SortedMap operations
     */
    public java.util.Comparator<? super K> comparator() {
        if (asSorted == null) {
            throw new UnsupportedOperationException("Wrapped map does not support SortedMap operations");
        }
        return asSorted.comparator();
    }

    /**
     * Returns a view of the portion of this map whose keys range from fromKey,
     * inclusive, to toKey, exclusive.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param fromKey low endpoint (inclusive) of the keys in the returned map
     * @param toKey high endpoint (exclusive) of the keys in the returned map
     * @return a view of the portion of this map whose keys range from fromKey to toKey
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public TrackingMap<K, V> subMap(K fromKey, K toKey) {
        return subMap(fromKey, true, toKey, false);
    }

    /**
     * Returns a view of the portion of this map whose keys are strictly less than toKey.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param toKey high endpoint (exclusive) of the keys in the returned map
     * @return a view of the portion of this map whose keys are less than toKey
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public TrackingMap<K, V> headMap(K toKey) {
        return headMap(toKey, false);
    }

    /**
     * Returns a view of the portion of this map whose keys are greater than or equal to fromKey.
     * Available when the backing map is a {@link NavigableMap}.
     *
     * @param fromKey low endpoint (inclusive) of the keys in the returned map
     * @return a view of the portion of this map whose keys are greater than or equal to fromKey
     * @throws UnsupportedOperationException if the wrapped map doesn't support NavigableMap operations
     */
    public TrackingMap<K, V> tailMap(K fromKey) {
        return tailMap(fromKey, true);
    }

    /**
     * Returns the first (lowest) key currently in this map.
     * Marks the returned key as accessed.
     * Available when the backing map is a {@link SortedMap}.
     *
     * @return the first (lowest) key currently in this map
     * @throws UnsupportedOperationException if the wrapped map doesn't support SortedMap operations
     */
    public K firstKey() {
        if (asSorted == null) {
            throw new UnsupportedOperationException("Wrapped map does not support SortedMap operations");
        }
        K result = asSorted.firstKey();
        if (result != null) {
            markRead(result);
        }
        return result;
    }

    /**
     * Returns the last (highest) key currently in this map.
     * Marks the returned key as accessed.
     * Available when the backing map is a {@link SortedMap}.
     *
     * @return the last (highest) key currently in this map
     * @throws UnsupportedOperationException if the wrapped map doesn't support SortedMap operations
     */
    public K lastKey() {
        if (asSorted == null) {
            throw new UnsupportedOperationException("Wrapped map does not support SortedMap operations");
        }
        K result = asSorted.lastKey();
        if (result != null) {
            markRead(result);
        }
        return result;
    }

    /**
     * The keys read of a map that is neither concurrent nor compared by identity: a hash set, which finds a key as
     * {@link HashSet} does, by hash and equals, and holds up to {@value #MOST} keys in one array, at most half full. A
     * map is often read a few keys at a time and then let go, and a HashSet makes a map, a table, and a node for each
     * key. Past {@value #MOST} keys a HashSet takes over, which keys made to share one hash do not slow down as much.
     */
    private static final class ReadKeys extends AbstractSet<Object> implements Serializable {
        private static final int MOST = 256;
        private static final Object NULL = new Object();
        private final int mapSize;
        private Object[] slots = new Object[32];           // null: a free slot; NULL: the null key
        private int count;
        private Set<Object> many;                          // once set, holds the keys in place of the slots

        ReadKeys(int mapSize) {
            this.mapSize = mapSize;
        }

        /** The slot that holds {@code key}, or the free one where it belongs, or -1 (see {@link #search}). */
        private static int slotOf(Object key, Object[] slots) {
            // The multiplication spreads hashes that differ in a few bits only, as those of similar names do
            int slot = ((key.hashCode() * 0x9E3779B9) >>> 16) & (slots.length - 1);
            Object held = slots[slot];
            return held == key || held == null ? slot : search(key, slots, slot);
        }

        /**
         * The search from {@code slot} on, for a key its first slot does not settle. Apart from slotOf(), which is
         * small enough to be inlined without it. -1: other keys hold every slot. Only threads that read a map that is
         * not synchronized at the same time can bring that about; they may lose a read, but must not search forever.
         */
        private static int search(Object key, Object[] slots, int slot) {
            int hash = key.hashCode();
            int mask = slots.length - 1;
            for (int probes = 0; probes <= mask; probes++) {
                Object held = slots[slot];
                if (held == null || held == key || (held.hashCode() == hash && key.equals(held))) {
                    return slot;
                }
                slot = (slot + 1) & mask;
            }
            return -1;
        }

        /** What keysUsed() returns can be serialized, and any release can read a HashSet. */
        private Object writeReplace() {
            return new HashSet<>(this);
        }

        private static Object mask(Object key) {
            return key == null ? NULL : key;
        }

        private static Object unmask(Object held) {
            return held == NULL ? null : held;
        }

        @Override
        public boolean contains(Object key) {
            if (many != null) {
                return many.contains(key);
            }
            Object[] table = slots;
            int slot = slotOf(mask(key), table);
            return slot >= 0 && table[slot] != null;
        }

        @Override
        public boolean add(Object key) {
            if (many != null) {
                return !many.contains(key) && many.add(key);        // most are there, and add() would write
            }
            Object[] table = slots;
            int slot = slotOf(mask(key), table);
            if (slot >= 0 && table[slot] != null) {
                return false;
            }
            if (slot < 0) {
                moveToHashSet(table);
                return many.add(key);
            }
            table[slot] = mask(key);
            if (++count > table.length / 2) {
                if (count > MOST) {
                    moveToHashSet(table);
                } else {
                    refill(table, 4 * table.length, -1);
                }
            }
            return true;
        }

        /** Files the keys of {@code table}, but for the one in slot {@code except}, in a new array. */
        private void refill(Object[] table, int length, int except) {
            Object[] filled = new Object[length];
            int filed = 0;
            for (int i = 0; i < table.length; i++) {
                if (i != except && table[i] != null) {
                    filled[slotOf(table[i], filled)] = table[i];
                    filed++;
                }
            }
            slots = filled;
            count = filed;
        }

        private void moveToHashSet(Object[] table) {
            // Pre-size for up to PRESIZE_LIMIT keys, with load-factor headroom (capacity = size/0.75 + 1), so
            // tracking every key of a fully-read map that size never rehashes. A larger map's set grows as its keys
            // are read: pre-sizing for a million entries would allocate a 2M-slot table.
            Set<Object> keys = new HashSet<>(Math.max(2 * MOST, (int) (Math.min(mapSize, PRESIZE_LIMIT) / 0.75f) + 1));
            for (Object held : table) {
                if (held != null) {
                    keys.add(unmask(held));
                }
            }
            many = keys;
        }

        @Override
        public boolean remove(Object key) {
            if (many != null) {
                return many.remove(key);
            }
            Object[] table = slots;
            int slot = slotOf(mask(key), table);
            if (slot < 0 || table[slot] == null) {
                return false;
            }
            // A key past its first slot is found by walking there from it, so the others are filed again
            refill(table, table.length, slot);
            return true;
        }

        @Override
        public void clear() {
            if (many != null) {
                many.clear();
            } else {
                slots = new Object[slots.length];
                count = 0;
            }
        }

        @Override
        public int size() {
            return many != null ? many.size() : count;
        }

        @Override
        public Iterator<Object> iterator() {
            return many != null ? many.iterator() : new SlotIterator();
        }

        /** Walks the slots as they were when it was made: a removal files the keys that are left in new ones. */
        private final class SlotIterator implements Iterator<Object> {
            private final Object[] table = slots;
            private int expected = count;
            private int next = -1;
            private Object last;

            SlotIterator() {
                advance();
            }

            private void advance() {
                do {
                    next++;
                } while (next < table.length && table[next] == null);
            }

            @Override
            public boolean hasNext() {
                return next < table.length;
            }

            @Override
            public Object next() {
                if (count != expected) {
                    throw new ConcurrentModificationException();
                }
                if (next >= table.length) {
                    throw new NoSuchElementException();
                }
                last = table[next];
                advance();
                return unmask(last);
            }

            @Override
            public void remove() {
                if (last == null) {
                    throw new IllegalStateException();
                }
                if (count != expected) {
                    throw new ConcurrentModificationException();
                }
                ReadKeys.this.remove(unmask(last));
                expected = count;
                last = null;
            }
        }
    }
}
