package com.tarkev.ordersupport.model;

import java.util.Map;

public record ToolCall(String name, Map<String, Object> arguments) {
}
