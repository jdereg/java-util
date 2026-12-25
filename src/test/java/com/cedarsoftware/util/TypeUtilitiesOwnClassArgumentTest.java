package com.cedarsoftware.util;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * A field whose type is of the class that declares it, {@code Node<T> next} in {@code Node<T>}: its arguments mean what
 * they mean in that class. They were resolved against the field's own type, so {@code next} of a {@code Node<Item>} was a
 * {@code Node<Object>}, and the {@code Pair<B, A>} of a {@code Pair<String, Integer>} a {@code Pair<String, Integer>}.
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
class TypeUtilitiesOwnClassArgumentTest {
    static class Item {
    }

    static class Node<T> {
        Node<T> next;
        List<Node<T>> children;
        Map<String, Node<T>> byName;
        Node<T[]> arrays;
        Node<List<T>> lists;
        Node<? extends T> wild;
    }

    static class ItemNode extends Node<Item> {
    }

    static class Pair<A, B> {
        Pair<B, A> swapped;
        Pair<B, List<A>> nested;
    }

    static class NamedCount extends Pair<String, Integer> {
    }

    static class Outer<T> {
        class Inner {
            Inner next;
            T value;
        }

        Inner inner;
    }

    Node<Item> node;
    Pair<String, Integer> pair;
    Outer<Item> outer;

    // what the fields of Node<Item> and Pair<String, Integer> are, written out
    List<Node<Item>> children;
    Map<String, Node<Item>> byName;
    Node<Item[]> arrays;
    Node<List<Item>> lists;
    Node<? extends Item> wild;
    Pair<Integer, String> swapped;
    Pair<Integer, List<String>> nested;
    Node<Object> rawNext;

    private static Type field(Class<?> c, String name) throws Exception {
        return c.getDeclaredField(name).getGenericType();
    }

    private static Type here(String name) throws Exception {
        return field(TypeUtilitiesOwnClassArgumentTest.class, name);
    }

    @Test
    void ofAParameterizedTypeAndOfASubclass() throws Exception {
        for (Type root : new Type[]{here("node"), ItemNode.class}) {
            assertEquals(here("node"), TypeUtilities.resolveType(root, field(Node.class, "next")));
            for (String name : new String[]{"children", "byName", "arrays", "lists", "wild"}) {
                assertEquals(here(name), TypeUtilities.resolveType(root, field(Node.class, name)), name);
            }
        }
        for (Type root : new Type[]{here("pair"), NamedCount.class}) {
            assertEquals(here("swapped"), TypeUtilities.resolveType(root, field(Pair.class, "swapped")));
            assertEquals(here("nested"), TypeUtilities.resolveType(root, field(Pair.class, "nested")));
        }
    }

    /** Down a chain, as a reader follows it: each node's type is resolved from the one before. */
    @Test
    void downAChain() throws Exception {
        Type type = here("node");
        for (int i = 0; i < 5; i++) {
            type = TypeUtilities.resolveType(type, field(Node.class, "next"));
            assertEquals(here("node"), type);
        }
        Type once = TypeUtilities.resolveType(here("pair"), field(Pair.class, "swapped"));
        assertEquals(here("pair"), TypeUtilities.resolveType(once, field(Pair.class, "swapped")));
    }

    @Test
    void anInnerClassKeepsItsOwnersArgument() throws Exception {
        Type inner = TypeUtilities.resolveType(here("outer"), field(Outer.class, "inner"));
        assertEquals(here("outer"), ((ParameterizedType) inner).getOwnerType());
        assertSame(Item.class, TypeUtilities.resolveType(inner, field(Outer.Inner.class, "value")));
        assertEquals(inner, TypeUtilities.resolveType(inner, field(Outer.Inner.class, "next")));
    }

    /** Where nothing says what T is, it is still its bound. */
    @Test
    void ofARawType() throws Exception {
        assertEquals(here("rawNext"), TypeUtilities.resolveType(Node.class, field(Node.class, "next")));
    }
}
