package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyDocument;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import io.opentelemetry.api.trace.TracerProvider;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/** The six nearest sections, reordered by the chat model: does the answer move to first place, and at what cost? */
public final class RerankExperiment {
    static final ModelClient MODEL = ModelClients.fromEnvironment();
    static final Map<String, Object> SCHEMA = Map.of("type", "object",
            "properties", Map.of("best", Map.of("type", "integer")), "required", List.of("best"));

    public static void main(String[] args) throws Exception {
        var embeddings = new OllamaEmbeddings(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"),
                "embeddinggemma");
        var index = new PolicyIndex(SemanticSearchExperiment.database(), embeddings, Chunking.BY_SECTION,
                TracerProvider.noop().get("x"));
        index.refresh(PolicyDocument.loadAll(Path.of("policies")));
        int before = 0;
        int after = 0;
        long modelMillis = 0;
        for (var question : ChunkingExperiment.QUESTIONS) {
            var hits = index.search(question.text(), 6);
            var passages = new StringBuilder();
            for (int i = 0; i < hits.size(); i++) {
                passages.append("[").append(i + 1).append("] ").append(hits.get(i).text()).append("\n\n");
            }
            long start = System.nanoTime();
            var reply = MODEL.chat(new ModelRequest(List.of(
                    Message.system("Pick the passage that answers the customer's question. Reply with its number."),
                    Message.user("Question: " + question.text() + "\n\nPassages:\n" + passages)),
                    List.of(), GenerationOptions.ANSWER, SCHEMA));
            modelMillis += (System.nanoTime() - start) / 1_000_000;
            int best = JsonMapper.builder().build().readTree(reply.message().content()).path("best").asInt(1);
            var chosen = best >= 1 && best <= hits.size() ? hits.get(best - 1) : hits.getFirst();
            boolean was = question.answeredBy(hits.getFirst().text());
            boolean is = question.answeredBy(chosen.text());
            before += was ? 1 : 0;
            after += is ? 1 : 0;
            if (was != is || !is) {
                System.out.printf("  %-70s %s -> %s%n", question.text(), hits.getFirst().id(), chosen.id());
            }
        }
        System.out.printf("answer first: %d/%d by distance, %d/%d after the model's choice; model %d ms per question%n",
                before, ChunkingExperiment.QUESTIONS.size(), after, ChunkingExperiment.QUESTIONS.size(),
                modelMillis / ChunkingExperiment.QUESTIONS.size());
    }
}
