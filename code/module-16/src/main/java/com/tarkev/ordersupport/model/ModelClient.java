package com.tarkev.ordersupport.model;

import com.tarkev.ordersupport.tools.ToolSpec;
import java.util.List;

public interface ModelClient {
    record Reply(Message message, String model, int promptTokens, int outputTokens, String stopReason,
            long loadMillis) {
        public boolean truncated() {
            return "length".equals(stopReason);
        }
    }

    Reply chat(ModelRequest request);

    default Reply chat(List<Message> messages, List<ToolSpec> tools) {
        return chat(ModelRequest.of(messages, tools, GenerationOptions.ANSWER));
    }
}
