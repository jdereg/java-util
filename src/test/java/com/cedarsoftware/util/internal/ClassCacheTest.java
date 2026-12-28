package com.cedarsoftware.util.internal;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.invoke.LambdaMetafactory;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

import com.cedarsoftware.util.ClassValueMap;
import org.junit.jupiter.api.Test;
import org.springframework.boot.loader.launch.LaunchedClassLoader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A ClassCache is a ClassValue that does not keep the library in memory: a copy of the library in a class loader of
 * its own, as each application on a server has, goes when its loader is let go of, whatever it cached for JDK classes.
 */
class ClassCacheTest {
    /** A copy of the library and of these tests, as an application of its own loads them. */
    private static URLClassLoader copy() {
        return new URLClassLoader(classPath(), ClassLoader.getSystemClassLoader().getParent());
    }

    private static URL[] classPath() {
        return new URL[]{ClassCache.class.getProtectionDomain().getCodeSource().getLocation(),
                ClassCacheTest.class.getProtectionDomain().getCodeSource().getLocation()};
    }

    @SuppressWarnings("unchecked")
    private static <T> T make(ClassLoader loader, Class<?> type) throws Exception {
        Class<?> copy = Class.forName(type.getName(), true, loader);
        assertSame(loader, copy.getClassLoader());
        return (T) copy.getConstructor().newInstance();
    }

    @Test
    void aDiscardedCopyIsCollected() throws Exception {
        URLClassLoader app = copy();
        Function<Class<?>, Object> names = make(app, Names.class);
        for (Class<?> c : new Class<?>[]{String.class, int.class, Object[].class, names.getClass(), Runnable.class}) {
            Object name = names.apply(c);
            assertSame(app, name.getClass().getClassLoader());
            assertEquals(c.getName(), name.toString());
            System.gc();
            assertSame(name, names.apply(c));       // kept while the copy is there
        }
        WeakReference<ClassLoader> ref = new WeakReference<>(app);
        app.close();
        app = null;
        names = null;
        assertTrue(goes(ref), "something still holds the copy");
    }

    /** What goes wrong without it, and that these tests would see it. The JVM keeps this one small copy. */
    @Test
    void aPlainClassValueKeepsTheCopy() throws Exception {
        URLClassLoader app = copy();
        Function<Class<?>, Object> names = make(app, PlainNames.class);
        assertEquals("java.lang.String", names.apply(String.class).toString());
        WeakReference<ClassLoader> ref = new WeakReference<>(app);
        app.close();
        app = null;
        names = null;
        for (int i = 0; i < 5; i++) {
            System.gc();
        }
        assertNotNull(ref.get());
    }

