package com.cedarsoftware.util.convert;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;

import com.cedarsoftware.util.ArrayUtilities;

import static com.cedarsoftware.util.CollectionUtilities.getSynchronizedCollection;
import static com.cedarsoftware.util.CollectionUtilities.getUnmodifiableCollection;
import static com.cedarsoftware.util.CollectionUtilities.isSynchronized;
import static com.cedarsoftware.util.CollectionUtilities.isUnmodifiable;
import static com.cedarsoftware.util.convert.CollectionHandling.createCollection;

/**
 * Converts between arrays and collections while preserving collection characteristics.
 * Handles conversion from arrays to various collection types including:
 * <ul>
 *     <li>JDK collections (ArrayList, HashSet, etc.)</li>
 *     <li>Concurrent collections (ConcurrentSet, etc.)</li>
 *     <li>Special collections (Unmodifiable, Synchronized, etc.)</li>
 *     <li>Cedar Software collections (CaseInsensitiveSet, CompactSet, etc.)</li>
 * </ul>
 * The most specific matching collection type is used when converting, and collection
 * characteristics are preserved. For example, converting to a Set from a source that
 * maintains order will result in an ordered Set implementation.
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
public final class CollectionConversions {

    // Kept here: asked for on every conversion, and CollectionsWrappers looks each one up in a map
    private static final Class<?> EMPTY_COLLECTION = CollectionsWrappers.getEmptyCollectionClass();
    private static final Class<?> EMPTY_LIST = CollectionsWrappers.getEmptyListClass();
    private static final Class<?> EMPTY_SET = CollectionsWrappers.getEmptySetClass();
    private static final Class<?> EMPTY_SORTED_SET = CollectionsWrappers.getEmptySortedSetClass();
    private static final Class<?> EMPTY_NAVIGABLE_SET = CollectionsWrappers.getEmptyNavigableSetClass();

    private CollectionConversions() { }

    /**
     * Converts an array to a collection, supporting special collection types
     * and nested arrays. Uses iterative processing to handle deeply nested
     * structures without stack overflow. Preserves circular references.
     *
     * @param array      The source array to convert
     * @param targetType The target collection type
     * @param <T>        The collection class to return
     * @return A collection of the specified target type
     * @throws IllegalArgumentException if the target type cannot hold an element: a null in an ArrayDeque, elements in
     *                                  a TreeSet that do not compare with each other
     */
    @SuppressWarnings("unchecked")
    public static <T extends Collection<?>> T arrayToCollection(Object array, Class<T> targetType) {
        return (T) toCollection(array, targetType, true);
    }

    /**
     * Converts a collection to another collection type, preserving characteristics.
     * Uses iterative processing to handle deeply nested collections without stack overflow.
     * Preserves circular references.
     *
     * @param source     The source collection to convert
     * @param targetType The target collection type
     * @return A collection of the specified target type
     * @throws IllegalArgumentException if the target type cannot hold an element: a null in an ArrayDeque, elements in
     *                                  a TreeSet that do not compare with each other
     */
    public static Object collectionToCollection(Collection<?> source, Class<?> targetType) {
        return toCollection(source, targetType, !(source instanceof EnumSet));      // a constant is no collection
    }

    /** {@code nested}: a collection among a collection's elements, or an array among an array's, is converted too. */
    private static Object toCollection(Object source, Class<?> targetType, boolean nested) {
        try {
            return asSingleton(fill(source, targetType, targetType, nested), targetType);
        } catch (NullPointerException e) {
            if (targetType != Deque.class) {
                throw cannotHold(source, targetType, "null", e);
            }
            return fill(source, targetType, LinkedList.class, nested);      // a Deque too, and it takes null
        } catch (ClassCastException e) {
            if (isChecked(targetType)) {
                throw e;        // what a checked collection says of an element that is not of its first one's class
            }
            throw cannotHold(source, targetType, "elements that do not compare with each other", e);
        } catch (StackOverflowError e) {
            throw cannotHold(source, targetType, "collections nested so deep, or that hold each other", e);
        }
    }

    private static IllegalArgumentException cannotHold(Object source, Class<?> targetType, String what, Throwable e) {
        return new IllegalArgumentException("Cannot convert " + Converter.getShortName(source.getClass()) + " to "
                + Converter.getShortName(targetType) + ", which cannot hold " + what, e);
    }

    /**
     * Makes the collection and fills it. An array among an array's elements, and a collection among a collection's,
     * becomes a collection of the target type too ({@code nested}).
     *
     * @param made the collection type to make: the target type, or another that is one
     */
    @SuppressWarnings("unchecked")
    private static Object fill(Object source, Class<?> targetType, Class<?> made, boolean nested) {
        Collection<Object> root = (Collection<Object>) createCollection(source, made);
        if (isEmptyCollection(targetType)) {
            return root;
        }
        Object view = viewOf(root, targetType);
        if (source instanceof Collection) {
            if (!nested) {
                root.addAll((Collection<?>) source);
                return view;
            }
            Iterator<?> elements = ((Collection<?>) source).iterator();
            while (elements.hasNext()) {
                Object element = elements.next();
                if (element instanceof Collection) {
                    fillNested(source, new Filling(elements, root, view), element, targetType, made);
                    return view;
                }
                root.add(element);
            }
        } else if (source instanceof Object[]) {
            Object[] elements = (Object[]) source;
            for (int i = 0; i < elements.length; i++) {
                Object element = elements[i];
                if (element != null && element.getClass().isArray()) {
                    fillNested(source, new Filling(source, i + 1, root, view), element, targetType, made);
                    return view;
                }
                root.add(element);
            }
        } else {
            int length = ArrayUtilities.getLength(source);
            for (int i = 0; i < length; i++) {
                root.add(ArrayUtilities.getElement(source, i));
            }
        }
        return view;
    }

    /**
     * The rest of {@link #fill}, from the first element that is itself an array or a collection. Each is given its own
     * elements before it is added: a set hashes, or compares, what it is given, and took two lists for one while both
     * were empty. No recursion here, but a set's hashCode() recurses: a set of collections nested thousands deep, or of
     * one that holds itself, overflows the stack, and one whose collections share others takes as long to fill as they
     * take to hash. The source itself may hold itself.
     */
    @SuppressWarnings("unchecked")
    private static void fillNested(Object source, Filling filling, Object element, Class<?> targetType, Class<?> made) {
        boolean arrays = !(source instanceof Collection);
        IdentityHashMap<Object, Object> views = new IdentityHashMap<>(16);  // what was made of each source
        views.put(source, filling.view);
        Deque<Filling> holders = new ArrayDeque<>();                        // those waiting for the one being filled
        while (true) {
            boolean toConvert = arrays ? element != null && element.getClass().isArray()
                    : element instanceof Collection;
            Object view = toConvert ? views.get(element) : element;
            if (toConvert && view == null) {
                Collection<Object> nested = (Collection<Object>) createCollection(element, made);
                view = viewOf(nested, targetType);
                views.put(element, view);
                holders.push(filling);
                filling = arrays ? new Filling(element, 0, nested, view)
                        : new Filling(((Collection<?>) element).iterator(), nested, view);
            } else {
                filling.target.add(view);
            }
            while (!filling.hasNext()) {
                if (holders.isEmpty()) {
                    return;
                }
                Object filled = filling.view;
                filling = holders.pop();
                filling.target.add(filled);
            }
            element = filling.next();
        }
    }

    /** The collection as the target type: itself, or a wrapper of it, which shows what it is given afterwards. */
    private static Object viewOf(Collection<Object> made, Class<?> targetType) {
        if (targetType.isInstance(made)) {
            return made;
        }
        return isUnmodifiable(targetType) ? getUnmodifiableCollection(made)
                : isSynchronized(targetType) ? getSynchronizedCollection(made) : made;
    }

    /**
     * A collection of the target type holding the given elements as they are: a collection among them stays as it is
     * (collectionToCollection makes it one of the target type too). {@link Converter#convert(Object,
     * java.lang.reflect.Type)} hands it the elements it has converted.
     *
     * @param elements   the elements, in order
     * @param targetType the collection type to make
     * @return a collection of the target type
     */
    static Object collectionOf(Collection<?> elements, Class<?> targetType) {
        return toCollection(elements, targetType, false);
    }

    /** Collections.singletonList() or singleton(), where its class is asked for and there is the one element. */
    private static Object asSingleton(Object made, Class<?> targetType) {
        if (targetType.isInstance(made) || ((Collection<?>) made).size() != 1) {
            return made;
        }
        Object element = ((Collection<?>) made).iterator().next();
        Object single = List.class.isAssignableFrom(targetType) ? Collections.singletonList(element)
                : Collections.singleton(element);
        return targetType.isInstance(single) ? single : made;
    }

    private static boolean isChecked(Class<?> targetType) {
        return CollectionsWrappers.getCheckedCollectionClass().isAssignableFrom(targetType);
    }

    /**
     * Determines if the specified target type represents one of the empty
     * collection wrapper classes.
     */
    private static boolean isEmptyCollection(Class<?> targetType) {
        return EMPTY_COLLECTION.isAssignableFrom(targetType)
                || EMPTY_LIST.isAssignableFrom(targetType)
                || EMPTY_SET.isAssignableFrom(targetType)
                || EMPTY_SORTED_SET.isAssignableFrom(targetType)
                || EMPTY_NAVIGABLE_SET.isAssignableFrom(targetType);
    }

    /** An array or a collection being read, how far, and the collection its elements go to. */
    private static final class Filling {
        final Collection<Object> target;
        final Object view;
        private final Iterator<?> elements;
        private final Object array;
        private int index;

        Filling(Iterator<?> elements, Collection<Object> target, Object view) {
            this.elements = elements;
            this.array = null;
            this.target = target;
            this.view = view;
        }

        Filling(Object array, int index, Collection<Object> target, Object view) {
            this.elements = null;
            this.array = array;
            this.index = index;
            this.target = target;
            this.view = view;
        }

        boolean hasNext() {
            return elements != null ? elements.hasNext() : index < ArrayUtilities.getLength(array);
        }

        Object next() {
            return elements != null ? elements.next() : ArrayUtilities.getElement(array, index++);
        }
    }
}
