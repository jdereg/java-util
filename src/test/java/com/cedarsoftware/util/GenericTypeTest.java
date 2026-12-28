package com.cedarsoftware.util;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A generic type said in code.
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
class GenericTypeTest {

    @SuppressWarnings("unused")
    private Map<String, List<Integer>> field;

    /** As json-io's TypeHolder is one. */
    private static class Holder<T> extends GenericType<T> {
        Holder() { }

        Holder(Type type) {
            super(type);
        }
    }

    private static class MapOf<K, V> extends GenericType<Map<K, V>> { }

    private static class Names extends GenericType<List<String>> { }

    @Test
    void theTypeSaid() throws NoSuchFieldException {
        ParameterizedType type = (ParameterizedType) new GenericType<EnumSet<TimeUnit>>() {}.getType();
        assertSame(EnumSet.class, type.getRawType());
        assertArrayEquals(new Type[] {TimeUnit.class}, type.getActualTypeArguments());
        assertEquals(getClass().getDeclaredField("field").getGenericType(),
                new GenericType<Map<String, List<Integer>>>() {}.getType());
        assertSame(String.class, new GenericType<String>() {}.getType());
        assertSame(int[].class, TypeUtilities.getRawClass(new GenericType<int[]>() {}.getType()));
        assertEquals("java.util.List<java.lang.String>", new GenericType<List<String>>() {}.toString());
    }

    @Test
    @SuppressWarnings("rawtypes")
    void noTypeSaid() {
        assertTrue(assertThrows(IllegalArgumentException.class, () -> new GenericType() {})
                .getMessage().contains("new GenericType<EnumSet<Day>>() {}"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> new Holder() {})
                .getMessage().contains("new Holder<EnumSet<Day>>() {}"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> new MapOf<String, Integer>() {})    // not String
                .getMessage().contains("new GenericType<EnumSet<Day>>() {}"));
        assertThrows(IllegalArgumentException.class, () -> new Names() {});
    }

    @Test
    void aSubclassSaysItsType() {
        Type list = new GenericType<List<String>>() {}.getType();
        assertEquals(list, new Holder<List<String>>() {}.getType());
        assertEquals(list, new Names().getType());
        assertSame(list, new Holder<List<String>>(list).getType());
        assertEquals("null", new Holder<String>(null).toString());
    }
}
