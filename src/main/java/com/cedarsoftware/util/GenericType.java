package com.cedarsoftware.util;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;

/**
 * Says a generic type in code, where a Class cannot: there is an {@code EnumSet.class}, but no
 * {@code EnumSet<Day>.class}. Make an anonymous subclass (mind the braces) and ask it for its type:
 *
 * <pre>{@code
 * EnumSet<Day> days = converter.convert(array, new GenericType<EnumSet<Day>>() {}.getType());
 * List<LocalDate> dates = converter.convert(list, new GenericType<List<LocalDate>>() {}.getType());
 * }</pre>
 *
 * Java keeps the type arguments a class gives its superclass, and those are what is read here.
 *
 * @param <T> the type to say
 * @see com.cedarsoftware.util.convert.Converter#convert(Object, Type)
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
public abstract class GenericType<T> {
    private final Type type;

    /** For an anonymous subclass, which says the type: {@code new GenericType<EnumSet<Day>>() {}}. */
    protected GenericType() {
        Class<?> made = getClass().getSuperclass();
        while (!handsOnItsType(made)) {
            made = made.getSuperclass();                // GenericType, or a subclass that hands its type on to it
        }
        Type said = firstArgument(getClass());
        if (said == null || made != getClass().getSuperclass()) {
            throw new IllegalArgumentException("Say the type where the " + made.getSimpleName() + " is made: new "
                    + made.getSimpleName() + "<EnumSet<Day>>() {}");
        }
        type = said;
    }

    /** For a subclass that is given the type. */
    protected GenericType(Type type) {
        this.type = type;
    }

    /** The type said: a ParameterizedType ({@code EnumSet<Day>}), a generic array, or a Class. */
    public Type getType() {
        return type;
    }

    @Override
    public String toString() {
        return type == null ? "null" : type.getTypeName();
    }

    /** Whether a subclass's first type parameter is the T of this class, as that of json-io's {@code TypeHolder} is. */
    private static boolean handsOnItsType(Class<?> type) {
        for (Class<?> c = type; c != GenericType.class; c = c.getSuperclass()) {
            if (c.getTypeParameters().length == 0 || !c.getTypeParameters()[0].equals(firstArgument(c))) {
                return false;
            }
        }
        return true;
    }

    /** The first type argument a class gives its superclass; null where it gives none. */
    private static Type firstArgument(Class<?> c) {
        Type superclass = c.getGenericSuperclass();
        return superclass instanceof ParameterizedType
                ? ((ParameterizedType) superclass).getActualTypeArguments()[0] : null;
    }
}
