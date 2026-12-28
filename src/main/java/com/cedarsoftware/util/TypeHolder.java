package com.cedarsoftware.util;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;

/**
 * Says a generic type in code, where a Class cannot: there is an {@code EnumSet.class}, but no
 * {@code EnumSet<Day>.class}. Make an anonymous subclass (mind the braces) and ask it for its type:
 *
 * <pre>{@code
 * EnumSet<Day> days = converter.convert(array, new TypeHolder<EnumSet<Day>>() {}.getType());
 * List<LocalDate> dates = converter.convert(list, new TypeHolder<List<LocalDate>>() {}.getType());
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
public abstract class TypeHolder<T> {
    private final Type type;

    protected TypeHolder() {
        Type superclass = getClass().getGenericSuperclass();
        if (getClass().getSuperclass() != TypeHolder.class || !(superclass instanceof ParameterizedType)) {
            throw new IllegalArgumentException(
                    "Say the type where the TypeHolder is made: new TypeHolder<EnumSet<Day>>() {}");
        }
        type = ((ParameterizedType) superclass).getActualTypeArguments()[0];
    }

    /** The type said: a ParameterizedType ({@code EnumSet<Day>}), a generic array, or a Class. */
    public final Type getType() {
        return type;
    }

    @Override
    public String toString() {
        return type.getTypeName();
    }
}
