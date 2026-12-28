package com.cedarsoftware.util;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The user guide's equals() and hashCode() made with DeepEquals: of the fields. It said deepHashCode(this), which calls
 * the class's hashCode() again, without end.
 */
class DeepEqualsInEqualsAndHashCodeTest {
    static class Order {
        final String customer;
        final List<int[]> lines;
        final double total;

        Order(String customer, double total, int[]... lines) {
            this.customer = customer;
            this.lines = new ArrayList<>(Arrays.asList(lines));
            this.total = total;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Order && DeepEquals.deepEquals(fields(), ((Order) other).fields());
        }

        @Override
        public int hashCode() {
            return DeepEquals.deepHashCode(fields());
        }

        private Object[] fields() {
            return new Object[] {customer, lines, total};
        }
    }

    @Test
    void theUserGuidesPattern() {
        Order order = new Order("a", 1.5, new int[] {1, 2});
        Order same = new Order("a", 1.5, new int[] {1, 2});
        assertEquals(order, same);
        assertEquals(order.hashCode(), same.hashCode());
        assertNotEquals(order, new Order("a", 1.5, new int[] {1, 3}));
        assertTrue(new HashSet<>(Collections.singletonList(order)).contains(same));
        assertTrue(DeepEquals.deepEquals(Arrays.asList(order), Arrays.asList(same)));
    }
}
