package com.cedarsoftware.util;

import java.lang.ref.WeakReference;
import java.lang.reflect.Type;
import java.net.URL;
import java.net.URLClassLoader;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.LogManager;

import com.cedarsoftware.util.convert.Converter;
import com.cedarsoftware.util.convert.DefaultConverterOptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An application that a server discards takes its copy of java-util with it. Conversions, type questions and mappings
 * that java-util kept for JDK classes (String, List, ...) held every such copy, a few MB each, for as long as the JVM
 * ran.
 */
class LibraryUnloadingTest {

    @Test
    void aDiscardedCopyIsCollected() throws Exception {
        Handler[] handlers = LogManager.getLogManager().getLogger("").getHandlers();
        Formatter[] formatters = new Formatter[handlers.length];
        for (int i = 0; i < handlers.length; i++) {
            formatters[i] = handlers[i].getFormatter();
        }
        ExecutorService serversThread = Executors.newSingleThreadExecutor();    // lives on, as a server's threads do
        try {
            AtomicReference<WeakReference<ClassLoader>> ref = new AtomicReference<>();
            serversThread.submit(() -> {
                ref.set(useACopy());
                return null;
            }).get(60, TimeUnit.SECONDS);
            // The copy gave the JVM's console handler a formatter of its own (LoggingConfig.init()), which holds it
            for (int i = 0; i < handlers.length; i++) {
                handlers[i].setFormatter(formatters[i]);
            }
            assertTrue(goes(ref.get()), "something still holds the discarded copy of java-util");
        } finally {
            serversThread.shutdownNow();
        }
    }

    private static WeakReference<ClassLoader> useACopy() throws Exception {
        URL[] classPath = {Converter.class.getProtectionDomain().getCodeSource().getLocation(),
                LibraryUnloadingTest.class.getProtectionDomain().getCodeSource().getLocation()};
        Thread thread = Thread.currentThread();
        ClassLoader before = thread.getContextClassLoader();
        try (URLClassLoader app = new URLClassLoader(classPath, ClassLoader.getSystemClassLoader().getParent())) {
            thread.setContextClassLoader(app);
            Class<?> use = app.loadClass(Use.class.getName());
            assertNotSame(Use.class, use);
            ((Runnable) use.getConstructor().newInstance()).run();
            return new WeakReference<>(app);
        } finally {
            thread.setContextClassLoader(before);
        }
    }

    private static boolean goes(WeakReference<?> ref) throws InterruptedException {
        for (int i = 0; i < 200 && ref.get() != null; i++) {
            System.gc();
            Thread.sleep(10);
        }
        return ref.get() == null;
    }

    /** What an application does with java-util. Loaded by the copy's class loader. */
    public static final class Use implements Runnable {
        private static final ClassValueMap<Object> BY_CLASS = new ClassValueMap<>();    // values of the copy's classes
        private static final ClassValueSet CLASSES = new ClassValueSet();
        private static final Converter CONVERTER = new Converter(new DefaultConverterOptions());

        public List<Map<String, Long>> generic;

        @Override
        public void run() {
            try {
                use();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        private void use() throws Exception {
            BY_CLASS.put(String.class, this);
            BY_CLASS.put(Map.class, new CompactMap<>());
            CLASSES.add(Long.class);
            check(BY_CLASS.getByClass(String.class) == this && CLASSES.contains(Long.class));

            Object[] values = {"17", 17, 17L, 17.0d, "2026-12-25", "2026-12-25T10:15:30Z", new Date(0),
                    LocalDate.of(2026, 12, 25), UUID.randomUUID(), new int[]{1, 2}, Arrays.asList("a", "b"),
                    new HashMap<>(), Thread.State.NEW};
            Class<?>[] targets = {String.class, int.class, Long.class, Double.class, Date.class, ZonedDateTime.class,
                    LocalDate.class, Calendar.class, UUID.class, long[].class, List.class, Map.class, Object[].class};
            for (Object value : values) {
                for (Class<?> target : targets) {
                    CONVERTER.isConversionSupportedFor(value.getClass(), target);
                    try {
                        CONVERTER.convert(value, target);
                        com.cedarsoftware.util.Converter.convert(value, target);
                    } catch (IllegalArgumentException e) {
                        // no such conversion: kept too
                    }
                }
            }

            Type field = Use.class.getField("generic").getGenericType();
            TypeUtilities.resolveType(ArrayList.class, List.class.getGenericInterfaces()[0]);
            TypeUtilities.resolveType(field, List.class.getMethod("get", int.class).getGenericReturnType());
            check(TypeUtilities.inferKeyType(TypeUtilities.inferElementType(field, field)) == String.class);

            Map<String, Object> named = new LinkedHashMap<>();
            named.put("message", "no");
            for (Class<?> c : Arrays.asList(IllegalStateException.class, StringBuilder.class, ArrayList.class,
                    Use.class)) {
                ClassUtilities.newInstance(CONVERTER, c, null);
                ClassUtilities.newInstance(CONVERTER, c, named);
                ClassUtilities.getClassHierarchyInfo(c);
                ClassUtilities.getClassLoader(c);
                ReflectionUtils.getAllDeclaredFields(c);
                ReflectionUtils.getAllConstructors(c);
            }
            ClassUtilities.getClassLoader(java.sql.Timestamp.class);    // on JDK 9+ not a class of the JVM's own loader
            check(((Basket) ClassUtilities.newInstance(CONVERTER, Basket.class, null)).items.isEmpty());
            ClassUtilities.newInstance(CONVERTER, StringBuilder.class, "text");
            ClassUtilities.newInstance(CONVERTER, Thread.class, Arrays.asList(null, "name"));

            Map<Object, Object> compact = CompactMap.builder().caseSensitive(false).compactSize(3).insertionOrder()
                    .build();
            MultiKeyMap<String> multi = new MultiKeyMap<>();
            LRUCache<Object, Object> lru = new LRUCache<>(10);
            Map<String, Object> ignoringCase = new CaseInsensitiveMap<>();
            for (int i = 0; i < 10; i++) {
                compact.put("Key" + i, i);
                multi.putMultiKey("v" + i, "a", i, Long.class);
                lru.put(i, "v" + i);
                ignoringCase.put("Key" + i, compact);
            }
            check("v3".equals(multi.getMultiKey("a", 3, Long.class)) && ignoringCase.containsKey("KEY3"));
            check(DeepEquals.deepEquals(new ArrayList<>(compact.values()), new ArrayList<>(compact.values())));
            check(new SafeSimpleDateFormat("yyyy-MM-dd").format(new Date(0)).length() == 10);
            DateUtilities.parseDate("December 25, 2026 10:15");
            UniqueIdGenerator.getUniqueId19();
            check(compact.toString().length() > 0 && ignoringCase.toString().length() > 0);

            TTLCache<String, String> timed = new TTLCache<>(1_000, 10);
            timed.put("a", "b");
            TTLCache.shutdown();        // its thread would keep the copy: an application stops it when it is stopped
        }

        private static void check(boolean condition) {
            if (!condition) {
                throw new IllegalStateException("wrong answer");
            }
        }
    }

    /** Made without arguments, it is given an empty List. */
    public static final class Basket {
        final List<String> items;

        public Basket(List<String> items) {
            this.items = Objects.requireNonNull(items);
        }
    }
}
