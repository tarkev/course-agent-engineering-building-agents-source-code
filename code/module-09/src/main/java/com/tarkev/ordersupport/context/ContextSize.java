package com.tarkev.ordersupport.context;

import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.TokenEstimate;
import com.tarkev.ordersupport.tools.ToolSpec;
import java.util.List;

/** What one model call's context is made of, in estimated tokens per part. */
public record ContextSize(int instructions, int tools, int history, int request, int results) {
    public int total() {
        return instructions + tools + history + request + results;
    }

    /** Instructions are system messages; the request is the last customer message; history comes before it, results after. */
    public static ContextSize of(List<Message> messages, List<ToolSpec> tools) {
        int last = -1;
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i).role().equals("user")) {
                last = i;
            }
        }
        int instructions = 0, history = 0, request = 0, results = 0;
        for (int i = 0; i < messages.size(); i++) {
            int tokens = TokenEstimate.of(List.of(messages.get(i)), List.of());
            if (messages.get(i).role().equals("system")) {
                instructions += tokens;
            } else if (i < last) {
                history += tokens;
            } else if (i == last) {
                request += tokens;
            } else {
                results += tokens;
            }
        }
        return new ContextSize(instructions, TokenEstimate.of(List.of(), tools), history, request, results);
    }
}
