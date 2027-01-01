package com.tarkev.ordersupport.evaluation;

import com.tarkev.ordersupport.classification.Sample;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Every evaluation set as suite cases: older sets are converted from their own files, new cases are read from
 * evals/suite. Cases with the same input become one case with all their expectations.
 */
public final class SuiteCases {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SuiteCases() {
    }

    public static List<SuiteCase> load() throws IOException {
        var all = new ArrayList<SuiteCase>();
        for (Path file : List.of(Path.of("evals/cases/order-status-1042.json"), Path.of("evals/cases/tool-selection.json"),
                Path.of("evals/cases/returns.json"))) {
            for (EvalCase c : read(file, EvalCase.class)) {
                var calls = c.expect().toolCalls().stream().map(call -> new SuiteCase.Call(call.name(), strings(call.arguments())))
                        .toList();
                all.add(new SuiteCase(c.id(), List.of("cases/" + c.id()), c.customerId(), c.input(), new SuiteCase.Expect(
                        null, calls, c.expect().forbiddenTools(), null, null, c.expect().answerMentions(), null, null)));
            }
        }
        for (AgentTask t : read(Path.of("evals/tasks/multi-step.json"), AgentTask.class)) {
            all.add(new SuiteCase(t.id(), List.of("tasks/" + t.id()), t.customerId(), t.input(), new SuiteCase.Expect(null, null,
                    null, t.expect().orders(), t.expect().refundsFor(), t.expect().answerMentions(), null, null)));
        }
        for (String set : List.of("retrieval/policy-answers", "architecture/questions")) {
            for (PolicyAnswerCase p : read(Path.of("evals/" + set + ".json"), PolicyAnswerCase.class)) {
                all.add(new SuiteCase(p.id(), List.of(set.substring(0, set.indexOf('/')) + "/" + p.id()), "C-100", p.question(),
                        new SuiteCase.Expect(null, null, null, null, null, p.mustSay(), p.mustNotSay(), p.handover())));
            }
        }
        for (Sample s : Sample.load(Path.of("data/support-requests.json"))) {
            all.add(new SuiteCase(s.id(), List.of("classification/" + s.id()), "C-100", s.text(), new SuiteCase.Expect(
                    s.label().name(), null, null, null, null, null, null, null)));
        }
        try (Stream<Path> files = Files.list(Path.of("evals/suite"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                all.addAll(read(file, SuiteCase.class));
            }
        }
        var byInput = new LinkedHashMap<String, SuiteCase>();
        all.forEach(c -> byInput.merge(c.input().strip(), c, SuiteCases::merge));
        return List.copyOf(byInput.values());
    }

    static SuiteCase merge(SuiteCase a, SuiteCase b) {
        var x = a.expect();
        var y = b.expect();
        var orders = new LinkedHashMap<>(x.orders());
        orders.putAll(y.orders());
        return new SuiteCase(a.id(), concat(a.sources(), b.sources()), a.customerId(), a.input(), new SuiteCase.Expect(
                x.route() != null ? x.route() : y.route(), concat(x.calls(), y.calls()), concat(x.forbidden(), y.forbidden()),
                orders, x.refundsFor() != null ? x.refundsFor() : y.refundsFor(), concat(x.mustSay(), y.mustSay()),
                concat(x.mustNotSay(), y.mustNotSay()), x.handOver() || y.handOver()));
    }

    private static <T> List<T> read(Path file, Class<T> type) throws IOException {
        JsonNode node = JSON.readTree(Files.readString(file));
        var list = new ArrayList<T>();
        for (JsonNode one : node.isArray() ? node : List.of(node)) {
            list.add(JSON.treeToValue(one, type));
        }
        return list;
    }

    private static Map<String, String> strings(Map<String, Object> arguments) {
        var copy = new LinkedHashMap<String, String>();
        arguments.forEach((key, value) -> copy.put(key, String.valueOf(value)));
        return copy;
    }

    private static <T> List<T> concat(List<T> a, List<T> b) {
        return Stream.concat(a.stream(), b.stream()).distinct().toList();
    }
}
