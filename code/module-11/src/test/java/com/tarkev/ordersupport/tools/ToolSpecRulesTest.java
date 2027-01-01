package com.tarkev.ordersupport.tools;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ToolSpecRulesTest {
    private static final List<String> FORBIDDEN = List.of("customer", "amount", "price", "total", "status");

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, Object>> properties(ToolSpec spec) {
        return (Map<String, Map<String, Object>>) spec.parameters().get("properties");
    }

    @Test
    void noToolTakesAnIdentityAmountOrStateFromTheModel() {
        for (ToolSpec spec : OrderToolSpecs.ALL) {
            for (String name : properties(spec).keySet()) {
                String lower = name.toLowerCase(Locale.ROOT);
                assertFalse(FORBIDDEN.stream().anyMatch(lower::contains), spec.name() + "." + name);
            }
        }
    }

    @Test
    void everyToolAndParameterIsDescribed() {
        for (ToolSpec spec : OrderToolSpecs.ALL) {
            assertTrue(spec.description().length() >= 80, spec.name() + " needs a fuller description");
            properties(spec).forEach((name, property) ->
                    assertTrue(property.containsKey("description"), spec.name() + "." + name + " has no description"));
        }
    }
}
