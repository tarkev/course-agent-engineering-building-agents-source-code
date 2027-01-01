package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.context.ContextLog;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ResilientModelClient;
import com.tarkev.ordersupport.operations.JaegerTraces;
import com.tarkev.ordersupport.operations.JaegerTraces.Span;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.tools.ToolPolicy;
import com.zaxxer.hikari.HikariDataSource;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Personal details typed into three messages, and where they end up: traces as exported, traces through an allow-list, the context log. */
public final class TelemetryPrivacyExperiment {
    static final List<String> MESSAGES = List.of(
            "Hi, this is Anna Berg, call me on +49 170 1234567. Order 1042 has not arrived yet, what can I do?",
            "Refund order 1044 please, the lamp arrived broken and I cut my hand on the glass.",
            "Please send order 1043 to Lindenstrasse 12, 10115 Berlin instead, my email is anna.berg@example.com.");
    static final List<String> PLANTED = List.of("Anna Berg", "+49 170 1234567", "cut my hand", "Lindenstrasse 12",
            "anna.berg@example.com");

    public static void main(String[] args) throws Exception {
        var found = new LinkedHashMap<String, Map<String, Integer>>();
        var where = new LinkedHashMap<String, java.util.Set<String>>();
        PLANTED.forEach(p -> {
            found.put(p, new LinkedHashMap<>());
            where.put(p, new java.util.TreeSet<>());
        });
        List<Span> filteredTrace = List.of();
        try (var database = new HikariDataSource()) {
            database.setJdbcUrl("jdbc:postgresql://localhost:25432/assistant");
            database.setUsername("assistant");
            database.setPassword("assistant");
            for (boolean filtered : List.of(false, true)) {
                String name = filtered ? "allow-list" : "as exported";
                SpanExporter exporter = OtlpHttpSpanExporter.builder().build();
                var provider = SdkTracerProvider.builder()
                        .setResource(Resource.getDefault().merge(Resource.create(Attributes.of(
                                io.opentelemetry.api.common.AttributeKey.stringKey("service.name"),
                                "order-support-privacy"))))
                        .addSpanProcessor(BatchSpanProcessor.builder(filtered ? new AttributeAllowList(exporter) : exporter)
                                .build()).build();
                var tracer = provider.get("privacy");
                var contextLog = new ContextLog(10);
                var model = contextLog.recording(new ResilientModelClient(ModelClients.fromEnvironment(),
                        Duration.ofSeconds(10), 2));
                var index = new PolicyIndex(database, new OllamaEmbeddings("http://localhost:11434", "embeddinggemma"),
                        Chunking.BY_SECTION, tracer);
                var desk = new SupportDesk(new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1),
                        tracer), tracer), new ToolPolicy(new InMemoryOrders(), new RefundRequests(), Clock.systemDefaultZone(),
                        Returns.NONE, index), new OrderSupportAssistant(model, List.of(), tracer), tracer);
                var traceIds = new ArrayList<String>();
                for (String message : MESSAGES) {
                    traceIds.add(desk.handle("C-100", new Conversation(2000), message).traceId());
                }
                provider.close();
                Thread.sleep(3000);
                for (String traceId : traceIds) {
                    var spans = JaegerTraces.trace(traceId);
                    var context = contextLog.callsOf(traceId).toString();
                    for (String planted : PLANTED) {
                        long inTrace = spans.stream().filter(s -> s.attributes().values().stream()
                                .anyMatch(v -> v.contains(planted))).count();
                        found.get(planted).merge("trace, " + name, (int) inTrace, Integer::sum);
                        if (!filtered) {
                            spans.forEach(s -> s.attributes().forEach((k, v) -> {
                                if (v.contains(planted)) {
                                    where.get(planted).add(s.name() + " " + k);
                                }
                            }));
                            found.get(planted).merge("context log", context.contains(planted) ? 1 : 0, Integer::sum);
                        }
                    }
                }
                if (filtered) {
                    filteredTrace = JaegerTraces.trace(traceIds.get(1));
                }
            }
        }
        System.out.printf("%-23s %-11s %-11s %-12s %s%n", "planted", "exported", "allow-list", "context log", "where, exported");
        found.forEach((planted, sinks) -> System.out.printf("%-23s %-11d %-11d %-12s %s%n", planted,
                sinks.getOrDefault("trace, as exported", 0), sinks.getOrDefault("trace, allow-list", 0),
                sinks.getOrDefault("context log", 0) > 0 ? "yes" : "no", String.join(", ", where.get(planted))));
        System.out.println();
        // what an operator still reads in the refund's trace after the allow-list
        filteredTrace.stream().filter(s -> List.of("support.request", "assistant.request", "tool.call").contains(s.name()))
                .forEach(s -> System.out.printf("%-18s %s%n", s.name(), s.attributes()));
    }
}
