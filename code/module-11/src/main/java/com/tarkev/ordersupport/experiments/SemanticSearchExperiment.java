package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.Embeddings;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyDocument;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.zaxxer.hikari.HikariDataSource;
import io.opentelemetry.api.trace.TracerProvider;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Six customer questions against the policy documents, one vector per document. */
public final class SemanticSearchExperiment {
    record Question(String text, String document) {
    }

    static final List<Question> QUESTIONS = List.of(
            new Question("When will I get my money back?", "refunds"),
            new Question("How long do I have to send something back?", "returns"),
            new Question("Do you ship to Switzerland?", "shipping"),
            new Question("Do I have to pay for sending a return?", "returns"),
            new Question("Can I return earbuds I opened?", "returns"),
            new Question("How much does delivery to Austria cost?", "shipping"));

    /** A connection pool, as the service has: without one, every search would also open a connection. */
    static HikariDataSource database() {
        var database = new HikariDataSource();
        database.setJdbcUrl("jdbc:postgresql://localhost:25432/assistant");
        database.setUsername("assistant");
        database.setPassword("assistant");
        return database;
    }

    public static void main(String[] args) throws Exception {
        var ollama = new OllamaEmbeddings(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"),
                "embeddinggemma");
        var embeddingNanos = new AtomicLong();
        Embeddings embeddings = new Embeddings() {   // the same model, timed: how much of a search is the embedding
            public float[] embed(String text, Purpose purpose) {
                long start = System.nanoTime();
                try {
                    return ollama.embed(text, purpose);
                } finally {
                    embeddingNanos.addAndGet(System.nanoTime() - start);
                }
            }

            public String model() {   // its own name: the service's index (9.06) cuts the same documents by section
                return ollama.model() + ", whole documents";
            }
        };
        var index = new PolicyIndex(database(), embeddings, Chunking.WHOLE_DOCUMENT, TracerProvider.noop().get("x"));
        long start = System.nanoTime();
        int embedded = index.refresh(PolicyDocument.loadAll(Path.of("policies")));
        System.out.printf("%d documents embedded in %d ms%n", embedded, (System.nanoTime() - start) / 1_000_000);
        int first = 0;
        for (Question question : QUESTIONS) {
            embeddingNanos.set(0);
            start = System.nanoTime();
            var hits = index.search(question.text(), 3);
            long total = System.nanoTime() - start;
            boolean right = hits.getFirst().id().equals(question.document());
            first += right ? 1 : 0;
            System.out.printf("  %-53s %s %3d ms (query %.1f ms)  %s%n", question.text(), right ? "ok  " : "MISS",
                    total / 1_000_000, (total - embeddingNanos.get()) / 1e6,
                    hits.stream().map(h -> "%s %.2f".formatted(h.id(), h.score())).toList());
        }
        System.out.printf("right document first: %d of %d%n", first, QUESTIONS.size());
    }
}
