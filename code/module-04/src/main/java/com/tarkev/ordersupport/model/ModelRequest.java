package com.tarkev.ordersupport.model;

import com.tarkev.ordersupport.tools.ToolSpec;
import java.util.List;
import java.util.Map;

public record ModelRequest(List<Message> messages, List<ToolSpec> tools, GenerationOptions options,
        Map<String, Object> responseFormat) {
    public ModelRequest {
        messages = List.copyOf(messages);
        tools = List.copyOf(tools);
    }

    public static ModelRequest of(List<Message> messages, List<ToolSpec> tools, GenerationOptions options) {
        return new ModelRequest(messages, tools, options, null);
    }
}
