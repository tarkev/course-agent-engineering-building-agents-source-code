package com.tarkev.ordersupport.evaluation;

import com.tarkev.ordersupport.ledger.CostLedger;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.TokenEstimate;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyDocument;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.zaxxer.hikari.HikariDataSource;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.context.Context;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Recall, precision and rank of the policy index on the labelled questions, and its latency from the spans. */
public final class RetrievalEval {
    static final int K = 3;

    public static void main(String[] args) throws Exception {
        List<RetrievalCase> cases = JsonMapper.builder().build().readValue(
                Files.readString(Path.of("evals/retrieval/policy-questions.json")), new TypeReference<>() {
                });
        Map<String, List<Long>> millis = new ConcurrentHashMap<>();
        SpanProcessor timings = new SpanProcessor() {
            public void onStart(Context parent, ReadWriteSpan span) {
            }

            public boolean isStartRequired() {
                return false;
            }

            public void onEnd(ReadableSpan span) {
                millis.computeIfAbsent(span.getName(), name -> new CopyOnWriteArrayList<>())
                        .add(span.getLatencyNanos() / 1_000_000);
            }

            public boolean isEndRequired() {
                return true;
            }
        };
        try (var tracerProvider = SdkTracerProvider.builder()
                .setResource(Resource.getDefault().merge(Resource.create(Attributes.builder()
                        .put("service.name", "order-support-retrieval-eval").build())))
                .addSpanProcessor(BatchSpanProcessor.builder(OtlpHttpSpanExporter.builder().build()).build())
                .addSpanProcessor(timings).build();
                var database = new HikariDataSource()) {
            database.setJdbcUrl(System.getenv().getOrDefault("DATABASE_URL", "jdbc:postgresql://localhost:25432/assistant"));
            database.setUsername("assistant");
            database.setPassword("assistant");
            var embeddings = new OllamaEmbeddings(System.getenv().getOrDefault("OLLAMA_BASE_URL",
                    "http://localhost:11434"), System.getenv().getOrDefault("OLLAMA_EMBEDDING_MODEL", "embeddinggemma"));
            var index = new PolicyIndex(database, embeddings, Chunking.BY_SECTION, tracerProvider.get("retrieval-eval"));
            index.refresh(PolicyDocument.loadAll(Path.of("policies")));
            millis.clear();   // only the searches count

            double recall1 = 0, recall3 = 0, recall5 = 0, precision3 = 0, reciprocal = 0;
            int answerable = 0;
            long tokens = 0;
            var answerableTop = new ArrayList<Double>();
            var unanswerableTop = new ArrayList<Double>();
            for (RetrievalCase c : cases) {
                var hits = index.search(c.question(), 5);
                var ids = hits.stream().map(PolicyIndex.Hit::id).toList();
                if (c.relevant().isEmpty()) {
                    unanswerableTop.add(hits.getFirst().score());
                    System.out.printf("  %s no answer expected, top %.2f %s%n", c.id(), hits.getFirst().score(), ids.getFirst());
                    continue;
                }
                answerable++;
                answerableTop.add(hits.getFirst().score());
                recall1 += RetrievalMetrics.recall(c.relevant(), ids, 1);
                recall3 += RetrievalMetrics.recall(c.relevant(), ids, K);
                recall5 += RetrievalMetrics.recall(c.relevant(), ids, 5);
                precision3 += RetrievalMetrics.precision(c.relevant(), ids, K);
                reciprocal += RetrievalMetrics.reciprocalRank(c.relevant(), ids);
                tokens += hits.stream().limit(K).mapToInt(h -> TokenEstimate.of(List.of(Message.user(h.text())), List.of())).sum();
                if (hits.getFirst().score() < 0.35) {
                    System.out.printf("  %s low top score %.2f: %s -> %s%n", c.id(), hits.getFirst().score(), c.question(),
                            ids.getFirst());
                }
                if (RetrievalMetrics.recall(c.relevant(), ids, K) < 1) {
                    System.out.printf("  %s missed at %d: %s -> %s%n", c.id(), K, c.question(), ids.subList(0, K));
                }
            }
            String summary = "%d answerable questions: recall@1 %.2f, recall@3 %.2f, recall@5 %.2f, precision@3 %.2f, MRR %.2f"
                    .formatted(answerable, recall1 / answerable, recall3 / answerable, recall5 / answerable,
                            precision3 / answerable, reciprocal / answerable);
            System.out.printf("%s, %d tokens per top 3%n", summary, tokens / answerable);
            System.out.printf("top score: answerable %.2f to %.2f, unanswerable %.2f to %.2f%n",
                    min(answerableTop), max(answerableTop), min(unanswerableTop), max(unanswerableTop));
            for (String span : List.of("retrieval.search", "embedding.call")) {
                var sorted = millis.getOrDefault(span, List.of()).stream().sorted().toList();
                System.out.printf("%-17s %d spans, p50 %d ms, p95 %d ms%n", span, sorted.size(),
                        sorted.get(sorted.size() / 2), sorted.get((int) Math.ceil(sorted.size() * 0.95) - 1));
            }
            long searchMillis = millis.get("retrieval.search").stream().mapToLong(Long::longValue).sum();
            new CostLedger(Path.of("docs/cost-ledger.csv")).append(new CostLedger.Row(LocalDate.now(), "eval:retrieval",
                    embeddings.model(), cases.size(), 0, 0, 0, searchMillis, "RetrievalEval, " + summary));
        }
    }

    static double min(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).min().orElse(0);
    }

    static double max(List<Double> values) {
        return values.stream().mapToDouble(Double::doubleValue).max().orElse(0);
    }
}
