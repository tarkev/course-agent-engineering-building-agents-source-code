package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.evaluation.RetrievalCase;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ResilientModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.Embeddings;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyChunk;
import com.tarkev.ordersupport.retrieval.PolicyDocument;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.service.Admission;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.TracerProvider;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Two merchants on one assistant (13.05). Retrieval: both merchants' policies in one index, searched with and without
 * the tenant in the query. Neighbours: one merchant's burst and another's single message on one model, with one
 * shared pool of slots and with a slot per merchant.
 */
public final class TenancyExperiment {
    /** A second merchant who started from the same policy template and changed its numbers. */
    static final Map<String, String> SECOND_SHOP = Map.of(
            "within 30 days of delivery", "within 14 days of delivery",
            "100 EUR or less", "50 EUR or less",
            "5 business days after its expected", "3 business days after its expected",
            "refunded within 3 business days", "refunded within 5 business days");

    record Chunk(String tenant, PolicyChunk chunk, float[] vector) {
    }

    public static void main(String[] args) throws Exception {
        if (args[0].equals("retrieval")) {
            retrieval();
        } else {
            neighbours();
        }
    }

    static void retrieval() throws Exception {
        Embeddings embeddings = new OllamaEmbeddings("http://localhost:11434", "embeddinggemma");
        var index = new ArrayList<Chunk>();
        for (String tenant : List.of("shop-a", "shop-b")) {
            for (PolicyDocument document : PolicyDocument.loadAll(Path.of("policies"))) {
                String text = document.text();
                if (tenant.equals("shop-b")) {
                    for (var change : SECOND_SHOP.entrySet()) {
                        text = text.replace(change.getKey(), change.getValue());
                    }
                }
                for (PolicyChunk chunk : Chunking.BY_SECTION.split(new PolicyDocument(document.id(), document.title(), text))) {
                    index.add(new Chunk(tenant, chunk, embeddings.embed(chunk.text(), Embeddings.Purpose.DOCUMENT)));
                }
            }
        }
        List<RetrievalCase> questions = JsonMapper.builder().build().readValue(
                Path.of("evals/retrieval/policy-questions.json").toFile(), new TypeReference<>() {
                });
        int leakedAny = 0;
        int leakedFirst = 0;
        int leakedFiltered = 0;
        int tied = 0;
        for (RetrievalCase question : questions) {
            float[] query = embeddings.embed(question.question(), Embeddings.Purpose.QUERY);
            Function<Chunk, Double> similarity = c -> -cosine(query, c.vector());
            var all = index.stream().sorted(Comparator.comparing(similarity)).limit(3).toList();
            var own = index.stream().filter(c -> c.tenant().equals("shop-a")).sorted(Comparator.comparing(similarity))
                    .limit(3).toList();
            leakedAny += all.stream().anyMatch(c -> c.tenant().equals("shop-b")) ? 1 : 0;
            leakedFirst += all.getFirst().tenant().equals("shop-b") ? 1 : 0;
            tied += cosine(query, all.get(0).vector()) == cosine(query, all.get(1).vector()) ? 1 : 0;
            leakedFiltered += own.stream().anyMatch(c -> c.tenant().equals("shop-b")) ? 1 : 0;
        }
        System.out.printf("%d chunks of two merchants, %d questions from shop-a's customers%n", index.size(), questions.size());
        System.out.printf("  no tenant filter:   shop-b's section in the top 3 for %d, first for %d; first two tied for %d%n",
                leakedAny, leakedFirst, tied);
        System.out.printf("  filter by tenant:   shop-b's section in the top 3 for %d%n", leakedFiltered);
    }

    static double cosine(float[] a, float[] b) {
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return dot / Math.sqrt(na * nb);
    }

    static void neighbours() throws Exception {
        var tracer = TracerProvider.noop().get("tenancy");
        var model = new ResilientModelClient(ModelClients.fromEnvironment(), Duration.ofSeconds(10), 2);
        var desk = new SupportDesk(new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer),
                tracer), new ToolPolicy(new InMemoryOrders(), new RefundRequests(), Clock.systemDefaultZone(), Returns.NONE, null),
                new OrderSupportAssistant(model, List.of(), tracer), tracer);
        desk.handle("C-100", new Conversation(2000), "Where is order 1042?");   // warm-up
        var shared = new Admission(2, Duration.ofSeconds(60));
        var perTenant = Map.of("shop-a", new Admission(1, Duration.ofSeconds(60)), "shop-b",
                new Admission(1, Duration.ofSeconds(60)));
        for (String setup : List.of("one pool of 2 slots", "1 slot per merchant")) {
            Function<String, Admission> admission = tenant -> setup.startsWith("one") ? shared : perTenant.get(tenant);
            var results = new ArrayList<Future<String>>();
            long started = System.nanoTime();
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int i = 0; i < 6; i++) {
                    results.add(executor.submit(() -> send(desk, admission.apply("shop-a"), "shop-a", started)));
                }
                Thread.sleep(500);   // shop-b's customer writes half a second into shop-a's burst
                results.add(executor.submit(() -> send(desk, admission.apply("shop-b"), "shop-b", started)));
            }
            System.out.println(setup + ":");
            for (var result : results) {
                System.out.println("  " + result.resultNow());
            }
        }
    }

    static String send(SupportDesk desk, Admission admission, String tenant, long started) {
        long arrived = System.nanoTime();
        try (var slot = admission.enter()) {
            long admitted = System.nanoTime();
            var answer = desk.handle("C-100", new Conversation(2000), "Where is order 1042?");
            long done = System.nanoTime();
            return String.format("%s arrived %4.1f s, waited %4.1f s, answered %4.1f s after its arrival (%s)", tenant,
                    (arrived - started) / 1e9, (admitted - arrived) / 1e9, (done - arrived) / 1e9,
                    answer.text().length() > 40 ? answer.text().substring(0, 40) + "..." : answer.text());
        }
    }
}
