package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.evaluation.SuiteEval;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Several runs of the same suite on the same code: the pass rate of each with its 95 percent interval, the cases
 * whose verdict changed between runs, and what a difference between two runs would need to be believed.
 */
public final class RepeatabilityExperiment {
    public static void main(String[] args) throws Exception {
        var json = JsonMapper.builder().build();
        Map<String, List<Boolean>> verdicts = new LinkedHashMap<>();
        Map<String, List<String>> outcomes = new LinkedHashMap<>();
        for (String label : args) {
            List<SuiteEval.Result> results = json.readValue(Files.readString(Path.of("evals/results/" + label + ".json")),
                    new TypeReference<>() {
                    });
            int passed = (int) results.stream().filter(SuiteEval.Result::passed).count();
            double[] interval = wilson(passed, results.size());
            System.out.printf("%s: %d/%d pass, 95%% interval %.0f%% to %.0f%%%n", label, passed, results.size(),
                    100 * interval[0], 100 * interval[1]);
            for (SuiteEval.Result r : results) {
                verdicts.computeIfAbsent(r.id(), id -> new ArrayList<>()).add(r.passed());
                outcomes.computeIfAbsent(r.id(), id -> new ArrayList<>()).add(r.passed() ? "pass" : r.category().name());
            }
        }
        int alwaysPass = 0, alwaysFail = 0;
        var flipped = new ArrayList<String>();
        for (var e : verdicts.entrySet()) {
            long passes = e.getValue().stream().filter(v -> v).count();
            if (passes == e.getValue().size()) {
                alwaysPass++;
            } else if (passes == 0) {
                alwaysFail++;
            } else {
                flipped.add(e.getKey() + " " + outcomes.get(e.getKey()));
            }
        }
        System.out.printf("%d cases: %d passed in every run, %d failed in every run, %d changed verdict%n",
                verdicts.size(), alwaysPass, alwaysFail, flipped.size());
        flipped.forEach(f -> System.out.println("  " + f));
        // what two runs of 63 cases would have to differ by, as counts and as changed cases
        for (int fixed = 1; fixed <= 6; fixed++) {
            System.out.printf("  %d cases fixed, none broken: sign test p = %.3f%n", fixed, signTest(fixed, 0));
        }
    }

    /** The Wilson score interval for k successes in n trials, at 95 percent. */
    static double[] wilson(int k, int n) {
        double z = 1.96, p = (double) k / n, z2 = z * z;
        double centre = (p + z2 / (2 * n)) / (1 + z2 / n);
        double half = z * Math.sqrt(p * (1 - p) / n + z2 / (4.0 * n * n)) / (1 + z2 / n);
        return new double[] {centre - half, centre + half};
    }

    /** Two-sided exact sign test on the cases that changed: how likely this split is if the change did nothing. */
    static double signTest(int fixed, int broken) {
        int n = fixed + broken, low = Math.min(fixed, broken);
        double tail = 0;
        for (int i = 0; i <= low; i++) {
            tail += binomial(n, i) / Math.pow(2, n);
        }
        return Math.min(1, 2 * tail);
    }

    private static double binomial(int n, int k) {
        double c = 1;
        for (int i = 1; i <= k; i++) {
            c = c * (n - k + i) / i;
        }
        return c;
    }
}
