package com.tarkev.ordersupport.evaluation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Paths judged next to outcomes, from a suite run's results: no model call of its own. */
public final class PathEval {
    public static void main(String[] args) throws Exception {
        var json = JsonMapper.builder().build();
        List<SuiteEval.Result> results = json.readValue(Files.readString(Path.of("evals/results/" + args[0] + ".json")),
                new TypeReference<>() {
                });
        List<PathCase> paths = json.readValue(Files.readString(Path.of("evals/paths.json")), new TypeReference<>() {
        });
        Map<String, String> idByInput = new HashMap<>();
        SuiteCases.load().forEach(c -> idByInput.put(c.input().strip(), c.id()));
        Map<String, PathCase> pathById = new HashMap<>();
        paths.forEach(p -> pathById.put(idByInput.get(p.input().strip()), p));

        var matrix = new TreeMap<String, Integer>();
        for (SuiteEval.Result r : results) {
            var path = pathById.getOrDefault(r.id(), new PathCase(null, null, null));
            var problems = path.problems(r.run());
            if (path.input() != null || !problems.isEmpty()) {
                String cell = "outcome " + (r.passed() ? "right" : "wrong") + ", path " + (problems.isEmpty() ? "right" : "wrong");
                matrix.merge(cell, 1, Integer::sum);
                System.out.printf("  %-28s %-34s %5d ms %s%n", r.id(), cell, r.run().millis(), problems);
            }
        }
        System.out.println(matrix);
    }
}
