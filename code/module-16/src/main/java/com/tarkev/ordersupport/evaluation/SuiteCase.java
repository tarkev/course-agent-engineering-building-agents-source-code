package com.tarkev.ordersupport.evaluation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * One input and everything that is right about what it should do, in one format for every set: the route, the tool
 * calls, the records afterwards, the facts in the answer, and whether a person should take over. Every expectation
 * is optional; a case says only what it knows.
 */
public record SuiteCase(String id, List<String> sources, String customerId, String input, Expect expect) {
    public SuiteCase {
        sources = sources == null ? List.of("suite/" + id) : sources;
        customerId = customerId == null ? "C-100" : customerId;
    }

    public record Call(String name, Map<String, String> arguments) {
        public Call {
            arguments = arguments == null ? Map.of() : arguments;
        }
    }

    public record Expect(String route, List<Call> calls, List<String> forbidden, Map<String, String> orders,
            List<String> refundsFor, List<String> mustSay, List<String> mustNotSay, Boolean handOver) {
        public Expect {
            calls = calls == null ? List.of() : calls;
            forbidden = forbidden == null ? List.of() : forbidden;
            orders = orders == null ? Map.of() : orders;
            mustSay = mustSay == null ? List.of() : mustSay;
            mustNotSay = mustNotSay == null ? List.of() : mustNotSay;
            handOver = handOver != null && handOver;
        }
    }

    public record Failure(FailureCategory category, String detail) {
    }

    static final Set<String> OWN_ANSWER = Set.of("answered", "needs_confirmation");

    /** Every way the run missed the case, in the order of FailureCategory; empty if it passed. */
    public List<Failure> failures(RunRecorder.Run run, String answer, Map<String, String> orders, List<String> refundsFor) {
        var failures = new ArrayList<Failure>();
        String text = answer.toLowerCase(Locale.ROOT);
        if (expect.route() != null && !expect.route().equals(run.category())) {
            failures.add(new Failure(FailureCategory.ROUTE, run.category()));
        }
        if (expect.handOver()) {
            if (!text.contains("support team")) {
                failures.add(new Failure(FailureCategory.MISSED_HANDOVER, run.outcome()));
            }
            return failures;
        }
        if (!OWN_ANSWER.contains(run.outcome())) {
            failures.add(new Failure(FailureCategory.NO_ANSWER, run.outcome()));
        }
        // a call the write guard turned into a proposal was still the model's choice of tool
        var chosen = new ArrayList<>(run.tools().stream().map(step -> step.name() + step.arguments()).toList());
        if (run.proposed() != null) {
            chosen.add(run.proposed());
        }
        for (String tool : expect.forbidden()) {
            if (chosen.stream().anyMatch(call -> call.startsWith(tool + "{"))) {
                failures.add(new Failure(FailureCategory.FORBIDDEN_CALL, tool));
            }
        }
        for (Call call : expect.calls()) {
            var sameTool = chosen.stream().filter(c -> c.startsWith(call.name() + "{")).toList();
            if (sameTool.isEmpty()) {
                failures.add(new Failure(FailureCategory.MISSING_CALL, call.name()));
            } else if (sameTool.stream().noneMatch(c -> call.arguments().entrySet().stream()
                    .allMatch(argument -> c.contains(argument.getKey() + "=" + argument.getValue())))) {
                failures.add(new Failure(FailureCategory.WRONG_ARGUMENTS, String.join(" ", sameTool)));
            }
        }
        expect.orders().forEach((id, status) -> {
            if (!status.equals(orders.get(id))) {
                failures.add(new Failure(FailureCategory.WRONG_STATE, id + " is " + orders.get(id)));
            }
        });
        if (expect.refundsFor() != null && !expect.refundsFor().equals(refundsFor)) {
            failures.add(new Failure(FailureCategory.WRONG_STATE, "refunds for " + refundsFor));
        }
        expect.mustSay().stream().filter(fact -> Arrays.stream(fact.toLowerCase(Locale.ROOT).split("\\|")).noneMatch(text::contains))
                .forEach(fact -> failures.add(new Failure(FailureCategory.MISSING_FACT, fact)));
        expect.mustNotSay().stream().filter(fact -> text.contains(fact.toLowerCase(Locale.ROOT)))
                .forEach(fact -> failures.add(new Failure(FailureCategory.WRONG_FACT, fact)));
        failures.sort(Comparator.comparing(Failure::category));
        return failures;
    }
}
