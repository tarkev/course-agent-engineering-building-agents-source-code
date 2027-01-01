package com.tarkev.ordersupport;

import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.tools.OrderStatusTool;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

public final class Main {
    public static void main(String[] args) throws IOException {
        try (var openTelemetry = Tracing.start("order-support-assistant")) {
            var model = new OllamaModelClient(env("OLLAMA_BASE_URL", "http://localhost:11434"),
                    env("OLLAMA_MODEL", "gemma4:e2b"), Integer.parseInt(env("OLLAMA_NUM_CTX", "8192")));
            var assistant = new OrderSupportAssistant(model, new OrderStatusTool(new InMemoryOrders()),
                    openTelemetry.getTracer("order-support"));
            if (args.length > 0) {
                print(assistant.answer("C-100", String.join(" ", args)));
                return;
            }
            var conversation = new Conversation(OrderSupportAssistant.HISTORY_TOKEN_BUDGET);
            var input = new BufferedReader(new InputStreamReader(System.in));
            for (String line = input.readLine(); line != null; line = input.readLine()) {
                if (!line.isBlank()) {
                    print(assistant.answer("C-100", conversation, line));
                }
            }
        }
    }

    static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static void print(OrderSupportAssistant.Answer answer) {
        System.out.println(answer.text());
        System.out.println("trace " + answer.traceId());
    }
}
