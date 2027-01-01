package com.tarkev.ordersupport.evaluation;

import com.tarkev.ordersupport.Tracing;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.SupportRequestRouter;
import com.tarkev.ordersupport.ledger.CostLedger;
import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.prompts.Prompt;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.tools.OrderToolSpecs;
import com.tarkev.ordersupport.tools.Tool;
import com.tarkev.ordersupport.tools.ToolPolicy;
import com.tarkev.ordersupport.tools.ToolSpec;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class ToolSelectionEval {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    static List<EvalCase> load(Path directory) throws IOException {
        var cases = new ArrayList<EvalCase>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                JsonNode node = JSON.readTree(Files.readString(file));
                for (JsonNode one : node.isArray() ? node : List.of(node)) {
                    cases.add(JSON.treeToValue(one, EvalCase.class));
                }
            }
        }
        return cases;
    }

    public static void main(String[] args) throws IOException {
        boolean allTools = List.of(args).contains("--all-tools");
        int promptVersion = List.of(args).stream().filter(a -> a.startsWith("--prompt="))
                .map(a -> Integer.parseInt(a.substring(9))).findFirst().orElse(4);
        var cases = load(Path.of("evals/cases"));
        var instructions = Prompt.load("assistant", promptVersion);
        String modelName = System.getenv().getOrDefault("OLLAMA_MODEL", "gemma4:e2b");
        try (var openTelemetry = Tracing.start("order-support-eval")) {
            var tracer = openTelemetry.getTracer("eval");
            var model = new OllamaModelClient(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"),
                    modelName, 8192);
            var router = new SupportRequestRouter(new ModelClassifier(model, Prompt.load("classify-json", 1), tracer), tracer);
            var policy = new ToolPolicy(new InMemoryOrders(), new RefundRequests(), Clock.systemDefaultZone());
            var verdicts = new TreeMap<String, Integer>();
            int calls = 0;
            long promptTokens = 0, outputTokens = 0, started = System.nanoTime();
            for (EvalCase evalCase : cases) {
                Span span = tracer.spanBuilder("eval.case").setAttribute("eval.case_id", evalCase.id()).startSpan();
                try (Scope ignored = span.makeCurrent()) {
                    List<ToolSpec> offered = allTools ? OrderToolSpecs.ALL
                            : policy.toolsFor(router.route(evalCase.input())).stream().map(Tool::spec).toList();
                    var reply = model.chat(ModelRequest.of(List.of(Message.system(instructions.text()),
                            Message.user(evalCase.input())), offered, GenerationOptions.ANSWER));
                    calls += allTools ? 1 : 2;
                    promptTokens += reply.promptTokens();
                    outputTokens += reply.outputTokens();
                    var toolCalls = reply.message().toolCalls();
                    String verdict = ToolSelectionJudge.judge(evalCase.expect(), toolCalls,
                            offered.stream().map(ToolSpec::name).toList());
                    span.setAttribute("eval.verdict", verdict);
                    verdicts.merge(verdict, 1, Integer::sum);
                    if (!verdict.equals("pass")) {
                        System.out.printf("  %-28s %-16s offered %s, got %s%n", evalCase.id(), verdict,
                                offered.stream().map(ToolSpec::name).toList(),
                                toolCalls.stream().map(c -> c.name() + c.arguments()).toList());
                    }
                } finally {
                    span.end();
                }
            }
            long millis = (System.nanoTime() - started) / 1_000_000;
            int passed = verdicts.getOrDefault("pass", 0);
            String label = allTools ? "all four tools" : "tools per route";
            System.out.printf("%s, %s, %s: %d/%d pass %s, %.1f s%n", modelName, instructions.id(), label, passed,
                    cases.size(), verdicts, millis / 1e3);
            new CostLedger(Path.of("docs/cost-ledger.csv")).append(new CostLedger.Row(LocalDate.now(), "eval:tool-selection",
                    modelName, calls, 0, promptTokens, outputTokens, millis,
                    "ToolSelectionEval, " + label + ", prompt " + instructions.id() + ", " + passed + "/" + cases.size()));
        }
    }
}
