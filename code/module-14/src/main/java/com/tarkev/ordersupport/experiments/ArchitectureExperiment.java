package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.agent.ExecutionBudget;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportCategory;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.evaluation.PolicyAnswerCase;
import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.ResilientModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.TracerProvider;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The same questions through the single agent and through an orchestrator with two worker agents. */
public final class ArchitectureExperiment {
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final AtomicLong CALLS = new AtomicLong();
    static final AtomicLong TOKENS = new AtomicLong();
    /** As the service builds it (6.02): failures become ModelUnavailable, which the assistant degrades on. */
    static final ModelClient BASE = new ResilientModelClient(ModelClients.fromEnvironment(), Duration.ofSeconds(10), 2);
    /** Every model call of either architecture, counted. */
    static final ModelClient MODEL = (ModelRequest request) -> {
        var reply = BASE.chat(request);
        CALLS.incrementAndGet();
        TOKENS.addAndGet(reply.promptTokens() + reply.outputTokens());
        return reply;
    };
    static final Tracer TRACER = TracerProvider.noop().get("architecture");
    static final List<String> PLANS = new ArrayList<>();
    static final List<String> WORKERS = new ArrayList<>();

    interface Architecture {
        String answer(String customerId, String question);
    }

    /** Today's assistant: route, then one agent with the route's tools. */
    static Architecture singleAgent(ToolPolicy tools) {
        var router = new SupportRequestRouter(new ModelClassifier(MODEL, Prompt.load("classify-json", 1), TRACER), TRACER);
        var desk = new SupportDesk(router, tools, new OrderSupportAssistant(MODEL, List.of(), TRACER), TRACER);
        return (customer, question) -> desk.handle(customer, new Conversation(2000), question).text();
    }

    static final Map<String, Object> PLAN = Map.of("type", "object", "properties", Map.of("subtasks", Map.of(
            "type", "array", "items", Map.of("type", "object", "properties", Map.of(
                    "worker", Map.of("type", "string", "enum", List.of("orders", "policies")),
                    "question", Map.of("type", "string")), "required", List.of("worker", "question")))),
            "required", List.of("subtasks"));

    record Subtask(String worker, String question) {
    }

    record Plan(List<Subtask> subtasks) {
    }

    /**
     * An orchestrator: one model call splits the message into questions for two workers, each worker is the
     * project's agent loop with its own tools, and a last model call writes one reply from the workers' answers.
     */
    static Architecture orchestrator(ToolPolicy tools) {
        var agent = new OrderSupportAssistant(MODEL, List.of(), TRACER);
        List<Tool> orderTools = tools.toolsFor(SupportCategory.REFUND).stream()
                .filter(tool -> !tool.spec().name().equals("search_policy")).toList();
        List<Tool> policyTools = tools.toolsFor(SupportCategory.OTHER);
        return (customer, question) -> {
            var plan = MODEL.chat(new ModelRequest(List.of(
                    Message.system("Split the customer's message into questions for specialists. orders: the state of "
                            + "one of the customer's orders, cancelling it, a refund for it. policies: the shop's "
                            + "rules on refunds, returns, shipping, delivery problems and cancellations. One subtask "
                            + "per question, at most three. Keep order numbers in the questions."),
                    Message.user(question)), List.of(), GenerationOptions.ANSWER, PLAN));
            var subtasks = JSON.readValue(plan.message().content(), Plan.class).subtasks();
            var answers = new ArrayList<String>();
            PLANS.add(subtasks.toString());
            for (Subtask subtask : subtasks) {
                var offered = subtask.worker().equals("orders") ? orderTools : policyTools;
                String answer = agent.answer(customer, new Conversation(2000), subtask.question(), offered,
                        ExecutionBudget.DEFAULT).text();
                answers.add("- " + subtask.worker() + " (" + subtask.question() + "): " + answer);
                WORKERS.add(subtask.worker() + ": " + answer);
            }
            return MODEL.chat(ModelRequest.of(List.of(
                    Message.system("Write one reply to the customer from the specialists' answers below and nothing "
                            + "else. Plain text, one to three short sentences."),
                    Message.user("Customer: " + question + "\n\nSpecialists:\n" + String.join("\n", answers))),
                    List.of(), GenerationOptions.ANSWER)).message().content();
        };
    }

    public static void main(String[] args) throws Exception {
        List<PolicyAnswerCase> cases = JSON.readValue(Files.readString(Path.of("evals/architecture/questions.json")),
                new TypeReference<>() {
                });
        var index = new PolicyIndex(SemanticSearchExperiment.database(), new OllamaEmbeddings(
                System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"), "embeddinggemma"),
                Chunking.BY_SECTION, TRACER);
        for (String name : List.of("single agent", "orchestrator and workers")) {
            int passed = 0;
            long calls = CALLS.get(), tokens = TOKENS.get(), started = System.nanoTime(), slowest = 0;
            System.out.println(name);
            for (PolicyAnswerCase c : cases) {
                // fresh stores per question: a write in one case must not change the next
                var tools = new ToolPolicy(new InMemoryOrders(), new RefundRequests(), Clock.systemDefaultZone(),
                        Returns.NONE, index);
                var architecture = name.equals("single agent") ? singleAgent(tools) : orchestrator(tools);
                long caseStarted = System.nanoTime(), caseCalls = CALLS.get();
                PLANS.clear();
                WORKERS.clear();
                String answer;
                try {
                    answer = architecture.answer("C-100", c.question());
                } catch (RuntimeException e) {
                    answer = "(failed: " + e.getMessage() + ")";
                }
                long millis = (System.nanoTime() - caseStarted) / 1_000_000;
                slowest = Math.max(slowest, millis);
                var problems = c.problems(answer);
                passed += problems.isEmpty() ? 1 : 0;
                System.out.printf("  %s %-4s %2d calls %6d ms %s%n      -> %s%n", c.id(), problems.isEmpty() ? "pass" : "FAIL",
                        CALLS.get() - caseCalls, millis, problems, answer.replace("\n", " "));
                PLANS.forEach(plan -> System.out.println("      plan " + plan));
                WORKERS.forEach(worker -> System.out.println("      " + worker.replace("\n", " ")));
            }
            System.out.printf("  %d/%d pass, %.1f model calls and %d tokens per question, %.1f s per question, "
                    + "slowest %.1f s%n", passed, cases.size(), (CALLS.get() - calls) / (double) cases.size(),
                    (TOKENS.get() - tokens) / cases.size(), (System.nanoTime() - started) / 1e9 / cases.size(),
                    slowest / 1e3);
        }
    }
}
