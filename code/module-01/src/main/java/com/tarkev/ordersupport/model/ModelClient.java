package com.tarkev.ordersupport.model;

import com.tarkev.ordersupport.tools.ToolSpec;
import java.util.List;

public interface ModelClient {
    record Reply(Message message, String model, int promptTokens, int outputTokens) {
    }

    Reply chat(List<Message> messages, List<ToolSpec> tools);
}
