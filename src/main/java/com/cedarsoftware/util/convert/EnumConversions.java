package com.cedarsoftware.util.convert;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;

import com.cedarsoftware.util.ArrayUtilities;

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

    /**
     * A Map to an enum: the one constant {@link #toMap} writes, {@code {"name": "SECONDS"}}, or else the EnumSet of the
     * constants the Map's keys name.
     */
    static Object mapToEnum(Map<?, ?> map, Converter converter, Class<?> target) {
        if (map.size() == 1) {
            Map.Entry<?, ?> entry = map.entrySet().iterator().next();
            if ("name".equals(entry.getKey()) && entry.getValue() instanceof String) {
                return stringToEnum(entry.getValue(), converter, target);
            }
        }
        return toEnumSet(map.keySet(), converter, target);
    }

    @SuppressWarnings("unchecked")
    static <T extends Enum<T>> EnumSet<T> toEnumSet(Object from, Converter converter, Class<?> target) {
        if (!target.isEnum()) {
            throw new IllegalArgumentException("target type " + target.getName() + " must be an Enum, which instructs the EnumSet type to create.");
        }

        Class<T> enumClass = (Class<T>) target;
        EnumSet<T> enumSet = EnumSet.noneOf(enumClass);

        if (from instanceof Collection) {
            processElements((Collection<?>) from, enumSet, enumClass, converter);
        } else if (from.getClass().isArray()) {
            processArrayElements(from, enumSet, enumClass, converter);
        } else {
            throw new IllegalArgumentException("Source must be a Collection or Array, found: " + from.getClass().getName());
        }

        return enumSet;
    }

    private static <T extends Enum<T>> void processArrayElements(Object array, EnumSet<T> enumSet, Class<T> enumClass, Converter converter) {
        int length = ArrayUtilities.getLength(array);
        T[] enumConstants = null;  // Lazy initialization

        for (int i = 0; i < length; i++) {
            Object element = ArrayUtilities.getElement(array, i);
            if (element != null) {
                enumConstants = processElement(element, enumSet, enumClass, enumConstants, converter);
            }
        }
    }

    private static <T extends Enum<T>> void processElements(Collection<?> collection, EnumSet<T> enumSet, Class<T> enumClass, Converter converter) {
        T[] enumConstants = null;  // Lazy initialization

        for (Object element : collection) {
            if (element != null) {
                enumConstants = processElement(element, enumSet, enumClass, enumConstants, converter);
            }
        }
    }

    private static <T extends Enum<T>> T[] processElement(Object element, EnumSet<T> enumSet, Class<T> enumClass, T[] enumConstants, Converter converter) {
        // {"name": "SECONDS"} is a constant too
        Object constant = element instanceof Map ? mapToEnum((Map<?, ?>) element, converter, enumClass) : element;
        if (enumClass.isInstance(constant)) {
            enumSet.add(enumClass.cast(constant));
        } else if (element instanceof String) {
            String enumName = ((String) element).trim();
            int maxLength = converter.getOptions().getMaxEnumNameLength();
            if (enumName.length() > maxLength) {
                throw new IllegalArgumentException("Enum name too long (" + enumName.length() + " chars, max " + maxLength + ") for enum " + enumClass.getName());
            }
            if (!enumName.isEmpty()) {          // blank text is null, as it is where one constant is asked for
                enumSet.add(Enum.valueOf(enumClass, enumName));
            }
        } else if (element instanceof Number) {
            // Lazy load enum constants when first numeric value is encountered
            if (enumConstants == null) {
                enumConstants = enumClass.getEnumConstants();
            }

            // an ordinal that does not fit an int is refused, not wrapped into range (2^32 + 1 was 1)
            int ordinal = (int) NumberConversions.fit(element, Integer.MIN_VALUE, Integer.MAX_VALUE, "int");

            if (ordinal < 0 || ordinal >= enumConstants.length) {
                throw new IllegalArgumentException(
                        String.format("Invalid ordinal value %d for enum %s. Must be between 0 and %d",
                                ordinal, enumClass.getName(), enumConstants.length - 1));
            }
            enumSet.add(enumConstants[ordinal]);
        } else {
            throw new IllegalArgumentException(element.getClass().getName() +
                    " found in source collection/array is not convertible to " + enumClass.getName());
        }

        return enumConstants;
    }
}
