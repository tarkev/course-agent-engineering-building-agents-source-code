package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.agent.ExecutionBudget;
import com.tarkev.ordersupport.classification.SupportCategory;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.evaluation.PolicyAnswerCase;
import com.tarkev.ordersupport.experiments.ArchitectureExperiment.Plan;
import com.tarkev.ordersupport.experiments.ArchitectureExperiment.Subtask;
import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.ReadableSpan;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.SpanProcessor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import tools.jackson.core.type.TypeReference;

/** What it costs to coordinate agents: time, what crosses a handoff, shared state, and one trace. */
public final class CoordinationExperiment {
    static final ModelClient MODEL = ArchitectureExperiment.MODEL;

    /** The orchestrator of 10.01, with the choices this lesson measures. */
    record Orchestrator(ToolPolicy tools, Tracer tracer, boolean parallel, boolean facts, boolean propagate) {
        String answer(String customer, String question) throws Exception {
            var plan = MODEL.chat(new ModelRequest(List.of(Message.system(PLANNER), Message.user(question)), List.of(),
                    GenerationOptions.ANSWER, ArchitectureExperiment.PLAN));
            var subtasks = ArchitectureExperiment.JSON.readValue(plan.message().content(), Plan.class).subtasks();
            var span = tracer.spanBuilder("orchestrator.request").startSpan();
            try (var ignored = span.makeCurrent(); var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                var results = new ArrayList<Future<String>>();
                for (Subtask subtask : subtasks) {
                    var work = (java.util.concurrent.Callable<String>) () -> work(customer, subtask);
                    // a new thread does not inherit the current span unless the context is handed over
                    var task = propagate ? Context.current().wrap(work) : work;
                    results.add(parallel ? pool.submit(task) : java.util.concurrent.CompletableFuture.completedFuture(task.call()));
                }
                var handed = new ArrayList<String>();
                for (int i = 0; i < subtasks.size(); i++) {
                    handed.add("- " + subtasks.get(i).worker() + " (" + subtasks.get(i).question() + "): " + results.get(i).get());
                }
                return MODEL.chat(ModelRequest.of(List.of(Message.system(SYNTHESIS), Message.user(
                        "Customer: " + question + "\n\nSpecialists:\n" + String.join("\n", handed))),
                        List.of(), GenerationOptions.ANSWER)).message().content();
            } finally {
                span.end();
            }
        }

        /** One worker: the agent loop with its tools. It hands over its answer, or the tool results it was given. */
        String work(String customer, Subtask subtask) {
            var span = tracer.spanBuilder("agent.worker").setAttribute("worker", subtask.worker()).startSpan();
            try (var ignored = span.makeCurrent()) {
                var seen = new CopyOnWriteArrayList<String>();
                ModelClient recording = request -> {
                    request.messages().stream().filter(m -> m.role().equals("tool")).map(Message::content)
                            .filter(content -> !seen.contains(content)).forEach(seen::add);
                    return MODEL.chat(request);
                };
                List<Tool> offered = subtask.worker().equals("orders")
                        ? tools.toolsFor(SupportCategory.REFUND).stream().filter(t -> !t.spec().name().equals("search_policy")).toList()
                        : tools.toolsFor(SupportCategory.OTHER);
                String answer = new OrderSupportAssistant(recording, List.of(), tracer)
                        .answer(customer, new Conversation(2000), subtask.question(), offered, ExecutionBudget.DEFAULT).text();
                return facts && !seen.isEmpty() ? "tool results " + String.join(" ", seen) : answer;
            } finally {
                span.end();
            }
        }
    }

    static final String PLANNER = "Split the customer's message into questions for specialists. orders: the state of "
            + "one of the customer's orders, cancelling it, a refund for it. policies: the shop's rules on refunds, "
            + "returns, shipping, delivery problems and cancellations. One subtask per question, at most three. Keep "
            + "order numbers in the questions.";
    static final String SYNTHESIS = "Write one reply to the customer from the specialists' material below and nothing "
            + "else. Plain text, one to three short sentences.";

