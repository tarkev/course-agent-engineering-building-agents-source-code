package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.OrderSupportAssistant;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.conversation.Conversation;
import com.tarkev.ordersupport.evaluation.AgentTask;
import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.model.ToolCall;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequest;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolContext;
import com.tarkev.ordersupport.tools.ToolPolicy;
import com.tarkev.ordersupport.tools.ToolRunner;
import io.opentelemetry.api.trace.TracerProvider;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The same tasks with the loop's state kept as message history, and as an explicit state code writes. */
public final class StateExperiment {
    private static final AtomicLong CALLS = new AtomicLong();
    private static final AtomicLong PROMPT_TOKENS = new AtomicLong();
    private static final OllamaModelClient OLLAMA = new OllamaModelClient("http://localhost:11434", "gemma4:e2b", 8192);
    private static final ModelClient MODEL = request -> {
        var reply = OLLAMA.chat(request);
        CALLS.incrementAndGet();
        PROMPT_TOKENS.addAndGet(reply.promptTokens());
        return reply;
    };
    private static final ToolRunner RUNNER = new ToolRunner(TracerProvider.noop().get("experiment"));
    private static final String STATE_INSTRUCTIONS = Prompt.load("assistant", 4).text() + """

            You are not shown the conversation. Instead you get the customer's request, the facts the tools have
            returned so far, and the actions already taken. Decide the next tool call, or answer if you can.
            """;

    public static void main(String[] args) throws Exception {
        List<AgentTask> tasks = JsonMapper.builder().build().readValue(
                Files.readString(Path.of("evals/tasks/multi-step.json")), new TypeReference<List<AgentTask>>() {
                });
        var tracer = TracerProvider.noop().get("experiment");
        var router = new SupportRequestRouter(new ModelClassifier(OLLAMA, Prompt.load("classify-json", 1), tracer), tracer);
        for (String mode : List.of("history", "state")) {
            int passed = 0;
            CALLS.set(0);
            PROMPT_TOKENS.set(0);
            for (AgentTask task : tasks) {
                var orders = new InMemoryOrders();
                var refunds = new RefundRequests();
                var tools = new ToolPolicy(orders, refunds, Clock.systemDefaultZone()).toolsFor(router.route(task.input()));
                String answer = mode.equals("history")
                        ? new OrderSupportAssistant(MODEL, tools, tracer).answer("C-100", new Conversation(2000), task.input()).text()
                        : stateLoop(task.input(), tools);
                boolean ok = task.expect().orders().entrySet().stream()
                        .allMatch(e -> orders.find(e.getKey()).orElseThrow().status().name().equals(e.getValue()))
                        && refunds.all().stream().map(RefundRequest::orderId).sorted().toList()
                                .equals(task.expect().refundsFor().stream().sorted().toList())
                        && task.expect().answerMentions().stream()
                                .allMatch(m -> answer.toLowerCase(Locale.ROOT).contains(m.toLowerCase(Locale.ROOT)));
                passed += ok ? 1 : 0;
                System.out.printf("  %-6s %-4s %-28s %s%n", mode, ok ? "ok" : "FAIL", task.id(),
                        answer.lines().findFirst().orElse(""));
            }
            System.out.printf("%s: %d/%d tasks, %d model calls, %d prompt tokens per call%n%n", mode, passed, tasks.size(),
                    CALLS.get(), PROMPT_TOKENS.get() / Math.max(1, CALLS.get()));
        }
    }

    /** The loop with an explicit state: code records facts and actions, the model sees only those. */
    static String stateLoop(String request, List<Tool> tools) {
        var facts = new ArrayList<String>();
        var actions = new ArrayList<String>();
        var context = new ToolContext("C-100", UUID.randomUUID().toString());
        for (int step = 1; step <= 4; step++) {
            String state = "Customer's request: " + request
                    + "\nFacts from tools:\n" + (facts.isEmpty() ? "(none yet)" : String.join("\n", facts))
                    + "\nActions taken:\n" + (actions.isEmpty() ? "(none yet)" : String.join("\n", actions));
            var reply = MODEL.chat(ModelRequest.of(List.of(Message.system(STATE_INSTRUCTIONS), Message.user(state)),
                    tools.stream().map(Tool::spec).toList(), GenerationOptions.ANSWER));
            if (reply.message().toolCalls().isEmpty()) {
                return reply.message().content().strip();
            }
            for (ToolCall call : reply.message().toolCalls()) {
                var result = RUNNER.run(call, tools, context);
                boolean write = tools.stream().anyMatch(t -> t.spec().name().equals(call.name()) && t.sideEffects());
                (write ? actions : facts).add(call.name() + call.arguments() + " -> " + result.content());
            }
        }
        return "(stopped after four steps)";
    }
}
