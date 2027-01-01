package com.tarkev.ordersupport.tools;

import java.util.Map;

public record ToolSpec(String name, String description, Map<String, Object> parameters) {
    public ToolSpec {
        parameters = StableOrder.of(parameters);
    }
}
