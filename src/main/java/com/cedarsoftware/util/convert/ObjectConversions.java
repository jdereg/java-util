package com.cedarsoftware.util.convert;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicMarkableReference;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.atomic.AtomicStampedReference;

import com.cedarsoftware.util.ArrayUtilities;
import com.cedarsoftware.util.ClassUtilities;
import com.cedarsoftware.util.ReflectionUtils;

/**
 * Conversions for generic Object to Map transformations.
 * This class handles the generic object traversal logic for converting any Object to a Map representation,
 * while MapConversions handles specific type conversions and Record handling.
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
final class ObjectConversions {
    /**
     * Converts any Object to a Map representation with target type awareness.
     * This method handles the generic object-to-map conversion logic while delegating
     * to MapConversions for specific type handling and Record conversions.
     * 
     * @param from The Object to convert
     * @param converter The Converter instance for type conversions  
     * @param toType The target Map type to convert to
     * @return A Map representation of the object
     */
    static Map<?, ?> objectToMapWithTarget(Object from, Converter converter, Class<?> toType) {
        if (from == null) {
            return null;
        }
        
        // Handle Map objects specially - delegate to MapConversions for proper Map-to-Map conversion
        if (from instanceof Map) {
            return MapConversions.mapToMapWithTarget(from, converter, toType);
        }
        
        // Another kind of Map is made of what the object is as a Map, by its own conversion if it has one (a UUID)
        if (toType != null && toType != Map.class) {
            Map<?, ?> map = converter.convert(from, Map.class);
            return map == null || toType.isInstance(map) ? map
                    : MapConversions.mapToMapWithTarget(map, converter, toType);
        }

        // Handle primitives and wrapper types
        if (isPrimitiveOrWrapper(from.getClass())) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put(MapConversions.V, convertToJsonCompatible(from));
            return result;
        }
        
        // Handle Records specially - delegate to MapConversions
        return ReflectionUtils.isRecord(from.getClass()) ? MapConversions.recordToMap(from, converter)
                : traverseObjectFields(from, converter);
    }
    
    /**
     * An object's fields as a Map, walked depth first without recursion, so a deep graph cannot overflow the stack. A
     * value (a primitive or wrapper, String, enum, a type the Converter treats as simple, a JDK class that is not a
     * container, one whose fields Java does not let be read) stays a value; an object, Collection, Map or array becomes
     * a Map or List. An object reached again -- a second time, or from inside itself (a loop) -- is the same Map or
     * List in each place, so the result is a graph like the object's, nothing dropped. Print one that loops with {@code
     * MapUtilities.mapToString()} and compare it with {@code DeepEquals}: a JDK map's own toString(), hashCode() and
     * equals() follow the loop without end. A field the class hides (one its superclass declares under the same name)
     * is left out, as Java hides it; a null field too.
     */
    private static Map<String, Object> traverseObjectFields(Object rootObj, Converter converter) {
        if (rootObj == null) {
            return null;
        }
        // Each object begun, with its Frame: its Map or List is made when it is begun, so a loop back to it finds it
        Map<Object, Frame> converted = new IdentityHashMap<>(8);
        Deque<Frame> path = new ArrayDeque<>(8);
        Map<String, Object> rootMap = new LinkedHashMap<>();
        Map<String, Object> held = heldBy(rootObj);
        if (held == null && isClosed(rootObj.getClass())) {
            throw new IllegalArgumentException("Unsupported conversion, source type [" + Converter.name(rootObj)
                    + "] target type 'Map': Java does not let the fields of " + rootObj.getClass().getName()
                    + " be read");
        }
        Frame root = held == null ? new Frame(rootObj, rootMap) : new Frame(rootObj, held, rootMap);
        converted.put(rootObj, root);
        path.push(root);

        while (!path.isEmpty()) {
            Frame frame = path.peek();
            if (!frame.advance()) {
                path.pop();
                continue;
            }
            Object child = frame.childValue;
            Object out;
            if (child == null) {
                out = null;
            } else if (isValue(child, converter)) {
                out = valueOf(child);
            } else {
                Frame seen = converted.get(child);
                if (seen != null) {
                    out = seen.container;           // reached again, or from inside itself: the same Map
                } else if (ReflectionUtils.isRecord(child.getClass())) {
                    Frame record = new Frame(child, recordToMap(child, converter));
                    converted.put(child, record);
                    out = record.container;
                } else {
                    Frame childFrame = new Frame(child, null);
                    converted.put(child, childFrame);
                    path.push(childFrame);
                    out = childFrame.container;
                }
            }
            frame.put(out);
        }
        return rootMap;
    }

    /** The JDK classes {@link #heldBy} knows. */
    private static final Class<?>[] HOLDERS = {
            Optional.class, OptionalInt.class, OptionalLong.class, OptionalDouble.class, AtomicReference.class,
            AtomicIntegerArray.class, AtomicLongArray.class, AtomicReferenceArray.class,
            AtomicStampedReference.class, AtomicMarkableReference.class, Map.Entry.class};

    /** Whether an object of the class has a Map: not where Java lets none of its fields be read. */
    static boolean hasMap(Class<?> c) {
        if (isClosed(c)) {
            for (Class<?> holder : HOLDERS) {
                if (holder.isAssignableFrom(c)) {
                    return true;
                }
            }
        }
        return isPrimitiveOrWrapper(c) || ReflectionUtils.isRecord(c) || !isClosed(c);
    }

    private static boolean isClosed(Class<?> c) {
        return MAPPED_FIELDS.get(c) == CLOSED;
    }

    /**
     * What a JDK class that holds something for others holds, by the names its Map gives: its fields cannot be read on
     * JDK 9 and later, which made an empty Map of it. So for a subclass that adds none of its own. Null for any other
     * class. Nothing held, or null, has no entry, as a null field has none.
     */
    private static Map<String, Object> heldBy(Object holder) {
        if (holder.getClass().getClassLoader() != null && !isClosed(holder.getClass())) {
            return null;
        }
        Map<String, Object> held = new LinkedHashMap<>(4);
        if (holder instanceof Optional) {
            hold(held, MapConversions.VALUE, ((Optional<?>) holder).orElse(null));
        } else if (holder instanceof OptionalInt) {
            OptionalInt optional = (OptionalInt) holder;
            hold(held, MapConversions.VALUE, optional.isPresent() ? optional.getAsInt() : null);
        } else if (holder instanceof OptionalLong) {
            OptionalLong optional = (OptionalLong) holder;
            hold(held, MapConversions.VALUE, optional.isPresent() ? optional.getAsLong() : null);
        } else if (holder instanceof OptionalDouble) {
            OptionalDouble optional = (OptionalDouble) holder;
            hold(held, MapConversions.VALUE, optional.isPresent() ? optional.getAsDouble() : null);
        } else if (holder instanceof AtomicReference) {
            hold(held, MapConversions.VALUE, ((AtomicReference<?>) holder).get());
        } else if (holder instanceof AtomicIntegerArray) {
            hold(held, MapConversions.VALUE, UniversalConversions.atomicIntegerArrayToIntArray(holder, null));
        } else if (holder instanceof AtomicLongArray) {
            hold(held, MapConversions.VALUE, UniversalConversions.atomicLongArrayToLongArray(holder, null));
        } else if (holder instanceof AtomicReferenceArray) {
            hold(held, MapConversions.VALUE, UniversalConversions.atomicReferenceArrayToObjectArray(holder, null));
        } else if (holder instanceof AtomicStampedReference) {
            int[] stamp = new int[1];
            hold(held, "reference", ((AtomicStampedReference<?>) holder).get(stamp));
            held.put("stamp", stamp[0]);
        } else if (holder instanceof AtomicMarkableReference) {
            boolean[] mark = new boolean[1];
            hold(held, "reference", ((AtomicMarkableReference<?>) holder).get(mark));
            held.put("mark", mark[0]);
        } else if (holder instanceof Map.Entry) {
            hold(held, "key", ((Map.Entry<?, ?>) holder).getKey());
            hold(held, MapConversions.VALUE, ((Map.Entry<?, ?>) holder).getValue());
        } else {
            return null;
        }
        return held;
    }

    private static void hold(Map<String, Object> held, String name, Object value) {
        if (value != null) {
            held.put(name, value);
        }
    }

    private static Object recordToMap(Object record, Converter converter) {
        try {
            return MapConversions.recordToMap(record, converter);
        } catch (Exception e) {
            return record.toString();
        }
    }

    /** True for what stays as it is in the Map, rather than becoming a Map or List of its own. */
    private static boolean isValue(Object value, Converter converter) {
        Class<?> c = value.getClass();
        if (value instanceof String || value instanceof Enum || isPrimitiveOrWrapper(c)) {
            return true;
        }
        if (value instanceof Collection || value instanceof Map || c.isArray()) {
            return false;
        }
        // BigDecimal, Date, LocalDate, UUID...: walking their fields gave {} on JDK 17+ and internals on JDK 8
        return converter.isSimpleTypeConversionSupported(c, c) || c.getClassLoader() == null
                || !ReflectionUtils.isRecord(c) && isClosed(c);
    }

    private static Object valueOf(Object value) {
        return value instanceof String || value instanceof Enum || !isPrimitiveOrWrapper(value.getClass())
                ? value : convertToJsonCompatible(value);
    }

    /** The fields of a class none of whose fields Java lets be read. */
    private static final Field[] CLOSED = new Field[0];

    /**
     * A class's fields as its Map holds them, worked out once per class: not static, transient or synthetic, and
     * of two with one name (a subclass hiding its superclass's), the subclass's, as Java resolves the name. CLOSED
     * where there are some and none can be read: a JDK class on JDK 9 and later, a class whose module is not open to
     * this one, or a subclass that adds none of its own. Java hides the fields of some JDK classes altogether (a
     * Method, a ClassLoader), so a JDK class without any is closed too, except Object, which has none.
     */
    private static final ClassValue<Field[]> MAPPED_FIELDS = new ClassValue<Field[]>() {
        @Override
        protected Field[] computeValue(Class<?> c) {
            List<Field> mapped = new ArrayList<>();
            boolean readable = false;
            Set<String> names = new HashSet<>();
            for (Field field : ReflectionUtils.getAllDeclaredFields(c)) {      // the class's own first
                if (!shouldSkipField(field) && names.add(field.getName())) {
                    mapped.add(field);
                    readable |= isReadable(field);
                }
            }
            boolean closed = !readable && (!mapped.isEmpty() || c.getClassLoader() == null && c != Object.class);
            return closed ? CLOSED : mapped.toArray(new Field[0]);
        }

        @SuppressWarnings("deprecation")    // isAccessible(): canAccess(Object) needs JDK 9
        private boolean isReadable(Field field) {
            return field.isAccessible();    // ReflectionUtils made each accessible that Java lets it
        }
    };

    /** One object, Collection, Map or array being converted: walks its children and fills its Map or List. */
    private static final class Frame {
        private static final int FIELDS = 0;
        private static final int ENTRIES = 1;
        private static final int ELEMENTS = 2;

        final Object source;
        final Object container;             // a LinkedHashMap<String, Object>, or an ArrayList<Object> for elements
        private final int kind;
        private final Iterator<?> children;     // entries or elements
        private Field[] fields;                 // or fields
        private int fieldIndex;
        private String key;
        Object childValue;

        /** A record, already converted: nothing left to walk. */
        Frame(Object source, Object converted) {
            this.source = source;
            this.container = converted;
            this.kind = ELEMENTS;
            this.children = java.util.Collections.emptyIterator();
        }

        /** The object converted, as what it holds ({@link #heldBy}) rather than its fields. */
        Frame(Object source, Map<String, Object> held, Map<String, Object> rootMap) {
            this.source = source;
            this.container = rootMap;
            this.kind = ENTRIES;
            this.children = held.entrySet().iterator();
        }

        Frame(Object source, Map<String, Object> rootMap) {
            this.source = source;
            Iterator<?> it;
            int k;
            Object out;
            if (rootMap == null && source instanceof Collection) {
                k = ELEMENTS;
                it = iteratorOf((Collection<?>) source);
                out = new ArrayList<>();
            } else if (rootMap == null && source instanceof Map) {
                k = ENTRIES;
                it = entriesOf((Map<?, ?>) source);
                out = new LinkedHashMap<String, Object>();
            } else if (rootMap == null && source.getClass().isArray()) {
                k = ELEMENTS;
                it = new ArrayIterator(source);
                out = new ArrayList<>();
            } else {
                k = FIELDS;
                it = null;
                fields = MAPPED_FIELDS.get(source.getClass());
                out = rootMap != null ? rootMap : new LinkedHashMap<String, Object>();
            }
            kind = k;
            children = it;
            container = out;
        }

        /** Moves to the next child to convert; false when there is none (or the source cannot be read further). */
        @SuppressWarnings("unchecked")
        boolean advance() {
            if (kind == FIELDS) {
                while (fieldIndex < fields.length) {
                    Field field = fields[fieldIndex++];
                    Object value;
                    try {
                        value = field.get(source);          // ReflectionUtils already made fields accessible
                    } catch (Exception e) {
                        continue;                           // a field that cannot be read is left out
                    }
                    if (value != null) {
                        key = field.getName();
                        childValue = value;
                        return true;
                    }
                }
                return false;
            }
            try {
                while (children.hasNext()) {
                    Object next = children.next();
                    if (kind == ENTRIES) {
                        Map.Entry<?, ?> entry = (Map.Entry<?, ?>) next;
                        if (entry.getKey() == null) {
                            continue;
                        }
                        key = entry.getKey().toString();
                        childValue = entry.getValue();
                        return true;
                    }
                    childValue = next;
                    return true;
                }
            } catch (RuntimeException e) {
                // a container that fails while being read (a lazy proxy without its session): what was read stays
            }
            return false;
        }

        @SuppressWarnings("unchecked")
        void put(Object out) {
            if (kind == ELEMENTS) {
                ((List<Object>) container).add(out);
            } else {
                ((Map<String, Object>) container).put(key, out);
            }
        }

        private static Iterator<?> entriesOf(Map<?, ?> map) {
            try {
                return map.entrySet().iterator();
            } catch (RuntimeException e) {
                return java.util.Collections.emptyIterator();      // one that cannot be read: left empty
            }
        }

        private static Iterator<?> iteratorOf(Collection<?> collection) {
            try {
                return collection.iterator();
            } catch (RuntimeException e) {
                return java.util.Collections.emptyIterator();      // one that cannot be read: left empty
            }
        }
    }

    private static final class ArrayIterator implements Iterator<Object> {
        private final Object array;
        private final int length;
        private int index;

        ArrayIterator(Object array) {
            this.array = array;
            this.length = ArrayUtilities.getLength(array);
        }

        @Override
        public boolean hasNext() {
            return index < length;
        }

        @Override
        public Object next() {
            return ArrayUtilities.getElement(array, index++);
        }
    }

    /**
     * Converts primitives and wrappers to JSON-compatible types, preserving original numeric types.
     */
    private static Object convertToJsonCompatible(Object value) {
        if (value == null) {
            return null;
        }

        // Standard numeric types pass through directly — no string round-trip needed
        if (value instanceof Number || value instanceof Boolean) {
            return value;
        }

        if (value instanceof String) {
            return value;
        }

        // Character and other types to String representation
        return value.toString();
    }
    
    /**
     * Determines if a field should be skipped during traversal.
     */
    private static boolean shouldSkipField(java.lang.reflect.Field field) {
        int modifiers = field.getModifiers();
        return Modifier.isStatic(modifiers) ||
               Modifier.isTransient(modifiers) ||
               field.isSynthetic();
    }
    
    /**
     * Check if a class represents a primitive or wrapper type.
     */
    private static boolean isPrimitiveOrWrapper(Class<?> clazz) {
        return ClassUtilities.isPrimitive(clazz);
    }

}