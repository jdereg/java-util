package com.cedarsoftware.util;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.AbstractCollection;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.ConcurrentModificationException;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * A memory-efficient {@code Map} implementation that adapts its internal storage structure
 * to minimize memory usage while maintaining excellent performance.
 *
 * <h2>Creating a CompactMap</h2>
 * Most applications should create one of the provided subclasses
 * ({@link CompactLinkedMap}, {@link CompactCIHashMap}, or
 * {@link CompactCILinkedMap}) or extend {@code CompactMap} and override
 * its configuration methods. The builder pattern can also be used for
 * custom configurations.
 *
 * <h3>Using the Builder Pattern</h3>
 * <pre>{@code
 * // Create a case-insensitive, sorted CompactMap
 * CompactMap<String, Object> map = CompactMap.<String, Object>builder()
 *     .caseSensitive(false)
 *     .sortedOrder()
 *     .compactSize(80)
 *     .build();
 *
 * // Create a CompactMap with insertion ordering
 * CompactMap<String, Object> ordered = CompactMap.<String, Object>builder()
 *     .insertionOrder()
 *     .mapType(LinkedHashMap.class)
 *     .build();
 * }</pre>
 *
 * <h3>Type Inference and Builder Usage</h3>
 * Note the type witness ({@code <String, Object>}) in the example above.  When using the builder pattern
 * with method chaining, you may need to provide a type witness to help Java's type inference:
 *
 * <pre>{@code
 * // Alternative approach without type witness
 * Builder<String, Object> builder = CompactMap.builder();
 * CompactMap<String, Object> map2 = builder
 *     .caseSensitive(false)
 *     .sortedOrder()
 *     .build();
 * }</pre>
 *
 * The type witness ({@code <String, Object>}) is required due to Java's type inference
 * limitations when method chaining directly from the builder() method. If you find the
 * type witness syntax cumbersome, you can split the builder creation and configuration
 * into separate statements as shown in the second example above.
 *
 * <h3>2. Using Constructor</h3>
 * <pre>{@code
 * // Creates a default CompactMap that scales based on size
 * CompactMap<String, Object> map = new CompactMap<>();
 *
 * // Creates a CompactMap initialized with entries from another map
 * CompactMap<String, Object> copy = new CompactMap<>(existingMap);
 * }</pre>
 *
 * In the examples above, the behavior of the CompactMap will be that of a HashMap,
 * while using the minimal amount of memory possible to hold the contents. The CompactMap
 * has only one instance variable.
 *
 * <h2>Configuration Options</h2>
 * When using the Builder pattern, the following options are available:
 * <table border="1" cellpadding="5" summary="Builder Options">
 *   <tr><th>Method</th><th>Description</th><th>Default</th></tr>
 *   <tr>
 *     <td>{@code caseSensitive(boolean)}</td>
 *     <td>Controls case sensitivity for string keys</td>
 *     <td>true</td>
 *   </tr>
 *   <tr>
 *     <td>{@code compactSize(int)}</td>
 *     <td>Maximum size before switching to backing map</td>
 *     <td>50</td>
 *   </tr>
 *   <tr>
 *     <td>{@code mapType(Class)}</td>
 *     <td>Type of backing map when size exceeds compact size (must originate
 *         from {@code java.util.*}, {@code java.util.concurrent.*}, or
 *         {@code com.cedarsoftware.util.*})</td>
 *     <td>HashMap.class</td>
 *   </tr>
 *   <tr>
 *     <td>{@code singleValueKey(K)}</td>
 *     <td>Special key that enables optimized storage when map contains only one entry with this key</td>
 *     <td>"id"</td>
 *   </tr>
 *   <tr>
 *     <td>{@code sourceMap(Map)}</td>
 *     <td>Initializes the CompactMap with entries from the provided map</td>
 *     <td>null</td>
 *   </tr>
 *   <tr>
 *     <td>{@code sortedOrder()}</td>
 *     <td>Maintains keys in sorted order</td>
 *     <td>unordered</td>
 *   </tr>
 *   <tr>
 *     <td>{@code reverseOrder()}</td>
 *     <td>Maintains keys in reverse order</td>
 *     <td>unordered</td>
 *   </tr>
 *   <tr>
 *     <td>{@code insertionOrder()}</td>
 *     <td>Maintains keys in insertion order</td>
 *     <td>unordered</td>
 *   </tr>
 * </table>
 *
 * <h3>Example with Additional Properties</h3>
 * <pre>{@code
 * CompactMap<String, Object> map = CompactMap.builder()
 *     .caseSensitive(false)
 *     .sortedOrder()
 *     .compactSize(80)
 *     .singleValueKey("uuid")    // Optimize storage for single entry with key "uuid"
 *     .sourceMap(existingMap)    // Initialize with existing entries
 *     .build();
 * }</pre>
 *
 * <h2>Internal Storage States</h2>
 * As elements are added to or removed from the map, it transitions through different internal states
 * to optimize memory usage:
 *
 * <table border="1" cellpadding="5" summary="Internal States">
 *   <tr>
 *     <th>State</th>
 *     <th>Condition</th>
 *     <th>Storage</th>
 *     <th>Size Range</th>
 *   </tr>
 *   <tr>
 *     <td>Empty</td>
 *     <td>{@code val == EMPTY_MAP}</td>
 *     <td>Sentinel value</td>
 *     <td>0</td>
 *   </tr>
 *   <tr>
 *     <td>Single Entry</td>
 *     <td>Direct value or Entry</td>
 *     <td>Optimized single value storage</td>
 *     <td>1</td>
 *   </tr>
 *   <tr>
 *     <td>Compact Array</td>
 *     <td>{@code val} is Object[]</td>
 *     <td>Array with alternating keys/values</td>
 *     <td>2 to compactSize</td>
 *   </tr>
 *   <tr>
 *     <td>Backing Map</td>
 *     <td>{@code val} is Map</td>
 *     <td>Standard Map implementation</td>
 *     <td>> compactSize</td>
 *   </tr>
 * </table>
 *
 * <h2>Implementation Note</h2>
 * <p>This class uses a pre-compiled bytecode template to create specialized implementations
 * based on the configuration options. When a CompactMap is first created with a specific
 * combination of options (case sensitivity, ordering, map type, etc.), a custom class
 * is generated by patching the bytecode template and cached to provide optimal performance
 * for that configuration. This approach works on both JDK and JRE (no runtime compilation required).
 * This is an implementation detail that is transparent to users of the class.</p>
 *
 * <p>The generated class names use a SHA-1 hash of the configuration settings. The configuration
 * is serialized to a canonical string format, hashed, and the first 16 hex digits are used
 * as the class name suffix. For example:</p>
 * <ul>
 *   <li>{@code CompactMap$a1b2c3d4e5f67890} - A unique hash identifying a specific configuration
 *       (e.g., case-sensitive, HashMap backing, compact size 50, "id" single key, unordered)</li>
 *   <li>{@code CompactMap$fedcba9876543210} - Another unique hash for a different configuration
 *       (e.g., case-insensitive, TreeMap backing, compact size 100, sorted ordering)</li>
 * </ul>
 *
 * <p>This hash-based naming ensures unique class names for each configuration combination
 * while keeping names compact and avoiding special characters that could cause issues
 * with class loading or serialization.</p>
 * <p>Note: As elements are removed, the map will transition back through these states
 * in reverse order to maintain optimal memory usage.</p>
 *
 * <p>While subclassing CompactMap is still supported for backward compatibility,
 * it is recommended to use the Builder pattern for new implementations.</p>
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
@SuppressWarnings("unchecked")
public class CompactMap<K, V> implements Map<K, V> {
    private static final Object EMPTY_MAP = new Object();

    // Constants for option keys
    public static final String COMPACT_SIZE = "compactSize";
    public static final String CASE_SENSITIVE = "caseSensitive";
    public static final String MAP_TYPE = "mapType";
    public static final String SINGLE_KEY = "singleKey";
    public static final String SOURCE_MAP = "source";
    public static final String ORDERING = "ordering";

    // Constants for ordering options
    public static final String UNORDERED = "unordered";
    public static final String SORTED = "sorted";
    public static final String INSERTION = "insertion";
    public static final String REVERSE = "reverse";

    // Default values
    /**
     * Default threshold for switching from the internal compact array
     * representation to the backing {@code Map}.  Empirical testing shows
     * a value of 50 offers good performance with strong memory savings.
     */
    public static final int DEFAULT_COMPACT_SIZE = 50;
    public static final boolean DEFAULT_CASE_SENSITIVE = true;
    public static final Class<? extends Map> DEFAULT_MAP_TYPE = HashMap.class;
    public static final String DEFAULT_SINGLE_KEY = "id";
    /**
     * Packages allowed when specifying a custom backing map type.
     */
    private static final Set<String> ALLOWED_MAP_PACKAGES = CollectionUtilities.setOf(
            "java.util",
            "java.util.concurrent",
            "com.cedarsoftware.util",
            "com.cedarsoftware.io");
    private static final String INNER_MAP_TYPE = "innerMapType";
    private static final TemplateClassLoader templateClassLoader = new TemplateClassLoader(ClassUtilities.getClassLoader(CompactMap.class));
    private static final Map<String, ReentrantLock> CLASS_LOCKS = new ConcurrentHashMap<>();

    private static final Logger LOG = Logger.getLogger(CompactMap.class.getName());
    static {
        LoggingConfig.init();
    }

    /**
     * System property bounding compactSize (default 256). The array is scanned on every lookup and copied on every
     * insert, so a larger one only makes a map slower -- at 256 entries a lookup takes about 0.1 µs (0.34 µs
     * case-insensitive) against 3 ns in a HashMap; CompactMap pays off for maps of a few dozen entries or fewer -- and
     * json-io reads the compact size from the document it parses, which must not be able to make every insert copy
     * millions of entries. A larger compact size is clipped to the maximum, and that is logged once.
     */
    public static final String MAX_COMPACT_SIZE_PROPERTY = "compactmap.max.compact.size";

    /**
     * System property bounding the configurations the builder generates a class for (default 1,000). Each is a class
     * that is never unloaded, and json-io reads the configuration from the document it parses, which must not be able
     * to fill the JVM with classes. Past the maximum, a new configuration keeps what decides a map's behavior -- case
     * sensitivity, ordering, map type -- and takes the default compact size and single-value key, which decide only
     * how it stores its entries; that is logged once.
     */
    public static final String MAX_CONFIGURATIONS_PROPERTY = "compactmap.max.configurations";

    private static final int DEFAULT_MAX_COMPACT_SIZE = 256;
    private static final int DEFAULT_MAX_CONFIGURATIONS = 1000;
    private static final AtomicBoolean COMPACT_SIZE_CLIPPED_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean CONFIGURATIONS_CAPPED_LOGGED = new AtomicBoolean();

    private static int limitFromProperty(String property, int defaultValue) {
        String text = System.getProperty(property);
        if (text != null) {
            try {
                int value = Integer.parseInt(text.trim());
                if (value >= 2) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // the default applies
            }
        }
        return defaultValue;
    }

    /** For tests: the limits log again. */
    static void resetLimitLogs() {
        COMPACT_SIZE_CLIPPED_LOGGED.set(false);
        CONFIGURATIONS_CAPPED_LOGGED.set(false);
    }

    /** For tests: how many configurations have a generated class. */
    static int generatedConfigurationCount() {
        return templateClassLoader.definedClassCount();
    }

