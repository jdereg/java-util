package com.cedarsoftware.util.internal;

import java.lang.ref.WeakReference;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Per-class values that are, or lead to, objects of the library's own classes. Internal to java-util and json-io.
 * <p>
 * A class keeps the value a {@link ClassValue} gives it. A value for {@code String} therefore stays as long as the JVM
 * does, and with it the class loader of whatever it leads to: a server that discarded an application kept that
 * application's copy of the library, every class of it. So where the library's class loader can be discarded, a class
 * that lives at least as long as that loader is given a WeakReference to its value, a JDK object, and the value is
 * kept here. When the loader goes, so does all of it. A value for any other class, one of an application below a
 * shared library, is kept by that class, as every ClassValue does it: no class is kept in memory from here either.
 * <p>
 * Where the library stays as long as the JVM (the class path, a packaged Spring Boot application), {@link #of} gives a
 * ClassValue and nothing more, so a lookup there costs what it always did.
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
public final class ClassCache {
    // The values kept here, by class. Null where the library stays as long as the JVM: then the classes keep them all
    private final ConcurrentHashMap<Class<?>, Object> kept;
    private final ClassLoader library;

    /**
     * For a ClassValue of the library's whose values are AtomicReferences and that is more than a cache: it gives a
     * class what {@link #held} says, and reads it with {@link #slot}.
     */
    public ClassCache(Class<?> user) {
        library = user.getClassLoader();
        kept = staysWithTheJvm(library) ? null : new ConcurrentHashMap<>();
    }

    /**
     * A ClassValue whose values {@code compute} works out.
     *
     * @param compute a lambda or method reference written in the library: its class loader is the library's. Its values
     *                may be null, but not a plain WeakReference
     */
    public static <V> ClassValue<V> of(Function<Class<?>, V> compute) {
        ClassCache cache = new ClassCache(compute.getClass());
        return cache.kept == null ? new Plain<>(compute) : Kept.of(compute, cache);
    }

    /** What a class is to hold for this value: the value, or a WeakReference to it, or to one kept here before. */
    public Object held(Class<?> type, Object value) {
        if (kept == null || value == null || !outlivesTheLibrary(type)) {
            return value;
        }
        Object first = kept.putIfAbsent(type, value);   // two threads at once: both get the one that is kept
        return new WeakReference<>(first == null ? value : first);
    }

    /** The AtomicReference a class holds, or holds a WeakReference to: {@code held} is what the ClassValue gave for it. */
    @SuppressWarnings("unchecked")
    public <T> AtomicReference<T> slot(Class<?> type, Object held) {
        return (AtomicReference<T>) (held instanceof AtomicReference ? held : value(type, (WeakReference<?>) held));
    }

    /**
     * The value kept here that the reference leads to. Asking {@code kept} for it where the reference is empty is what
     * keeps it from being empty: another thread may have let go of this cache (a map cleared), and the collector takes a
     * cache, and its values, that no line of code still to run uses, though a method of it is running.
     */
    private Object value(Class<?> type, WeakReference<?> held) {
        Object value = held.get();
        return value != null ? value : kept.get(type);
    }

    /**
     * Whether a class stays at least as long as the library's class loader: one of that loader, or of one above it. Not
     * a hidden class (its name has a '/'), which the JVM can discard while its loader stays: none would go again.
     */
    private boolean outlivesTheLibrary(Class<?> type) {
        return isOrIsAbove(type.getClassLoader(), library) && type.getName().indexOf('/') < 0;
    }

    /**
     * Whether a class loader is never discarded: the one the JVM starts applications in, one above it, or the one that
     * Spring Boot's launcher, started with the JVM, makes for the libraries inside a packaged application.
     */
    static boolean staysWithTheJvm(ClassLoader loader) {
        ClassLoader system = ClassLoader.getSystemClassLoader();
        return isOrIsAbove(loader, system) || loader.getClass().getName().startsWith("org.springframework.boot.loader.")
                && isOrIsAbove(loader.getClass().getClassLoader(), system);
    }

    /** Whether {@code upper} is {@code loader} or a loader above it. Null, the JVM's own loader, is above every one. */
    private static boolean isOrIsAbove(ClassLoader upper, ClassLoader loader) {
        if (upper == null) {
            return true;
        }
        for (ClassLoader l = loader; l != null; l = l.getParent()) {
            if (l == upper) {
                return true;
            }
        }
        return false;
    }

    private static class Plain<V> extends ClassValue<V> {
        private final Function<Class<?>, V> compute;

        Plain(Function<Class<?>, V> compute) {
            this.compute = compute;
        }

        @Override
        protected V computeValue(Class<?> type) {
            return compute.apply(type);
        }

        /** Not supported: a value stays as long as its class and the cache do. To start again, make a new cache. */
        @Override
        public final void remove(Class<?> type) {
            throw new UnsupportedOperationException("The values of a ClassCache are not removed one by one");
        }
    }

    /** Overrides get(), which the JVM need not reckon with as long as this class is not loaded: hence of(). */
    private static final class Kept<V> extends Plain<V> {
        private final ClassCache cache;

        private Kept(Function<Class<?>, V> compute, ClassCache cache) {
            super(compute);
            this.cache = cache;
        }

        static <V> ClassValue<V> of(Function<Class<?>, V> compute, ClassCache cache) {
            return new Kept<>(compute, cache);
        }

        @Override
        @SuppressWarnings("unchecked")
        protected V computeValue(Class<?> type) {
            return (V) cache.held(type, super.computeValue(type));
        }

        @Override
        @SuppressWarnings("unchecked")
        public V get(Class<?> type) {
            Object held = super.get(type);
            return (V) (held != null && held.getClass() == WeakReference.class
                    ? cache.value(type, (WeakReference<?>) held) : held);
        }
    }
}
