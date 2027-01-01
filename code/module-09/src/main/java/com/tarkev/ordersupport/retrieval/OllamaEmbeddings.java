package com.tarkev.ordersupport.retrieval;

import dev.langchain4j.model.ollama.OllamaEmbeddingModel;
import java.time.Duration;

public final class OllamaEmbeddings implements Embeddings {
    private final OllamaEmbeddingModel model;
    private final String name;

    public OllamaEmbeddings(String baseUrl, String name) {
        this.model = OllamaEmbeddingModel.builder().baseUrl(baseUrl).modelName(name)
                .timeout(Duration.ofSeconds(10)).maxRetries(0).build();
        this.name = name;
    }

    /** EmbeddingGemma's documented input format: a prefix that says whether a text is a query or a document. */
    @Override
    public float[] embed(String text, Purpose purpose) {
        String input = purpose == Purpose.QUERY ? "task: search result | query: " + text : "title: none | text: " + text;
        return model.embed(input).content().vector();
    }

    @Override
    public String model() {
        return name;
    }
}