    /**
     * Per class: whether it is a legacy subclass, one written by a user of CompactMap, or a class the builder
     * generated (those are named "com.cedarsoftware.util.CompactMap$..."). This is the only configuration question
     * that does real work (string operations on the class name); the others (isCaseInsensitive, compactSize,
     * getOrdering) return constants and are already fast.
     * Kept in the class itself (a ClassValue of JDK types, which pins no class loader); these three were
     * ClassValueMaps.
     */
    private static final ClassValue<Boolean> LEGACY_CONSTRUCTED = new ClassValue<Boolean>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return !type.getName().startsWith("com.cedarsoftware.util.CompactMap$");
        }
    };

    /**
     * Per-class cache of the iteration sort decision: 0 = no sort needed at iteration
     * time (all non-legacy classes, and legacy classes with a non-sorted backing map),
     * 1 = sorted natural order, 2 = sorted reverse order. Computing it for legacy
     * classes requires instantiating a throwaway map via getNewMap() just to inspect
     * it — previously paid on every iterator creation. Assumes a legacy subclass's
     * getNewMap() returns a consistent map type, the same assumption the constructor
     * validation and state-transition logic already make. Storing 0 for non-legacy
     * classes lets the iterator-creation hot path decide with a single cache probe. It takes an instance, so
     * each class holds a slot (-1 until known) that its first iterator fills.
     */
    private static final ClassValue<AtomicInteger> LEGACY_SORT_INFO = new ClassValue<AtomicInteger>() {
        @Override
        protected AtomicInteger computeValue(Class<?> type) {
            return new AtomicInteger(-1);
        }
    };

    /**
     * Per legacy class: the order its backing map keeps keys in when that map is a SortedMap -- its comparator, or
     * natural order -- else NO_KEY_ORDER; empty until first asked (working it out takes an instance). In its backing
     * map such a class finds keys by that order: BigDecimal 1.0 and 1.00 are one key, and so are any two keys a
     * custom comparator calls equal. Its array found them by equality, and sorted them for iteration by
     * CompactMapComparator, whatever the backing map's comparator. The value lives on the subclass itself, so it
     * keeps no class loader alive.
     */
    private static final ClassValue<AtomicReference<Comparator<Object>>> LEGACY_KEY_ORDER =
            new ClassValue<AtomicReference<Comparator<Object>>>() {
                @Override
                protected AtomicReference<Comparator<Object>> computeValue(Class<?> type) {
                    return new AtomicReference<>();
                }
            };
    private static final Comparator<Object> NO_KEY_ORDER = (a, b) -> { throw new UnsupportedOperationException(); };
    @SuppressWarnings("unchecked")
    private static final Comparator<Object> NATURAL_KEY_ORDER = (a, b) -> ((Comparable<Object>) a).compareTo(b);

    /**
     * Per class: whether its backing map refuses a null key (bit 1) or a null value (bit 2), as ConcurrentHashMap
     * and ConcurrentSkipListMap do; -1 until the first null meets this class. The array accepted nulls that the
     * backing map then refused when the map outgrew it: that put threw, and the map could grow no further. A null
     * is now refused at once, in every state, as the backing map would. Found by asking a throwaway backing map.
     */
    private static final ClassValue<AtomicInteger> NULL_POLICY = new ClassValue<AtomicInteger>() {
        @Override
        protected AtomicInteger computeValue(Class<?> type) {
            return new AtomicInteger(-1);
        }
    };
    private static final int REFUSES_NULL_KEYS = 1;
    private static final int REFUSES_NULL_VALUES = 2;

    /**
     * Per class: whether putAll() may write its entries, or read them, where they are kept. Not for a subclass with a
     * put() or an entrySet() of its own, which it is to go through, as AbstractMap.putAll() does.
     */
    private static final ClassValue<Boolean> KEEPS_ENTRIES_ITSELF = new ClassValue<Boolean>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            try {
                return type.getMethod("put", Object.class, Object.class).getDeclaringClass() == CompactMap.class
                        && type.getMethod("entrySet").getDeclaringClass() == CompactMap.class;
            } catch (NoSuchMethodException | LinkageError e) {
                return false;
            }
        }
    };

    /** Per class: whether its backing map is made by CompactCILinkedMap's getNewMap(), and not by one of its own. */
    private static final ClassValue<Boolean> CI_LINKED_BACKING_MAP = new ClassValue<Boolean>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> each = type; each != CompactMap.class; each = each.getSuperclass()) {
                try {
                    each.getDeclaredMethod("getNewMap");
                    return each == CompactCILinkedMap.class;
                } catch (NoSuchMethodException e) {
                    // inherited: ask its superclass
                } catch (LinkageError e) {
                    return false;
                }
            }
            return false;
        }
    };

    private int nullPolicy() {
        AtomicInteger slot = NULL_POLICY.get(getClass());
        int policy = slot.get();
        if (policy < 0) {
            policy = 0;
            Map<Object, Object> probe = (Map<Object, Object>) newBackingMap();
            try {
                probe.put(null, Boolean.TRUE);
            } catch (NullPointerException e) {
                policy |= REFUSES_NULL_KEYS;
            } catch (RuntimeException e) {
                // a map that refuses the probe for another reason says nothing about nulls
            }
            try {
                probe.put("nullPolicyProbe", null);
            } catch (NullPointerException e) {
                policy |= REFUSES_NULL_VALUES;
            } catch (RuntimeException e) {
                // as above
            }
            slot.set(policy);
        }
        return policy;
    }

    private void refuseNullKeyIfBackingMapDoes(Object key) {
        if (key == null && (nullPolicy() & REFUSES_NULL_KEYS) != 0) {
            throw new NullPointerException("This CompactMap's backing map does not accept a null key");
        }
    }

    private void refuseNullValueIfBackingMapDoes(Object value) {
        if (value == null && (nullPolicy() & REFUSES_NULL_VALUES) != 0) {
            throw new NullPointerException("This CompactMap's backing map does not accept a null value");
        }
    }

    /**
     * Per-template-class constructor cache: avoids re-scanning declared constructors
     * on every build() — the json-io factories construct a CompactMap/CompactSet per
     * deserialized instance, so this sits on a hot path. Null when there is none; newMap() then asks again, for
     * the exception.
     */
    private static final ClassValue<Constructor<?>> TEMPLATE_CONSTRUCTORS = new ClassValue<Constructor<?>>() {
        @Override
        protected Constructor<?> computeValue(Class<?> type) {
            try {
                return type.getDeclaredConstructor();
            } catch (NoSuchMethodException e) {
                return null;
            }
        }
    };

    /**
     * The generated class for each builder configuration as the caller wrote it, before validation: a repeated
     * build() skips the validation and the class name -- a SHA-1 of the configuration, encoded in hex -- which took
     * three quarters of its time. The key holds names and strings only, so it keeps no class loader alive, and the
     * cache stops growing at MAX_BUILD_CACHE configurations (many written configurations can share one class).
     */
    private static final Map<BuildKey, Class<?>> BUILT_TEMPLATES = new ConcurrentHashMap<>();
    private static final int MAX_BUILD_CACHE = 4096;

    /**
     * How each generated class makes its backing map, worked out once per class from its configuration. The class's
     * own getNewMap() resolves the map class and its constructor reflectively on every call, which cost about 0.6 µs
     * each time a map outgrew its array.
     */
    private static final ClassValue<Supplier<Map<?, ?>>> BACKING_MAP_FACTORIES = new ClassValue<Supplier<Map<?, ?>>>() {
        @Override
        protected Supplier<Map<?, ?>> computeValue(Class<?> type) {
            return TemplateGenerator.backingMapFactory(type);
        }
    };

    /** A builder configuration as written: the options that pick the generated class. */
    private static final class BuildKey {
        private final Object caseSensitive;
        private final Object compactSize;
        private final String mapType;
        private final String singleKey;
        private final Object ordering;
        private final int hash;

        BuildKey(Map<String, Object> options) {
            caseSensitive = options.get(CASE_SENSITIVE);
            compactSize = options.get(COMPACT_SIZE);
            Object type = options.get(MAP_TYPE);
            mapType = type instanceof Class ? ((Class<?>) type).getName() : type == null ? null : String.valueOf(type);
            Object key = options.get(SINGLE_KEY);
            singleKey = key == null ? null : String.valueOf(key);
            ordering = options.get(ORDERING);
            hash = Objects.hash(caseSensitive, compactSize, mapType, singleKey, ordering);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof BuildKey)) {
                return false;
            }
            BuildKey that = (BuildKey) o;
            return hash == that.hash && Objects.equals(caseSensitive, that.caseSensitive)
                    && Objects.equals(compactSize, that.compactSize) && Objects.equals(mapType, that.mapType)
                    && Objects.equals(singleKey, that.singleKey) && Objects.equals(ordering, that.ordering);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    /**
     * The order a legacy class's SortedMap backing keeps keys in (see {@link #LEGACY_KEY_ORDER}), or null: a builder
     * map, or a legacy class whose backing map is not sorted.
     */
    private Comparator<Object> legacyKeyOrder() {
        Class<?> type = getClass();
        if (type == CompactMap.class || type == CompactLinkedMap.class || type == CompactCILinkedMap.class
                || type == CompactCIHashMap.class || type.getClassLoader() == templateClassLoader) {
            return null;    // the library's own legacy maps are never sorted, and builder maps sort by their ordering
        }
        AtomicReference<Comparator<Object>> slot = LEGACY_KEY_ORDER.get(type);
        Comparator<Object> order = slot.get();
        if (order == null) {
            order = NO_KEY_ORDER;
            Map<K, V> backing = getNewMap();
            if (backing instanceof SortedMap) {
                Comparator<Object> comparator = (Comparator<Object>) ((SortedMap<K, V>) backing).comparator();
                order = comparator == null ? NATURAL_KEY_ORDER : comparator;
            }
            slot.set(order);
        }
        return order == NO_KEY_ORDER ? null : order;
    }

    private int getCachedLegacySortInfo() {
        Class<?> clazz = getClass();
        if (clazz.getClassLoader() == templateClassLoader) {
            return 0;       // a generated template: never legacy, and read on every iterator
        }
        AtomicInteger slot = LEGACY_SORT_INFO.get(clazz);
        int info = slot.get();
        if (info < 0) {
            info = 0;
            if (getCachedLegacyConstructed()) {
                Map<K, V> mapInstance = getNewMap();
                if (mapInstance instanceof SortedMap) {
                    boolean reverse = REVERSE.equals(getOrdering());
                    // Fall back to detecting a reverse comparator when legacy subclasses
                    // did not override getOrdering(): older implementations simply returned
                    // a TreeMap built with Collections.reverseOrder(), so check the
                    // comparator's class name for "reverse" for backward compatibility.
                    if (!reverse) {
                        Comparator<?> legacyComp = ((SortedMap<?, ?>) mapInstance).comparator();
                        if (legacyComp != null) {
                            reverse = legacyComp.getClass().getName().toLowerCase(Locale.ROOT).contains("reverse");
                        }
                    }
                    info = reverse ? 2 : 1;
                }
            }
            slot.set(info);
        }
        return info;
    }

    /**
     * Returns whether this instance was created through legacy subclassing (cached per class).
     * This caches the result of the class name check which would otherwise be computed repeatedly.
     */
    private boolean getCachedLegacyConstructed() {
        return LEGACY_CONSTRUCTED.get(getClass());
    }

    private static boolean isAllowedMapType(Class<?> mapType) {
        String name = mapType.getName();
        for (String prefix : ALLOWED_MAP_PACKAGES) {
            if (name.startsWith(prefix + ".") || name.equals(prefix)) {
                return true;
            }
        }
        return false;
    }

    // The only "state" and why this is a compactMap - one-member variable
    protected Object val = EMPTY_MAP;

    /**
     * Constructs an empty CompactMap with the default configuration.
     * <p>
     * This constructor ensures that the `compactSize()` method returns a value greater than or equal to 2.
     * </p>
     *
     * @throws IllegalStateException if {@link #compactSize()} returns a value less than 2
     */
    public CompactMap() {
        if (compactSize() < 2) {
            throw new IllegalArgumentException("compactSize() must be >= 2");
        }

        // Only check direct subclasses, not our generated classes
        if (getClass() != CompactMap.class && getCachedLegacyConstructed()) {
            Map<K,V> map = getNewMap();
            if (map instanceof CompactMap) {
                throw new IllegalStateException(
                        "Recursive configuration: getNewMap() must not return a CompactMap (got " +
                                map.getClass().getName() + "). Use a standard Map such as HashMap, " +
                                "LinkedHashMap, TreeMap, or CaseInsensitiveMap as the backing map.");
            }
            if (map instanceof SortedMap) {
                SortedMap<?,?> sortedMap = (SortedMap<?,?>)map;
                Comparator<?> comparator = sortedMap.comparator();

                // Check case sensitivity consistency
                if (comparator == String.CASE_INSENSITIVE_ORDER && !isCaseInsensitive()) {
                    throw new IllegalStateException(
                            "Inconsistent configuration: Map uses case-insensitive comparison but isCaseInsensitive() returns false");
                }
            } else if (isCaseInsensitive() && !(map instanceof CaseInsensitiveMap)) {
                // Non-sorted backing map must be CaseInsensitiveMap when isCaseInsensitive() is true,
                // otherwise case-insensitive lookups silently stop working in MAP state.
                throw new IllegalStateException(
                        "Inconsistent configuration: isCaseInsensitive() returns true but getNewMap() returns " +
                                map.getClass().getName() + " which does not support case-insensitive lookups. " +
                                "Override getNewMap() to return a CaseInsensitiveMap, or use the builder pattern.");
            }
        }
    }

    /**
     * Constructs a CompactMap initialized with the entries from the provided map.
     * <p>
     * The entries are copied from the provided map, and the internal representation
     * is determined based on the number of entries and the {@link #compactSize()} threshold.
     * </p>
     *
     * @param other the map whose entries are to be placed in this map
     * @throws NullPointerException if {@code other} is null
     */
    public CompactMap(Map<K, V> other) {
        this();
        putAll(other);
    }

    /**
     * Whether this map is a plain {@code CompactMap} in the default configuration -- compact size 50, case-sensitive,
     * unordered, single-value key "id", a HashMap behind it -- one a serializer can write as an ordinary object of its
     * class and read back by that class's name. A builder map never is, whatever its configuration: its class is
     * generated in a class loader of its own, and no reader can find it by name. json-io wrote
     * {@code CompactMap.builder().build()} under that name and could not read it back; it now writes such a map with
     * its configuration, as it writes every other builder map.
     *
     * @return true for a map that is not a builder map and has the default configuration
     */
    public boolean isDefaultCompactMap() {
        return getClass().getClassLoader() != templateClassLoader && hasDefaultConfiguration();
    }

    /**
     * Whether this map has the default configuration (see {@link #isDefaultCompactMap()}), whether or not a builder
     * made it. A {@link CompactSet} asks this of its map: the set is written under its own class's name.
     */
    boolean hasDefaultConfiguration() {
        // 1. Check that compactSize() is the library default (50)
        if (compactSize() != DEFAULT_COMPACT_SIZE) {
            return false;
        }

        // 2. Check that the map is case-sensitive, meaning isCaseInsensitive() should be false.
        if (isCaseInsensitive()) {
            return false;
        }

        // 3. Check that the ordering is "unordered"
        if (!"unordered".equals(getOrdering())) {
            return false;
        }

        // 4. Check that the single key is "id"
        if (!DEFAULT_SINGLE_KEY.equals(getSingleValueKey())) {
            return false;
        }

        // 5. Check that the backing map is a HashMap.
        return HashMap.class.equals(newBackingMap().getClass());
    }

    /**
     * Returns the number of key-value mappings in this map.
     * <p>
     * If the map contains more than {@link Integer#MAX_VALUE} elements, returns {@link Integer#MAX_VALUE}.
     * </p>
     *
     * @return the number of key-value mappings in this map
     */
    public int size() {
        if (val instanceof Object[]) {   // 2 to compactSize
            return ((Object[]) val).length >> 1;
        } else if (val instanceof Map) {   // > compactSize
            return ((Map<K, V>) val).size();
        } else if (val == EMPTY_MAP) {   // empty
            return 0;
        }
        // size == 1
        return 1;
    }

    /**
     * @return {@code true} if this map contains no key-value mappings; {@code false} otherwise
     */
    public boolean isEmpty() {
        return size() == 0;
    }

    /**
     * Determines whether two keys are equal, considering case sensitivity for String keys.
     *
     * @param key  the first key to compare
     * @param aKey the second key to compare
     * @return {@code true} if the keys are equal based on the comparison rules; {@code false} otherwise
     */
    private boolean areKeysEqual(Object key, Object aKey) {
        if (key instanceof String && aKey instanceof String) {
            return isCaseInsensitive()
                    ? ((String) key).equalsIgnoreCase((String) aKey)
                    : key.equals(aKey);
        }
        return Objects.equals(key, aKey);
    }

    /**
     * Whether {@code key} finds the stored key {@code storedKey}, by the rule the map's lookups follow at every size.
     * A sorted or reverse-ordered map finds keys with its comparator, in its array and in its backing map alike, so
     * keys it compares as equal are one key, as in a TreeMap: BigDecimal 1.0 and 1.00. Any other map uses
     * {@link #areKeysEqual}. Holding one or two entries, a sorted map matched by equality instead: get(1.00) missed
     * 1.0, and put(1.00) left a one-entry array behind. A String key needs no ordering check: the comparator finds
     * two Strings equal exactly when areKeysEqual does (case folded alike when case-insensitive), and a String
     * never equals another class's key.
     */
    private boolean isSameKey(Object key, Object storedKey) {
        if (!(key instanceof String) && sortsKeys(getOrdering())) {
            return CompactMapComparator.get(isCaseInsensitive(), false).compare(key, storedKey) == 0;
        }
        if (areKeysEqual(key, storedKey)) {
            return true;
        }
        Comparator<Object> order = legacyKeyOrder();        // a legacy sorted class matches as its backing map does
        return order != null && order.compare(key, storedKey) == 0;
    }

    /**
     * Whether an ordering keeps keys sorted ({@link #SORTED} or {@link #REVERSE}). The builder stores the constants
     * themselves and literals are interned, so references are compared first; equals() is for a string made at run
     * time.
     */
    private static boolean sortsKeys(String ordering) {
        if (ordering == UNORDERED || ordering == INSERTION) {
            return false;
        }
        return ordering == SORTED || ordering == REVERSE || SORTED.equals(ordering) || REVERSE.equals(ordering);
    }

    /**
     * Index of a key in an array that is not kept sorted, or -1. The case rule is read once per lookup: called for
     * every element, isCaseInsensitive() is a virtual call that cannot be inlined once a JVM has used more than one
     * kind of CompactMap, and it made lookups 2-3 times slower there.
     */
    private int indexOfKey(Object[] entries, Object key) {
        final int len = entries.length;
        if (key instanceof String) {
            final String text = (String) key;
            final boolean caseInsensitive = isCaseInsensitive();
            for (int i = 0; i < len; i += 2) {
                Object k = entries[i];
                if (k instanceof String && (caseInsensitive ? text.equalsIgnoreCase((String) k) : text.equals(k))) {
                    return i;
                }
            }
            return indexByLegacyKeyOrder(entries, key);
        }
        for (int i = 0; i < len; i += 2) {
            if (Objects.equals(key, entries[i])) {
                return i;
            }
        }
        return indexByLegacyKeyOrder(entries, key);
    }

    /**
     * After equality found no key: a legacy class whose backing map is sorted finds keys as that map does, by its
     * comparator. A key found by equality is found by any comparator, so only a miss asks.
     */
    private int indexByLegacyKeyOrder(Object[] entries, Object key) {
        Comparator<Object> order = legacyKeyOrder();
        if (order != null) {
            for (int i = 0; i < entries.length; i += 2) {
                if (order.compare(key, entries[i]) == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * Whether a map of one entry stores the value alone, without its key: only under the single-value key as it is
     * spelled (in a case-insensitive map "ID" is stored with its key, which would otherwise read back as "id"), and
     * only for a value that cannot be taken for another state -- a Map or Object[] (the backing map, the array) or a
     * CompactMapEntry (the stored entry; one from any CompactMap, such as its entrySet() hands out). An entry stored
     * as a value was read as this map's own entry: the map reported that entry's key and value instead.
     */
    private boolean storesValueAlone(Object key, Object value) {
        return Objects.equals(key, getSingleValueKey())
                && !(value instanceof Map || value instanceof Object[] || value instanceof CompactMap.CompactMapEntry);
    }

    /**
     * Returns {@code true} if this map contains a mapping for the specified key.
     *
     * @param key the key whose presence in this map is to be tested
     * @return {@code true} if this map contains a mapping for the specified key; {@code false} otherwise
     */
    public boolean containsKey(Object key) {
        refuseNullKeyIfBackingMapDoes(key);
        if (val instanceof Object[]) {   // 2 to compactSize
            Object[] entries = (Object[]) val;
            String ordering = getOrdering();
            if (SORTED.equals(ordering) || REVERSE.equals(ordering)) {
                Comparator<Object> comp = CompactMapComparator.get(isCaseInsensitive(), REVERSE.equals(ordering));
                return pairBinarySearch(entries, key, comp) >= 0;
            }
            return indexOfKey(entries, key) >= 0;
        } else if (val instanceof Map) {   // > compactSize
            Map<K, V> map = (Map<K, V>) val;
            return map.containsKey(key);
        } else if (val == EMPTY_MAP) {   // empty
            return false;
        }

        // size == 1
        return isSameKey(key, getLogicalSingleKey());
    }

    /**
     * Returns {@code true} if this map maps one or more keys to the specified value.
     *
     * @param value the value whose presence in this map is to be tested
     * @return {@code true} if this map maps one or more keys to the specified value;
     * {@code false} otherwise
     */
    public boolean containsValue(Object value) {
        refuseNullValueIfBackingMapDoes(value);
        if (val instanceof Object[]) {   // 2 to CompactSize
            Object[] entries = (Object[]) val;
            int len = entries.length;
            for (int i = 0; i < len; i += 2) {
                Object aValue = entries[i + 1];
                if (Objects.equals(value, aValue)) {
                    return true;
                }
            }
            return false;
        } else if (val instanceof Map) {   // > compactSize
            Map<K, V> map = (Map<K, V>) val;
            return map.containsValue(value);
        } else if (val == EMPTY_MAP) {   // empty
            return false;
        }

        // size == 1
        return Objects.equals(getLogicalSingleValue(), value);
    }

    /**
     * Returns the value to which the specified key is mapped, or {@code null} if this map contains no mapping for the key.
     * <p>
     * A return value of {@code null} does not necessarily indicate that the map contains no mapping for the key; it is also
     * possible that the map explicitly maps the key to {@code null}.
     * </p>
     *
     * @param key the key whose associated value is to be returned
     * @return the value to which the specified key is mapped, or {@code null} if this map contains no mapping for the key
     */
    public V get(Object key) {
        refuseNullKeyIfBackingMapDoes(key);
        if (val instanceof Object[]) {   // 2 to compactSize
            Object[] entries = (Object[]) val;
            String ordering = getOrdering();
            if (SORTED.equals(ordering) || REVERSE.equals(ordering)) {
                Comparator<Object> comp = CompactMapComparator.get(isCaseInsensitive(), REVERSE.equals(ordering));
                int pairIdx = pairBinarySearch(entries, key, comp);
                return pairIdx >= 0 ? (V) entries[pairIdx * 2 + 1] : null;
            }
            int idx = indexOfKey(entries, key);
            return idx >= 0 ? (V) entries[idx + 1] : null;
        } else if (val instanceof Map) {   // > compactSize
            return ((Map<K, V>) val).get(key);
        } else if (val == EMPTY_MAP) {   // empty
            return null;
        }

        // size == 1
        if (isSameKey(key, getLogicalSingleKey())) {
            return getLogicalSingleValue();
        }
        return null;
    }

    /**
     * Associates the specified value with the specified key in this map.
     * If the map previously contained a mapping for the key, the old value is replaced.
     *
     * @param key   key with which the specified value is to be associated
     * @param value value to be associated with the specified key
     * @return the previous value associated with key, or {@code null} if there was no mapping for key.
     * @throws NullPointerException if the specified key is null and this map does not permit null keys
     * @throws ClassCastException   if the key is of an inappropriate type for this map
     */
    @Override
    public V put(K key, V value) {
        refuseNullKeyIfBackingMapDoes(key);
        refuseNullValueIfBackingMapDoes(value);
        if (val instanceof Object[]) {   // Compact array storage (2 to compactSize)
            return putInCompactArray((Object[]) val, key, value);
        } else if (val instanceof Map) {   // Backing map storage (&gt; compactSize)
            return ((Map<K, V>) val).put(key, value);
        } else if (val == EMPTY_MAP) {   // Empty map
            if (storesValueAlone(key, value)) {
                // Store the value directly for optimized single-entry storage
                val = value;
            } else {
                // Create a CompactMapEntry for the first entry
                val = new CompactMapEntry(key, value);
            }
            return null;
        }
        // Single entry state, handle overwrite, or insertion which transitions the Map to Object[4]
        return handleSingleEntryPut(key, value);
    }

    /**
     * Removes the mapping for the specified key from this map if present.
     */
    @Override
    public V remove(Object key) {
        refuseNullKeyIfBackingMapDoes(key);
        if (val instanceof Object[]) {   // 2 to compactSize
            return removeFromCompactArray(key);
        } else if (val instanceof Map) {   // > compactSize
            return removeFromMap((Map<K, V>) val, key);
        } else if (val == EMPTY_MAP) {   // empty
            return null;
        }
        // size == 1
        return handleSingleEntryRemove(key);
    }

    /**
     * Performs a binary search on an array storing key-value pairs.
     * <p>
     * The array alternates keys and values where keys occupy the even
     * indices. This method searches only the keys using the supplied
     * comparator and returns the pair index using the same semantics as
     * {@link java.util.Arrays#binarySearch(Object[], Object, Comparator)}.
     * </p>
     *
     * @param arr   array containing alternating keys and values
     * @param key   the key to search for
     * @param comp  comparator used for key comparison
     * @return index of the key if found (pair index), otherwise
     *         {@code -(insertionPoint + 1)} where {@code insertionPoint}
     *         is the pair index at which the key should be inserted
     */
    private int pairBinarySearch(Object[] arr, Object key, Comparator<Object> comp) {
        int low = 0;
        int high = (arr.length / 2) - 1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            Object midKey = arr[mid * 2];
            int cmp = comp.compare(key, midKey);
            if (cmp > 0) {
                low = mid + 1;
            } else if (cmp < 0) {
                high = mid - 1;
            } else {
                return mid;
            }
        }
        return -(low + 1);
    }

    /**
     * Adds or updates an entry in the compact array storage.
     * <p>
     * If the key exists, updates its value. If the key is new and there's room to stay as an array (< compactSize),
     * appends the new entry by growing the Object[]. If adding would exceed compactSize(), transitions to map storage.
     * </p>
     *
     * @param entries the current array storage containing alternating keys and values
     * @param key the key to add or update
     * @param value the value to associate with the key
     * @return the previous value associated with the key, or null if the key was not present
     */
    private V putInCompactArray(final Object[] entries, K key, V value) {
        final int len = entries.length;
        String ordering = getOrdering();
        boolean binary = SORTED.equals(ordering) || REVERSE.equals(ordering);
        Comparator<Object> comp = null;
        int pairIndex = -1;

        if (binary) {
            comp = CompactMapComparator.get(isCaseInsensitive(), REVERSE.equals(ordering));
            pairIndex = pairBinarySearch(entries, key, comp);
            if (pairIndex >= 0) {
                int vIdx = pairIndex * 2 + 1;
                V oldValue = (V) entries[vIdx];
                entries[vIdx] = value;
                return oldValue;
            }
            pairIndex = -(pairIndex + 1);
        } else {
            int i = indexOfKey(entries, key);
            if (i >= 0) {
                V oldValue = (V) entries[i + 1];
                entries[i + 1] = value;
                return oldValue;
            }
        }

        if (size() < compactSize()) {
            Object[] expand = new Object[len + 2];
            if (binary) {
                int insert = pairIndex * 2;
                System.arraycopy(entries, 0, expand, 0, insert);
                expand[insert] = key;
                expand[insert + 1] = value;
                System.arraycopy(entries, insert, expand, insert + 2, len - insert);
            } else {
                System.arraycopy(entries, 0, expand, 0, len);
                expand[len] = key;
                expand[len + 1] = value;
            }
            val = expand;
        } else {
            switchToMap(entries, key, value);
        }
        return null;
    }

    /**
     * Removes an entry from the compact array storage.
     * <p>
     * If size will become 1 after removal, transitions back to single entry storage.
     * Otherwise, creates a new smaller array excluding the removed entry.
     * </p>
     *
     * @param key the key whose entry should be removed
     * @return the value associated with the key, or null if the key was not found
     */
    private V removeFromCompactArray(Object key) {
        Object[] entries = (Object[]) val;
        int pairCount = size(); // Number of key-value pairs

        if (pairCount == 2) {   // Transition back to single entry
            return handleTransitionToSingleEntry(entries, key);
        }

        int len = entries.length;
        String ordering = getOrdering();
        boolean binary = SORTED.equals(ordering) || REVERSE.equals(ordering);
        int idx = -1;

        if (binary) {
            Comparator<Object> comp = CompactMapComparator.get(isCaseInsensitive(), REVERSE.equals(ordering));
            int pairIdx = pairBinarySearch(entries, key, comp);
            if (pairIdx < 0) {
                return null;
            }
            idx = pairIdx * 2;
        } else {
            idx = indexOfKey(entries, key);
            if (idx < 0) {
                return null;
            }
        }

        V oldValue = (V) entries[idx + 1];
        Object[] shrink = new Object[len - 2];
        if (idx > 0) {
            System.arraycopy(entries, 0, shrink, 0, idx);
        }
        if (idx + 2 < len) {
            System.arraycopy(entries, idx + 2, shrink, idx, len - idx - 2);
        }
        val = shrink;
        return oldValue;
    }

    /**
     * Sorts the compact array while maintaining key-value pair relationships.
     * <p>
     * For legacy constructed maps, sorts only if backing map is a SortedMap.
     * For template maps, sorts based on the specified ordering (sorted/reverse).
     * Keys at even indices, values at odd indices are kept together during sort.
     * </p>
     *
     * @param array the array of alternating keys and values to sort
     */
    private void sortCompactArray(final Object[] array) {
        int pairCount = array.length / 2;
        if (pairCount <= 1) {
            return;
        }

        if (getCachedLegacyConstructed()) {
            // Only sort if the legacy backing map is a SortedMap (cached per class —
            // computing it requires instantiating a throwaway map via getNewMap())
            int sortInfo = getCachedLegacySortInfo();
            if (sortInfo != 0) {
                // One that declares a sorted ordering is binary-searched with CompactMapComparator, so is sorted by
                // it; one that does not is scanned, and sorted only to iterate in its backing map's order
                Comparator<Object> comparator = sortsKeys(getOrdering())
                        ? CompactMapComparator.get(isCaseInsensitive(), sortInfo == 2) : legacyKeyOrder();
                quickSort(array, 0, pairCount - 1, comparator);
            }
            return;
        }

        // Non-legacy mode logic
        String ordering = getOrdering();
        if (ordering.equals(UNORDERED) || ordering.equals(INSERTION)) {
            return;
        }

        Comparator<Object> comparator = CompactMapComparator.get(isCaseInsensitive(), REVERSE.equals(ordering));
        quickSort(array, 0, pairCount - 1, comparator);
    }

    /**
     * Returns {@code true} when iterator construction should normalize compact array ordering.
     * Non-legacy CompactMap implementations maintain compact-array ordering during mutations.
     */
    private boolean shouldSortArrayForIteration() {
        // Single cache probe: non-legacy classes are stored as 0
        return getCachedLegacySortInfo() != 0;
    }

    /**
     * Checks if the compact array is already sorted according to the comparator.
     * This is an O(n) check that can avoid an unnecessary O(n log n) sort.
     *
     * @param array the array of alternating keys and values to check
     * @param comparator the comparator to use for key comparison
     * @return true if the array is already sorted, false otherwise
     */
    private boolean isArraySorted(Object[] array, Comparator<Object> comparator) {
        int pairCount = array.length / 2;
        if (pairCount <= 1) {
            return true;
        }
        for (int i = 0; i < pairCount - 1; i++) {
            Object key1 = array[i * 2];
            Object key2 = array[(i + 1) * 2];
            if (comparator.compare(key1, key2) > 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Implements QuickSort for the compact array, maintaining key-value pair relationships.
     * <p>
     * Indices represent pair positions (i.e., lowPair=1 refers to array indices 2,3).
     * Uses recursion to sort subarrays around pivot points.
     * </p>
     * <p>
     * This method first checks if the array is already sorted to avoid unnecessary work,
     * since put() operations maintain sorted order via binary insertion.
     * </p>
     *
     * @param array the array of alternating keys and values to sort
     * @param lowPair starting pair index of the subarray
     * @param highPair ending pair index of the subarray
     * @param comparator the comparator to use for key comparison
     */
    private void quickSort(Object[] array, int lowPair, int highPair, Comparator<Object> comparator) {
        // Skip sorting if array is already sorted (common case due to binary insertion in put())
        if (lowPair == 0 && highPair == (array.length / 2) - 1 && isArraySorted(array, comparator)) {
            return;
        }
        if (lowPair < highPair) {
            int pivotPair = partition(array, lowPair, highPair, comparator);
            quickSort(array, lowPair, pivotPair - 1, comparator);
            quickSort(array, pivotPair + 1, highPair, comparator);
        }
    }

    /**
     * Partitions array segment around a pivot while maintaining key-value pairs.
     * <p>
     * Uses median-of-three pivot selection and adjusts indices to handle paired elements.
     * All comparisons are performed on keys (even indices) only.
     * </p>
     *
     * @param array the array of alternating keys and values to partition
     * @param lowPair starting pair index of the partition segment
     * @param highPair ending pair index of the partition segment
     * @param comparator the comparator to use for key comparison
     * @return the final position (pair index) of the pivot
     */
    private int partition(Object[] array, int lowPair, int highPair, Comparator<Object> comparator) {
        int low = lowPair * 2;
        int high = highPair * 2;
        int mid = low + ((high - low) / 4) * 2;

        Object pivot = selectPivot(array, low, mid, high, comparator);

        int i = low - 2;

        for (int j = low; j < high; j += 2) {
            if (comparator.compare(array[j], pivot) <= 0) {
                i += 2;
                swapPairs(array, i, j);
            }
        }

        i += 2;
        swapPairs(array, i, high);
        return i / 2;
    }

    /**
     * Selects and positions the median-of-three pivot for partitioning.
     * <p>
     * Compares first, middle, and last elements to find the median value.
     * Moves the selected pivot to the high position while maintaining pair relationships.
     * </p>
     *
     * @param array the array of alternating keys and values
     * @param low index of the first key in the segment
     * @param mid index of the middle key in the segment
     * @param high index of the last key in the segment
     * @param comparator the comparator to use for key comparison
     * @return the selected pivot value
     */
    private Object selectPivot(Object[] array, int low, int mid, int high,
                               Comparator<Object> comparator) {
        Object first = array[low];
        Object middle = array[mid];
        Object last = array[high];

        if (comparator.compare(first, middle) <= 0) {
            if (comparator.compare(middle, last) <= 0) {
                swapPairs(array, mid, high);  // median is middle
                return middle;
            } else if (comparator.compare(first, last) <= 0) {
                // median is last, already in position
                return last;
            } else {
                swapPairs(array, low, high);  // median is first
                return first;
            }
        } else {
            if (comparator.compare(first, last) <= 0) {
                swapPairs(array, low, high);  // median is first
                return first;
            } else if (comparator.compare(middle, last) <= 0) {
                swapPairs(array, mid, high);  // median is middle
                return middle;
            } else {
                // median is last, already in position
                return last;
            }
        }
    }

    /**
     * Swaps two key-value pairs in the array.
     * <p>
     * Exchanges elements at indices i,i+1 with j,j+1, maintaining
     * the relationship between keys and their values.
     * </p>
     *
     * @param array the array of alternating keys and values
     * @param i the index of the first key to swap
     * @param j the index of the second key to swap
     */
    private void swapPairs(Object[] array, int i, int j) {
        Object tempKey = array[i];
        Object tempValue = array[i + 1];
        array[i] = array[j];
        array[i + 1] = array[j + 1];
        array[j] = tempKey;
        array[j + 1] = tempValue;
    }

    /**
     * Puts the entries of a backing map that has shrunk to compactSize() or fewer into the compact state their
     * number calls for: the empty state, one entry, or an array (sorted, where the ordering asks for it). Every way
     * of shrinking a backing map comes through here, so the map is never left in a state its size does not match:
     * a one-pair array, which the rest of the class does not expect, read the array itself as the single value.
     */
    private void compactFromMap(Map<K, V> map) {
        int size = map.size();
        if (size == 0) {
            val = EMPTY_MAP;
            return;
        }
        if (size == 1) {
            Entry<K, V> only = map.entrySet().iterator().next();
            K key = only.getKey();
            V value = only.getValue();
            val = storesValueAlone(key, value) ? value : new CompactMapEntry(key, value);
            return;
        }
        Object[] entries = new Object[size * 2];
        int idx = 0;
        for (Entry<K, V> entry : map.entrySet()) {
            entries[idx] = entry.getKey();
            entries[idx + 1] = entry.getValue();
            idx += 2;
        }
        sortCompactArray(entries);
        val = entries;
    }

    /**
     * A new backing map: a generated (builder) class's made by its factory; a subclass's from its getNewMap(), as
     * written.
     */
    private Map<K, V> newBackingMap() {
        Class<?> type = getClass();
        if (type.getClassLoader() == templateClassLoader) {
            return (Map<K, V>) BACKING_MAP_FACTORIES.get(type).get();
        }
        return getNewMap();
    }

    /**
     * A new backing map that is about to take {@code entries} entries. A HashMap makes room at once for all that
     * putAll() brings, but a CaseInsensitiveMap puts them one by one, each key wrapped, and the map in it grew step by
     * step. So CompactCILinkedMap's is made with the room, which nothing shows: it is ordered by insertion.
     */
    private Map<K, V> newBackingMap(int entries) {
        return CI_LINKED_BACKING_MAP.get(getClass())
                ? new CaseInsensitiveMap<>(CaseInsensitiveMap.capacityFor(entries))
                : newBackingMap();
    }

    /**
     * Transitions storage from compact array to backing map implementation.
     * <p>
     * Creates new map instance, copies existing entries from array,
     * adds the new key-value pair, and updates internal storage reference.
     * Called when size would exceed compactSize.
     * </p>
     *
     * @param entries the current array of alternating keys and values
     * @param key the new key triggering the transition
     * @param value the value associated with the new key
     */
    private void switchToMap(Object[] entries, K key, V value) {
        // Get the correct map type with initial capacity
        Map<K, V> map = newBackingMap();  // This respects subclass overrides

        // Copy existing entries preserving order
        int len = entries.length;
        for (int i = 0; i < len; i += 2) {
            map.put((K) entries[i], (V) entries[i + 1]);
        }
        map.put(key, value);
        val = map;
    }

    /**
     * Transitions from two entries to single entry storage when removing a key.
     * <p>
     * If the specified key matches either entry, removes it and retains the other entry,
     * transitioning back to single entry storage mode.
     * </p>
     *
     * @param entries array containing exactly two key-value pairs
     * @param key the key to remove
     * @return the previous value associated with the removed key, or null if key not found
     */
    private V handleTransitionToSingleEntry(Object[] entries, Object key) {
        K remainingKey;
        V remainingValue;
        V prevValue;

        if (isSameKey(key, entries[0])) {
            prevValue = (V) entries[1];
            remainingKey = (K) entries[2];
            remainingValue = (V) entries[3];
        } else if (isSameKey(key, entries[2])) {
            prevValue = (V) entries[3];
            remainingKey = (K) entries[0];
            remainingValue = (V) entries[1];
        } else {
            return null;
        }

        // Transition directly to single-entry storage, bypassing clear()+put()
        if (storesValueAlone(remainingKey, remainingValue)) {
            val = remainingValue;
        } else {
            val = new CompactMapEntry(remainingKey, remainingValue);
        }
        return prevValue;
    }

    /**
     * Handles put operation when map contains exactly one entry.
     * <p>
     * If key matches existing entry, updates value. Otherwise, transitions
     * to array storage with both the existing and new entries.
     * Optimizes storage when key matches singleValueKey.
     * </p>
     *
     * @param key the key to add or update
     * @param value the value to associate with the key
     * @return the previous value if key existed, null otherwise
     */
    private V handleSingleEntryPut(K key, V value) {
        K storedKey = getLogicalSingleKey();
        if (isSameKey(key, storedKey)) {   // Overwrite: the stored key stays, as at every other size
            V save = getLogicalSingleValue();
            if (storesValueAlone(storedKey, value)) {
                val = value;
            } else if (val instanceof CompactMap.CompactMapEntry) {
                ((CompactMapEntry) val).setValueOnly(value);    // in place: entries handed out stay current
            } else {
                val = new CompactMapEntry(storedKey, value);
            }
            return save;
        } else {   // Transition to Object[]
            // Create an array with the existing entry and then insert the
            // new entry using the standard compact array logic. This ensures
            // that ordering is properly maintained for sorted or reverse
            // ordered maps and that duplicates are detected correctly.

            Object[] entries = new Object[2];
            entries[0] = getLogicalSingleKey();
            entries[1] = getLogicalSingleValue();

            // Set the internal storage to the two element array so that
            // size() and other methods behave correctly when
            // putInCompactArray() is invoked.
            val = entries;

            // Delegate insertion of the second entry to putInCompactArray()
            // which will handle ordering (including binary search) and
            // growth of the array as needed. A key the ordering refuses was
            // refused above, by isSameKey(): the map still holds its one entry.
            putInCompactArray(entries, key, value);
            return null;
        }
    }

    /**
     * Handles remove operation when map contains exactly one entry.
     * <p>
     * If key matches the single entry, removes it and transitions to empty state.
     * Otherwise, returns null as key was not found.
     * </p>
     *
     * @param key the key to remove
     * @return the value associated with the removed key, or null if key not found
     */
    private V handleSingleEntryRemove(Object key) {
        if (isSameKey(key, getLogicalSingleKey())) {   // Found
            V save = getLogicalSingleValue();
            clear();
            return save;
        }
        return null;   // Not found
    }

    /**
     * Removes entry from map storage and handles transition to array if needed.
     * <p>
     * If size after removal equals compactSize, transitions back to array storage.
     * Otherwise, maintains map storage with entry removed.
     * </p>
     *
     * @param map the current map storage
     * @param key the key to remove
     * @return the value associated with the removed key, or null if key not found
     */
    private V removeFromMap(Map<K, V> map, Object key) {
        // Presence must be judged by size delta: checking containsKey AFTER remove() can never
        // distinguish "was absent" from "was present mapped to null" — the old check made
        // null-valued removals skip the MAP->array/EMPTY downsize transitions below, leaving
        // the map stuck in MAP state (never compacting again).
        int sizeBefore = map.size();
        V save = map.remove(key);
        if (map.size() == sizeBefore) {   // key was not present
            return null;
        }

        if (map.size() <= compactSize()) {   // back to the compact state its size calls for
            compactFromMap(map);
        }
        return save;
    }

    /**
     * Copies all mappings from the specified map into this map.
     * <p>
     * The result is that of a {@link #put(Object, Object)} for each entry, in the order {@code map} gives them. An
     * empty map takes entries that fit in its array in one step; a subclass with a put() of its own gets a put() for
     * each.
     * </p>
     *
     * @param map mappings to be stored in this map; a {@code null} or empty map is a no-op
     */
    public void putAll(Map<? extends K, ? extends V> map) {
        if (map == null || map.isEmpty()) {
            return;
        }
        if (map instanceof CompactMap && map != this && KEEPS_ENTRIES_ITSELF.get(map.getClass())
                && ((CompactMap<?, ?>) map).val instanceof Map) {
            // The map behind it: a CaseInsensitiveMap copies the keys of another as they are, wrapped and hashed
            map = (Map<? extends K, ? extends V>) ((CompactMap<?, ?>) map).val;
        }

        int currentSize = size();
        int compactThreshold = compactSize();
        int maxTargetSize = currentSize + map.size();
        if (val == EMPTY_MAP && maxTargetSize > 1 && maxTargetSize <= compactThreshold && fillFrom(map)) {
            return;
        }

        // Avoid forcing MAP state when incoming entries mostly overwrite existing keys.
        if (maxTargetSize > compactThreshold && !(val instanceof Map)) {
            int newKeyCount = 0;
            for (Entry<? extends K, ? extends V> entry : map.entrySet()) {
                if (!containsKey(entry.getKey())) {
                    newKeyCount++;
                    if (currentSize + newKeyCount > compactThreshold) {
                        break;
                    }
                }
            }
            if (currentSize + newKeyCount <= compactThreshold) {
                for (Entry<? extends K, ? extends V> entry : map.entrySet()) {
                    put(entry.getKey(), entry.getValue());
                }
                return;
            }
        }

        if (maxTargetSize > compactThreshold) {
            Map<K, V> backingMap;
            if (val instanceof Map) {
                backingMap = (Map<K, V>) val;
            } else {
                backingMap = newBackingMap(maxTargetSize);
                if (val instanceof Object[]) {   // Existing compact array
                    Object[] entries = (Object[]) val;
                    for (int i = 0; i < entries.length; i += 2) {
                        backingMap.put((K) entries[i], (V) entries[i + 1]);
                    }
                } else if (val != EMPTY_MAP) {   // Single entry state
                    backingMap.put(getLogicalSingleKey(), getLogicalSingleValue());
                }
                val = backingMap;
            }
            backingMap.putAll(map);
            if (backingMap.size() <= compactThreshold) {
                // Fewer than counted: keys that are equal to one another here (differing only in case, in a
                // case-insensitive map) collapsed into one
                compactFromMap(backingMap);
            }
            return;
        }

        for (Entry<? extends K, ? extends V> entry : map.entrySet()) {
            put(entry.getKey(), entry.getValue());
        }
    }

    /**
     * Puts the entries of {@code source}, two or more and no more than {@link #compactSize()}, in this map while it is
     * empty: into one array, where a put() each made an array for every size on the way. False, with nothing put,
     * where a put() each is to do it: the map sorts its keys, refuses a null that comes or has a put() of its own, two
     * or more entries turn out to be fewer, or it would be no quicker here.
     */
    private boolean fillFrom(Map<? extends K, ? extends V> source) {
        String ordering = getOrdering();
        if (sortsKeys(ordering) || !KEEPS_ENTRIES_ITSELF.get(getClass()) || legacyKeyOrder() != null) {
            return false;
        }
        boolean caseInsensitive = isCaseInsensitive();
        if (source instanceof CompactMap && KEEPS_ENTRIES_ITSELF.get(source.getClass())) {
            CompactMap<?, ?> other = (CompactMap<?, ?>) source;
            if (other.val instanceof Object[] && other.isCaseInsensitive() == caseInsensitive
                    && other.legacyKeyOrder() == null) {
                Object[] entries = ((Object[]) other.val).clone();      // keys that differ there differ here
                for (int i = 0; i < entries.length; i += 2) {
                    if (refusesNullIn(entries[i], entries[i + 1])) {
                        return false;
                    }
                }
                val = entries;
                return true;
            }
        }
        boolean textsDiffer = textsDiffer(source, caseInsensitive);
        if (!textsDiffer && !caseInsensitive) {
            return false;       // a put() each is quicker, measured
        }
        Object[] entries = new Object[source.size() * 2];
        int length = 0;
        for (Entry<? extends K, ? extends V> entry : source.entrySet()) {
            Object key = entry.getKey();
            Object value = entry.getValue();
            if (refusesNullIn(key, value)) {
                return false;
            }
            int at = textsDiffer && key instanceof String ? -1 : indexAmong(entries, length, key, caseInsensitive);
            if (at < 0) {
                if (length == entries.length) {
                    return false;           // the source grew meanwhile
                }
                at = length;
                entries[at] = key;
                length += 2;
            }
            entries[at + 1] = value;
        }
        if (length < 4) {
            return false;
        }
        val = length == entries.length ? entries : Arrays.copyOf(entries, length);
        return true;
    }

    /**
     * Index of a key equal to {@code key} among the first {@code length} elements, or -1. {@link #indexOfKey} is not to
     * call this: every get() and put() goes through it, and one call more made them up to half as slow again.
     */
    private static int indexAmong(Object[] entries, int length, Object key, boolean caseInsensitive) {
        if (caseInsensitive && key instanceof String) {
            String text = (String) key;
            for (int i = 0; i < length; i += 2) {
                if (entries[i] instanceof String && text.equalsIgnoreCase((String) entries[i])) {
                    return i;
                }
            }
            return -1;
        }
        for (int i = 0; i < length; i += 2) {
            if (Objects.equals(key, entries[i])) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Whether the kind of map {@code source} is says that no two texts among its keys are one key here, so that they
     * need no comparing: the JDK's maps tell texts apart, CaseInsensitiveMap by more than case. Not a concurrent map,
     * which can give a key twice while another thread writes.
     */
    private static boolean textsDiffer(Map<?, ?> source, boolean caseInsensitive) {
        if (source instanceof CompactMap) {
            return KEEPS_ENTRIES_ITSELF.get(source.getClass())
                    && (!caseInsensitive || ((CompactMap<?, ?>) source).isCaseInsensitive());
        }
        if (source.getClass() == CaseInsensitiveMap.class) {
            source = ((CaseInsensitiveMap<?, ?>) source).getWrappedMap();
        } else if (caseInsensitive) {
            return false;
        }
        Class<?> type = source.getClass();
        return type == HashMap.class || type == LinkedHashMap.class
                || type == TreeMap.class && ((TreeMap<?, ?>) source).comparator() == null;
    }

    /** Whether the key or the value is a null that this map's backing map would refuse. */
    private boolean refusesNullIn(Object key, Object value) {
        return key == null && (nullPolicy() & REFUSES_NULL_KEYS) != 0
                || value == null && (nullPolicy() & REFUSES_NULL_VALUES) != 0;
    }

    /**
     * Removes all mappings from this map.
     * <p>
     * Resets internal storage to empty state, allowing garbage collection
     * of any existing storage structures.
     * </p>
     */
    public void clear() {
        val = EMPTY_MAP;
    }

    /**
     * Returns the hash code value for this map.
     * <p>
     * The hash code of a map is defined as the sum of the hash codes of each entry in the map's entry set.
     * This implementation ensures consistency with the `equals` method.
     * </p>
     *
     * @return the hash code value for this map
     */
    public int hashCode() {
        if (val instanceof Object[]) {
            int h = 0;
            Object[] entries = (Object[]) val;
            final int len = entries.length;
            for (int i = 0; i < len; i += 2) {
                Object aKey = entries[i];
                Object aValue = entries[i + 1];
                h += computeKeyHashCode(aKey) ^ computeValueHashCode(aValue);
            }
            return h;
        } else if (val instanceof Map) {
            // Hash entries with the same key/value hashing as the array and single-entry states.
            // Delegating to val.hashCode() made the result depend on the internal state: a
            // CI-sorted backing (raw TreeMap + CI comparator) hashes keys case-sensitively
            // (equal maps could disagree on hashCode), and a self-referential value recursed
            // into this.hashCode() (StackOverflowError) where the states below return 17.
            // For case-sensitive maps the sum below is identical to the backing map's hashCode.
            int h = 0;
            for (Entry<K, V> entry : ((Map<K, V>) val).entrySet()) {
                h += computeKeyHashCode(entry.getKey()) ^ computeValueHashCode(entry.getValue());
            }
            return h;
        } else if (val == EMPTY_MAP) {
            return 0;
        }

        // size == 1
        return computeKeyHashCode(getLogicalSingleKey()) ^ computeValueHashCode(getLogicalSingleValue());
    }

    /**
     * Compares the specified object with this map for equality.
     * <p>
     * Returns {@code true} if the given object is also a map and the two maps represent the same mappings.
     * More formally, two maps {@code m1} and {@code m2} are equal if:
     * </p>
     * <pre>{@code
     * m1.entrySet().equals(m2.entrySet())
     * }</pre>
     *
     * @param obj the object to be compared for equality with this map
     * @return {@code true} if the specified object is equal to this map
     */
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof Map)) {
            return false;
        }
        Map<?, ?> other = (Map<?, ?>) obj;
        if (size() != other.size()) {
            return false;
        }

        if (val instanceof Object[]) {   // 2 to compactSize
            Object[] entries = (Object[]) val;
            return equalsArrayState(other, entries);
        } else if (val instanceof Map) {   // > compactSize
            Map<K, V> map = (Map<K, V>) val;
            if (isCaseInsensitive() && !(map instanceof CaseInsensitiveMap)) {
                // CI-sorted backing (raw TreeMap + CI comparator): map.equals(other) would look
                // OUR keys up in 'other' case-sensitively, diverging from the array state's
                // semantics (where a case-variant 'other' compares equal). Normalize 'other'
                // exactly like the array state does. CaseInsensitiveMap backings already
                // normalize inside their own equals().
                CaseInsensitiveMap<Object, Object> normalized = normalizedCICopy(other);
                if (normalized == null || normalized.size() != map.size()) {
                    return false;
                }
                for (Entry<K, V> entry : map.entrySet()) {
                    if (!entryMatches(normalized, entry.getKey(), entry.getValue())) {
                        return false;
                    }
                }
                return true;
            }
            return map.equals(other);
        } else if (val == EMPTY_MAP) {   // empty
            return other.isEmpty();
        }

        // size == 1
        return entrySet().equals(other.entrySet());
    }

    private boolean equalsArrayState(Map<?, ?> other, Object[] entries) {
        if (isCaseInsensitive()) {
            CaseInsensitiveMap<Object, Object> normalized = normalizedCICopy(other);
            if (normalized == null || normalized.size() != (entries.length >> 1)) {
                return false;
            }
            return entriesEqual(normalized, entries);
        }
        return entriesEqual(other, entries);
    }

    /**
     * Copies {@code other} into a CaseInsensitiveMap for CI-semantics comparison.
     * Returns {@code null} when {@code other} contains keys that collide case-insensitively —
     * such a map can never equal a case-insensitive map of the same size.
     */
    private CaseInsensitiveMap<Object, Object> normalizedCICopy(Map<?, ?> other) {
        CaseInsensitiveMap<Object, Object> normalized = new CaseInsensitiveMap<>();
        for (Entry<?, ?> entry : other.entrySet()) {
            Object key = entry.getKey();
            if (normalized.containsKey(key)) {
                return null;
            }
            normalized.put(key, entry.getValue());
        }
        return normalized;
    }

    private static boolean entryMatches(Map<?, ?> other, Object key, Object value) {
        Object thatValue = other.get(key);
        if (value == null) {
            return thatValue == null && other.containsKey(key);
        }
        return value.equals(thatValue);
    }

    private boolean entriesEqual(Map<?, ?> other, Object[] entries) {
        for (int i = 0; i < entries.length; i += 2) {
            Object thisKey = entries[i];
            Object thisValue = entries[i + 1];
            Object thatValue = other.get(thisKey);
            if (thisValue == null) {
                if (thatValue != null || !other.containsKey(thisKey)) {
                    return false;
                }
            } else if (!thisValue.equals(thatValue)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a string representation of this map.
     * <p>
     * The string representation consists of a list of key-value mappings in the order returned by the map's
     * {@code entrySet} iterator, enclosed in braces ({@code "{}"}). Adjacent mappings are separated by the characters
     * {@code ", "} (comma and space). Each key-value mapping is rendered as the key followed by an equals sign
     * ({@code "="}) followed by the associated value.
     * </p>
     *
     * @return a string representation of this map
     */
    public String toString() {
        return MapUtilities.mapToString(this);
    }

    /**
     * Returns a Set view of the keys in this map.
     * <p>
     * The set is backed by the map, so changes to the map are reflected in the set.
     * Set supports element removal but not addition. Iterator supports concurrent
     * modification detection.
     * </p>
     *
     * @return a set view of the keys contained in this map
     */
    // Note: Unlike most Map implementations, we intentionally do not cache this view in a transient field.
    // CompactMap is designed for minimal per-instance memory footprint, so adding member variables is avoided.
    public Set<K> keySet() {
        return new AbstractSet<K>() {
            public Iterator<K> iterator() {
                return new CompactKeyIterator();
            }

            public int size() {
                return CompactMap.this.size();
            }

            @Override
            public void clear() {
                CompactMap.this.clear();
            }

            @Override
            public boolean contains(Object o) {
                return CompactMap.this.containsKey(o);
            }    // faster than inherited method

            @Override
            public boolean remove(Object o) {
                final int size = size();
                CompactMap.this.remove(o);
                return size() != size;
            }

            @Override
            public boolean removeAll(Collection c) {
                int size = size();
                for (Object o : c.toArray()) {      // a snapshot: c may be this key set, or a view of it
                    CompactMap.this.remove(o);
                }
                return size() != size;
            }

            @Override
            public boolean retainAll(Collection c) {
                // Create fast-access O(1) to all elements within passed in Collection, matched as this map matches
                Map<K, V> other = matchingMap();
                for (Object o : c) {
                    if (holdsKey(o)) {
                        other.put((K) o, (V) Boolean.TRUE);    // non-null sentinel: only containsKey() is consulted
                    }
                }

                final int size = size();
                keySet().removeIf(key -> !other.containsKey(key));
                return size() != size;
            }
        };
    }

    /**
     * Returns a {@link Collection} view of the values contained in this map.
     * <p>
     * The collection is backed by the map, so changes to the map are reflected in the collection, and vice versa.
     * If the map is modified while an iteration over the collection is in progress (except through the iterators
     * own {@code remove} operation), the results of the iteration are undefined. The collection supports element
     * removal, which removes the corresponding mapping from the map. It does not support the {@code add} or
     * {@code addAll} operations.
     * </p>
     *
     * @return a collection view of the values contained in this map
     */
    // Note: View not cached in transient field — see keySet() comment.
    public Collection<V> values() {
        return new AbstractCollection<V>() {
            public Iterator<V> iterator() {
                return new CompactValueIterator();
            }

            public int size() {
                return CompactMap.this.size();
            }

            @Override
            public void clear() {
                CompactMap.this.clear();
            }
        };
    }

    /**
     * Returns a {@link Set} view of the mappings contained in this map.
     * <p>
     * Each element in the returned set is a {@code Map.Entry}. The set is backed by the map, so changes to the map
     * are reflected in the set, and vice versa. If the map is modified while an iteration over the set is in progress
     * (except through the iterators own {@code remove} operation, or through the {@code setValue} operation on a map
     * entry returned by the iterator), the results of the iteration are undefined. The set supports element removal,
     * which removes the corresponding mapping from the map. It does not support the {@code add} or {@code addAll}
     * operations.
     * </p>
     *
     * @return a set view of the mappings contained in this map
     */
    // Note: View not cached in transient field — see keySet() comment.
    @Override
    public Set<Entry<K, V>> entrySet() {
        return new AbstractSet<Entry<K, V>>() {
            public Iterator<Entry<K, V>> iterator() {
                return new CompactEntryIterator();
            }

            public int size() {
                return CompactMap.this.size();
            }

            @Override
            public void clear() {
                CompactMap.this.clear();
            }

            @Override
            public boolean contains(Object o) {   // faster than inherited method
                if (o instanceof Entry) {
                    Entry<K, V> entry = (Entry<K, V>) o;
                    K entryKey = entry.getKey();

                    Object value = CompactMap.this.get(entryKey);
                    if (value != null) {   // Found non-null value with key, return true if values are equals()
                        return Objects.equals(value, entry.getValue());
                    } else if (CompactMap.this.containsKey(entryKey)) {
                        // value is already null from get() above, just compare with entry's value
                        return entry.getValue() == null;
                    }
                }
                return false;
            }

            @Override
            public boolean remove(Object o) {
                if (contains(o)) {
                    CompactMap.this.remove(((Entry<K, V>) o).getKey());
                    return true;
                }
                return false;
            }

            /**
             * This method is required.  JDK method is broken, as it relies
             * on iterator solution.  This method is fast because contains()
             * and remove() are both hashed O(1) look-ups.
             */
            @Override
            public boolean removeAll(Collection c) {
                final int size = size();
                for (Object o : c.toArray()) {      // a snapshot: c may be this entry set, or a view of it
                    remove(o);
                }
                return size() != size;
            }

            @Override
            public boolean retainAll(Collection c) {
                // The values the collection pairs with each key of this map, its keys matched as this map matches
                // them; a key may come with several values
                Map<Object, List<Object>> wanted = (Map<Object, List<Object>>) (Map<?, ?>) matchingMap();
                for (Object o : c) {
                    if (o instanceof Entry && holdsKey(((Entry<?, ?>) o).getKey())) {
                        Entry<?, ?> e = (Entry<?, ?>) o;
                        wanted.computeIfAbsent(e.getKey(), k -> new ArrayList<>(1)).add(e.getValue());
                    }
                }

                int origSize = size();

                // Drop all items that are not in the passed in Collection
                Iterator<Entry<K, V>> i = entrySet().iterator();
                while (i.hasNext()) {
                    Entry<K, V> entry = i.next();
                    List<Object> values = wanted.get(entry.getKey());
                    if (values == null || !values.contains(entry.getValue())) {
                        i.remove();
                    }
                }

                return size() != origSize;
            }
        };
    }

    /**
     * A map that matches keys as this one does, for retainAll() to look elements up in: a backing map of this map's
     * kind, or a CaseInsensitiveMap when this map is case-insensitive. The entry set's used to be an anonymous
     * CompactMap configured from whichever map called it -- one class for every map, so what is worked out once per
     * class (whether nulls are refused, how keys sort) came from the first map that asked and applied to all.
     */
    private Map<K, V> matchingMap() {
        return isCaseInsensitive() ? new CaseInsensitiveMap<>() : newBackingMap();
    }

    /**
     * Whether this map holds a key that {@code key} finds. A lookup this map refuses -- a null where its backing map
     * takes none, a key it cannot compare -- finds nothing: retainAll() skips such an element rather than throw, as
     * the JDK's maps do, and what it keeps can all be compared with this map's keys.
     */
    private boolean holdsKey(Object key) {
        try {
            return containsKey(key);
        } catch (NullPointerException | ClassCastException e) {
            return false;
        }
    }

    @Deprecated
    public Map<K, V> minus(Object removeMe) {
        throw new UnsupportedOperationException("Unsupported operation [minus] or [-] between Maps.  Use removeAll() or retainAll() instead.");
    }

    @Deprecated
    public Map<K, V> plus(Object right) {
        throw new UnsupportedOperationException("Unsupported operation [plus] or [+] between Maps.  Use putAll() instead.");
    }

    public enum LogicalValueType {
        EMPTY, OBJECT, ENTRY, MAP, ARRAY
    }

    /**
     * Returns the current storage state of this map.
     * <p>
     * Possible states are: EMPTY (no entries), OBJECT (single value), ENTRY (single entry),
     * MAP (backing map), or ARRAY (compact array storage).
     * Used internally to determine appropriate operations for current state.
     * </p>
     *
     * @return the LogicalValueType enum representing current storage state
     */
    public LogicalValueType getLogicalValueType() {
        if (val instanceof Object[]) {   // 2 to compactSize
            return LogicalValueType.ARRAY;
        } else if (val instanceof Map) {   // > compactSize
            return LogicalValueType.MAP;
        } else if (val == EMPTY_MAP) {   // empty
            return LogicalValueType.EMPTY;
        } else {   // size == 1
            if (CompactMapEntry.class.isInstance(val)) {
                return LogicalValueType.ENTRY;
            } else {
                return LogicalValueType.OBJECT;
            }
        }
    }

    /**
     * A specialized Map.Entry implementation for single-entry storage in CompactMap.
     * <p>
     * Extends SimpleEntry to provide:
     * <ul>
     *   <li>Write-through behavior to parent CompactMap on setValue</li>
     *   <li>Case-sensitive/insensitive key comparison based on parent's configuration</li>
     *   <li>Consistent hashCode computation with parent's key comparison logic</li>
     * </ul>
     * </p>
     */
    public class CompactMapEntry extends AbstractMap.SimpleEntry<K, V> {
        public CompactMapEntry(K key, V value) {
            super(key, value);
        }

        @Override
        public V setValue(V value) {
            V save = this.getValue();
            // "Transmit" (write-thru) to underlying Map first: a value the map refuses must not be left in this
            // entry, which is the map's storage while it holds one entry
            CompactMap.this.put(getKey(), value);
            super.setValue(value);
            return save;
        }

        /** Sets the value without writing through: the map updating the entry it stores. */
        void setValueOnly(V value) {
            super.setValue(value);
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Map.Entry)) {
                return false;
            }
            if (o == this) {
                return true;
            }

            Map.Entry<?, ?> e = (Map.Entry<?, ?>) o;
            return areKeysEqual(getKey(), e.getKey()) && Objects.equals(getValue(), e.getValue());
        }

        @Override
        public int hashCode() {
            return computeKeyHashCode(getKey()) ^ computeValueHashCode(getValue());
        }
    }

    /**
     * Computes hash code for map keys, handling special cases.
     * <p>
     * For String keys, respects case sensitivity setting.
     * Handles null keys, self-referential keys, and standard objects.
     * Used for both map operations and entry hash codes.
     * </p>
     *
     * @param key the key to compute hash code for
     * @return the computed hash code for the key
     */
    protected int computeKeyHashCode(Object key) {
        if (key instanceof String) {
            if (isCaseInsensitive()) {
                return StringUtilities.hashCodeIgnoreCase((String) key);
            } else {   
                return key.hashCode();
            }
        } else {
            if (key == null) {
                return 0;
            } else {
                return key == CompactMap.this ? 37 : key.hashCode();
            }
        }
    }

    /**
     * Computes hash code for map values, handling special cases.
     * <p>
     * Handles null values and self-referential values (where value is this map).
     * Used for both map operations and entry hash codes.
     * </p>
     *
     * @param value the value to compute hash code for
     * @return the computed hash code for the value
     */
    protected int computeValueHashCode(Object value) {
        if (value == CompactMap.this) {
            return 17;
        } else {
            return value == null ? 0 : value.hashCode();
        }
    }

    /**
     * Returns the key when map contains exactly one entry.
     * <p>
     * For CompactMapEntry storage, returns the entry's key.
     * For optimized single value storage, returns the singleValueKey.
     * </p>
     *
     * @return the key of the single entry in this map
     */
    private K getLogicalSingleKey() {
        if (CompactMapEntry.class.isInstance(val)) {
            CompactMapEntry entry = (CompactMapEntry) val;
            return entry.getKey();
        }
        return getSingleValueKey();
    }

    /**
     * Returns the value when map contains exactly one entry.
     * <p>
     * For CompactMapEntry storage, returns the entry's value.
     * For optimized single value storage, returns the direct value.
     * </p>
     *
     * @return the value of the single entry in this map
     */
    private V getLogicalSingleValue() {
        if (CompactMapEntry.class.isInstance(val)) {
            CompactMapEntry entry = (CompactMapEntry) val;
            return entry.getValue();
        }
        return (V) val;
    }

    /**
     * Returns the designated key for optimized single-value storage.
     * <p>
     * When map contains one entry with this key, value is stored directly.
     * Default implementation returns "id". Override to customize.
     * </p>
     *
     * @return the key to use for optimized single-value storage
     */
    protected K getSingleValueKey() {
        return (K) DEFAULT_SINGLE_KEY;
    }

    /**
     * Creates the backing map instance when size exceeds compactSize.
     * <p>
     * Default implementation returns HashMap. Override to provide different
     * map implementation (e.g., TreeMap for sorted maps, LinkedHashMap for
     * insertion ordered maps).
     * </p>
     *
     * @return new empty map instance for backing storage
     */
    protected Map<K, V> getNewMap() {
        return new HashMap<>();
    }
    
    /**
     * Determines if String keys are compared case-insensitively.
     * <p>
     * Default implementation returns false (case-sensitive). Override to change
     * String key comparison behavior. Affects key equality and sorting.
     * </p>
     *
     * @return true if String keys should be compared ignoring case, false otherwise
     */
    protected boolean isCaseInsensitive() {
        return !DEFAULT_CASE_SENSITIVE;
    }

    /**
     * Returns the threshold size for compact array storage.
     * <p>
     * When size exceeds this value, switches to map storage.
     * When size reduces to this value, returns to array storage.
     * Default implementation returns 50.
     * </p>
     *
     * @return the maximum number of entries for compact array storage
     */
    protected int compactSize() {
        return DEFAULT_COMPACT_SIZE;
    }

    /**
     * Returns the ordering strategy for this map.
     * <p>
     * Valid values include:
     * <ul>
     *   <li>{@link #INSERTION}: Maintains insertion order.</li>
     *   <li>{@link #SORTED}: Maintains sorted order.</li>
     *   <li>{@link #REVERSE}: Maintains reverse order.</li>
     *   <li>{@link #UNORDERED}: Default unordered behavior.</li>
     * </ul>
     * </p>
     *
     * @return the ordering strategy for this map
     */
    protected String getOrdering() {
        return UNORDERED;
    }
    
    /**
     * Returns the configuration settings of this CompactMap.
     * <p>
     * The returned map contains the following keys:
     * <ul>
     *   <li>{@link #COMPACT_SIZE} - Maximum size before switching to backing map</li>
     *   <li>{@link #CASE_SENSITIVE} - Whether string keys are case-sensitive</li>
     *   <li>{@link #ORDERING} - Key ordering strategy</li>
     *   <li>{@link #SINGLE_KEY} - Key for optimized single-entry storage</li>
     *   <li>{@link #MAP_TYPE} - Class of backing map implementation</li>
     * </ul>
     * </p>
     *
     * @return an unmodifiable map containing the configuration settings
     */
    public Map<String, Object> getConfig() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put(COMPACT_SIZE, compactSize());
        config.put(CASE_SENSITIVE, !isCaseInsensitive());
        Map<?, ?> map = unwrapped(newBackingMap());
        config.put(ORDERING, orderingKept(map));
        config.put(SINGLE_KEY, getSingleValueKey());
        config.put(MAP_TYPE, map.getClass());
        return Collections.unmodifiableMap(config);
    }

    private static Map<?, ?> unwrapped(Map<?, ?> map) {
        return map instanceof CaseInsensitiveMap ? ((CaseInsensitiveMap<?, ?>) map).getWrappedMap() : map;
    }

    /**
     * The order this map keeps its entries in, given its backing map (unwrapped). A legacy subclass that does not
     * override getOrdering() is "unordered", yet keeps an order when its backing map does: a SortedMap's (the
     * compact array is sorted to match) or a LinkedHashMap's insertion order (the compact array's own order).
     * CompactLinkedMap and CompactCILinkedMap are such subclasses. Worked out here, for getConfig() and
     * withConfig(), rather than by overriding getOrdering() in them: every lookup calls getOrdering(), and the
     * override made lookups 10-25% slower on JDK 8 in a JVM using several kinds of CompactMap. An access-ordered
     * LinkedHashMap is not told apart from an insertion-ordered one.
     */
    private String orderingKept(Map<?, ?> backing) {
        String ordering = getOrdering();
        if (!UNORDERED.equals(ordering) || !getCachedLegacyConstructed()) {
            return ordering;
        }
        int sortInfo = getCachedLegacySortInfo();
        if (sortInfo != 0) {
            return sortInfo == 2 ? REVERSE : SORTED;
        }
        return backing instanceof LinkedHashMap ? INSERTION : UNORDERED;
    }

    /**
     * Creates a new CompactMap with the same entries but different configuration.
     * <p>
     * This is useful for creating a new CompactMap with the same configuration
     * as another compactMap.
     *
     * <p>This method ultimately calls {@link Builder#build()}, which specializes
     * a pre-compiled bytecode template — it works on both JDK and JRE runtimes.
     *
     * @param config a map containing configuration options to change
     * @return a new CompactMap with the specified configuration and the same entries
     */
    public CompactMap<K, V> withConfig(Map<String, Object> config) {
        Convention.throwIfNull(config, "config cannot be null");

        // Start with a builder
        Builder<K, V> builder = CompactMap.builder();

        // Handle compactSize with proper priority
        Integer configCompactSize = (Integer) config.get(COMPACT_SIZE);
        int compactSizeToUse = (configCompactSize != null) ? configCompactSize : compactSize();
        builder.compactSize(compactSizeToUse);

        // Handle caseSensitive with proper priority
        Boolean configCaseSensitive = (Boolean) config.get(CASE_SENSITIVE);
        boolean caseSensitiveToUse = (configCaseSensitive != null) ? configCaseSensitive : !isCaseInsensitive();
        builder.caseSensitive(caseSensitiveToUse);

        // Handle ordering with proper priority
        String configOrdering = (String) config.get(ORDERING);
        String orderingToUse = (configOrdering != null) ? configOrdering : orderingKept(unwrapped(newBackingMap()));

        // Apply the determined ordering
        switch (orderingToUse) {
            case SORTED:
                builder.sortedOrder();
                break;
            case REVERSE:
                builder.reverseOrder();
                break;
            case INSERTION:
                builder.insertionOrder();
                break;
            default:
                builder.noOrder();
        }

        // Handle singleValueKey (this part looks good as fixed)
        String thisSingleKeyValue = (String) getSingleValueKey();
        String configSingleKeyValue = (String) config.get(SINGLE_KEY);

        String priorityKey;
        if (configSingleKeyValue != null) {
            priorityKey = configSingleKeyValue;
        } else if (thisSingleKeyValue != null) {
            priorityKey = thisSingleKeyValue;
        } else {
            priorityKey = DEFAULT_SINGLE_KEY;
        }
        builder.singleValueKey((K) priorityKey);

        // ISSUE 2: MAP_TYPE has same getOrDefault issue
        Class<? extends Map<String, Object>> configMapType = (Class<? extends Map<String, Object>>) config.get(MAP_TYPE);
        Map<?, ?> thisMap = newBackingMap();
        Class<? extends Map> thisMapType = thisMap.getClass();

        // Handle CaseInsensitiveMap special case
        if (thisMapType == CaseInsensitiveMap.class && thisMap instanceof CaseInsensitiveMap) {
            thisMapType = ((CaseInsensitiveMap<?, ?>) thisMap).getWrappedMap().getClass();
        }

        Class<? extends Map> mapTypeToUse;
        if (configMapType != null) {
            mapTypeToUse = configMapType;
        } else {
            mapTypeToUse = thisMapType;
        }
        builder.mapType(mapTypeToUse);

        // Build and populate the new map
        CompactMap<K, V> newMap = builder.build();
        newMap.putAll(this);
        return newMap;
    }
    
    /* ------------------------------------------------------------ */
    // iterators

    /**
     * Base iterator implementation for CompactMap's collection views.
     * <p>
     * Handles iteration across all storage states (empty, single entry,
     * array, and map). Provides concurrent modification detection and
     * supports element removal. Extended by key, value, and entry iterators.
     * </p>
     * <p>
     * Fail-fast detection works without a per-instance modCount field (CompactMap's
     * design axiom is a single {@code val} field): every structural change in the
     * array/single/empty states replaces the {@code val} reference, so identity-comparing
     * a snapshot detects them — including add+remove sequences that leave the size
     * unchanged. In MAP state {@code val} is stable and detection is inherited from the
     * backing map's own fail-fast iterator; boundary transitions (MAP&rarr;array/EMPTY)
     * replace {@code val} and are caught by the snapshot. With concurrent backing maps,
     * MAP-state iteration is weakly consistent, matching the backing map's own semantics.
     * </p>
     */
    abstract class CompactIterator {
        Iterator<Map.Entry<K, V>> mapIterator;
        Object current;
        int expectedSize;
        Object expectedVal;
        int index;

        CompactIterator() {
            expectedSize = size();
            expectedVal = val;
            current = EMPTY_MAP;
            index = -1;

            if (val instanceof Object[]) {   // State 3: 2 to compactSize
                if (shouldSortArrayForIteration()) {
                    sortCompactArray((Object[]) val);
                }
            } else if (val instanceof Map) {   // State 4: > compactSize
                mapIterator = ((Map<K, V>) val).entrySet().iterator();
            } else if (val == EMPTY_MAP) {   // State 1: empty
                // Already handled by initialization of current and index
            } else {   // State 2: size == 1
                // Single value or CompactMapEntry handled in next() methods
            }
        }

        public final boolean hasNext() {
            if (val instanceof Object[]) {   // State 3: 2 to compactSize
                return (index + 1) < expectedSize;
            } else if (val instanceof Map) {   // State 4: > compactSize
                return mapIterator.hasNext();
            } else if (val == EMPTY_MAP) {   // State 1: empty
                return false;
            } else {   // State 2: size == 1
                return index < 0;  // Only allow one iteration
            }
        }

        /**
         * Whether the map changed structurally since this iterator last looked. At size one, overwriting the value
         * replaces the stored object (the value itself, or a new entry) without a structural change -- put() of a key
         * the map holds is none for a HashMap -- and that is told apart by the key, which stays the same.
         */
        private boolean structurallyModified() {
            if (val == expectedVal) {
                return false;
            }
            if (holdsOneEntry(val) && holdsOneEntry(expectedVal)
                    && areKeysEqual(keyOfOneEntry(val), keyOfOneEntry(expectedVal))) {
                expectedVal = val;
                return false;
            }
            return true;
        }

        private boolean holdsOneEntry(Object state) {
            return !(state == EMPTY_MAP || state instanceof Object[] || state instanceof Map);
        }

        private Object keyOfOneEntry(Object state) {
            return state instanceof CompactMap.CompactMapEntry ? ((CompactMapEntry) state).getKey()
                    : getSingleValueKey();
        }

        final void advance() {
            if (structurallyModified()) {
                throw new ConcurrentModificationException();
            }
            if (++index >= expectedSize) {
                throw new NoSuchElementException();
            }
            if (val instanceof Object[]) {  // State 3: 2 to compactSize
                current = ((Object[]) val)[index * 2];  // For keys - values adjust in subclasses
            } else if (val instanceof Map) {  // State 4: > compactSize
                current = mapIterator.next();
            } else if (val == EMPTY_MAP) {  // State 1: empty
                throw new NoSuchElementException();
            } else {  // State 2: size == 1
                current = getLogicalSingleKey();
            }
        }

        public final void remove() {
            if (current == EMPTY_MAP) {
                throw new IllegalStateException();
            }
            if (structurallyModified()) {
                throw new ConcurrentModificationException();
            }

            if (mapIterator != null) {
                mapIterator.remove();
                Map<K, V> map = (Map<K, V>) val;
                if (map.size() <= compactSize()) {
                    // The rest go back to the compact state their number calls for (empty, one entry or an
                    // array, in the map's iteration order); the iteration continues over it
                    mapIterator = null;
                    compactFromMap(map);
                }
            } else {
                CompactMap.this.remove(current);
            }

            index--;
            current = EMPTY_MAP;
            expectedSize--;
            expectedVal = val;
        }
    }

    /**
     * Iterator over the map's keys, maintaining storage-appropriate iteration.
     * <p>
     * Provides key-specific iteration behavior while inheriting storage state
     * management and concurrent modification detection from CompactIterator.
     * </p>
     */
    final class CompactKeyIterator extends CompactMap<K, V>.CompactIterator implements Iterator<K> {
        public K next() {
            advance();
            if (mapIterator != null) {
                return ((Map.Entry<K, V>) current).getKey();
            } else {
                return (K) current;
            }
        }
    }

    /**
     * Iterator over the map's values, maintaining storage-appropriate iteration.
     * <p>
     * Provides value-specific iteration behavior while inheriting storage state
     * management and concurrent modification detection from CompactIterator.
     * </p>
     */
    final class CompactValueIterator extends CompactMap<K, V>.CompactIterator implements Iterator<V> {
        public V next() {
            advance();
            if (mapIterator != null) {
                return ((Map.Entry<K, V>) current).getValue();
            } else if (expectedSize == 1) {
                return getLogicalSingleValue();
            } else {
                return (V) ((Object[]) val)[(index * 2) + 1];
            }
        }
    }

    /**
     * Iterator over the map's entries, maintaining storage-appropriate iteration.
     * <p>
     * Provides entry-specific iteration behavior, creating appropriate entry objects
     * for each storage state while inheriting concurrent modification detection
     * from CompactIterator.
     * </p>
     */
    final class CompactEntryIterator extends CompactMap<K, V>.CompactIterator implements Iterator<Map.Entry<K, V>> {
        public Map.Entry<K, V> next() {
            advance();
            if (mapIterator != null) {
                return (Map.Entry<K, V>) current;
            } else if (expectedSize == 1) {
                if (val instanceof CompactMap.CompactMapEntry) {
                    return (CompactMapEntry) val;
                } else {
                    return new CompactMapEntry(getLogicalSingleKey(), getLogicalSingleValue());
                }
            } else {
                Object[] objs = (Object[]) val;
                return new CompactMapEntry((K) objs[(index * 2)], (V) objs[(index * 2) + 1]);
            }
        }
    }

    /**
     * Creates a new CompactMap instance with specified configuration options.
     * <p>
     * Validates options, generates appropriate template class, and instantiates
     * the map. Template class is cached for reuse with identical configurations.
     * If source map provided in options, initializes with its entries.
     * </p>
     *
     * <table border="1" summary="Configuration Options">
     *   <caption>Available Configuration Options</caption>
     *   <tr>
     *     <th>Option Key</th>
     *     <th>Type</th>
     *     <th>Description</th>
     *     <th>Default</th>
     *   </tr>
     *   <tr>
     *     <td>{@link #COMPACT_SIZE}</td>
     *     <td>Integer</td>
     *     <td>Maximum size before switching to backing map</td>
     *     <td>50</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #CASE_SENSITIVE}</td>
     *     <td>Boolean</td>
     *     <td>Whether String keys are case-sensitive</td>
     *     <td>true</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #MAP_TYPE}</td>
     *     <td>{@code Class<? extends Map>}</td>
     *     <td>Type of backing map to use</td>
     *     <td>HashMap.class</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #SINGLE_KEY}</td>
     *     <td>K</td>
     *     <td>Key for optimized single-value storage</td>
     *     <td>"id"</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #SOURCE_MAP}</td>
     *     <td>{@code Map<K,V>}</td>
     *     <td>Initial entries for the map</td>
     *     <td>null</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #ORDERING}</td>
     *     <td>String</td>
     *     <td>One of: {@link #UNORDERED}, {@link #SORTED}, {@link #REVERSE}, {@link #INSERTION}</td>
     *     <td>UNORDERED</td>
     *   </tr>
     * </table>
     *
     * @param <K> the type of keys maintained by the map
     * @param <V> the type of values maintained by the map
     * @param options configuration options for the map
     * @return a new CompactMap instance configured according to options
     * @throws IllegalArgumentException if options are invalid or incompatible
     * @throws IllegalStateException if template generation or instantiation fails
     *
     * <p>Works on both JDK and JRE runtimes: specialization patches a pre-compiled
     * bytecode template and defines it directly — no {@code javax.tools.JavaCompiler}
     * is required.</p>
     */
    static <K, V> CompactMap<K, V> newMap(Map<String, Object> options) {
        // A configuration built before is a class at once -- unless a source map is given, whose ordering the
        // validation checks against the configuration's
        boolean cacheable = options.get(SOURCE_MAP) == null;
        BuildKey buildKey = cacheable ? new BuildKey(options) : null;
        Class<?> templateClass = cacheable ? BUILT_TEMPLATES.get(buildKey) : null;
        if (templateClass == null) {
            validateAndFinalizeOptions(options);
            templateClass = TemplateGenerator.getOrCreateTemplateClass(options);
            if (cacheable && BUILT_TEMPLATES.size() < MAX_BUILD_CACHE) {
                BUILT_TEMPLATES.putIfAbsent(buildKey, templateClass);
            }
        }

        try {
            // Create new instance (constructor cached — build() runs per deserialized
            // instance in json-io's CompactMap/CompactSet factories)
            Constructor<?> ctor = TEMPLATE_CONSTRUCTORS.get(templateClass);
            if (ctor == null) {
                ctor = templateClass.getDeclaredConstructor();      // there is none: throws, as it did
            }
            CompactMap<K, V> map = (CompactMap<K, V>) ctor.newInstance();

            // Initialize with source map if provided
            Map<K, V> source = (Map<K, V>) options.get(SOURCE_MAP);
            if (source != null) {
                map.putAll(source);
            }

            return map;
        } catch (NoSuchMethodException | InvocationTargetException | InstantiationException | IllegalAccessException e) {
            throw new IllegalStateException("Failed to create CompactMap instance", e);
        }
    }

    /**
     * Validates and finalizes the configuration options for creating a CompactMap.
     * <p>
     * This method performs several important tasks:
     * <ul>
     *   <li>Validates the compactSize is >= 2</li>
     *   <li>Determines and validates the appropriate map type based on ordering requirements</li>
     *   <li>Ensures compatibility between 'ordering' property and map type</li>
     *   <li>Handles case sensitivity settings</li>
     *   <li>Validates source map compatibility if provided</li>
     * </ul>
     * </p>
     * <p>
     * The method may modify the options map to:
     * <ul>
     *   <li>Set default values for missing options</li>
     *   <li>Adjust the map type based on requirements (e.g., wrapping in CaseInsensitiveMap)</li>
     *   <li>Store the original map type as INNER_MAP_TYPE when wrapping is needed</li>
     * </ul>
     * </p>
     *
     * @param options the map of configuration options to validate and finalize. The map may be modified
     *               by this method.
     * @throws IllegalArgumentException if:
     *         <ul>
     *           <li>compactSize is less than 2</li>
     *           <li>map type is incompatible with specified ordering</li>
     *           <li>source map's ordering conflicts with requested ordering</li>
     *           <li>IdentityHashMap or WeakHashMap is specified as map type</li>
     *           <li>specified map type is not a Map class</li>
     *           <li>map type comes from a disallowed package</li>
     *         </ul>
     * @see #COMPACT_SIZE
     * @see #CASE_SENSITIVE
     * @see #MAP_TYPE
     * @see #ORDERING
     * @see #SOURCE_MAP
     */
    static void validateAndFinalizeOptions(Map<String, Object> options) {
        String ordering = (String) options.getOrDefault(ORDERING, UNORDERED);

        // Validate compactSize
        int compactSize = (int) options.getOrDefault(COMPACT_SIZE, DEFAULT_COMPACT_SIZE);
        if (compactSize < 2) {
            throw new IllegalArgumentException("compactSize must be >= 2");
        }
        int maxCompactSize = limitFromProperty(MAX_COMPACT_SIZE_PROPERTY, DEFAULT_MAX_COMPACT_SIZE);
        if (compactSize > maxCompactSize) {
            if (COMPACT_SIZE_CLIPPED_LOGGED.compareAndSet(false, true)) {
                LOG.info("CompactMap compactSize " + compactSize + " is above the maximum of " + maxCompactSize
                        + " and was clipped to it: a larger array only makes lookups slower. Logged once; system"
                        + " property " + MAX_COMPACT_SIZE_PROPERTY + " sets the maximum.");
            }
            options.put(COMPACT_SIZE, maxCompactSize);
        }

        Class<? extends Map> mapType = determineMapType(options, ordering);
        if (!isAllowedMapType(mapType)) {
            throw new IllegalArgumentException("Map type " + mapType.getName() +
                    " is not from an allowed package");
        }
        boolean caseSensitive = (boolean) options.getOrDefault(CASE_SENSITIVE, DEFAULT_CASE_SENSITIVE);

        // Store the validated mapType
        options.put(MAP_TYPE, mapType);

        // Get remaining options
        Map<?, ?> sourceMap = (Map<?, ?>) options.get(SOURCE_MAP);

        // Check source map ordering compatibility
        if (sourceMap != null) {
            String sourceOrdering = MapUtilities.detectMapOrdering(sourceMap);
            if (!UNORDERED.equals(ordering) && !UNORDERED.equals(sourceOrdering) &&
                    !ordering.equals(sourceOrdering) && !MapUtilities.isAlsoOrdered(sourceMap, ordering)) {
                throw new IllegalArgumentException(
                        "Requested ordering '" + ordering +
                                "' conflicts with source map's ordering '" + sourceOrdering +
                                "'. Map structure: " + MapUtilities.getMapStructureString(sourceMap));
            }
        }

        // Handle case sensitivity
        if (!caseSensitive && (!SORTED.equals(ordering) && !REVERSE.equals(ordering) && (mapType != CaseInsensitiveMap.class))) {
            options.put(INNER_MAP_TYPE, mapType);
            options.put(MAP_TYPE, CaseInsensitiveMap.class);
        }

        // Final default resolution
        options.putIfAbsent(COMPACT_SIZE, DEFAULT_COMPACT_SIZE);
        options.putIfAbsent(CASE_SENSITIVE, DEFAULT_CASE_SENSITIVE);
    }

    /**
     * Determines the appropriate Map implementation based on configuration options and ordering requirements.
     * <p>
     * This method performs several tasks:
     * <ul>
     *     <li>Validates that unsupported map types (IdentityHashMap, WeakHashMap) are not used</li>
     *     <li>Determines the appropriate map type based on ordering if none specified</li>
     *     <li>Infers ordering from map type if ordering not specified</li>
     *     <li>Validates compatibility between specified map type and ordering</li>
     * </ul>
     *
     * @param options the configuration options map containing:
     *               <ul>
     *                   <li>{@link #MAP_TYPE} - optional, the requested map implementation</li>
     *                   <li>{@link #ORDERING} - optional, the requested ordering strategy</li>
     *               </ul>
     * @param ordering the current ordering strategy (UNORDERED, SORTED, REVERSE, or INSERTION)
     *
     * @return the determined map implementation class to use
     *
     * @throws IllegalArgumentException if:
     *         <ul>
     *             <li>IdentityHashMap or WeakHashMap is specified</li>
     *             <li>specified map type is not compatible with requested ordering</li>
     *             <li>specified map type is not a Map class</li>
     *         </ul>
     *
     * @see #UNORDERED
     * @see #SORTED
     * @see #REVERSE
     * @see #INSERTION
     */
    private static Class<? extends Map> determineMapType(Map<String, Object> options, String ordering) {
        Class<? extends Map> rawMapType = (Class<? extends Map>) options.get(MAP_TYPE);

        // Handle special map types first
        if (rawMapType != null) {
            if (IdentityHashMap.class.isAssignableFrom(rawMapType)) {
                throw new IllegalArgumentException(
                        "IdentityHashMap is not supported as it compares keys by reference identity");
            }
            if (WeakHashMap.class.isAssignableFrom(rawMapType)) {
                throw new IllegalArgumentException(
                        "WeakHashMap is not supported as it can unpredictably remove entries");
            }
        }

        // Determine map type and ordering together
        if (rawMapType == null) {
            // No map type specified, determine based on ordering
            if (ordering.equals(INSERTION)) {
                rawMapType = LinkedHashMap.class;
            } else if (ordering.equals(SORTED) || ordering.equals(REVERSE)) {
                rawMapType = TreeMap.class;
            } else {
                rawMapType = DEFAULT_MAP_TYPE;
            }
        } else if (options.get(ORDERING) == null) {
            // Map type specified but no ordering, determine ordering from map type
            if (LinkedHashMap.class.isAssignableFrom(rawMapType) ||
                    EnumMap.class.isAssignableFrom(rawMapType)) {
                ordering = INSERTION;
            } else if (SortedMap.class.isAssignableFrom(rawMapType)) {
                // Locale.ROOT: a Turkish default lowers DESCENDING to "descendıng" (dotless i)
                String typeName = rawMapType.getName().toLowerCase(Locale.ROOT);
                ordering = typeName.contains(REVERSE) || typeName.contains("descending")
                        ? REVERSE : SORTED;
            } else {
                ordering = UNORDERED;
            }
            options.put(ORDERING, ordering);
        }

        // Validate compatibility
        if (!(rawMapType == CompactMap.class ||
                rawMapType == CaseInsensitiveMap.class ||
                rawMapType == TrackingMap.class)) {

            boolean isValidForOrdering;
            if (ordering.equals(INSERTION)) {
                isValidForOrdering = LinkedHashMap.class.isAssignableFrom(rawMapType) ||
                        EnumMap.class.isAssignableFrom(rawMapType);
            } else if (ordering.equals(SORTED) || ordering.equals(REVERSE)) {
                isValidForOrdering = SortedMap.class.isAssignableFrom(rawMapType);
            } else {
                isValidForOrdering = true; // Any map can be unordered
            }

            if (!isValidForOrdering) {
                throw new IllegalArgumentException("Map type " + rawMapType.getSimpleName() +
                        " is not compatible with ordering '" + ordering + "'");
            }
        }
        
        // Validate mapType is actually a Map
        options.put(MAP_TYPE, rawMapType);
        if (rawMapType != null && !Map.class.isAssignableFrom(rawMapType)) {
            throw new IllegalArgumentException("mapType must be a Map class");
        }
        
        return rawMapType;
    }

    /**
     * Returns a builder for creating customized CompactMap instances.
     * <p>
     * For detailed configuration options and examples, see {@link Builder}.
     * Specialized subclasses are generated by patching a pre-compiled bytecode
     * template, so this API works on both JDK and JRE runtimes.
     * <p>
     * Note: When method chaining directly from builder(), you may need to provide
     * a type witness to help type inference:
     * <pre>{@code
     * // Type witness needed:
     * CompactMap<String, Integer> map = CompactMap.<String, Integer>builder()
     *         .sortedOrder()
     *         .build();
     *
     * // Alternative without type witness:
     * Builder<String, Integer> builder = CompactMap.builder();
     * CompactMap<String, Integer> map = builder.sortedOrder().build();
     * }</pre>
     *
     * @param <K> the type of keys maintained by the map
     * @param <V> the type of mapped values
     * @return a new CompactMapBuilder instance
     *
     * @see Builder
     */
    public static <K, V> Builder<K, V> builder() {
        return new Builder<>();
    }

    /**
     * Builder class for creating customized CompactMap instances.
     * <p>
     * Simple example with common options:
     * <pre>{@code
     * CompactMap<String, Object> map = CompactMap.<String, Object>builder()
     *         .caseSensitive(false)
     *         .sortedOrder()
     *         .build();
     * }</pre>
     * <p>
     * Note the type witness ({@code <String, Object>}) in the example above. This explicit type
     * information is required when method chaining directly from builder() due to Java's type
     * inference limitations. Alternatively, you can avoid the type witness by splitting the
     * builder creation and configuration:
     * <pre>{@code
     * // Using type witness
     * CompactMap<String, Object> map1 = CompactMap.<String, Object>builder()
     *         .sortedOrder()
     *         .build();
     *
     * // Without type witness
     * Builder<String, Object> builder = CompactMap.builder();
     * CompactMap<String, Object> map2 = builder
     *         .sortedOrder()
     *         .build();
     * }</pre>
     * <p>
     * Comprehensive example with all options:
     * <pre>{@code
     * CompactMap<String, Object> map = CompactMap.<String, Object>builder()
     *         .caseSensitive(false)           // Enable case-insensitive key comparison
     *         .compactSize(80)                // Set threshold for switching to backing map
     *         .mapType(LinkedHashMap.class)   // Specify backing map implementation
     *         .singleValueKey("uuid")         // Optimize storage for single entry with this key
     *         .sourceMap(existingMap)         // Initialize with entries from another map
     *         .insertionOrder()               // Or: .reverseOrder(), .sortedOrder(), .noOrder()
     *         .build();
     * }</pre>
     * 
     * <table border="1" cellpadding="5" summary="Builder Options">
     *   <caption>Available Builder Options</caption>
     *   <tr>
     *     <th>Method</th>
     *     <th>Description</th>
     *     <th>Default</th>
     *   </tr>
     *   <tr>
     *     <td>{@link #caseSensitive(boolean)}</td>
     *     <td>Controls case sensitivity for string keys</td>
     *     <td>true</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #compactSize(int)}</td>
     *     <td>Maximum size before switching to backing map</td>
     *     <td>50</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #mapType(Class)}</td>
     *     <td>Type of backing map when size exceeds compact size</td>
     *     <td>HashMap.class</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #singleValueKey(Object)}</td>
     *     <td>Special key that enables optimized storage when map contains only one entry with this key</td>
     *     <td>"id"</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #sourceMap(Map)}</td>
     *     <td>Initializes the CompactMap with entries from the provided map</td>
     *     <td>null</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #sortedOrder()}</td>
     *     <td>Maintains keys in sorted order</td>
     *     <td>unordered</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #reverseOrder()}</td>
     *     <td>Maintains keys in reverse order</td>
     *     <td>unordered</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #insertionOrder()}</td>
     *     <td>Maintains keys in insertion order</td>
     *     <td>unordered</td>
     *   </tr>
     *   <tr>
     *     <td>{@link #noOrder()}</td>
     *     <td>Explicitly sets unordered behavior</td>
     *     <td>unordered</td>
     *   </tr>
     * </table>
     *
     * @param <K> the type of keys maintained by the map
     * @param <V> the type of mapped values
     *
     * @see CompactMap
     */
    public static final class Builder<K, V> {
        private final Map<String, Object> options;

        private Builder() {
            options = new HashMap<>();
        }

        /**
         * Sets whether String keys should be compared case-sensitively.
         * <p>
         * When set to false, String keys will be compared ignoring case. For example,
         * "Key", "key", and "KEY" would all be considered equal. This setting only
         * affects String keys; other key types are compared normally. Maps can
         * contain heterogeneous content (Strings, Numbers, null, as keys).
         *
         * @param caseSensitive true for case-sensitive comparison (default),
         *                      false for case-insensitive comparison
         * @return this builder instance for method chaining
         */
        public Builder<K, V> caseSensitive(boolean caseSensitive) {
            options.put(CASE_SENSITIVE, caseSensitive);
            return this;
        }

        /**
         * Sets the type of Map to use when size exceeds compact storage threshold.
         * <p>
         * Common map types include:
         * <ul>
         *     <li>{@link HashMap} - Default, unordered storage</li>
         *     <li>{@link TreeMap} - Sorted key order</li>
         *     <li>{@link LinkedHashMap} - Insertion order</li>
         * </ul>
         * Note: {@link IdentityHashMap} and {@link WeakHashMap} are not supported.
         * The map type must come from an allowed package
         * ({@code java.util.*}, {@code java.util.concurrent.*}, or
         * {@code com.cedarsoftware.util.*}).
         *
         * @param mapType the Class object representing the desired Map implementation
         * @return this builder instance for method chaining
         * @throws IllegalArgumentException if mapType is not a Map class or is
         *         from a disallowed package
         */
        public Builder<K, V> mapType(Class<? extends Map> mapType) {
            if (!Map.class.isAssignableFrom(mapType)) {
                throw new IllegalArgumentException("mapType must be a Map class");
            }
            if (!isAllowedMapType(mapType)) {
                throw new IllegalArgumentException("Map type " + mapType.getName() +
                        " is not from an allowed package");
            }
            options.put(MAP_TYPE, mapType);
            return this;
        }

        /**
         * Sets a special key for optimized single-entry storage.
         * <p>
         * When the map contains exactly one entry with this key, the value is stored
         * directly without wrapper objects, reducing memory overhead. The default
         * single value key is "id".
         *
         * @param key the key to use for optimized single-entry storage
         * @return this builder instance for method chaining
         * @throws IllegalArgumentException if key is null or contains invalid characters when used in class generation
         */
        public Builder<K, V> singleValueKey(K key) {
            if (key == null) {
                throw new IllegalArgumentException("Single value key cannot be null");
            }
            // Validate that the key is safe for use in class name generation
            String keyStr = String.valueOf(key);
            if (keyStr.length() > 50) {
                throw new IllegalArgumentException("Single value key is too long (max 50 characters): " + keyStr.length());
            }
            options.put(SINGLE_KEY, key);
            return this;
        }

        /**
         * Sets the maximum size for compact array storage.
         * <p>
         * When the map size is between 2 and this value, entries are stored in a
         * compact array format. Above this size, entries are moved to a backing map.
         * Must be greater than or equal to 2.
         *
         * @param size the maximum number of entries to store in compact format
         * @return this builder instance for method chaining
         * @throws IllegalArgumentException if size is less than 2
         */
        public Builder<K, V> compactSize(int size) {
            if (size < 2) {
                throw new IllegalArgumentException("Compact size must be >= 2, got: " + size);
            }
            options.put(COMPACT_SIZE, size);
            return this;
        }

        /**
         * Configures the map to maintain keys in natural sorted order.
         * <p>
         * Keys must be {@link Comparable} or a {@link ClassCastException} will be
         * thrown when incomparable keys are inserted. For String keys, the ordering
         * respects the case sensitivity setting.
         *
         * @return this builder instance for method chaining
         */
        public Builder<K, V> sortedOrder() {
            options.put(ORDERING, CompactMap.SORTED);
            return this;
        }

        /**
         * Configures the map to maintain keys in reverse sorted order.
         * <p>
         * Keys must be {@link Comparable} or a {@link ClassCastException} will be
         * thrown when incomparable keys are inserted. For String keys, the ordering
         * respects the case sensitivity setting.
         *
         * @return this builder instance for method chaining
         */
        public Builder<K, V> reverseOrder() {
            options.put(ORDERING, CompactMap.REVERSE);
            return this;
        }

        /**
         * Configures the map to maintain keys in insertion order.
         * <p>
         * The iteration order will match the order in which entries were added
         * to the map. This ordering is preserved even when entries are updated.
         *
         * @return this builder instance for method chaining
         */
        public Builder<K, V> insertionOrder() {
            options.put(ORDERING, CompactMap.INSERTION);
            return this;
        }

        /**
         * Explicitly configures the map to not maintain any specific ordering.
         * <p>
         * This is the default behavior if no ordering is specified. The iteration
         * order may change as entries are added or removed.
         *
         * @return this builder instance for method chaining
         */
        public Builder<K, V> noOrder() {
            options.put(ORDERING, CompactMap.UNORDERED);
            return this;
        }

        /**
         * Initializes the map with entries from the specified source map.
         * <p>
         *
         * @param source the map whose entries are to be copied
         * @return this builder instance for method chaining
         * @throws IllegalArgumentException if source is null or source map's ordering conflicts with
         *         configured ordering
         */
        public Builder<K, V> sourceMap(Map<K, V> source) {
            if (source == null) {
                throw new IllegalArgumentException("Source map cannot be null");
            }
            options.put(SOURCE_MAP, source);
            return this;
        }

        /**
         * Creates a new CompactMap instance with the configured options.
         * <p>
         * This method validates all options and creates a specialized implementation
         * based on the configuration. The resulting map is optimized for the
         * specified combination of options.
         *
         * <p>Works on both JDK and JRE runtimes: the specialized subclass is produced
         * by patching a pre-compiled bytecode template — no {@code javax.tools.JavaCompiler}
         * is required.</p>
         *
         * @return a new CompactMap instance
         * @throws IllegalStateException if template generation or instantiation fails
         */
        public CompactMap<K, V> build() {
            return CompactMap.newMap(options);
        }
    }

    // -----------------------------------------------------------------------------------------------------------------

    /**
     * Internal class that handles dynamic generation of specialized CompactMap implementations.
     * <p>
     * This class generates optimized CompactMap subclasses at runtime using bytecode template
     * manipulation. A pre-compiled template class is patched with a unique class name (based on
     * SHA-1 hash of configuration), and configuration values are injected via static fields
     * after class loading.
     * <p>
     * This approach eliminates the dependency on javax.tools.JavaCompiler, making CompactMap
     * work in JRE-only environments, containers, and other restricted runtime environments.
     * <p>
     * This is an implementation detail and not part of the public API.
     *
     * <h3>Template Source Code</h3>
     * <p>The bytecode template is generated from the following Java source code. This source
     * is maintained in {@code src/test/java/.../StandaloneBytecodeGenerator.java} and compiled
     * to produce the BYTECODE_TEMPLATE constant below.</p>
     * <pre>{@code
     * package com.cedarsoftware.util;
     *
     * import java.util.Comparator;
     * import java.util.Map;
     *
     * public class CompactMap$0000000000000000 extends CompactMap {
     *     // Static fields - injected after class loading
     *     private static boolean _caseSensitive;
     *     private static int _compactSize;
     *     private static String _singleKey;
     *     private static String _ordering;
     *     private static String _mapClassName;
     *     private static String _innerMapClassName;
     *
     *     @Override
     *     protected boolean isCaseInsensitive() {
     *         return !_caseSensitive;
     *     }
     *
     *     @Override
     *     protected int compactSize() {
     *         return _compactSize;
     *     }
     *
     *     @Override
     *     protected Object getSingleValueKey() {
     *         return _singleKey;
     *     }
     *
     *     @Override
     *     protected String getOrdering() {
     *         return _ordering;
     *     }
     *
     *     @Override
     *     protected Map getNewMap() {
     *         try {
     *             Class<?> mapClass = Class.forName(_mapClassName);
     *             // Handle CaseInsensitiveMap specially - it needs an inner map
     *             if (_innerMapClassName != null &&
     *                     "com.cedarsoftware.util.CaseInsensitiveMap".equals(_mapClassName)) {
     *                 Class<?> innerMapClass = Class.forName(_innerMapClassName);
     *                 Map innerMap;
     *                 // Create inner map with capacity if possible
     *                 try {
     *                     java.lang.reflect.Constructor<?> ctor =
     *                             innerMapClass.getConstructor(int.class);
     *                     innerMap = (Map) ctor.newInstance(_compactSize + 1);
     *                 } catch (NoSuchMethodException e) {
     *                     innerMap = (Map) innerMapClass.getDeclaredConstructor().newInstance();
     *                 }
     *                 // Create CaseInsensitiveMap with the inner map
     *                 java.lang.reflect.Constructor<?> ciCtor = mapClass.getConstructor(Map.class);
     *                 return (Map) ciCtor.newInstance(innerMap);
     *             }
     *             // Try capacity constructor first (HashMap, LinkedHashMap, etc.)
     *             try {
     *                 java.lang.reflect.Constructor<?> ctor = mapClass.getConstructor(int.class);
     *                 return (Map) ctor.newInstance(_compactSize + 1);
     *             } catch (NoSuchMethodException e) {
     *                 // Fall through
     *             }
     *             // Try Comparator constructor for sorted maps
     *             if ("sorted".equals(_ordering) || "reverse".equals(_ordering)) {
     *                 try {
     *                     java.lang.reflect.Constructor<?> ctor =
     *                             mapClass.getConstructor(Comparator.class);
     *                     Comparator<Object> comp = new CompactMap.CompactMapComparator(
     *                             !_caseSensitive, "reverse".equals(_ordering));
     *                     return (Map) ctor.newInstance(comp);
     *                 } catch (NoSuchMethodException e) {
     *                     // Fall through
     *                 }
     *             }
     *             // Default constructor
     *             return (Map) mapClass.getDeclaredConstructor().newInstance();
     *         } catch (Exception e) {
     *             throw new IllegalStateException("Failed to create map: " + _mapClassName, e);
     *         }
     *     }
     * }
     * }</pre>
     */
    private static final class TemplateGenerator {
        private static final String TEMPLATE_CLASS_PREFIX = "com.cedarsoftware.util.CompactMap$";

        // Placeholder in bytecode that gets patched with actual class name hash
        private static final String CLASS_NAME_PLACEHOLDER = "0000000000000000";
        private static final byte[] PLACEHOLDER_BYTES = CLASS_NAME_PLACEHOLDER.getBytes(StandardCharsets.UTF_8);

        // Pre-compiled bytecode template (generated by StandaloneBytecodeGenerator)
        // Template class: com.cedarsoftware.util.CompactMap$0000000000000000
        // This bytecode contains static fields that are injected after defineClass():
        //   _caseSensitive (boolean), _compactSize (int), _singleKey (String),
        //   _ordering (String), _mapClassName (String), _innerMapClassName (String)
        private static final String BYTECODE_TEMPLATE =
            "CAFEBABE0000003400780A000200030700040C00050006010021636F6D2F6365646172736F66" +
            "74776172652F7574696C2F436F6D706163744D61700100063C696E69743E0100032829560900" +
            "08000907000A0C000B000C010032636F6D2F6365646172736F6674776172652F7574696C2F43" +
            "6F6D706163744D6170243030303030303030303030303030303001000E5F6361736553656E73" +
            "69746976650100015A090008000E0C000F001001000C5F636F6D7061637453697A6501000149" +
            "09000800120C0013001401000A5F73696E676C654B65790100124C6A6176612F6C616E672F53" +
            "7472696E673B09000800160C001700140100095F6F72646572696E6709000800190C001A0014" +
            "01000D5F6D6170436C6173734E616D650A001C001D07001E0C001F002001000F6A6176612F6C" +
            "616E672F436C617373010007666F724E616D65010025284C6A6176612F6C616E672F53747269" +
            "6E673B294C6A6176612F6C616E672F436C6173733B09000800220C002300140100125F696E6E" +
            "65724D6170436C6173734E616D65080025010029636F6D2E6365646172736F6674776172652E" +
            "7574696C2E43617365496E73656E7369746976654D61700A002700280700290C002A002B0100" +
            "106A6176612F6C616E672F537472696E67010006657175616C73010015284C6A6176612F6C61" +
            "6E672F4F626A6563743B295A09002D002E07002F0C003000310100116A6176612F6C616E672F" +
            "496E7465676572010004545950450100114C6A6176612F6C616E672F436C6173733B0A001C00" +
            "330C0034003501000E676574436F6E7374727563746F72010033285B4C6A6176612F6C616E67" +
            "2F436C6173733B294C6A6176612F6C616E672F7265666C6563742F436F6E7374727563746F72" +
            "3B0700370100106A6176612F6C616E672F4F626A6563740A002D00390C003A003B0100077661" +
            "6C75654F660100162849294C6A6176612F6C616E672F496E74656765723B0A003D003E07003F" +
            "0C0040004101001D6A6176612F6C616E672F7265666C6563742F436F6E7374727563746F7201" +
            "000B6E6577496E7374616E6365010027285B4C6A6176612F6C616E672F4F626A6563743B294C" +
            "6A6176612F6C616E672F4F626A6563743B07004301000D6A6176612F7574696C2F4D61700700" +
            "4501001F6A6176612F6C616E672F4E6F537563684D6574686F64457863657074696F6E0A001C" +
            "00470C004800350100166765744465636C61726564436F6E7374727563746F7208004A010006" +
            "736F7274656408004C0100077265766572736507004E0100146A6176612F7574696C2F436F6D" +
            "70617261746F72070050010036636F6D2F6365646172736F6674776172652F7574696C2F436F" +
            "6D706163744D617024436F6D706163744D6170436F6D70617261746F720A004F00520C000500" +
            "53010005285A5A29560700550100136A6176612F6C616E672F457863657074696F6E07005701" +
            "001F6A6176612F6C616E672F496C6C6567616C5374617465457863657074696F6E0700590100" +
            "176A6176612F6C616E672F537472696E674275696C6465720A0058000308005C010016466169" +
            "6C656420746F20637265617465206D61703A200A0058005E0C005F0060010006617070656E64" +
            "01002D284C6A6176612F6C616E672F537472696E673B294C6A6176612F6C616E672F53747269" +
            "6E674275696C6465723B0A005800620C00630064010008746F537472696E6701001428294C6A" +
            "6176612F6C616E672F537472696E673B0A005600660C0005006701002A284C6A6176612F6C61" +
            "6E672F537472696E673B4C6A6176612F6C616E672F5468726F7761626C653B2956010004436F" +
            "646501000F4C696E654E756D6265725461626C65010011697343617365496E73656E73697469" +
            "766501000328295A01000D537461636B4D61705461626C6501000B636F6D7061637453697A65" +
            "01000328294901001167657453696E676C6556616C75654B657901001428294C6A6176612F6C" +
            "616E672F4F626A6563743B01000B6765744F72646572696E670100096765744E65774D617001" +
            "001128294C6A6176612F7574696C2F4D61703B01000A536F7572636546696C65010020436F6D" +
            "706163744D617024303030303030303030303030303030302E6A61766101000C496E6E657243" +
            "6C6173736573010014436F6D706163744D6170436F6D70617261746F72002100080002000000" +
            "06000A000B000C0000000A000F00100000000A001300140000000A001700140000000A001A00" +
            "140000000A0023001400000006000100050006000100680000001D00010001000000052AB700" +
            "01B1000000010069000000060001000000060004006A006B000100680000002F000100010000" +
            "000CB200079A000704A7000403AC00000002006900000006000100000011006C000000050002" +
            "0A40010004006D006E000100680000001C0001000100000004B2000DAC000000010069000000" +
            "060001000000160004006F0070000100680000001C0001000100000004B20011B00000000100" +
            "690000000600010000001B000400710064000100680000001C0001000100000004B20015B000" +
            "000001006900000006000100000020000400720073000100680000023C0006000500000128B2" +
            "0018B8001B4CB20021C600751224B20018B6002699006AB20021B8001B4D2C04BD001C5903B2" +
            "002C53B600323A04190404BD00365903B2000D0460B8003853B6003CC000424EA700183A042C" +
            "03BD001CB6004603BD0036B6003CC000424E2B04BD001C5903124253B600323A04190404BD00" +
            "3659032D53B6003CC00042B02B04BD001C5903B2002C53B600324D2C04BD00365903B2000D04" +
            "60B8003853B6003CC00042B04D1249B20015B600269A000E124BB20015B6002699003D2B04BD" +
            "001C5903124D53B600324DBB004F59B200079A000704A7000403124BB20015B60026B700514E" +
            "2C04BD003659032D53B6003CC00042B04D2B03BD001CB6004603BD0036B6003CC00042B04CBB" +
            "005659BB005859B7005A125BB6005DB20018B6005DB600612BB70065BF0007001F0047004A00" +
            "44007F00A400A5004400BC00F400F500440000007E01090054007F00A40109005400A500F401" +
            "09005400F501080109005400020069000000560015000000260007002800180029001F002D00" +
            "2F002E00470031004A002F004C0030005F0033006E0034007F0038008E003900A5003A00A600" +
            "3E00BC004000CA004100E5004200F5004300F6004801090049010A004A006C0000006E000AFF" +
            "004A000307000807001C07001C0001070044FC0014070042F9001F6507004416FF001B000307" +
            "000807001C07003D00020800CA0800CAFF0000000307000807001C07003D00030800CA0800CA" +
            "01FF001B000207000807001C000107004400FF00120001070008000107005400020074000000" +
            "02007500760000000A0001004F000200770009";

        // Cached template bytecode (eagerly initialized)
        private static final byte[] templateBytecode = ByteUtilities.decodeTrusted(BYTECODE_TEMPLATE);

        /**
         * Returns an existing or creates a new template class for the specified configuration options.
         *
         * @param options configuration map containing case sensitivity, ordering, map type, etc.
         * @return the template Class object matching the specified options
         * @throws IllegalStateException if template generation fails
         */
        private static Class<?> getOrCreateTemplateClass(Map<String, Object> options) {
            String configuration = describeConfiguration(options);
            // A class is named by 64 bits of its configuration's SHA-1, so two configurations could share a name: a
            // class found by name is used only if it was made for the configuration asked for, else the next name
            for (int salt = 0; salt < MAX_NAMES_PER_CONFIGURATION; salt++) {
                String className = generateClassName(configuration, salt);
                // Template classes are defined in templateClassLoader (a child loader) — the
                // parent/application loader can never see them, so it must not be consulted
                // here: doing so made every build() miss, construct-and-swallow exceptions,
                // re-patch the bytecode template, and re-inject the static config fields.
                Class<?> existing = templateClassLoader.findDefinedTemplateClass(className);
                if (existing == null) {
                    if (pastMaximumConfigurations(options)) {
                        return getOrCreateTemplateClass(storingByDefault(options));
                    }
                    existing = generateTemplateClass(options, className, configuration);
                }
                if (configuration.equals(CONFIGURATION_BY_CLASS_NAME.get(className))) {
                    return existing;
                }
            }
            throw new IllegalStateException("CompactMap found no class name free for configuration " + configuration);
        }

        /** The configuration each generated class was made for (see {@link #describeConfiguration}), by its name. */
        private static final Map<String, String> CONFIGURATION_BY_CLASS_NAME = new ConcurrentHashMap<>();

        /** Names tried for one configuration; a second is needed once in 2^64 configurations, a third never. */
        private static final int MAX_NAMES_PER_CONFIGURATION = 8;

        /**
         * Whether a new configuration is past the maximum number of generated classes and does not already store its
         * entries the default way; the first time, says so in the log.
         */
        private static boolean pastMaximumConfigurations(Map<String, Object> options) {
            int maxConfigurations = limitFromProperty(MAX_CONFIGURATIONS_PROPERTY, DEFAULT_MAX_CONFIGURATIONS);
            if (templateClassLoader.definedClassCount() >= maxConfigurations && !storesByDefault(options)) {
                // Past the maximum: keep what decides the map's behavior, take the default storage. Few
                // configurations remain (case sensitivity x ordering x map type), so classes stay bounded.
                if (CONFIGURATIONS_CAPPED_LOGGED.compareAndSet(false, true)) {
                    LOG.info("CompactMap has generated classes for " + maxConfigurations + " configurations, its"
                            + " maximum: new configurations keep their case sensitivity, ordering and map type, and"
                            + " take compactSize " + DEFAULT_COMPACT_SIZE + " and single-value key '"
                            + DEFAULT_SINGLE_KEY + "'. Logged once; system property " + MAX_CONFIGURATIONS_PROPERTY
                            + " sets the maximum.");
                }
                return true;
            }
            return false;
        }

        /** A configuration with the same case sensitivity, ordering and map type, storing by default. */
        private static Map<String, Object> storingByDefault(Map<String, Object> options) {
            Map<String, Object> storingByDefault = new HashMap<>(options);
            storingByDefault.put(COMPACT_SIZE, DEFAULT_COMPACT_SIZE);
            storingByDefault.put(SINGLE_KEY, DEFAULT_SINGLE_KEY);
            return storingByDefault;
        }

        /** Whether a configuration stores its entries the default way: default compact size and single-value key. */
        private static boolean storesByDefault(Map<String, Object> options) {
            return Objects.equals(options.getOrDefault(COMPACT_SIZE, DEFAULT_COMPACT_SIZE), DEFAULT_COMPACT_SIZE)
                    && DEFAULT_SINGLE_KEY.equals(String.valueOf(options.getOrDefault(SINGLE_KEY, DEFAULT_SINGLE_KEY)));
        }

        /**
         * A canonical string of the configuration: map type, case sensitivity, compact size, single-value key,
         * ordering and, for case-insensitive wrapping, the inner map type. Distinct configurations give distinct
         * strings: every part but the single-value key is free of ';', and the key comes before the ordering.
         *
         * @param options configuration map containing case sensitivity, ordering, map type, etc.
         * @return the configuration's description
         */
        private static String describeConfiguration(Map<String, Object> options) {
            // Build a canonical string representation of the configuration
            StringBuilder configBuilder = new StringBuilder();

            // Map type
            Object mapTypeObj = options.get(MAP_TYPE);
            String mapTypeName = (mapTypeObj instanceof Class)
                ? ((Class<?>) mapTypeObj).getName()
                : String.valueOf(mapTypeObj);
            configBuilder.append("mt:").append(mapTypeName).append(";");

            // Case sensitivity
            boolean caseSensitive = (boolean) options.getOrDefault(CASE_SENSITIVE, DEFAULT_CASE_SENSITIVE);
            configBuilder.append("cs:").append(caseSensitive).append(";");

            // Compact size
            int compactSize = (int) options.getOrDefault(COMPACT_SIZE, DEFAULT_COMPACT_SIZE);
            configBuilder.append("sz:").append(compactSize).append(";");

            // Single key (String.valueOf: non-String keys must not CCE here; the template's
            // _singleKey field is a String, so they are represented by their string form)
            String singleKey = String.valueOf(options.getOrDefault(SINGLE_KEY, DEFAULT_SINGLE_KEY));
            configBuilder.append("sk:").append(singleKey).append(";");

            // Ordering
            String ordering = (String) options.getOrDefault(ORDERING, UNORDERED);
            configBuilder.append("or:").append(ordering);

            // Inner map type (present for case-insensitive wrapping). Must participate in
            // the hash: without it, two CI configs differing only in inner map type shared
            // one template class, and the second build rewrote the shared class's static
            // config — retroactively changing getNewMap() for all existing instances.
            Object innerMapTypeObj = options.get(INNER_MAP_TYPE);
            if (innerMapTypeObj != null) {
                String innerMapName = (innerMapTypeObj instanceof Class)
                    ? ((Class<?>) innerMapTypeObj).getName()
                    : String.valueOf(innerMapTypeObj);
                configBuilder.append(";im:").append(innerMapName);
            }

            return configBuilder.toString();
        }

        /**
         * Generates a class name from the SHA-1 hash of a configuration's description.
         * <p>
         * Format: "CompactMap$[16-char-hash]"
         * Example: "CompactMap$a1b2c3d4e5f67890"
         *
         * @param configuration the configuration's {@link #describeConfiguration description}
         * @param salt 0 for the configuration's own name; above 0, another name for it, used when a class made for a
         *             different configuration holds the name
         * @return the generated class name
         */
        private static String generateClassName(String configuration, int salt) {
            String named = salt == 0 ? configuration : configuration + ";salt:" + salt;
            // Generate SHA-1 hash and take first 16 characters
            String fullHash = EncryptionUtilities.calculateSHA1Hash(named.getBytes(StandardCharsets.UTF_8));
            String hash16 = fullHash.substring(0, 16).toLowerCase(Locale.ROOT);

            return TEMPLATE_CLASS_PREFIX + hash16;
        }

        /**
         * Creates a new template class by patching bytecode and injecting configuration values.
         *
         * @param options configuration map containing case sensitivity, ordering, map type, etc.
         * @param className the name to define it under
         * @param configuration the configuration's {@link #describeConfiguration description}
         * @return the newly generated template Class, or the class another thread defined under that name first
         * @throws IllegalStateException if class generation fails
         */
        private static Class<?> generateTemplateClass(Map<String, Object> options, String className,
                                                      String configuration) {
            String classNameSuffix = className.substring(TEMPLATE_CLASS_PREFIX.length());

            // Acquire lock for this class name
            ReentrantLock lock = CLASS_LOCKS.computeIfAbsent(className, k -> new ReentrantLock());

            lock.lock();
            try {
                // Double-check if class was created while waiting for lock
                Class<?> existing = templateClassLoader.findDefinedTemplateClass(className);
                if (existing != null) {
                    return existing;
                }

                // Patch bytecode with the new class name
                byte[] patchedBytecode = patchBytecode(classNameSuffix);

                // Define the class
                Class<?> templateClass = defineClass(className, patchedBytecode);

                // Inject static field values
                injectStaticFields(templateClass, options);
                CONFIGURATION_BY_CLASS_NAME.put(className, configuration);

                // Only now may other threads find it: build() looks a class up without this lock, and a class
                // published before its configuration was injected was used with compactSize 0 and no ordering.
                // The ConcurrentHashMap put also makes the injected values visible to the threads that get it.
                templateClassLoader.publishTemplateClass(className, templateClass);
                return templateClass;
            } finally {
                lock.unlock();
            }
        }

        /**
         * Patches the bytecode template by replacing the placeholder with the actual class name suffix.
         *
         * @param classNameSuffix the 16-character hash to use as class name suffix
         * @return patched bytecode
         */
        private static byte[] patchBytecode(String classNameSuffix) {
            if (classNameSuffix.length() != 16) {
                throw new IllegalArgumentException("Class name suffix must be exactly 16 characters: " + classNameSuffix);
            }

            // Create a copy to patch (templateBytecode is eagerly initialized)
            byte[] patched = templateBytecode.clone();
            byte[] replacement = classNameSuffix.getBytes(StandardCharsets.UTF_8);

            // Find and replace all occurrences of the placeholder
            int idx = 0;
            while ((idx = ByteUtilities.indexOf(patched, PLACEHOLDER_BYTES, idx)) != -1) {
                System.arraycopy(replacement, 0, patched, idx, replacement.length);
                idx += replacement.length;
            }

            return patched;
        }

        /**
         * How a generated class makes its backing map: the steps of its getNewMap(), with the classes and
         * constructors resolved once. Read from the configuration injected into the class.
         */
        private static Supplier<Map<?, ?>> backingMapFactory(Class<?> templateClass) {
            Map<String, Field> fields = new HashMap<>();
            List<Field> statics = ReflectionUtils.getDeclaredFields(templateClass,
                    f -> Modifier.isStatic(f.getModifiers()));
            for (Field field : statics) {
                fields.put(field.getName(), field);
            }
            String mapClassName;
            try {
                mapClassName = (String) fields.get("_mapClassName").get(null);
                String innerClassName = (String) fields.get("_innerMapClassName").get(null);
                int capacity = fields.get("_compactSize").getInt(null) + 1;
                String ordering = (String) fields.get("_ordering").get(null);
                boolean caseSensitive = fields.get("_caseSensitive").getBoolean(null);
                ClassLoader loader = templateClass.getClassLoader();
                Class<?> mapClass = Class.forName(mapClassName, false, loader);
                if (innerClassName != null && CaseInsensitiveMap.class.getName().equals(mapClassName)) {
                    Class<?> innerClass = Class.forName(innerClassName, false, loader);
                    Constructor<?> sizedInner = publicConstructor(innerClass, int.class);
                    Constructor<?> plainInner = sizedInner == null ? innerClass.getDeclaredConstructor() : null;
                    Constructor<?> wrap = mapClass.getConstructor(Map.class);
                    String name = mapClassName;
                    return () -> newMap(name, wrap, sizedInner != null ? newMap(name, sizedInner, capacity)
                            : newMap(name, plainInner));
                }
                Constructor<?> sized = publicConstructor(mapClass, int.class);
                if (sized != null) {
                    String name = mapClassName;
                    return () -> newMap(name, sized, capacity);
                }
                if (SORTED.equals(ordering) || REVERSE.equals(ordering)) {
                    Constructor<?> withComparator = publicConstructor(mapClass, Comparator.class);
                    if (withComparator != null) {
                        Comparator<Object> comparator =
                                new CompactMapComparator(!caseSensitive, REVERSE.equals(ordering));
                        String name = mapClassName;
                        return () -> newMap(name, withComparator, comparator);
                    }
                }
                Constructor<?> plain = mapClass.getDeclaredConstructor();
                String name = mapClassName;
                return () -> newMap(name, plain);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Failed to create map for " + templateClass.getName(), e);
            }
        }

        private static Constructor<?> publicConstructor(Class<?> type, Class<?> parameter) {
            try {
                return type.getConstructor(parameter);
            } catch (NoSuchMethodException e) {
                return null;
            }
        }

        private static Map<?, ?> newMap(String mapClassName, Constructor<?> constructor, Object... args) {
            try {
                return (Map<?, ?>) constructor.newInstance(args);
            } catch (Exception e) {
                throw new IllegalStateException("Failed to create map: " + mapClassName, e);
            }
        }

        /**
         * Injects configuration values into static fields of the generated class.
         *
         * @param clazz the class to inject values into
         * @param options configuration map
         */
        private static void injectStaticFields(Class<?> clazz, Map<String, Object> options) {
            // Get all static fields and build a name-to-field map
            List<Field> staticFields = ReflectionUtils.getDeclaredFields(clazz,
                    field -> Modifier.isStatic(field.getModifiers()));
            Map<String, Field> fieldMap = new HashMap<>();
            for (Field field : staticFields) {
                fieldMap.put(field.getName(), field);
            }

            try {
                // _caseSensitive
                fieldMap.get("_caseSensitive").setBoolean(null, (boolean) options.getOrDefault(CASE_SENSITIVE, DEFAULT_CASE_SENSITIVE));

                // _compactSize
                fieldMap.get("_compactSize").setInt(null, (int) options.getOrDefault(COMPACT_SIZE, DEFAULT_COMPACT_SIZE));

                // _singleKey (String field in the template — non-String keys use their string form)
                fieldMap.get("_singleKey").set(null, String.valueOf(options.getOrDefault(SINGLE_KEY, DEFAULT_SINGLE_KEY)));

                // _ordering
                fieldMap.get("_ordering").set(null, options.getOrDefault(ORDERING, UNORDERED));

                // _mapClassName
                Object mapTypeObj = options.getOrDefault(MAP_TYPE, DEFAULT_MAP_TYPE);
                String mapClassName = (mapTypeObj instanceof Class)
                    ? ((Class<?>) mapTypeObj).getName()
                    : String.valueOf(mapTypeObj);
                fieldMap.get("_mapClassName").set(null, mapClassName);

                // _innerMapClassName (for CaseInsensitiveMap wrapping)
                Object innerMapTypeObj = options.get(INNER_MAP_TYPE);
                String innerMapClassName = (innerMapTypeObj instanceof Class)
                    ? ((Class<?>) innerMapTypeObj).getName()
                    : (innerMapTypeObj != null ? String.valueOf(innerMapTypeObj) : null);
                fieldMap.get("_innerMapClassName").set(null, innerMapClassName);

            } catch (IllegalAccessException e) {
                throw new IllegalStateException("Failed to inject static fields into generated class", e);
            }
        }

        /**
         * Defines a Class object from bytecode using a custom ClassLoader.
         *
         * @param className fully qualified name of the class to define
         * @param classBytes bytecode for the class
         * @return the defined Class object
         * @throws LinkageError if class definition fails
         */
        private static Class<?> defineClass(String className, byte[] classBytes) {
            return templateClassLoader.defineTemplateClass(className, classBytes);
        }
    }

    /**
     * Custom ClassLoader for dynamically generated CompactMap template classes.
     * <p>
     * Provides class loading that:
     * <ul>
     *     <li>Defines new template classes from byte code</li>
     *     <li>Delegates non-template class loading to parent</li>
     *     <li>Caches template classes for reuse</li>
     *     <li>Uses thread context ClassLoader for test classes</li>
     * </ul>
     * Internal implementation detail of the template generation system.
     */
    private static final class TemplateClassLoader extends ClassLoader {
        private final Map<String, WeakReference<Class<?>>> definedClasses = new ConcurrentHashMap<>();
        private final Map<String, ReentrantLock> classLoadLocks = new ConcurrentHashMap<>();

        private TemplateClassLoader(ClassLoader parent) {
            super(parent);
        }

        @Override
        public Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            // 1. Check if we already loaded it
            Class<?> c = findLoadedClass(name);
            if (c == null) {
                try {
                    // 2. Parent-first
                    c = getParent().loadClass(name);
                }
                catch (ClassNotFoundException e) {
                    // 3. If the parent can't find it, attempt local
                    c = findClass(name);
                }
            }
            if (resolve) {
                resolveClass(c);
            }
            return c;
        }
        
        /**
         * Returns a previously defined template class, or {@code null} if this loader
         * has not defined it. Never throws and never consults the parent loader —
         * this is the exception-free fast path for repeated {@code build()} calls.
         *
         * @param name fully qualified template class name
         * @return the defined Class object, or {@code null} if not yet defined
         */
        private Class<?> findDefinedTemplateClass(String name) {
            WeakReference<Class<?>> cachedRef = definedClasses.get(name);
            if (cachedRef != null) {
                Class<?> cached = cachedRef.get();
                if (cached != null) {
                    return cached;
                }
                definedClasses.remove(name);
            }
            return null;
        }

        /**
         * Defines a template class in this ClassLoader, or returns the one already defined under that name (left by
         * an earlier attempt whose configuration injection failed). It is not published: the caller injects its
         * configuration first, then calls {@link #publishTemplateClass}. Callers hold the per-name lock.
         *
         * @param name fully qualified class name for the template
         * @param bytes bytecode for the template class
         * @return the template Class object
         * @throws LinkageError if class definition fails
         */
        private Class<?> defineTemplateClass(String name, byte[] bytes) {
            ReentrantLock lock = classLoadLocks.computeIfAbsent(name, k -> new ReentrantLock());
            lock.lock();
            try {
                Class<?> defined = findLoadedClass(name);
                return defined != null ? defined : defineClass(name, bytes, 0, bytes.length);
            }
            finally {
                lock.unlock();
            }
        }

        private int definedClassCount() {
            return definedClasses.size();
        }

        /** Makes a template class, its configuration injected, visible to {@link #findDefinedTemplateClass}. */
        private void publishTemplateClass(String name, Class<?> templateClass) {
            definedClasses.put(name, new WeakReference<>(templateClass));
        }
        
        /**
         * Finds the specified class using appropriate ClassLoader.
         * <p>
         * For non-template classes (not starting with "com.cedarsoftware.util.CompactMap$"):
         * <ul>
         *     <li>First tries thread context ClassLoader</li>
         *     <li>Falls back to parent ClassLoader</li>
         * </ul>
         * Template classes must be defined explicitly via defineTemplateClass().
         *
         * @param name fully qualified class name to find
         * @return the Class object for the specified class
         * @throws ClassNotFoundException if the class cannot be found
         */
        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            // For your "template" classes:
            if (name.startsWith("com.cedarsoftware.util.CompactMap$")) {
                // Check if we have it cached and still reachable
                WeakReference<Class<?>> cachedRef = definedClasses.get(name);
                if (cachedRef != null) {
                    Class<?> cached = cachedRef.get();
                    if (cached != null) {
                        return cached;
                    } else {
                        // Class was garbage collected, remove stale reference
                        definedClasses.remove(name);
                    }
                }
                // If we don't, we can throw ClassNotFoundException or
                // your code might dynamically generate the class at this point.
                // Typically, you'd have a method to define it:
                //   return defineTemplateClassDynamically(name);

                throw new ClassNotFoundException("Not found: " + name);
            }

            // Fallback: if it's not a template, let the system handle it
            // (i.e. you can call super, or also do TCCL checks if you want).
            return super.findClass(name);
        }
    }

    /**
     * Comparator implementation for CompactMap key ordering.
     * <p>
     * Provides comparison logic that:
     * <ul>
     *     <li>Handles case sensitivity for String keys</li>
     *     <li>Supports natural or reverse ordering</li>
     *     <li>Orders keys of different classes by class name; two keys of one class that is not
     *         {@link Comparable} have no order and throw {@link ClassCastException}, as in a TreeMap</li>
     *     <li>Properly handles null keys (always last)</li>
     * </ul>
     * Used by sorted CompactMaps and during compact array sorting.
     */
    public static class CompactMapComparator implements Comparator<Object> {
        // Static cache of all 4 possible comparator configurations
        // Index: (caseInsensitive ? 2 : 0) + (reverse ? 1 : 0)
        private static final CompactMapComparator[] CACHED_COMPARATORS = {
            new CompactMapComparator(false, false),  // index 0: case-sensitive, natural order
            new CompactMapComparator(false, true),   // index 1: case-sensitive, reverse order
            new CompactMapComparator(true, false),   // index 2: case-insensitive, natural order
            new CompactMapComparator(true, true)     // index 3: case-insensitive, reverse order
        };

        /**
         * Returns a cached comparator instance for the specified configuration.
         * Since there are only 4 possible combinations, all instances are pre-created.
         *
         * @param caseInsensitive true for case-insensitive String comparison
         * @param reverse true for reverse ordering
         * @return a cached CompactMapComparator instance
         */
        public static CompactMapComparator get(boolean caseInsensitive, boolean reverse) {
            int index = (caseInsensitive ? 2 : 0) + (reverse ? 1 : 0);
            return CACHED_COMPARATORS[index];
        }

        private final boolean caseInsensitive;
        private final boolean reverse;

        public CompactMapComparator(boolean caseInsensitive, boolean reverse) {
            this.caseInsensitive = caseInsensitive;
            this.reverse = reverse;
        }

        @Override
        public int compare(Object key1, Object key2) {
            // 1. Handle nulls explicitly (nulls always last, regardless of reverse)
            if (key1 == null) {
                return (key2 == null) ? 0 : 1;
            }
            if (key2 == null) {
                return -1;
            }

            int result;
            Class<?> key1Class = key1.getClass();
            Class<?> key2Class = key2.getClass();

            // 2. Handle String comparisons with case sensitivity
            if (key1Class == String.class) {
                if (key2Class == String.class) {
                    // For strings, apply case sensitivity first
                    result = caseInsensitive
                            ? String.CASE_INSENSITIVE_ORDER.compare((String) key1, (String) key2)
                            : ((String) key1).compareTo((String) key2);
                } else {
                    // String vs non-String: use class name comparison
                    result = key1Class.getName().compareTo(key2Class.getName());
                }
            }
            // 3. Handle Comparable objects of the same type
            else if (key1Class == key2Class && key1 instanceof Comparable) {
                result = ((Comparable<Object>) key1).compareTo(key2);
            }
            // 4. Keys of different classes order by class name. Two keys of one class that is not Comparable have
            // no order: ordered by identity, equal keys were kept as two and get() of an equal key missed. As TreeMap
            // does, they are refused; the same instance still compares equal to itself.
            else {
                result = key1Class.getName().compareTo(key2Class.getName());
                if (result == 0) {
                    if (key1 == key2) {
                        return 0;
                    }
                    if (key1Class == key2Class) {
                        throw new ClassCastException(key1Class.getName()
                                + " is not Comparable: a sorted CompactMap cannot order two keys of that class");
                    }
                    // One name from two class loaders: two classes, so two keys -- ordered by identity, as before
                    result = Integer.compare(System.identityHashCode(key1), System.identityHashCode(key2));
                }
            }

            // Apply reverse at the end, after all other comparisons
            return reverse ? -result : result;
        }

        @Override
        public String toString() {
            return "CompactMapComparator{caseInsensitive=" + caseInsensitive + ", reverse=" + reverse + "}";
        }
    }
}
