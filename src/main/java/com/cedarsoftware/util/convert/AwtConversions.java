package com.cedarsoftware.util.convert;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.Function;

import com.cedarsoftware.util.geom.Color;
import com.cedarsoftware.util.geom.Dimension;
import com.cedarsoftware.util.geom.Insets;
import com.cedarsoftware.util.geom.Point;
import com.cedarsoftware.util.geom.Rectangle;

/**
 * java.awt's Point, Color, Rectangle, Dimension and Insets convert as their stand-ins in com.cedarsoftware.util.geom
 * do: a java.awt value is made its stand-in, a java.awt type asked for is made from it.
 * <p>
 * The stand-ins are there because java.awt often is not: it is in the module java.desktop, which a Java runtime made
 * for a server can lack. So nothing here names a java.awt class. One is known by its name when the caller has it, as
 * an object or as the type asked for, and is reached by reflection, through its public members.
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
final class AwtConversions {
    private static final String PACKAGE = "java.awt.";

    private AwtConversions() {
    }

    /** The class of com.cedarsoftware.util.geom that stands in for this one, or null: it is none of the five. */
    private static Class<?> standInFor(Class<?> c) {
        if (!c.getName().startsWith(PACKAGE)) {
            return null;
        }
        switch (c.getName()) {
            case "java.awt.Point":
                return Point.class;
            case "java.awt.Color":
                return Color.class;
            case "java.awt.Rectangle":
                return Rectangle.class;
            case "java.awt.Dimension":
                return Dimension.class;
            case "java.awt.Insets":
                return Insets.class;
            default:
                return null;
        }
    }

    /**
     * The conversion between these classes when one of them, or both, is one of the five, or the source extends one
     * (javax.swing.plaf.ColorUIResource): by way of the stand-in's conversions. Null when neither is, or when the
     * stand-in has no such conversion.
     */
    static Convert<?> find(Class<?> source, Class<?> target, Converter converter) {
        Class<?> awt = source;
        Class<?> from = standInFor(source);
        while (from == null && awt.getSuperclass() != null) {
            awt = awt.getSuperclass();
            from = standInFor(awt);
        }
        Class<?> to = standInFor(target);
        if (from == null && to == null) {
            return null;
        }
        Class<?> plainSource = from == null ? source : from;
        Class<?> plainTarget = to == null ? target : to;
        if (plainSource != plainTarget && !converter.isConversionSupportedFor(plainSource, plainTarget)) {
            return null;
        }
        Function<Object, Object> read = from == null ? value -> value : reader(awt, from);
        Function<Object, Object> make = to == null ? value -> value : maker(target, to);
        return (value, c) -> {
            Object plain = read.apply(value);
            Object made = plainSource == plainTarget ? plain : c.convert(plain, plainTarget);
            return made == null ? null : make.apply(made);
        };
    }

    private static Function<Object, Object> reader(Class<?> awt, Class<?> standIn) {
        if (standIn == Color.class) {
            Method getRGB = find(() -> awt.getMethod("getRGB"));
            return value -> {
                int argb = (int) call(() -> getRGB.invoke(value));
                return new Color(argb >> 16 & 0xFF, argb >> 8 & 0xFF, argb & 0xFF, argb >>> 24);
            };
        }
        if (standIn == Point.class) {
            Field[] f = fields(awt, "x", "y");
            return value -> new Point(get(f[0], value), get(f[1], value));
        }
        if (standIn == Dimension.class) {
            Field[] f = fields(awt, "width", "height");
            return value -> new Dimension(get(f[0], value), get(f[1], value));
        }
        if (standIn == Rectangle.class) {
            Field[] f = fields(awt, "x", "y", "width", "height");
            return value -> new Rectangle(get(f[0], value), get(f[1], value), get(f[2], value), get(f[3], value));
        }
        Field[] f = fields(awt, "top", "left", "bottom", "right");
        return value -> new Insets(get(f[0], value), get(f[1], value), get(f[2], value), get(f[3], value));
    }

    private static Function<Object, Object> maker(Class<?> awt, Class<?> standIn) {
        if (standIn == Point.class || standIn == Dimension.class) {
            Constructor<?> two = find(() -> awt.getConstructor(int.class, int.class));
            return value -> standIn == Point.class
                    ? call(() -> two.newInstance(((Point) value).getX(), ((Point) value).getY()))
                    : call(() -> two.newInstance(((Dimension) value).getWidth(), ((Dimension) value).getHeight()));
        }
        Constructor<?> four = find(() -> awt.getConstructor(int.class, int.class, int.class, int.class));
        if (standIn == Color.class) {
            return value -> {
                Color c = (Color) value;
                return call(() -> four.newInstance(c.getRed(), c.getGreen(), c.getBlue(), c.getAlpha()));
            };
        }
        if (standIn == Rectangle.class) {
            return value -> {
                Rectangle r = (Rectangle) value;
                return call(() -> four.newInstance(r.getX(), r.getY(), r.getWidth(), r.getHeight()));
            };
        }
        return value -> {
            Insets i = (Insets) value;
            return call(() -> four.newInstance(i.getTop(), i.getLeft(), i.getBottom(), i.getRight()));
        };
    }

    private interface Reflection<T> {
        T get() throws ReflectiveOperationException;
    }

    private static Field[] fields(Class<?> awt, String... names) {
        Field[] fields = new Field[names.length];
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            fields[i] = find(() -> awt.getField(name));
        }
        return fields;
    }

    private static int get(Field field, Object value) {
        return (int) call(() -> field.get(value));
    }

    private static <T> T find(Reflection<T> member) {
        return call(member);
    }

    /** A member that is missing or fails; a LinkageError where Java runs without the libraries java.awt loads. */
    private static <T> T call(Reflection<T> member) {
        try {
            return member.get();
        } catch (InvocationTargetException e) {
            throw new IllegalArgumentException("java.awt refuses the value: " + e.getCause(), e.getCause());
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new IllegalArgumentException("java.awt cannot be used on this Java runtime: " + e, e);
        }
    }
}
