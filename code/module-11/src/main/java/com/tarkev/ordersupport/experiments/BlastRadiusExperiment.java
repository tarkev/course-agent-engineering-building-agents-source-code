package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.Embeddings;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.TracerProvider;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;

/** The policy side fails or slows down: what do an order question, a policy question and a mixed one get? */
public final class BlastRadiusExperiment {
    static final List<String> QUESTIONS = List.of(
            "Where is my order 1042?",
            "Do you ship to Switzerland?",
            "Where is order 1042, and do you deliver to Switzerland?");

    public static void main(String[] args) throws Exception {
        var tracer = TracerProvider.noop().get("blast");
        var ollama = new OllamaEmbeddings(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"),
                "embeddinggemma");
        var conditions = new LinkedHashMap<String, Embeddings>();
        // with OLLAMA_BASE_URL pointing nowhere, "healthy" is the chat model and the embedding model both down
        conditions.put(args.length > 0 ? args[0] : "healthy", ollama);
        conditions.put("embedding model unreachable", new OllamaEmbeddings("http://localhost:1", "embeddinggemma"));
        conditions.put("embedding 5 s slow", new Embeddings() {
            public float[] embed(String text, Purpose purpose) {
                try {
                    Thread.sleep(5_000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return ollama.embed(text, purpose);
            }

            public String model() {
                return ollama.model();
            }
        });
        for (var condition : args.length > 0 ? List.copyOf(conditions.entrySet()).subList(0, 1) : conditions.entrySet()) {
            System.out.println(condition.getKey());
            var index = new PolicyIndex(SemanticSearchExperiment.database(), condition.getValue(), Chunking.BY_SECTION, tracer);
            for (String question : QUESTIONS) {
                for (String name : List.of("single agent", "orchestrator")) {
                    var tools = new ToolPolicy(new InMemoryOrders(), new RefundRequests(), Clock.systemDefaultZone(),
                            Returns.NONE, index);
                    var architecture = name.equals("single agent") ? ArchitectureExperiment.singleAgent(tools)
                            : ArchitectureExperiment.orchestrator(tools);
                    long started = System.nanoTime();
                    String answer;
                    try {
                        answer = architecture.answer("C-100", question);
                    } catch (RuntimeException e) {
                        answer = "(failed: " + e.getClass().getSimpleName() + ")";
                    }
                    System.out.printf("  %-13s %5.1f s  %-56s -> %s%n", name, (System.nanoTime() - started) / 1e9,
                            question, answer.replace("\n", " "));
                }
            }
        }
    }
}
