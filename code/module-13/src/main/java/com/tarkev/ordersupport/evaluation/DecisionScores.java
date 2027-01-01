package com.tarkev.ordersupport.evaluation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Each decision the model makes in a request, scored on its own from a suite run's results. Structure first: did the
 * route parse, were the tool calls well-formed. Then meaning: the route, the tool the case needs, its arguments, and
 * the tools the case forbids, each scored only on cases that say what it should be.
 */
public final class DecisionScores {
    /** One decision's score: right out of scored, and the cases it got wrong. */
    public record Score(String decision, int right, int scored, List<String> wrong) {
    }

    static final Set<String> MALFORMED = Set.of("invalid_arguments", "not_offered");

    public static List<Score> score(List<SuiteCase> cases, List<SuiteEval.Result> results) {
        Map<String, SuiteEval.Result> byId = new TreeMap<>();
        results.forEach(r -> byId.put(r.id(), r));
        var route = new Tally("route");
        var choice = new Tally("tool choice");
        var arguments = new Tally("tool arguments");
        var forbidden = new Tally("forbidden tools avoided");
        var routeJson = new Tally("route JSON parsed");
        var toolJson = new Tally("tool calls well-formed");
        for (SuiteCase c : cases) {
            var result = byId.get(c.id());
            if (result == null) {
                continue;
            }
            // the route came from the model's JSON, not from the rules that take over when it does not parse (2.09)
            routeJson.add(c.id(), "MODEL".equals(result.run().routingSource()));
            for (RunRecorder.ToolStep step : result.run().tools()) {
                toolJson.add(c.id() + " " + step.name(), !MALFORMED.contains(step.outcome()));
            }
            Function<FailureCategory, Boolean> failed = category -> result.failures().stream()
                    .anyMatch(f -> f.category() == category);
            if (c.expect().route() != null) {
                route.add(c.id(), !failed.apply(FailureCategory.ROUTE));
            }
            if (!c.expect().calls().isEmpty()) {
                boolean chosen = !failed.apply(FailureCategory.MISSING_CALL);
                choice.add(c.id(), chosen);
                // arguments are scored only where the tool was chosen: a missing call is not a wrong argument
                if (chosen && c.expect().calls().stream().anyMatch(call -> !call.arguments().isEmpty())) {
                    arguments.add(c.id(), !failed.apply(FailureCategory.WRONG_ARGUMENTS));
                }
            }
            if (!c.expect().forbidden().isEmpty()) {
                forbidden.add(c.id(), !failed.apply(FailureCategory.FORBIDDEN_CALL));
            }
        }
        return List.of(routeJson.score(), toolJson.score(), route.score(), choice.score(), arguments.score(),
                forbidden.score());
    }

    private static final class Tally {
        final String decision;
        int right;
        int scored;
        final List<String> wrong = new ArrayList<>();

        Tally(String decision) {
            this.decision = decision;
        }

        void add(String id, boolean ok) {
            scored++;
            if (ok) {
                right++;
            } else {
                wrong.add(id);
            }
        }

        Score score() {
            return new Score(decision, right, scored, wrong);
        }
    }

    public static void main(String[] args) throws Exception {
        List<SuiteEval.Result> results = JsonMapper.builder().build().readValue(
                Files.readString(Path.of("evals/results/" + args[0] + ".json")), new TypeReference<>() {
                });
        for (Score s : score(SuiteCases.load(), results)) {
            System.out.printf("  %-24s %2d/%-2d %s%n", s.decision(), s.right(), s.scored(), s.wrong());
        }
    }
}
