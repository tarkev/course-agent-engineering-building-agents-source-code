package com.tarkev.ordersupport;

import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.tools.OrderStatusTool;

public final class Main {
    public static void main(String[] args) {
        try (var openTelemetry = Tracing.start("order-support-assistant")) {
            var model = new OllamaModelClient(env("OLLAMA_BASE_URL", "http://localhost:11434"),
                    env("OLLAMA_MODEL", "gemma4:e2b"));
            var assistant = new OrderSupportAssistant(model, new OrderStatusTool(new InMemoryOrders()),
                    openTelemetry.getTracer("order-support"));
            var answer = assistant.answer("C-100", String.join(" ", args));
            System.out.println(answer.text());
            System.out.println("trace " + answer.traceId());
        }
    }

    static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
