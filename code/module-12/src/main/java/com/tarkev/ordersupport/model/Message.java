package com.tarkev.ordersupport.model;

import java.util.List;

public record Message(String role, String content, List<ToolCall> toolCalls, String toolName) {
    public static Message system(String text) {
        return new Message("system", text, List.of(), null);
    }

    public static Message user(String text) {
        return new Message("user", text, List.of(), null);
    }

    public static Message toolResult(String toolName, String text) {
        return new Message("tool", text, List.of(), toolName);
    }

    public static Message assistant(String text) {
        return new Message("assistant", text, List.of(), null);
    }
}
