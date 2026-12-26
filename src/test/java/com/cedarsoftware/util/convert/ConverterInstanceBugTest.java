package com.cedarsoftware.util.convert;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for Converter bugs related to instance-specific user-added conversions.
 *
 * Bug 1: isConversionSupportedFor() uses hardcoded instanceId 0L in getConversionFromDBs(),
 *         missing user-added conversions. Worse, it caches UNSUPPORTED which poisons convert().
 *
 * Bug 2: hasConverterOverrideFor() extracts instanceId from options overrides instead of using
 *         this.instanceId, so it misses conversions added dynamically via addConversion().
 *
 * Bug 3: isConversionSupportedFor(Class) uses static SELF_CONVERSION_CACHE without checking
 *         for instance-specific dynamic overrides first.
 */
class ConverterInstanceBugTest {

    /** Simple custom type not in the built-in conversion database */
    public static class Widget {
        private final String name;

        public Widget(String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }

    public static class SimplePojo {
        int x = 7;
    }

    // =====================================================================
    // Bug 1: isConversionSupportedFor() misses user-added conversions
    // =====================================================================

    @Test
    void testIsConversionSupportedForFindsUserAddedConversion() {
        Converter converter = new Converter(new DefaultConverterOptions());
        converter.addConversion((from, conv) -> new Widget((String) from), String.class, Widget.class);

        // Should return true — the user registered this conversion
        assertTrue(converter.isConversionSupportedFor(String.class, Widget.class),
                "isConversionSupportedFor should detect user-added conversions");
    }

    @Test
    void testIsConversionSupportedForDoesNotPoisonConvertCache() {
        Converter converter = new Converter(new DefaultConverterOptions());
        converter.addConversion((from, conv) -> new Widget((String) from), String.class, Widget.class);

        // Call isConversionSupportedFor FIRST — before convert()
        boolean supported = converter.isConversionSupportedFor(String.class, Widget.class);
        assertTrue(supported, "isConversionSupportedFor should return true for user-added conversion");

        // Now convert() must still work — must NOT return null from cached UNSUPPORTED
        Widget result = converter.convert("hello", Widget.class);
        assertNotNull(result, "convert() must not return null after isConversionSupportedFor() was called first");
        assertEquals("hello", result.getName());
    }

    @Test
    void testConvertWorksWithUserAddedConversionWithoutPriorQuery() {
        // Baseline: convert() works when called directly (not preceded by isConversionSupportedFor)
        Converter converter = new Converter(new DefaultConverterOptions());
        converter.addConversion((from, conv) -> new Widget((String) from), String.class, Widget.class);

        Widget result = converter.convert("world", Widget.class);
        assertNotNull(result);
        assertEquals("world", result.getName());
    }

    // =====================================================================
    // Bug 2: hasConverterOverrideFor() misses dynamically added conversions
    // =====================================================================

    @Test
    void testIsSimpleTypeReturnsFalseAfterOverridingBuiltIn() {
        Converter converter = new Converter(new DefaultConverterOptions());

        // String→Integer is a built-in "simple type" conversion
        assertTrue(converter.isSimpleTypeConversionSupported(String.class, Integer.class),
                "String→Integer should be simple before override");

        // Override with a custom conversion
        converter.addConversion((from, conv) -> 42, String.class, Integer.class);

        // Should now return false — user has overridden it, so it's not a "simple" type anymore
        assertFalse(converter.isSimpleTypeConversionSupported(String.class, Integer.class),
                "String→Integer should NOT be simple after user override via addConversion()");
    }

    @Test
    void testIsSimpleTypeSingleArgReturnsFalseAfterDynamicOverride() {
        Converter converter = new Converter(new DefaultConverterOptions());

        // Override a built-in conversion targeting Integer
        converter.addConversion((from, conv) -> 42, String.class, Integer.class);

        // The single-arg form checks hasConverterOverrideFor(Integer.class)
        // which should detect the identity entry added by addConversion()
        assertFalse(converter.isSimpleTypeConversionSupported(Integer.class, Integer.class),
                "Integer should NOT be simple when user has overridden a conversion targeting it");
    }

