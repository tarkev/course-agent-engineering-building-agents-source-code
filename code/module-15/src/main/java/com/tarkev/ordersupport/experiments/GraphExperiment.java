package com.tarkev.ordersupport.experiments;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/** LangGraph's vocabulary in plain Java: state, nodes, edges, a checkpointer and interrupts, on the return flow. */
public final class GraphExperiment {
    static final String END = "END";

    /** A graph: nodes change the state, edges choose the next node from the state, some nodes wait for a person first. */
    record Graph(String start, Map<String, UnaryOperator<Map<String, Object>>> nodes,
            Map<String, Function<Map<String, Object>, String>> edges, Set<String> interruptBefore) {
    }

    /** What a checkpointer keeps per thread: the state after the last finished node, and the node to run next. */
    record Checkpoint(Map<String, Object> state, String next) {
    }

    static final Map<String, Checkpoint> CHECKPOINTS = new HashMap<>();
    static final List<String> LABELS_SENT = new ArrayList<>();
    static final List<String> REFUNDS_PAID = new ArrayList<>();
    static boolean crashAfterLabel;

    static Graph returnFlow() {
        Map<String, UnaryOperator<Map<String, Object>>> nodes = Map.of(
                "check_eligibility", s -> with(s, "eligible", true),
                "issue_label", s -> {
                    LABELS_SENT.add("label for " + s.get("orderId"));
                    if (crashAfterLabel) {
                        crashAfterLabel = false;
                        throw new IllegalStateException("worker died after the carrier issued the label");
                    }
                    return with(s, "label", "LBL-" + s.get("orderId"));
                },
                "await_parcel", s -> s,
                "inspect", s -> s,
                "refund", s -> {
                    REFUNDS_PAID.add("refund for " + s.get("orderId"));
                    return with(s, "refunded", true);
                },
                "notify", s -> with(s, "notified", true));
        Map<String, Function<Map<String, Object>, String>> edges = Map.of(
                "check_eligibility", s -> Boolean.TRUE.equals(s.get("eligible")) ? "issue_label" : "notify",
                "issue_label", s -> "await_parcel",
                "await_parcel", s -> "inspect",
                "inspect", s -> Boolean.TRUE.equals(s.get("approved")) ? "refund" : "notify",
                "refund", s -> "notify",
                "notify", s -> END);
        return new Graph("check_eligibility", nodes, edges, Set.of("await_parcel", "inspect"));
    }

    /** Runs from the thread's checkpoint (or the start) until END or an interrupt; saves a checkpoint after every node. */
    static String run(Graph graph, String thread, Map<String, Object> update) {
        var checkpoint = CHECKPOINTS.getOrDefault(thread, new Checkpoint(Map.of(), graph.start()));
        var state = new HashMap<>(checkpoint.state());
        state.putAll(update);
        String next = checkpoint.next();
        boolean resuming = !update.isEmpty();
        var trail = new ArrayList<String>();
        while (!next.equals(END)) {
            if (graph.interruptBefore().contains(next) && !resuming) {
                CHECKPOINTS.put(thread, new Checkpoint(state, next));
                return String.join(" > ", trail) + " | waiting before " + next;
            }
            resuming = false;
            state = new HashMap<>(graph.nodes().get(next).apply(state));
            trail.add(next);
            next = graph.edges().get(next).apply(state);
            CHECKPOINTS.put(thread, new Checkpoint(state, next));
        }
        return String.join(" > ", trail) + " | done";
    }

    static Map<String, Object> with(Map<String, Object> state, String key, Object value) {
        var next = new HashMap<>(state);
        next.put(key, value);
        return next;
    }

    public static void main(String[] args) {
        var graph = returnFlow();
        System.out.println("return 1045, the whole flow:");
        System.out.println("  " + run(graph, "return-1045", Map.of("orderId", "1045")));
        System.out.println("  " + run(graph, "return-1045", Map.of("parcel", "received")));
        System.out.println("  " + run(graph, "return-1045", Map.of("approved", true)));
        System.out.printf("  labels %d, refunds %d, checkpoints kept for the thread: %s%n%n", LABELS_SENT.size(),
                REFUNDS_PAID.size(), CHECKPOINTS.get("return-1045").next());

        LABELS_SENT.clear();
        crashAfterLabel = true;
        System.out.println("return 1044, the worker dies inside issue_label:");
        try {
            run(graph, "return-1044", Map.of("orderId", "1044"));
        } catch (IllegalStateException e) {
            System.out.println("  crash: " + e.getMessage() + "; checkpoint says next = " + CHECKPOINTS.get("return-1044").next());
        }
        System.out.println("  resume: " + run(graph, "return-1044", Map.of()));
        System.out.println("  labels sent for 1044: " + LABELS_SENT.size());
    }
}