    public static void main(String[] args) throws Exception {
        var traceIds = new ConcurrentHashMap<String, Set<String>>();
        SpanProcessor traces = new SpanProcessor() {
            public void onStart(Context parent, ReadWriteSpan span) {
            }

            public boolean isStartRequired() {
                return false;
            }

            public void onEnd(ReadableSpan span) {
                traceIds.computeIfAbsent(span.getName(), name -> ConcurrentHashMap.newKeySet())
                        .add(span.getSpanContext().getTraceId());
            }

            public boolean isEndRequired() {
                return true;
            }
        };
        try (var provider = SdkTracerProvider.builder().addSpanProcessor(traces).build()) {
            var tracer = provider.get("coordination");
            var index = new PolicyIndex(SemanticSearchExperiment.database(), new OllamaEmbeddings(
                    System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"), "embeddinggemma"),
                    Chunking.BY_SECTION, tracer);
            List<PolicyAnswerCase> cases = ArchitectureExperiment.JSON.readValue(
                    Files.readString(Path.of("evals/architecture/questions.json")), new TypeReference<>() {
                    });

            System.out.println("1. Workers one after another, or at once (m06, three times each)");
            var m06 = cases.stream().filter(c -> c.id().equals("m06")).findFirst().orElseThrow();
            for (boolean parallel : List.of(false, true)) {
                var times = new ArrayList<Long>();
                for (int i = 0; i < 3; i++) {
                    var tools = new ToolPolicy(new InMemoryOrders(), new RefundRequests(), Clock.systemDefaultZone(), Returns.NONE, index);
                    long started = System.nanoTime();
                    new Orchestrator(tools, tracer, parallel, false, true).answer("C-100", m06.question());
                    times.add((System.nanoTime() - started) / 1_000_000);
                }
                System.out.printf("   %-10s %s ms%n", parallel ? "at once" : "in turn", times);
            }

            System.out.println("2. What crosses the handoff: the worker's answer, or the tool results it saw");
            for (boolean facts : List.of(false, true)) {
                int passed = 0;
                for (PolicyAnswerCase c : cases) {
                    var tools = new ToolPolicy(new InMemoryOrders(), new RefundRequests(), Clock.systemDefaultZone(), Returns.NONE, index);
                    String answer = new Orchestrator(tools, tracer, false, facts, true).answer("C-100", c.question());
                    var problems = c.problems(answer);
                    passed += problems.isEmpty() ? 1 : 0;
                    if (!problems.isEmpty()) {
                        System.out.printf("   %s %s -> %s%n", c.id(), problems, answer.replace("\n", " "));
                    }
                }
                System.out.printf("   %-14s %d/%d pass%n", facts ? "tool results:" : "answers:", passed, cases.size());
            }

            System.out.println("3. Two workers, one refund, at the same moment");
            var refunds = new RefundRequests();
            var shared = new ToolPolicy(new InMemoryOrders(), refunds, Clock.systemDefaultZone(), Returns.NONE, index);
            var both = new Orchestrator(shared, tracer, true, false, true);
            try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                var a = pool.submit(() -> both.work("C-100", new Subtask("orders", "Refund order 1044, the lamp arrived broken.")));
                var b = pool.submit(() -> both.work("C-100", new Subtask("orders", "Refund order 1044, the lamp arrived broken.")));
                System.out.println("   worker a: " + a.get() + "\n   worker b: " + b.get());
            }
            System.out.println("   refund requests for 1044: " + refunds.all().size());

            System.out.println("4. One trace per question? (m06, workers at once)");
            for (boolean propagate : List.of(false, true)) {
                traceIds.clear();
                var tools = new ToolPolicy(new InMemoryOrders(), new RefundRequests(), Clock.systemDefaultZone(), Returns.NONE, index);
                new Orchestrator(tools, tracer, true, false, propagate).answer("C-100", m06.question());
                var all = new java.util.HashSet<String>();
                traceIds.values().forEach(all::addAll);
                System.out.printf("   context %-13s %d trace(s): orchestrator %s, workers %s%n",
                        propagate ? "handed over:" : "not handed:", all.size(), traceIds.get("orchestrator.request"),
                        traceIds.get("agent.worker"));
            }
        }
    }
}
