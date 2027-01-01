package com.tarkev.ordersupport.classification;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

final class ClassificationSchema {
    static final Map<String, Object> SCHEMA = Map.of(
            "type", "object",
            "properties", Map.of(
                    "category", Map.of("type", "string",
                            "enum", Arrays.stream(SupportCategory.values()).map(Enum::name).toList()),
                    "orderId", Map.of("type", List.of("string", "null"))),
            "required", List.of("category", "orderId"));

    private ClassificationSchema() {
    }
}
