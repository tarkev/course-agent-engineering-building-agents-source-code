package com.tarkev.ordersupport.classification;

import com.tarkev.ordersupport.Tracing;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.prompts.Prompt;

public final class RouteMessage {
    public static void main(String[] args) {
        try (var openTelemetry = Tracing.start("order-support-router")) {
            var model = new OllamaModelClient(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"),
                    System.getenv().getOrDefault("OLLAMA_MODEL", "gemma4:e2b"), 8192);
            var tracer = openTelemetry.getTracer("router");
            var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
            System.out.println(router.route(String.join(" ", args)));
        }
    }
}
