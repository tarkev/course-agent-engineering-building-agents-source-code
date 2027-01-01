package com.tarkev.ordersupport.evaluation;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.ledger.CostLedger;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.context.Context;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SpanProcessor;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Every evaluation input through the whole support desk: what one customer request costs. */
public final class DeskRun {
    public static void main(String[] args) throws IOException {
        var cases = ToolSelectionEval.load(Path.of("evals/cases"));
        String modelName = System.getenv().getOrDefault("OLLAMA_MODEL", "gemma4:e2b");
        var toolCalls = new AtomicLong();
        SpanProcessor countToolCalls = new SpanProcessor() {
            public void onStart(Context parent, ReadWriteSpan span) {
            }

            public boolean isStartRequired() {
                return false;
            }

            public void onEnd(ReadableSpan span) {
                if (span.getName().equals("tool.call")) {
                    toolCalls.incrementAndGet();
                }
            }

            public boolean isEndRequired() {
                return true;
            }
        };
        try (var tracerProvider = SdkTracerProvider.builder()
                .setResource(Resource.getDefault().merge(Resource.create(Attributes.builder()
                        .put("service.name", "order-support-desk-run").build())))
                .addSpanProcessor(BatchSpanProcessor.builder(OtlpHttpSpanExporter.builder().build()).build())
                .addSpanProcessor(countToolCalls).build()) {
            var tracer = tracerProvider.get("desk-run");
            var ollama = new OllamaModelClient(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"),
                    modelName, 8192);
            var modelCalls = new AtomicLong();
            var promptTokens = new AtomicLong();
            var outputTokens = new AtomicLong();
            ModelClient counting = (ModelRequest request) -> {
                var reply = ollama.chat(request);
                modelCalls.incrementAndGet();
                promptTokens.addAndGet(reply.promptTokens());
                outputTokens.addAndGet(reply.outputTokens());
                return reply;
            };
            var router = new SupportRequestRouter(new ModelClassifier(counting, Prompt.load("classify-json", 1), tracer), tracer);
            var millis = new ArrayList<Long>();
            for (EvalCase evalCase : cases) {
                var orders = new InMemoryOrders();
                var policy = new ToolPolicy(orders, new RefundRequests(), Clock.systemDefaultZone());
                var desk = new SupportDesk(router, policy, new OrderSupportAssistant(counting, List.of(), tracer), tracer);
                long started = System.nanoTime();
                var answer = desk.handle(evalCase.customerId(), new Conversation(2000),
                        evalCase.input());
                millis.add((System.nanoTime() - started) / 1_000_000);
                System.out.printf("  %-26s %5d ms  %s%n", evalCase.id(), millis.getLast(),
                        answer.text().lines().findFirst().orElse(""));
            }
            int n = cases.size();
            long total = millis.stream().mapToLong(Long::longValue).sum();
            var sorted = millis.stream().sorted().toList();
            System.out.printf("%d requests: %.1f model calls, %.1f tool calls, %d tokens in and %d out per request; "
                            + "median %d ms, slowest %d ms%n", n, modelCalls.get() / (double) n, toolCalls.get() / (double) n,
                    promptTokens.get() / n, outputTokens.get() / n, sorted.get(n / 2), sorted.getLast());
            new CostLedger(Path.of("docs/cost-ledger.csv")).append(new CostLedger.Row(LocalDate.now(), "order_question",
                    modelName, (int) modelCalls.get(), (int) toolCalls.get(), promptTokens.get(), outputTokens.get(), total,
                    "DeskRun over " + n + " evaluation inputs, fresh orders per request"));
        }
    }
}
