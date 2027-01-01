package com.tarkev.ordersupport.evaluation;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.ledger.CostLedger;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyDocument;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.tools.ToolPolicy;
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
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Policy questions through the whole desk: the answers judged, the sections the tool returned shown next to them. */
public final class PolicyAnswerEval {
    public static void main(String[] args) throws Exception {
        List<PolicyAnswerCase> cases = JsonMapper.builder().build().readValue(
                Files.readString(Path.of("evals/retrieval/policy-answers.json")), new TypeReference<>() {
                });
        var outcome = new AtomicReference<String>();
        var sections = new AtomicReference<String>("");
        SpanProcessor watch = new SpanProcessor() {   // the outcome and the sections, as the spans record them
            public void onStart(Context parent, ReadWriteSpan span) {
            }

            public boolean isStartRequired() {
                return false;
            }

            public void onEnd(ReadableSpan span) {
                var value = span.getAttribute(AttributeKey.stringKey("assistant.outcome"));
                var found = span.getAttribute(AttributeKey.stringKey("policy.sections"));
                outcome.set(value != null ? value : outcome.get());
                sections.set(found != null ? sections.get() + found : sections.get());
            }

            public boolean isEndRequired() {
                return true;
            }
        };
        try (var tracerProvider = SdkTracerProvider.builder()
                .setResource(Resource.getDefault().merge(Resource.create(Attributes.builder()
                        .put("service.name", "order-support-policy-eval").build())))
                .addSpanProcessor(BatchSpanProcessor.builder(OtlpHttpSpanExporter.builder().build()).build())
                .addSpanProcessor(watch).build();
                var database = new HikariDataSource()) {
            database.setJdbcUrl(System.getenv().getOrDefault("DATABASE_URL", "jdbc:postgresql://localhost:25432/assistant"));
            database.setUsername("assistant");
            database.setPassword("assistant");
            var tracer = tracerProvider.get("policy-eval");
            var index = new PolicyIndex(database, new OllamaEmbeddings(System.getenv().getOrDefault("OLLAMA_BASE_URL",
                    "http://localhost:11434"), "embeddinggemma"), Chunking.BY_SECTION, tracer);
            index.refresh(PolicyDocument.loadAll(Path.of("policies")));
            ModelClient model = ModelClients.fromEnvironment();
            var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
            var desk = new SupportDesk(router, new ToolPolicy(new InMemoryOrders(), new RefundRequests(),
                    Clock.systemDefaultZone(), Returns.NONE, index), new OrderSupportAssistant(model, List.of(), tracer), tracer);
            int passed = 0;
            long started = System.nanoTime();
            for (PolicyAnswerCase c : cases) {
                sections.set("");
                var answer = desk.handle("C-100", new Conversation(2000), c.question());
                var problems = c.problems(answer.text());
                passed += problems.isEmpty() ? 1 : 0;
                System.out.printf("%s %-4s %s  %s%n    -> %s%n    sections %s, trace %s%n", c.id(),
                        problems.isEmpty() ? "pass" : "FAIL", outcome.get(), problems, answer.text(),
                        sections.get().isEmpty() ? "none" : sections.get(), answer.traceId());
            }
            long millis = (System.nanoTime() - started) / 1_000_000;
            System.out.printf("%d/%d policy answers pass, %.1f s%n", passed, cases.size(), millis / 1e3);
            new CostLedger(Path.of("docs/cost-ledger.csv")).append(new CostLedger.Row(LocalDate.now(), "eval:policy-answers",
                    System.getenv().getOrDefault("OLLAMA_MODEL", "gemma4:e2b"), 0, 0, 0, 0, millis,
                    "PolicyAnswerEval, " + passed + "/" + cases.size() + " pass, prompt assistant-v6"));
        }
    }
}
