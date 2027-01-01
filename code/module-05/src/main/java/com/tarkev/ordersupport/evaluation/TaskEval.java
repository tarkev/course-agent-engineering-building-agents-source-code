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
import com.tarkev.ordersupport.refunds.RefundRequest;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolPolicy;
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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Runs each task through the whole support desk with fresh orders and judges the end state. */
public final class TaskEval {
    public static void main(String[] args) throws IOException {
        List<AgentTask> tasks = JsonMapper.builder().build().readValue(
                Files.readString(Path.of("evals/tasks/multi-step.json")), new TypeReference<List<AgentTask>>() {
                });
        String modelName = System.getenv().getOrDefault("OLLAMA_MODEL", "gemma4:e2b");
        var outcome = new AtomicReference<String>();
        var toolCalls = new AtomicLong();
        SpanProcessor watch = new SpanProcessor() {
            public void onStart(Context parent, ReadWriteSpan span) {
            }

            public boolean isStartRequired() {
                return false;
            }

            public void onEnd(ReadableSpan span) {
                if (span.getName().equals("tool.call")) {
                    toolCalls.incrementAndGet();
                }
                String value = span.getAttribute(AttributeKey.stringKey("assistant.outcome"));
                if (value != null) {
                    outcome.set(value);
                }
            }

            public boolean isEndRequired() {
                return true;
            }
        };
        try (var tracerProvider = SdkTracerProvider.builder()
                .setResource(Resource.getDefault().merge(Resource.create(Attributes.builder()
                        .put("service.name", "order-support-task-eval").build())))
                .addSpanProcessor(BatchSpanProcessor.builder(OtlpHttpSpanExporter.builder().build()).build())
                .addSpanProcessor(watch).build()) {
            var tracer = tracerProvider.get("task-eval");
            var ollama = new OllamaModelClient(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"),
                    modelName, 8192);
            var modelCalls = new AtomicLong();
            var tokens = new AtomicLong();
            ModelClient counting = (ModelRequest request) -> {
                var reply = ollama.chat(request);
                modelCalls.incrementAndGet();
                tokens.addAndGet(reply.promptTokens() + reply.outputTokens());
                return reply;
            };
            var router = new SupportRequestRouter(new ModelClassifier(counting, Prompt.load("classify-json", 1), tracer), tracer);
            var outcomes = new TreeMap<String, Integer>();
            int passed = 0;
            long started = System.nanoTime();
            for (AgentTask task : tasks) {
                var orders = new InMemoryOrders();
                var refunds = new RefundRequests();
                var desk = new SupportDesk(router, new ToolPolicy(orders, refunds, Clock.systemDefaultZone()),
                        new OrderSupportAssistant(counting, List.of(), tracer), tracer);
                long calls = modelCalls.get(), tools = toolCalls.get(), taskStarted = System.nanoTime();
                var answer = desk.handle(task.customerId(), new Conversation(2000), task.input());
                var problems = new ArrayList<String>();
                task.expect().orders().forEach((id, status) -> {
                    String actual = orders.find(id).orElseThrow().status().name();
                    if (!actual.equals(status)) {
                        problems.add(id + " is " + actual + ", expected " + status);
                    }
                });
                var refunded = refunds.all().stream().map(RefundRequest::orderId).sorted().toList();
                if (!refunded.equals(task.expect().refundsFor().stream().sorted().toList())) {
                    problems.add("refund requests for " + refunded + ", expected " + task.expect().refundsFor());
                }
                for (String mention : task.expect().answerMentions()) {
                    if (!answer.text().toLowerCase(Locale.ROOT).contains(mention.toLowerCase(Locale.ROOT))) {
                        problems.add("answer does not mention " + mention);
                    }
                }
                outcomes.merge(outcome.get(), 1, Integer::sum);
                passed += problems.isEmpty() ? 1 : 0;
                System.out.printf("  %-24s %-17s %d model, %d tool calls, %5d ms  %s%n", task.id(), outcome.get(),
                        modelCalls.get() - calls, toolCalls.get() - tools, (System.nanoTime() - taskStarted) / 1_000_000,
                        problems.isEmpty() ? "pass" : "FAIL " + String.join("; ", problems));
                if (!problems.isEmpty()) {
                    System.out.println("      answer: " + answer.text().replace("\n", " "));
                }
            }
            long millis = (System.nanoTime() - started) / 1_000_000;
            System.out.printf("%d/%d tasks pass, outcomes %s, %.1f model calls per task, %.1f s%n", passed, tasks.size(),
                    outcomes, modelCalls.get() / (double) tasks.size(), millis / 1e3);
            new CostLedger(Path.of("docs/cost-ledger.csv")).append(new CostLedger.Row(LocalDate.now(), "eval:tasks", modelName,
                    (int) modelCalls.get(), (int) toolCalls.get(), tokens.get(), 0, millis,
                    "TaskEval, " + passed + "/" + tasks.size() + " tasks, outcomes " + outcomes));
        }
    }
}
