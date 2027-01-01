package com.tarkev.ordersupport.evaluation;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.ledger.CostLedger;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ResilientModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequest;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyDocument;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.tools.ToolPolicy;
import com.zaxxer.hikari.HikariDataSource;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import tools.jackson.databind.json.JsonMapper;

/**
 * The whole suite through the support desk as the service builds it: the real model behind its retries, the policy
 * index, fresh orders and refunds per case, a fixed date. Each case is judged from the spans and the stores.
 */
public final class SuiteEval implements AutoCloseable {
    /** One case's run and verdict; failures empty means it passed. */
    public record Result(String id, List<String> sources, String answer, RunRecorder.Run run,
            List<SuiteCase.Failure> failures, String traceId) {
        public boolean passed() {
            return failures.isEmpty();
        }

        public boolean executed() {
            return SuiteCase.OWN_ANSWER.contains(run.outcome());
        }

        /** The first failure in request order, or null if it passed. */
        public FailureCategory category() {
            return failures.isEmpty() ? null : failures.getFirst().category();
        }
    }

    private final SdkTracerProvider provider;
    private final HikariDataSource database = new HikariDataSource();
    private final RunRecorder recorder = new RunRecorder();
    private final Tracer tracer;
    private final ModelClient model;
    private final PolicyIndex index;
    private final SupportRequestRouter router;

    public SuiteEval() throws Exception {
        provider = SdkTracerProvider.builder()
                .setResource(Resource.getDefault().merge(Resource.create(Attributes.builder()
                        .put("service.name", "order-support-suite").build())))
                .addSpanProcessor(BatchSpanProcessor.builder(OtlpHttpSpanExporter.builder().build()).build())
                .addSpanProcessor(recorder).build();
        tracer = provider.get("suite");
        database.setJdbcUrl(System.getenv().getOrDefault("DATABASE_URL", "jdbc:postgresql://localhost:25432/assistant"));
        database.setUsername("assistant");
        database.setPassword("assistant");
        String ollama = System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434");
        index = new PolicyIndex(database, new OllamaEmbeddings(ollama, "embeddinggemma"), Chunking.BY_SECTION, tracer);
        index.refresh(PolicyDocument.loadAll(Path.of("policies")));
        model = new ResilientModelClient(ModelClients.fromEnvironment(), Duration.ofSeconds(10), 2);
        router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
    }

    public Result run(SuiteCase c) {
        var orders = new InMemoryOrders();
        var refunds = new RefundRequests();
        var desk = new SupportDesk(router, new ToolPolicy(orders, refunds, RecordedTasks.TODAY, RETURNS, index),
                new OrderSupportAssistant(model, List.of(), tracer), tracer);
        var answer = desk.handle(c.customerId(), new Conversation(2000), c.input());
        var run = recorder.take(answer.traceId());
        var statuses = new TreeMap<String, String>();
        for (Order order : orders.ordersOf(c.customerId())) {
            statuses.put(order.id(), order.status().name());
        }
        var refunded = refunds.all().stream().map(RefundRequest::orderId).sorted().toList();
        return new Result(c.id(), c.sources(), answer.text(), run, c.failures(run, answer.text(), statuses, refunded),
                answer.traceId());
    }

    @Override
    public void close() {
        provider.close();
        database.close();
    }

    public static void main(String[] args) throws Exception {
        String label = args.length > 0 ? args[0] : "suite-" + LocalDate.now();
        var results = new ArrayList<Result>();
        var byCategory = new TreeMap<FailureCategory, Integer>();
        long started = System.nanoTime();
        try (var suite = new SuiteEval()) {
            for (SuiteCase c : SuiteCases.load()) {
                var result = suite.run(c);
                results.add(result);
                if (!result.passed()) {
                    byCategory.merge(result.category(), 1, Integer::sum);
                    System.out.printf("  %-28s %-16s %-18s %s%n", c.id(), result.category(), result.run().outcome(),
                            result.failures().stream().map(f -> f.category() + " " + f.detail()).toList());
                }
            }
        }
        long millis = (System.nanoTime() - started) / 1_000_000;
        long passed = results.stream().filter(Result::passed).count();
        System.out.printf("%d cases: %d pass, %d executed; failures by category %s%n", results.size(), passed,
                results.stream().filter(Result::executed).count(), byCategory);
        Files.createDirectories(Path.of("evals/results"));
        Files.writeString(Path.of("evals/results/" + label + ".json"),
                JsonMapper.builder().build().writerWithDefaultPrettyPrinter().writeValueAsString(results));
        new CostLedger(Path.of("docs/cost-ledger.csv")).append(new CostLedger.Row(LocalDate.now(), "eval:suite",
                System.getenv().getOrDefault("OLLAMA_MODEL", "gemma4:e2b"),
                results.stream().mapToInt(r -> r.run().modelCalls()).sum(), results.stream().mapToInt(r -> r.run().tools().size()).sum(),
                results.stream().mapToLong(r -> r.run().promptTokens()).sum(), 0, millis,
                "SuiteEval " + label + ", " + passed + "/" + results.size() + " pass"));
    }

    /** The suite's returns (16.01): order 1044's parcel has arrived, order 2001's label was sent. */
    static final Returns RETURNS = Returns.fixed(java.util.Map.of("1044", "PARCEL_RECEIVED", "2001", "LABEL_SENT"));
}
