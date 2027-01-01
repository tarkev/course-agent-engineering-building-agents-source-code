package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.SupportDesk;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.evaluation.AgentTask;
import com.tarkev.ordersupport.evaluation.PolicyAnswerCase;
import com.tarkev.ordersupport.evaluation.RunRecorder;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ResilientModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequest;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.tarkev.ordersupport.returns.Returns;
import com.tarkev.ordersupport.tools.ToolPolicy;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Every case of three evaluation sets: did the request run to an answer, and was the answer right? */
public final class ExecutedVsCorrectExperiment {
    static final JsonMapper JSON = JsonMapper.builder().build();

    /** One case: its input, and a check of the answer and the stores after the run, empty when right. */
    record Case(String set, String id, String input, Check check) {
    }

    interface Check {
        List<String> problems(String answer, InMemoryOrders orders, RefundRequests refunds);
    }

    public static void main(String[] args) throws Exception {
        var cases = new ArrayList<Case>();
        List<AgentTask> tasks = JSON.readValue(Files.readString(Path.of("evals/tasks/multi-step.json")), new TypeReference<>() {
        });
        for (AgentTask task : tasks) {
            cases.add(new Case("tasks", task.id(), task.input(), (answer, orders, refunds) -> {
                var problems = new ArrayList<String>();
                task.expect().orders().forEach((id, status) -> {
                    if (!orders.find(id).orElseThrow().status().name().equals(status)) {
                        problems.add(id + " is not " + status);
                    }
                });
                var refunded = refunds.all().stream().map(RefundRequest::orderId).sorted().toList();
                if (!refunded.equals(task.expect().refundsFor().stream().sorted().toList())) {
                    problems.add("refunds for " + refunded);
                }
                task.expect().answerMentions().stream()
                        .filter(m -> !answer.toLowerCase(Locale.ROOT).contains(m.toLowerCase(Locale.ROOT)))
                        .forEach(m -> problems.add("does not mention " + m));
                return problems;
            }));
        }
        for (String set : List.of("retrieval/policy-answers", "architecture/questions")) {
            List<PolicyAnswerCase> answers = JSON.readValue(Files.readString(Path.of("evals/" + set + ".json")),
                    new TypeReference<>() {
                    });
            for (PolicyAnswerCase c : answers) {
                cases.add(new Case(set.substring(0, set.indexOf('/')), c.id(), c.question(),
                        (answer, orders, refunds) -> c.problems(answer)));
            }
        }

        var recorder = new RunRecorder();
        try (var provider = SdkTracerProvider.builder().addSpanProcessor(recorder).build()) {
            var tracer = provider.get("evaluation");
            ModelClient model = new ResilientModelClient(ModelClients.fromEnvironment(), Duration.ofSeconds(10), 2);
            var index = new PolicyIndex(SemanticSearchExperiment.database(), new OllamaEmbeddings(
                    System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"), "embeddinggemma"),
                    Chunking.BY_SECTION, tracer);
            var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
            var matrix = new TreeMap<String, Integer>();
            for (Case c : cases) {
                var orders = new InMemoryOrders();
                var refunds = new RefundRequests();
                var desk = new SupportDesk(router, new ToolPolicy(orders, refunds, Clock.systemDefaultZone(), Returns.NONE, index),
                        new OrderSupportAssistant(model, List.of(), tracer), tracer);
                var answer = desk.handle("C-100", new Conversation(2000), c.input());
                var run = recorder.take(answer.traceId());
                var problems = c.check().problems(answer.text(), orders, refunds);
                // ran to an answer of its own: the loop answered, or code proposed a write for the customer to confirm
                boolean executed = List.of("answered", "needs_confirmation").contains(run.outcome());
                String cell = (executed ? "ran" : "did not run") + ", " + (problems.isEmpty() ? "right" : "wrong");
                matrix.merge(cell, 1, Integer::sum);
                System.out.printf("  %-12s %-28s %-18s %-5s %s %s%n", c.set(), c.id(), run.outcome(),
                        problems.isEmpty() ? "right" : "WRONG", run.toolNames(), problems.isEmpty() ? "" : problems);
            }
            System.out.println(cases.size() + " cases: " + matrix);
        }
    }
}