    // =====================================================================
    // Bug 3: same-source/target query static cache + dynamic overrides
    // =====================================================================

    @Test
    void testIsConversionSupportedForSameTypeDetectsDynamicConversion() {
        Converter converter = new Converter(new DefaultConverterOptions());
        converter.addConversion((from, conv) -> new Widget((String) from), String.class, Widget.class);

        // addConversion() adds identity (Widget→Widget) to USER_DB for this instance.
        // same-source/target query should return true.
        assertTrue(converter.isConversionSupportedFor(Widget.class, Widget.class),
                "isConversionSupportedFor(Widget,Widget) should return true when Widget is involved in user conversions");
    }

    // =====================================================================
    // Bug 4: getInheritedConverter() called with 0L in query methods
    //         misses user conversions for parent classes + poisons cache
    // =====================================================================

    @Test
    void testIsConversionSupportedForFindsUserConversionViaInheritance() {
        Converter converter = new Converter(new DefaultConverterOptions());
        // Register conversion for a PARENT class (Object→Widget)
        converter.addConversion((from, conv) -> new Widget(from.toString()), Object.class, Widget.class);

        // Query via CHILD class (String→Widget) — should find via inheritance walk
        assertTrue(converter.isConversionSupportedFor(String.class, Widget.class),
                "isConversionSupportedFor should find user conversion via inheritance");

        // convert() must also work — must NOT be poisoned by the query above
        Widget w = converter.convert("test", Widget.class);
        assertNotNull(w, "convert() must not return null after isConversionSupportedFor() was called");
        assertEquals("test", w.getName());
    }

    @Test
    void testConvertNotPoisonedByIsSimpleTypeViaInheritance() {
        Converter converter = new Converter(new DefaultConverterOptions());
        // Register conversion for a PARENT class (Object→Widget)
        converter.addConversion((from, conv) -> new Widget(from.toString()), Object.class, Widget.class);

        // isSimpleTypeConversionSupported should not poison the cache for this pair
        // (it may return true or false, but must not cache UNSUPPORTED for a pair that convert() handles)
        converter.isSimpleTypeConversionSupported(String.class, Widget.class);

        // convert() must still work
        Widget w = converter.convert("hello", Widget.class);
        assertNotNull(w, "convert() must not return null after isSimpleTypeConversionSupported() was called");
        assertEquals("hello", w.getName());
    }

    @Test
    void testDifferentInstancesGetCorrectResultsForSameTypeQuery() {
        // Instance A: no user conversions
        Converter converterA = new Converter(new DefaultConverterOptions());

        // Instance B: has user conversion for Widget
        Converter converterB = new Converter(new DefaultConverterOptions());
        converterB.addConversion((from, conv) -> new Widget((String) from), String.class, Widget.class);

        // Instance B should say Widget is supported
        assertTrue(converterB.isConversionSupportedFor(Widget.class, Widget.class),
                "Instance with Widget conversion should report Widget as supported");

        // Instance A should say Widget is NOT supported (it has no conversions for Widget)
        assertFalse(converterA.isConversionSupportedFor(Widget.class, Widget.class),
                "Instance without Widget conversion should report Widget as unsupported");
    }

    @Test
    void testMapToMapSupportQueryMatchesConvertBehavior() {
        Converter converter = new Converter(new DefaultConverterOptions());

        assertTrue(Converter.isContainerConversionSupported(HashMap.class, TreeMap.class));
        assertTrue(converter.isConversionSupportedFor(HashMap.class, TreeMap.class));

        Map<String, Object> source = new HashMap<>();
        source.put("b", 2);
        source.put("a", 1);

        TreeMap<?, ?> result = converter.convert(source, TreeMap.class);
        assertNotNull(result);
        assertEquals(source, result);
    }

    @Test
    void testSupportQueryDoesNotPoisonUnsupportedExactRuntimeType() {
        Converter converter = new Converter(new DefaultConverterOptions());
        TimeZone timeZone = TimeZone.getDefault();
        Class<?> runtimeType = timeZone.getClass();

        assertFalse(converter.isConversionSupportedFor(runtimeType, Byte.class));
        assertThrows(IllegalArgumentException.class, () -> converter.convert(timeZone, Byte.class));
    }

