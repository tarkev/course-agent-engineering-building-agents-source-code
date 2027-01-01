package com.tarkev.ordersupport.classification;

import com.tarkev.ordersupport.Tracing;
import com.tarkev.ordersupport.ledger.CostLedger;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.prompts.Prompt;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

public final class SampleRun {
    private static final Pattern FOUR_DIGITS = Pattern.compile("\\b[0-9]{4}\\b");

    public static void main(String[] args) throws IOException {
        var samples = Sample.load(Path.of("data/support-requests.json"));
        var prompt = Prompt.load("classify-json", 1);
        String modelName = System.getenv().getOrDefault("OLLAMA_MODEL", "gemma4:e2b");
        try (var openTelemetry = Tracing.start("order-support-sample-run")) {
            var ollama = new OllamaModelClient(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"),
                    modelName, 8192);
            var promptTokens = new AtomicLong();
            var outputTokens = new AtomicLong();
            ModelClient counting = (ModelRequest request) -> {
                var reply = ollama.chat(request);
                promptTokens.addAndGet(reply.promptTokens());
                outputTokens.addAndGet(reply.outputTokens());
                return reply;
            };
            var tracer = openTelemetry.getTracer("sample-run");
            var router = new SupportRequestRouter(new ModelClassifier(counting, prompt, tracer), tracer);
            var rules = new RuleBasedClassifier();
            var sources = new TreeMap<String, Integer>();
            var millis = new ArrayList<Long>();
            int routeRight = 0, idRight = 0, rulesRight = 0;
            for (Sample sample : samples) {
                long started = System.nanoTime();
                var route = router.route(sample.id(), sample.text());
                millis.add((System.nanoTime() - started) / 1_000_000);
                var matcher = FOUR_DIGITS.matcher(sample.text());
                String expectedId = matcher.find() ? matcher.group() : null;
                sources.merge(route.source().name(), 1, Integer::sum);
                rulesRight += rules.classify(sample.text()) == sample.label() ? 1 : 0;
                idRight += Objects.equals(expectedId, route.orderId()) ? 1 : 0;
                if (route.category() == sample.label()) {
                    routeRight++;
                } else {
                    System.out.printf("  miss %s  %-16s -> %-16s (%s)%n", sample.id(), sample.label(),
                            route.category(), route.source());
                }
            }
            long total = millis.stream().mapToLong(Long::longValue).sum();
            var sorted = millis.stream().sorted().toList();
            System.out.printf("%s: route %d/%d, order id %d/%d, rules %d/%d, sources %s%n", modelName, routeRight,
                    samples.size(), idRight, samples.size(), rulesRight, samples.size(), sources);
            System.out.printf("  tokens %d in / %d out, per message median %d ms, slowest %d ms, total %.1f s%n",
                    promptTokens.get(), outputTokens.get(), sorted.get(sorted.size() / 2), sorted.getLast(), total / 1e3);
            new CostLedger(Path.of("docs/cost-ledger.csv")).append(new CostLedger.Row(LocalDate.now(), "classification",
                    modelName, samples.size(), 0, promptTokens.get(), outputTokens.get(), total,
                    "SampleRun, prompt " + prompt.id() + ", route " + routeRight + "/" + samples.size()
                            + ", sources " + sources));
        }
    }
}
