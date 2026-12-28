package com.cedarsoftware.util.convert;

import java.lang.reflect.Type;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import com.cedarsoftware.util.GenericType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConverterCollectionSupportTest {

    private enum Day { MONDAY, TUESDAY }

    /** An enum class is one constant; a set of them is the type EnumSet<Day>. */
    @Test
    void enumSetSupportedFromCollection() {
        assertFalse(Converter.isContainerConversionSupported(List.class, Day.class));
        assertTrue(new Converter(new DefaultConverterOptions())
                .isConversionSupportedFor((Type) List.class, new GenericType<EnumSet<Day>>() {}.getType()));
    }

    @Test
    void enumSetSourceSupportedToArray() {
        assertTrue(Converter.isContainerConversionSupported(EnumSet.class, String[].class));
    }

    @Test
    void collectionSourceSupportedToCollection() {
        assertTrue(Converter.isContainerConversionSupported(List.class, Set.class));
    }

    @Test
    void arrayToArrayWhenTargetNotCollection() {
        assertTrue(Converter.isContainerConversionSupported(String[].class, Integer[].class));
    }

    @Test
    void unsupportedTypesReturnFalse() {
        assertFalse(Converter.isContainerConversionSupported(String.class, Integer.class));
    }
}
