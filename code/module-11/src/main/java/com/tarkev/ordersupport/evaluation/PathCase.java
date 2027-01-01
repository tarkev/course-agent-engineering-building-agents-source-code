package com.tarkev.ordersupport.evaluation;

import java.util.ArrayList;
import java.util.List;

/**
 * What the path of one request must look like, where the path matters: tools that must come in this order, and the
 * most tool calls the request may take. A call the write guard turned into a proposal is the path's last step.
 */
public record PathCase(String input, List<String> order, Integer maxToolCalls) {
    public PathCase {
        order = order == null ? List.of() : order;
    }

    /** The tools the run chose, in order, the proposal last. */
    static List<String> steps(RunRecorder.Run run) {
        var steps = new ArrayList<>(run.toolNames());
        if (run.proposed() != null) {
            steps.add(run.proposed().substring(0, run.proposed().indexOf('{')));
        }
        return steps;
    }

    /** What is wrong with the run's path; empty if nothing. Repeated calls are wrong on every path. */
    public List<String> problems(RunRecorder.Run run) {
        var problems = new ArrayList<String>();
        var calls = run.tools().stream().map(step -> step.name() + step.arguments()).toList();
        calls.stream().distinct().filter(call -> calls.indexOf(call) != calls.lastIndexOf(call))
                .forEach(call -> problems.add("repeated " + call));
        var steps = steps(run);
        int at = 0;
        for (String tool : order) {
            int found = steps.subList(at, steps.size()).indexOf(tool);
            if (found < 0) {
                problems.add("expected " + String.join(" then ", order) + ", took " + steps);
                break;
            }
            at += found + 1;
        }
        if (maxToolCalls != null && run.tools().size() > maxToolCalls) {
            problems.add(run.tools().size() + " tool calls, at most " + maxToolCalls + ": " + steps);
        }
        return problems;
    }
}
