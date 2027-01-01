package com.tarkev.ordersupport.operations;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A dashboard's panels evaluated in Prometheus over each named replay's window, one column per replay. */
public final class DashboardSnapshot {
    static final String PROMETHEUS = System.getenv().getOrDefault("PROMETHEUS_URL", "http://localhost:9090");
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final JsonMapper JSON = JsonMapper.builder().build();

    public static void main(String[] args) throws Exception {
        JsonNode dashboard = JSON.readTree(Files.readString(Path.of("ops/grafana/dashboards/" + args[0] + ".json")));
        var replays = List.of(args).subList(1, args.length);
        var windows = new LinkedHashMap<String, long[]>();
        for (String line : Files.readAllLines(TrafficReplay.REPLAYS)) {
            String[] f = line.split(",");
            windows.put(f[0], new long[] {Long.parseLong(f[1]), Long.parseLong(f[2])});
        }
        System.out.printf("%s%n%-44s%s%n", dashboard.path("title").asString(), "",
                String.join("", replays.stream().map(r -> "%12s".formatted(r)).toList()));
        for (JsonNode panel : dashboard.path("panels")) {
            String expr = panel.path("targets").get(0).path("expr").asString();
            String unit = panel.path("fieldConfig").path("defaults").path("unit").asString();
            var rows = new LinkedHashMap<String, String[]>();
            for (int i = 0; i < replays.size(); i++) {
                long[] w = windows.get(replays.get(i));
                // the window is the replay itself, evaluated when it ended
                for (var series : query(expr.replace("$__range", (w[1] - w[0]) + "s"), w[1]).entrySet()) {
                    double v = series.getValue();
                    rows.computeIfAbsent(panel.path("title").asString() + series.getKey(), r -> new String[replays.size()])[i] =
                            unit.equals("percentunit") ? "%.1f %%".formatted(v * 100)
                                    : (v >= 100 || unit.equals("short") ? "%.0f" : "%.2f").formatted(v)
                                            + (unit.equals("s") ? " s" : "");
                }
            }
            rows.forEach((row, values) -> System.out.printf("%-44s%s%n", row, String.join("",
                    Arrays.stream(values).map(v -> "%12s".formatted(v == null ? "-" : v)).toList())));
        }
    }

    /** Each result series of an instant query, keyed by its label values (empty for a single number). */
    static Map<String, Double> query(String expr, long time) throws Exception {
        var url = PROMETHEUS + "/api/v1/query?time=" + time + "&query=" + URLEncoder.encode(expr, StandardCharsets.UTF_8);
        JsonNode body = JSON.readTree(HTTP.send(HttpRequest.newBuilder(URI.create(url)).build(),
                HttpResponse.BodyHandlers.ofString()).body());
        var result = new LinkedHashMap<String, Double>();
        for (JsonNode series : body.path("data").path("result")) {
            var labels = new StringBuilder();
            series.path("metric").properties().forEach(e -> labels.append(' ').append(e.getValue().asString()));
            result.put(labels.toString(), Double.parseDouble(series.path("value").get(1).asString()));
        }
        return result;
    }
}
