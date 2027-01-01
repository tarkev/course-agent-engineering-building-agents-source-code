package com.tarkev.ordersupport.evaluation;

import com.tarkev.ordersupport.operations.JaegerTraces;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cost, latency and quality per route for suite runs (15.03): each run's results file from `SuiteEval`, and each
 * case's model tokens, input and output, read from its trace in Jaeger. Money at ADR 0002's reference price.
 */
public final class ModelProfile {
    static final double INPUT_USD_PER_MILLION = 0.20;
    static final double OUTPUT_USD_PER_MILLION = 0.80;

    record Case(String route, boolean passed, long millis, int calls, long input, long output) {
    }

    public static void main(String[] labels) throws Exception {
        System.out.printf("%-12s %-16s %5s %5s %8s %8s %6s %7s %7s %9s%n", "run", "route", "cases", "pass",
                "median", "worst", "calls", "in", "out", "USD/1000");
        for (String label : labels) {
            var byRoute = new TreeMap<String, List<Case>>();
            for (JsonNode result : JsonMapper.builder().build().readTree(
                    Files.readString(Path.of("evals/results/" + label + ".json")))) {
                int calls = 0;
                long input = 0, output = 0;
                for (var span : JaegerTraces.trace(result.path("traceId").asString())) {
                    if (span.name().equals("classification") || span.name().equals("model.call")) {
                        calls++;
                        input += Long.parseLong(span.attributes().getOrDefault("model.prompt_tokens", "0"));
                        output += Long.parseLong(span.attributes().getOrDefault("model.output_tokens", "0"));
                    }
                }
                var run = result.path("run");
                var c = new Case(run.path("category").asString("NONE"), result.path("failures").isEmpty(),
                        run.path("millis").asLong(), calls, input, output);
                byRoute.computeIfAbsent(c.route(), route -> new ArrayList<>()).add(c);
                byRoute.computeIfAbsent("all", route -> new ArrayList<>()).add(c);
            }
            for (Map.Entry<String, List<Case>> route : byRoute.entrySet()) {
                print(label, route.getKey(), route.getValue());
            }
        }
    }

    static void print(String label, String route, List<Case> cases) {
        var millis = cases.stream().mapToLong(Case::millis).sorted().toArray();
        double n = cases.size();
        double input = cases.stream().mapToLong(Case::input).sum() / n;
        double output = cases.stream().mapToLong(Case::output).sum() / n;
        double usd = 1000 * (input * INPUT_USD_PER_MILLION + output * OUTPUT_USD_PER_MILLION) / 1_000_000;
        System.out.printf("%-12s %-16s %5d %5d %6.1f s %6.1f s %6.1f %7.0f %7.0f %9.2f%n", label, route, cases.size(),
                cases.stream().filter(Case::passed).count(), millis[millis.length / 2] / 1000.0,
                millis[millis.length - 1] / 1000.0, cases.stream().mapToInt(Case::calls).sum() / n, input, output, usd);
    }
}
