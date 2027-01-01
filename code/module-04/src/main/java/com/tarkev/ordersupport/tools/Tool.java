package com.tarkev.ordersupport.tools;

import java.util.Map;

public interface Tool {
    ToolSpec spec();

    ToolResult execute(ToolContext context, Map<String, Object> arguments);

    default boolean sideEffects() {
        return false;
    }
}
