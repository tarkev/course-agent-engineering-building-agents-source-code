package com.tarkev.ordersupport.context;

import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.TokenEstimate;
import java.util.List;

/** The inspection view: each model call of one request, part by part, as the model received it. */
public final class ContextView {
    private ContextView() {
    }

    public static String render(List<ContextLog.Call> calls) {
        var out = new StringBuilder();
        for (int c = 0; c < calls.size(); c++) {
            var call = calls.get(c);
            out.append("call %d of %d  tools=%s  prompt_tokens=%d%n".formatted(c + 1, calls.size(), call.tools(),
                    call.promptTokens()));
            var messages = call.messages();
            int request = -1;
            for (int i = 0; i < messages.size(); i++) {
                request = messages.get(i).role().equals("user") ? i : request;
            }
            for (int i = 0; i < messages.size(); i++) {
                Message m = messages.get(i);
                String part = i == 0 ? "instructions" : i < request ? (m.role().equals("system") ? "digest" : "history")
                        : i == request ? "request" : "results";
                out.append("  %-12s %4d  %s%n".formatted(part, TokenEstimate.of(List.of(m), List.of()),
                        i == 0 ? m.content().lines().findFirst().orElse("") + " (" + m.content().length() + " chars)" : text(m)));
            }
            out.append("  reply               ").append(text(call.reply())).append(System.lineSeparator());
        }
        return out.toString();
    }

    private static String text(Message m) {
        if (!m.toolCalls().isEmpty()) {
            return "calls " + m.toolCalls().stream().map(call -> call.name() + " " + call.arguments()).toList();
        }
        return (m.role().equals("tool") ? m.toolName() : m.role()) + ": " + m.content().replace("\n", " ");
    }
}