    @Test
    void aClassBelowTheLibraryKeepsItsOwnValue() throws Exception {
        try (URLClassLoader library = copy()) {
            Function<Class<?>, Object> names = make(library, Names.class);
            URLClassLoader app = new URLClassLoader(classPath(), library) {
                @Override
                protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                    Class<?> known = findLoadedClass(name);
                    return known != null ? known : name.equals(Named.class.getName()) ? findClass(name)
                            : super.loadClass(name, resolve);
                }
            };
            Class<?> ofTheApp = app.loadClass(Named.class.getName());
            assertSame(app, ofTheApp.getClassLoader());
            Object name = names.apply(ofTheApp);
            System.gc();
            assertSame(name, names.apply(ofTheApp));
            WeakReference<ClassLoader> ref = new WeakReference<>(app);
            app.close();
            app = null;
            ofTheApp = null;
            assertTrue(goes(ref), "the cache still holds the application");
            assertEquals("java.lang.String", names.apply(String.class).toString());
        }
    }

    /** Classes the JVM makes at run time come and go while the library stays: the cache must not gather them. */
    @Test
    void aHiddenClassIsNotKept() throws Exception {
        try (URLClassLoader library = copy()) {
            Function<Class<?>, Object> names = make(library, Names.class);
            Supplier<Class<?>> hidden = make(library, HiddenClasses.class);
            Class<?> one = hidden.get();
            assertSame(library, one.getClassLoader());
            assertNotSame(one, hidden.get());
            Object name = names.apply(one);
            System.gc();
            assertSame(name, names.apply(one));
            WeakReference<Class<?>> ref = new WeakReference<>(one);
            one = null;
            assertTrue(goes(ref), "the cache still holds the hidden class");
        }
    }

    /** Both threads work the value out, for every class: they get the same one, and it is the one that stays. */
    @Test
    void twoThreadsAtOnceGetOneValueThatStays() throws Exception {
        List<Class<?>> types = new ArrayList<>();
        for (Class<?> c : Arrays.asList(String.class, Long.class, List.class, Set.class, Thread.class, Runnable.class,
                Integer.class, Object.class, Iterable.class, Number.class, Error.class, Process.class, int.class,
                long.class, char.class, byte.class)) {
            for (int depth = 0; depth < 250; depth++) {     // which thread ends first varies: enough for both orders
                types.add(c);
                c = Array.newInstance(c, 0).getClass();
            }
        }
        try (URLClassLoader library = copy()) {
            for (Function<Class<?>, Object> names : bothWays(library, NamesByTwo.class)) {
                Object[] other = new Object[types.size()];
                Thread second = new Thread(() -> {
                    for (int i = 0; i < other.length; i++) {
                        other[i] = names.apply(types.get(i));
                    }
                });
                second.start();
                Object[] mine = new Object[types.size()];
                for (int i = 0; i < mine.length; i++) {
                    mine[i] = names.apply(types.get(i));
                }
                second.join();
                for (int i = 0; i < mine.length; i++) {
                    assertEquals(types.get(i).getName(), mine[i].toString());
                    assertSame(mine[i], other[i]);
                    mine[i] = other[i] = null;
                }
                for (int i = 0; i < 3; i++) {
                    System.gc();
                }
                for (Class<?> type : types) {       // not worked out again: that would take two
                    assertEquals(type.getName(), String.valueOf(names.apply(type)));
                }
            }
        }
    }

    @Test
    void noValueAndFailuresAreAsWithAClassValue() throws Exception {
        try (URLClassLoader library = copy()) {
            for (Function<Class<?>, Object> odd : bothWays(library, Odd.class)) {
                assertNull(odd.apply(String.class));
                assertNull(odd.apply(String.class));
                assertThrows(NullPointerException.class, () -> odd.apply(null));
                for (String message : Arrays.asList("try 1", "try 2")) {
                    Exception e = assertThrows(IllegalStateException.class, () -> odd.apply(int.class));
                    assertEquals(message, e.getMessage());
                }
                assertEquals("try 3", odd.apply(int.class));
                assertEquals("try 3", odd.apply(int.class));
                assertThrows(UnsupportedOperationException.class, () -> odd.apply(Void.class));
            }
        }
    }

    /** Where nothing is discarded a lookup must cost no more than a ClassValue's: it is a ClassValue's. */
    @Test
    void onTheClassPathALookupIsAClassValues() throws Exception {
        Class<?> cache = ClassCache.of(Named::new).getClass();
        assertSame(ClassValue.class, cache.getMethod("get", Class.class).getDeclaringClass());
        String value = "v";
        assertSame(value, new ClassCache(ClassCacheTest.class).held(String.class, value));
    }

    @Test
    void onlyALoaderThatIsNeverDiscardedNeedsNoCare() throws Exception {
        ClassLoader system = ClassLoader.getSystemClassLoader();
        assertTrue(ClassCache.staysWithTheJvm(null));
        assertTrue(ClassCache.staysWithTheJvm(system.getParent()));
        assertTrue(ClassCache.staysWithTheJvm(system));
        try (URLClassLoader app = copy();
             LaunchedClassLoader springBoot = new LaunchedClassLoader(new URL[0], system)) {
            assertFalse(ClassCache.staysWithTheJvm(app));
            assertTrue(ClassCache.staysWithTheJvm(springBoot));

            // A launcher that something discarded brought along is discarded with it
            ClassLoader launched = (ClassLoader) app.loadClass(LaunchedClassLoader.class.getName())
                    .getConstructor(URL[].class, ClassLoader.class).newInstance(new URL[0], app);
            assertEquals(springBoot.getClass().getName(), launched.getClass().getName());
            assertFalse(ClassCache.staysWithTheJvm(launched));
        }
    }

    /**
     * A map cleared, or a cache let go of, while a thread reads it: the collector could take the value between the two
     * steps of the lookup, which then gave null. It takes luck to see: a second of it does not find it every time.
     */
    @Test
    void aLookupHoldsWhatItReads() throws Exception {
        try (URLClassLoader app = copy()) {
            List<String> failed = new ArrayList<>();
            for (Class<?> reader : new Class<?>[]{ClearedMap.class, DroppedMap.class, DroppedCache.class}) {
                Supplier<Throwable> run = make(app, reader);
                Throwable failure = run.get();
                if (failure != null) {
                    failed.add(reader.getSimpleName() + ": " + failure);
                }
            }
            assertEquals(new ArrayList<>(), failed);
        }
    }

    /** In a copy that can be discarded, and on the class path. */
    private static List<Function<Class<?>, Object>> bothWays(ClassLoader library, Class<?> cache) throws Exception {
        return Arrays.asList(make(library, cache), make(ClassCacheTest.class.getClassLoader(), cache));
    }

    private static boolean goes(WeakReference<?> ref) throws InterruptedException {
        for (int i = 0; i < 200 && ref.get() != null; i++) {
            System.gc();
            byte[][] pressure = new byte[64][];
            for (int j = 0; j < pressure.length; j++) {
                pressure[j] = new byte[64 * 1024];
            }
            Thread.sleep(5);
        }
        return ref.get() == null;
    }

    // ---------------- Loaded again by each copy ----------------

    /** A value of a class of the copy's own, as the library's caches have. */
    public static final class Named {
        private final String name;

        Named(Class<?> type) {
            name = type.getName();
        }

        @Override
        public String toString() {
            return name;
        }
    }

    public static final class Names implements Function<Class<?>, Object> {
        private static final ClassValue<Named> CACHE = ClassCache.of(Named::new);

        @Override
        public Object apply(Class<?> type) {
            return CACHE.get(type);
        }
    }

    public static final class PlainNames implements Function<Class<?>, Object> {
        private static final ClassValue<Named> CACHE = new ClassValue<Named>() {
            @Override
            protected Named computeValue(Class<?> type) {
                return new Named(type);
            }
        };

        @Override
        public Object apply(Class<?> type) {
            return CACHE.get(type);
        }
    }

    /** As Names, but a value is worked out only when two threads do so at the same time. */
    public static final class NamesByTwo implements Function<Class<?>, Object> {
        private final CyclicBarrier two = new CyclicBarrier(2);
        private final ClassValue<Named> cache = ClassCache.of(type -> {
            try {
                two.await(20, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            return new Named(type);
        });

        @Override
        public Object apply(Class<?> type) {
            return cache.get(type);
        }
    }

    /** No value for String, and Void stands for a remove(); for any other class two failures, then a value. */
    public static final class Odd implements Function<Class<?>, Object> {
        private int tries;
        private final ClassValue<String> cache = ClassCache.of(this::value);

        private String value(Class<?> type) {
            if (type == String.class) {
                return null;
            }
            if (++tries < 3) {
                throw new IllegalStateException("try " + tries);
            }
            return "try " + tries;
        }

        @Override
        public Object apply(Class<?> type) {
            if (type == Void.class) {
                cache.remove(type);
            }
            return cache.get(type);
        }
    }

    /** Four threads look up classes for a second while the collector runs; gives the first failure, or null. */
    public abstract static class Readers implements Supplier<Throwable> {
        private static final Class<?>[] CLASSES = {String.class, Integer.class, List.class, Object.class};
        private volatile Object garbage;

        abstract void read(Class<?> type);

        void meanwhile() {
        }

        @Override
        public Throwable get() {
            AtomicReference<Throwable> failure = new AtomicReference<>();
            long end = System.nanoTime() + 1_000_000_000L;
            List<Thread> threads = new ArrayList<>();
            for (int t = 0; t < 4; t++) {
                threads.add(new Thread(() -> {
                    try {
                        while (System.nanoTime() < end && failure.get() == null) {
                            for (int i = 0; i < 1000; i++) {
                                read(CLASSES[i & 3]);
                            }
                        }
                    } catch (Throwable e) {
                        failure.compareAndSet(null, e);
                    }
                }));
            }
            threads.forEach(Thread::start);
            while (System.nanoTime() < end && failure.get() == null) {
                meanwhile();
                garbage = new byte[256 * 1024];
            }
            for (Thread thread : threads) {
                try {
                    thread.join();
                } catch (InterruptedException e) {
                    return e;
                }
            }
            return failure.get();
        }
    }

    public static final class ClearedMap extends Readers {
        private final ClassValueMap<String> map = new ClassValueMap<>();

        @Override
        void read(Class<?> type) {
            map.getByClass(type);
        }

        @Override
        void meanwhile() {
            map.clear();
            map.put(String.class, "text");
        }
    }

    public static final class DroppedMap extends Readers {
        @Override
        void read(Class<?> type) {
            new ClassValueMap<String>().getByClass(type);
        }
    }

    /** As json-io's WriteOptions has them: let go of with the options. */
    public static final class DroppedCache extends Readers {
        @Override
        void read(Class<?> type) {
            if (ClassCache.of(Named::new).get(type) == null) {
                throw new IllegalStateException("no value for " + type);
            }
        }
    }

    /** Each time another class that its loader does not know of. */
    public static final class HiddenClasses implements Supplier<Class<?>> {
        public static void nothing() {
        }

        @Override
        public Class<?> get() {
            try {
                MethodHandles.Lookup lookup = MethodHandles.lookup();
                Method define = null;
                for (Method m : MethodHandles.Lookup.class.getMethods()) {
                    define = m.getName().equals("defineHiddenClass") ? m : define;
                }
                if (define != null) {       // JDK 15 and later
                    Object noOptions = Array.newInstance(define.getParameterTypes()[2].getComponentType(), 0);
                    return ((MethodHandles.Lookup) define.invoke(lookup, bytes(), true, noOptions)).lookupClass();
                }
                MethodType nothing = MethodType.methodType(void.class);
                return LambdaMetafactory.metafactory(lookup, "run", MethodType.methodType(Runnable.class), nothing,
                                lookup.findStatic(HiddenClasses.class, "nothing", nothing), nothing)
                        .getTarget().invoke().getClass();
            } catch (Throwable t) {
                throw new IllegalStateException(t);
            }
        }

        private static byte[] bytes() throws Exception {
            try (InputStream in = Named.class.getResourceAsStream("ClassCacheTest$Named.class")) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                for (int b = in.read(); b >= 0; b = in.read()) {
                    out.write(b);
                }
                return out.toByteArray();
            }
        }
    }
}
