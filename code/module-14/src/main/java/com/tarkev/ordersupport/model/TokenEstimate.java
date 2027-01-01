package com.tarkev.ordersupport.model;

import com.tarkev.ordersupport.tools.ToolSpec;
import java.util.List;

public final class TokenEstimate {
    // Measured on the 2.01 sample with gemma4:e2b: 3.8 characters per token.
    // 3.0 errs high on purpose; re-measure when the model changes.
    static final double CHARS_PER_TOKEN = 3.0;
    static final int TOKENS_PER_MESSAGE = 8;

    private TokenEstimate() {
    }

    public static int of(List<Message> messages, List<ToolSpec> tools) {
        int chars = 0;
        for (Message message : messages) {
            chars += message.content().length();
        }
        for (ToolSpec tool : tools) {
            chars += tool.name().length() + tool.description().length() + tool.parameters().toString().length();
        }
        return (int) Math.ceil(chars / CHARS_PER_TOKEN) + TOKENS_PER_MESSAGE * messages.size();
    }
}
