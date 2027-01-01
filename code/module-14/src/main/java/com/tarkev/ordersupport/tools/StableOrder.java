package com.tarkev.ordersupport.tools;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.TreeMap;

/**
 * Maps the model reads, in an order that is the same in every run. `Map.of` iterates in an order that changes from
 * one JVM to the next, and the model reads keys in the order they are written. Ordered maps keep their order;
 * the others are sorted by key, at every level.
 */
public final class StableOrder {
    private StableOrder() {
    }

    public static Map<String, Object> of(Map<String, ?> map) {
        Map<String, ?> ordered = map instanceof SequencedMap<String, ?> ? map : new TreeMap<>(map);
        var copy = new LinkedHashMap<String, Object>();
        ordered.forEach((key, value) -> copy.put(key, value(value)));
        return copy;
    }

    @SuppressWarnings("unchecked")
    private static Object value(Object value) {
        if (value instanceof Map<?, ?> map) {
            return of((Map<String, ?>) map);
        }
        if (value instanceof List<?> list) {
            return list.stream().map(StableOrder::value).toList();
        }
        return value;
    }
}
