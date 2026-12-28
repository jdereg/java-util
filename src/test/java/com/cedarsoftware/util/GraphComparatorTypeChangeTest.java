package com.cedarsoftware.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import com.cedarsoftware.util.GraphComparator.Delta;
import com.cedarsoftware.util.GraphComparator.Delta.Command;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A value that changes class: in a field it is assigned (applyDelta() reported an error and left the old value), and an
 * element that keeps its id is replaced where it stands. compare() reported such an element as a change of the field
 * that holds the list, array, map or set.
 */
class GraphComparatorTypeChangeTest {
    static class Shape {
        long id;
        String name;

        Shape(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    static class Circle extends Shape {
        double radius = 1;

        Circle(long id, String name) {
            super(id, name);
        }
    }

    static class Square extends Shape {
        int side = 2;

        Square(long id, String name) {
            super(id, name);
        }
    }

    static class Drawing extends Shape {
        Object any;
        Shape shape;
        Object listAsObject;
        List<Object> list = new ArrayList<>();
        Shape[] array = new Shape[0];
        Object[] objects = new Object[0];
        Map<String, Object> map = new LinkedHashMap<>();
        Set<Object> set = new LinkedHashSet<>();

        Drawing(long id) {
            super(id, "drawing");
        }
    }

    private static final GraphComparator.ID ID = o -> o instanceof Shape ? (Object) ((Shape) o).id : null;

    private static List<Command> apply(Drawing source, Drawing target) {
        List<Delta> deltas = GraphComparator.compare(source, target, ID);
        assertEquals(Collections.emptyList(),
                GraphComparator.applyDelta(source, deltas, ID, GraphComparator.getJavaDeltaProcessor()));
        Map<String, Object> options = new HashMap<>();
        assertTrue(DeepEquals.deepEquals(source, target, options), () -> deltas + "\n" + options.get(DeepEquals.DIFF));
        assertEquals(Collections.emptyList(), GraphComparator.compare(source, target, ID));
        return deltas.stream().map(Delta::getCmd).collect(Collectors.toList());
    }

    @Test
    void aFieldIsAssigned() {
        Object[] values = {1, 2L, "s", new int[] {1}, new ArrayList<>(Arrays.asList(1)), new HashMap<>(),
                new Circle(5, "c"), new Square(5, "c"), true, new String[] {"x"}};
        for (Object from : values) {
            for (Object to : values) {
                if (from != to) {
                    Drawing source = new Drawing(1);
                    Drawing target = new Drawing(1);
                    source.any = from;
                    target.any = to;
                    List<Command> commands = apply(source, target);     // then an orphan, where a Shape is gone
                    assertEquals(Command.OBJECT_FIELD_TYPE_CHANGED, commands.get(0));
                    assertEquals(from instanceof Shape && !(to instanceof Shape) ? 2 : 1, commands.size());
                    assertSame(to, source.any);
                }
            }
        }
        Drawing source = new Drawing(1);
        Drawing target = new Drawing(1);
        source.shape = new Circle(5, "c");
        target.shape = new Square(5, "c");
        assertEquals(Collections.singletonList(Command.OBJECT_FIELD_TYPE_CHANGED), apply(source, target));
    }

    /** The list stays, also in a field declared Object, which could hold the element itself. */
    @Test
    void anElementWithItsIdIsReplacedWhereItStands() {
        Drawing source = new Drawing(1);
        Drawing target = new Drawing(1);
        List<Object> list = new ArrayList<>(Arrays.asList(new Circle(5, "c"), new Circle(6, "d")));
        source.listAsObject = list;
        target.listAsObject = new ArrayList<>(Arrays.asList(new Circle(5, "c"), new Square(6, "d")));
        Delta delta = GraphComparator.compare(source, target, ID).get(0);
        assertEquals("listAsObject[1]", delta.getPath());
        assertEquals(1, delta.getOptionalKey());
        assertEquals(Collections.singletonList(Command.LIST_SET_ELEMENT), apply(source, target));
        assertSame(list, source.listAsObject);

        source.array = new Shape[] {new Circle(7, "e")};
        target.array = new Shape[] {new Square(7, "e")};
        assertEquals(Collections.singletonList(Command.ARRAY_SET_ELEMENT), apply(source, target));

        source.map.put("k", new Circle(8, "f"));
        target.map.put("k", new Square(8, "f"));
        assertEquals(Collections.singletonList(Command.MAP_PUT), apply(source, target));

        source.set.add(new Circle(9, "g"));
        target.set.add(new Square(9, "g"));
        assertEquals(Arrays.asList(Command.SET_REMOVE, Command.SET_ADD), apply(source, target));
    }

    @Test
    void randomGraphs() {
        for (int i = 0; i < 5000; i++) {
            Random random = new Random(i);
            apply(drawing(random), drawing(random));
        }
    }

    private static Drawing drawing(Random random) {
        Drawing d = new Drawing(1);
        long[] ids = {10};
        d.any = value(random, ids);
        d.shape = random.nextInt(4) == 0 ? null : shape(random, ids);
        d.listAsObject = random.nextInt(3) == 0 ? value(random, ids) : list(random, ids);
        d.list = list(random, ids);
        d.objects = list(random, ids).toArray();
        d.array = new Shape[random.nextInt(3)];
        Arrays.setAll(d.array, i -> shape(random, ids));
        for (int i = random.nextInt(3); i > 0; i--) {
            d.map.put("k" + i, value(random, ids));
        }
        for (int i = random.nextInt(3); i > 0; i--) {
            d.set.add(shape(random, ids));
        }
        return d;
    }

    private static List<Object> list(Random random, long[] ids) {
        List<Object> list = new ArrayList<>();
        for (int i = random.nextInt(4); i > 0; i--) {
            list.add(value(random, ids));
        }
        return list;
    }

    private static Object value(Random random, long[] ids) {
        Object[] values = {null, 1, "s", 2.5, shape(random, ids), shape(random, ids)};
        return values[random.nextInt(values.length)];
    }

    /** The id is of the place, mostly: the two drawings have the same ids, of the same class or another. */
    private static Shape shape(Random random, long[] ids) {
        long id = ids[0]++;
        return random.nextBoolean() ? new Circle(id, "n" + random.nextInt(2)) : new Square(id, "n" + random.nextInt(2));
    }
}
