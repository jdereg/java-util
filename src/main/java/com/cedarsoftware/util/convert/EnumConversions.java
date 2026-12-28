package com.cedarsoftware.util.convert;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;

/**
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
final class EnumConversions {

    private EnumConversions() {}

    /**
     * Convert a String to an Enum constant by name.
     * The string must exactly match an enum constant name (case-sensitive).
     *
     * @param from      the String value (enum constant name)
     * @param converter the Converter instance (used for options)
     * @param target    the target Enum class
     * @return the corresponding Enum constant
     * @throws IllegalArgumentException if the string doesn't match any enum constant,
     *         target is abstract Enum.class, or the string exceeds maxEnumNameLength
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Enum<?> stringToEnum(Object from, Converter converter, Class<?> target) {
        if (target == Enum.class) {
            throw new IllegalArgumentException("Cannot convert String to abstract Enum.class - a concrete enum type is required");
        }
        String enumName = ((String) from).trim();
        if (enumName.isEmpty()) {
            return null;            // blank text is no value of a type without a zero: null, as for the dates
        }
        int maxLength = converter.getOptions().getMaxEnumNameLength();
        if (enumName.length() > maxLength) {
            throw new IllegalArgumentException("Enum name too long (" + enumName.length() + " chars, max " + maxLength + ") for enum " + target.getName());
        }
        return Enum.valueOf((Class<Enum>) target, enumName);
    }

    /**
     * Convert an int/Integer (ordinal) to an Enum constant.
     * This is the base conversion for ordinal-to-enum.
     *
     * @param from      the int/Integer value (enum ordinal)
     * @param converter the Converter instance (unused)
     * @param target    the target Enum class
     * @return the corresponding Enum constant
     * @throws IllegalArgumentException if the ordinal is out of range or target is abstract Enum.class
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static Enum<?> intToEnum(Object from, Converter converter, Class<?> target) {
        Enum<?>[] enumConstants = ((Class<Enum>) target).getEnumConstants();

        if (enumConstants == null) {
            throw new IllegalArgumentException("Cannot convert " + from.getClass().getSimpleName() + " to abstract Enum.class - a concrete enum type is required");
        }

        int ordinal = ((Number) from).intValue();
        if (ordinal < 0 || ordinal >= enumConstants.length) {
            throw new IllegalArgumentException(
                    String.format("Invalid ordinal value %d for enum %s. Must be between 0 and %d",
                            ordinal, target.getName(), enumConstants.length - 1));
        }
        return enumConstants[ordinal];
    }

    /**
     * Convert any Number (ordinal) to an Enum constant.
     * Handles all Number subclasses (BigInteger, BigDecimal, AtomicLong, etc.)
     * by converting to int first, then delegating to intToEnum.
     *
     * @param from      the Number value (enum ordinal)
     * @param converter the Converter instance used to convert Number to int
     * @param target    the target Enum class
     * @return the corresponding Enum constant
     * @throws IllegalArgumentException if the ordinal is out of range
     */
    static Enum<?> numberToEnum(Object from, Converter converter, Class<?> target) {
        int ordinal = converter.convert(from, int.class);
        return intToEnum(ordinal, converter, target);
    }

    /**
     * Convert an Enum constant to its ordinal value.
     *
     * @param from      the Enum constant
     * @param converter the Converter instance (unused)
     * @return the ordinal value of the enum constant
     */
    static int enumToOrdinal(Object from, Converter converter) {
        return ((Enum<?>) from).ordinal();
    }

    static byte toByte(Object from, Converter converter) {
        return NumberConversions.toByte(enumToOrdinal(from, converter), converter);     // refuses one past 127
    }

    static short toShort(Object from, Converter converter) {
        return NumberConversions.toShort(enumToOrdinal(from, converter), converter);
    }

    static long toLong(Object from, Converter converter) {
        return enumToOrdinal(from, converter);
    }

    static float toFloat(Object from, Converter converter) {
        return enumToOrdinal(from, converter);
    }

    static double toDouble(Object from, Converter converter) {
        return enumToOrdinal(from, converter);
    }

    static BigInteger toBigInteger(Object from, Converter converter) {
        return BigInteger.valueOf(enumToOrdinal(from, converter));
    }

    static BigDecimal toBigDecimal(Object from, Converter converter) {
        return BigDecimal.valueOf(enumToOrdinal(from, converter));
    }

    static Map<String, Object> toMap(Object from, Converter converter) {
        Enum<?> enumInstance = (Enum<?>) from;
        Map<String, Object> target = new LinkedHashMap<>();
        target.put("name", enumInstance.name());
        return target;
    }

    /** A character to the constant of that name, {@code Size.S}; not by its number, as int is. A blank is null, as text. */
    static Enum<?> charToEnum(Object from, Converter converter, Class<?> target) {
        char c = (Character) from;
        if (c < ' ') {
            throw new IllegalArgumentException("No constant of " + target.getName() + " is named by character " + (int) c);
        }
        return stringToEnum(String.valueOf(c), converter, target);
    }

    /**
     * A constant of one enum to another's of the same name: a service's {@code Status.OPEN} to your own. By name and
     * not by ordinal: two enums that list the same constants need not list them in the same order.
     */
    static Enum<?> enumToEnum(Object from, Converter converter, Class<?> target) {
        return target.isInstance(from) ? (Enum<?>) from : stringToEnum(((Enum<?>) from).name(), converter, target);
    }

    private static final String[] MAP_KEYS = {"name", MapConversions.VALUE, MapConversions.V};

    /** A Map to the enum constant it holds: {@code {"name": "SECONDS"}}, as {@link #toMap} writes one, or its ordinal. */
    static Enum<?> mapToEnum(Object from, Converter converter, Class<?> target) {
        if (target == Enum.class) {
            throw new IllegalArgumentException(
                    "Cannot convert Map to abstract Enum.class - a concrete enum type is required");
        }
        Object constant = MapConversions.valueIn((Map<?, ?>) from, target, MAP_KEYS);
        return (Enum<?>) converter.convert(constant, target);
    }

    /** The constants as an EnumSet, which holds no null: null is left out, and so is blank text, which converts to it. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static EnumSet<?> enumSetOf(Collection<?> constants, Class<?> enumClass) {
        EnumSet set = EnumSet.noneOf((Class<Enum>) enumClass);
        for (Object constant : constants) {
            if (constant != null) {
                set.add(constant);
            }
        }
        return set;
    }

    /** How to ask for a set of an enum's constants, for a message that says a class cannot. */
    static String enumSetExample(String enumName) {
        return "convert to the type EnumSet<" + enumName + ">: convert(from, new GenericType<EnumSet<" + enumName
                + ">>() {}.getType())";
    }
}
