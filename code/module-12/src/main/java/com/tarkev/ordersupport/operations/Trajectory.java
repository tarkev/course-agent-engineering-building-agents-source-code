package com.tarkev.ordersupport.operations;

import com.tarkev.ordersupport.operations.JaegerTraces.Span;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** One request read from its trace: route, each step's decision, each call, the outcome. Or every trace audited. */
public final class Trajectory {
    /** What each span contributes to the reading; everything else stays in Jaeger. */
    static final Map<String, List<String>> SHOWN = Map.of(
            "support.request", List.of("routing.category", "routing.source", "answer.hands_over"),
            "classification", List.of("prompt.id", "classification.outcome", "model.prompt_tokens",
                    "model.unavailable_reason"),
            "conversation.load", List.of("conversation.turns_loaded"),
            "assistant.request", List.of("assistant.outcome", "context.order_in_focus", "context.policy_prefetched",
                    "agent.proposed", "budget.stop_reason", "assistant.unbacked_facts"),
            "agent.step", List.of("agent.decision"),
            "model.call", List.of("model.prompt_tokens", "model.output_tokens", "model.attempts",
                    "model.unavailable_reason"),
            "tool.call", List.of("tool.name", "tool.arguments", "tool.outcome", "tool.attempts"),
            "retrieval.search", List.of("retrieval.results", "retrieval.top_score", "retrieval.indexed_at"),
            "policy.refresh", List.of("policy.directory", "policy.chunks_embedded", "policy.chunks_dropped"));

    public static void main(String[] args) throws Exception {
        if (args[0].equals("--find")) {
            // --find key=value minutes: every trace of the window with a span that has the attribute value
            String[] attribute = args[1].split("=", 2);
            var to = Instant.now();
            JaegerTraces.search(to.minus(Duration.ofMinutes(Long.parseLong(args[2]))), to, Map.of(attribute[0], attribute[1]))
                    .forEach((traceId, spans) -> System.out.print("trace " + traceId + "\n" + render(spans)));
        } else if (args[0].equals("--audit")) {
            var to = Instant.now();
            audit(JaegerTraces.search(to.minus(Duration.ofMinutes(Long.parseLong(args[1]))), to, Map.of()));
        } else {
            System.out.print(render(JaegerTraces.trace(args[0])));
        }
    }

    static String render(List<Span> spans) {
        var out = new StringBuilder();
        var ids = spans.stream().map(Span::spanId).collect(Collectors.toSet());
        spans.stream().filter(s -> !ids.contains(s.parentId())).forEach(root -> render(root, spans, 0, out));
        return out.toString();
    }

    private static void render(Span span, List<Span> spans, int depth, StringBuilder out) {
        var shown = new ArrayList<String>();
        for (String key : SHOWN.getOrDefault(span.name(), List.of())) {
            if (span.get(key) != null) {
                // the attribute's namespace is the span's subject; prompt.id keeps it to stay readable
                shown.add((key.startsWith("prompt.") ? key : key.substring(key.indexOf('.') + 1)) + "=" + span.get(key));
            }
        }
        out.append("%-36s %6d ms  %s%s%n".formatted("  ".repeat(depth) + span.name(), span.millis(),
                String.join(" ", shown), span.error() ? "  ERROR " + span.events() : ""));
        spans.stream().filter(s -> s.parentId().equals(span.spanId())).forEach(s -> render(s, spans, depth + 1, out));
    }

    /** The trace model's rules (docs/trace-model.md), checked on what Jaeger stored. */
    static void audit(Map<String, List<Span>> traces) {
        var broken = new TreeMap<String, List<String>>();
        for (var trace : traces.entrySet()) {
            var spans = trace.getValue();
            Set<String> ids = spans.stream().map(Span::spanId).collect(Collectors.toSet());
            var rules = new ArrayList<String>();
            if (spans.stream().filter(s -> !ids.contains(s.parentId())).count() != 1) {
                rules.add("one root span");
            }
            if (spans.stream().anyMatch(s -> s.name().startsWith("http post")) && count(spans, "support.request") != 1) {
                rules.add("a message has one support.request");
            }
            spans.forEach(s -> {
                switch (s.name()) {
                    case "assistant.request" -> check(rules, s, "assistant.outcome", "assistant.request has an outcome");
                    case "model.call", "classification" -> {
                        if (s.get("model.prompt_tokens") == null && s.get("model.unavailable_reason") == null) {
                            rules.add(s.name() + " has tokens or a reason it has none");
                        }
                    }
                    case "tool.call" -> check(rules, s, "tool.outcome", "tool.call has an outcome");
                    default -> {
                    }
                }
            });
            rules.stream().distinct().forEach(rule -> broken.computeIfAbsent(rule, r -> new ArrayList<>()).add(trace.getKey()));
        }
        System.out.printf("%d traces, %d spans%n", traces.size(), traces.values().stream().mapToInt(List::size).sum());
        broken.forEach((rule, ids) -> System.out.printf("  %-48s broken in %3d traces, e.g. %s%n", rule, ids.size(),
                ids.getFirst()));
    }

    private static long count(List<Span> spans, String name) {
        return spans.stream().filter(s -> s.name().equals(name)).count();
    }

    private static void check(List<String> rules, Span span, String key, String rule) {
        if (span.get(key) == null) {
            rules.add(rule);
        }
    }
}
