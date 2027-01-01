package com.tarkev.ordersupport.evaluation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * A candidate's suite runs against a baseline's, case by case. The gate fails if a case that passed in every baseline
 * run fails in any candidate run, unless evals/accepted-regressions.json names it with a reason. A NO_ANSWER seen only
 * in the candidate is reported to be rerun, since it is more often the server than the change (11.07).
 */
public final class RegressionGate {
    /** A regression a person has accepted, and why. */
    public record Accepted(String id, String reason) {
    }

    /** The comparison: cases fixed, broken, broken but accepted, and NO_ANSWER cases to rerun. */
    public record Verdict(List<String> fixed, List<String> broken, List<String> accepted, List<String> rerun) {
        public boolean passes() {
            return broken.isEmpty() && rerun.isEmpty();
        }
    }

    static final JsonMapper JSON = JsonMapper.builder().build();

    public static Verdict compare(List<List<SuiteEval.Result>> baseline, List<List<SuiteEval.Result>> candidate,
            List<Accepted> acceptedRegressions) {
        Map<String, List<SuiteEval.Result>> before = byCase(baseline);
        Map<String, List<SuiteEval.Result>> after = byCase(candidate);
        var accepted = new HashMap<String, String>();
        acceptedRegressions.forEach(a -> accepted.put(a.id(), a.reason()));
        var fixed = new ArrayList<String>();
        var broken = new ArrayList<String>();
        var acceptedBroken = new ArrayList<String>();
        var rerun = new ArrayList<String>();
        for (var e : after.entrySet()) {
            var was = before.getOrDefault(e.getKey(), List.of());
            boolean alwaysPassed = !was.isEmpty() && was.stream().allMatch(SuiteEval.Result::passed);
            boolean neverPassed = !was.isEmpty() && was.stream().noneMatch(SuiteEval.Result::passed);
            var failing = e.getValue().stream().filter(r -> !r.passed()).toList();
            if (alwaysPassed && !failing.isEmpty()) {
                String id = e.getKey() + " " + failing.getFirst().failures();
                if (failing.stream().allMatch(r -> r.category() == FailureCategory.NO_ANSWER)) {
                    rerun.add(id);
                } else if (accepted.containsKey(e.getKey())) {
                    acceptedBroken.add(id + ": " + accepted.get(e.getKey()));
                } else {
                    broken.add(id);
                }
            } else if (neverPassed && failing.isEmpty()) {
                fixed.add(e.getKey());
            }
        }
        return new Verdict(fixed, broken, acceptedBroken, rerun);
    }

    private static Map<String, List<SuiteEval.Result>> byCase(List<List<SuiteEval.Result>> runs) {
        var byCase = new LinkedHashMap<String, List<SuiteEval.Result>>();
        runs.forEach(run -> run.forEach(r -> byCase.computeIfAbsent(r.id(), id -> new ArrayList<>()).add(r)));
        return byCase;
    }

    static List<List<SuiteEval.Result>> load(String labels) throws Exception {
        var runs = new ArrayList<List<SuiteEval.Result>>();
        for (String label : labels.split(",")) {
            runs.add(JSON.readValue(Files.readString(Path.of("evals/results/" + label + ".json")), new TypeReference<>() {
            }));
        }
        return runs;
    }

    /** Arguments: the baseline's labels, comma-separated, then the candidate's. Exits 1 if the gate fails. */
    public static void main(String[] args) throws Exception {
        Path acceptedFile = Path.of("evals/accepted-regressions.json");
        List<Accepted> accepted = Files.exists(acceptedFile)
                ? JSON.readValue(Files.readString(acceptedFile), new TypeReference<>() {
                })
                : List.of();
        var candidate = load(args[1]);
        var verdict = compare(load(args[0]), candidate, accepted);
        for (var run : candidate) {
            long passed = run.stream().filter(SuiteEval.Result::passed).count();
            System.out.printf("candidate: %d/%d pass%n", passed, run.size());
        }
        System.out.println("fixed: " + verdict.fixed());
        System.out.println("broken: " + verdict.broken());
        System.out.println("accepted: " + verdict.accepted());
        System.out.println("rerun first: " + verdict.rerun());
        System.out.println(verdict.passes() ? "GATE PASSES" : "GATE FAILS");
        System.exit(verdict.passes() ? 0 : 1);
    }
}
