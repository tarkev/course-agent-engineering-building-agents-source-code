package com.tarkev.ordersupport.evaluation;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.model.CassetteModelClient;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ResilientModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequest;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The task set through the support desk, on a fixed date, without the policy index: once against the real model to
 * record a cassette and what each run did, then in tests against the cassette.
 */
public final class RecordedTasks {
    public static final Path TASKS = Path.of("evals/tasks/multi-step.json");
    public static final Path CASSETTE = Path.of("src/test/resources/cassettes/multi-step.json");
    public static final Path RUNS = Path.of("src/test/resources/cassettes/multi-step-runs.json");
    static final Clock TODAY = Clock.fixed(Instant.parse("2026-10-27T10:00:00Z"), ZoneOffset.UTC);
    static final JsonMapper JSON = JsonMapper.builder().build();

    /** What one task's run did and left behind. */
    public record Snapshot(String id, String category, String outcome, List<RunRecorder.ToolStep> tools,
            String answer, Map<String, String> orders, List<String> refundsFor) {
    }

    public static List<AgentTask> tasks() throws Exception {
        return JSON.readValue(Files.readString(TASKS), new TypeReference<>() {
        });
    }

    public static List<Snapshot> recorded() throws Exception {
        return JSON.readValue(Files.readString(RUNS), new TypeReference<>() {
        });
    }

    /** Runs every task with fresh stores and returns what each run did. */
    public static List<Snapshot> run(ModelClient model, List<AgentTask> tasks) {
        var recorder = new RunRecorder();
        var snapshots = new ArrayList<Snapshot>();
        try (var provider = SdkTracerProvider.builder().addSpanProcessor(recorder).build()) {
            var tracer = provider.get("recorded-tasks");
            var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
            for (AgentTask task : tasks) {
                var orders = new InMemoryOrders();
                var refunds = new RefundRequests();
                var desk = new SupportDesk(router, new ToolPolicy(orders, refunds, TODAY),
                        new OrderSupportAssistant(model, List.of(), tracer), tracer);
                var answer = desk.handle(task.customerId(), new Conversation(2000), task.input());
                var run = recorder.take(answer.traceId());
                var statuses = new TreeMap<String, String>();
                for (Order order : orders.ordersOf(task.customerId())) {
                    statuses.put(order.id(), order.status().name());
                }
                snapshots.add(new Snapshot(task.id(), run.category(), run.outcome(), run.tools(), answer.text(), statuses,
                        refunds.all().stream().map(RefundRequest::orderId).sorted().toList()));
            }
        }
        return snapshots;
    }

    /** Records the cassette and the runs against the real model. */
    public static void main(String[] args) throws Exception {
        var cassette = CassetteModelClient.recording(
                new ResilientModelClient(ModelClients.fromEnvironment(), Duration.ofSeconds(10), 2));
        var snapshots = run(cassette, tasks());
        cassette.save(CASSETTE);
        Files.writeString(RUNS, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(snapshots));
        snapshots.forEach(s -> System.out.printf("  %-28s %-18s %s%n", s.id(), s.outcome(),
                s.tools().stream().map(RunRecorder.ToolStep::name).toList()));
    }
}
