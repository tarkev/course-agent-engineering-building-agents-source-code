package com.tarkev.ordersupport.model;

/** The model client evaluations use: the service's (ADR 0010), unless MODEL_CLIENT=ollama asks for the hand-built one. */
public final class ModelClients {
    private ModelClients() {
    }

    public static ModelClient fromEnvironment() {
        String baseUrl = System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434");
        String model = System.getenv().getOrDefault("OLLAMA_MODEL", "gemma4:e2b");
        return "ollama".equals(System.getenv("MODEL_CLIENT")) ? new OllamaModelClient(baseUrl, model, 8192)
                : new LangChain4jModelClient(baseUrl, model, 8192);
    }
}