    @Test
    void testSupportQueryDoesNotPoisonAssignmentCompatibleFallback() {
        Converter converter = new Converter(new DefaultConverterOptions());
        LinkedHashMap<String, Integer> map = new LinkedHashMap<>();
        map.put("a", 1);

        assertFalse(converter.isConversionSupportedFor(LinkedHashMap.class, Object.class));
        Object result = converter.convert(map, Object.class);
        assertSame(map, result);
    }

    @Test
    void testSupportQueryDoesNotPoisonObjectToMapFallback() {
        Converter converter = new Converter(new DefaultConverterOptions());

        assertTrue(converter.isConversionSupportedFor(SimplePojo.class, Map.class));
        Map<?, ?> result = converter.convert(new SimplePojo(), Map.class);
        assertNotNull(result);
        assertEquals(7, result.get("x"));
    }

    static class Asked extends SimplePojo {
    }

    static class Converted extends SimplePojo {
    }

    static abstract class NoMapToMake extends java.util.AbstractMap<Object, Object> {
    }

    /** The answer was no until the first conversion, and yes from then on, for every Converter in the JVM. */
    @Test
    void anObjectConvertsToAMapBeforeAndAfterTheFirstConversion() {
        Converter converter = new Converter(new DefaultConverterOptions());
        for (Class<?> type : new Class<?>[]{Map.class, LinkedHashMap.class, java.util.HashMap.class,
                java.util.TreeMap.class, java.util.SortedMap.class, java.util.AbstractMap.class,
                java.util.Properties.class, java.util.concurrent.ConcurrentHashMap.class}) {
            assertTrue(converter.isConversionSupportedFor(Asked.class, type), type.getName());
            Object asked = converter.convert(new Asked(), type);        // by what the question kept
            Object converted = converter.convert(new Converted(), type);
            assertTrue(type.isInstance(asked), type.getName());
            assertEquals(7, ((Map<?, ?>) asked).get("x"), type.getName());
            assertEquals(asked, converted, type.getName());
            assertTrue(converter.isConversionSupportedFor(Converted.class, type), type.getName());
        }
        // A type it cannot make, and what is no object: no, before and after
        for (int i = 0; i < 2; i++) {
            assertFalse(converter.isConversionSupportedFor(Asked.class, java.util.EnumMap.class));
            assertFalse(converter.isConversionSupportedFor(Asked.class, NoMapToMake.class));
            assertFalse(converter.isConversionSupportedFor(java.util.ArrayList.class, Map.class));
            assertFalse(converter.isConversionSupportedFor(int[].class, Map.class));
            assertFalse(converter.isConversionSupportedFor(Runnable.class, Map.class));
            assertThrows(IllegalArgumentException.class, () -> converter.convert(new Asked(), java.util.EnumMap.class));
            assertThrows(IllegalArgumentException.class, () -> converter.convert(new Asked(), NoMapToMake.class));
        }
    }

    public static class OddMap extends java.util.HashMap<Object, Object> {
        public OddMap(String name) {
        }
    }

    /** By the conversion to Map the class has: fields of a JDK class, which Java 17 closes, gave an empty map. */
    @Test
    void anotherKindOfMapHoldsWhatTheMapHolds() {
        Converter converter = new Converter(new DefaultConverterOptions());
        for (Object from : new Object[]{5, 'c', new java.math.BigDecimal("1.5"), java.util.UUID.randomUUID(),
                java.time.LocalDate.of(2026, 1, 2), Thread.State.NEW, new SimplePojo()}) {
            Map<?, ?> map = converter.convert(from, Map.class);
            assertFalse(map.isEmpty(), from.toString());
            for (Class<?> type : new Class<?>[]{java.util.AbstractMap.class, OddMap.class, java.util.TreeMap.class}) {
                assertTrue(converter.isConversionSupportedFor(from.getClass(), type), type.getName());
                Object other = converter.convert(from, type);
                assertTrue(type.isInstance(other), type.getName());
                assertEquals(map, other, type.getName());
            }
        }
    }
}
