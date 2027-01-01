package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.ledger.CostLedger;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import tools.jackson.databind.json.JsonMapper;

/**
 * The chaos exercise: the running service, with Toxiproxy between it and Ollama, through five phases. Each phase
 * sends the same twelve requests and reads what the customer got, what the service's metrics counted, and what it cost.
 */
public final class ChaosRun {
    record Phase(String name, String toxiproxySetup) {
    }

    static final List<Phase> PHASES = List.of(
            new Phase("healthy", null),
            new Phase("slow", "{\"name\":\"slow\",\"type\":\"latency\",\"stream\":\"downstream\",\"attributes\":{\"latency\":3000}}"),
            new Phase("hanging", "{\"name\":\"hanging\",\"type\":\"timeout\",\"stream\":\"downstream\",\"attributes\":{\"timeout\":0}}"),
            new Phase("down", "disable"),
            new Phase("recovered", null));

    static final List<String> MESSAGES = List.of("Where is my order 1042?", "When will order 1043 arrive?",
            "Which of my orders are still open?", "Cancel order 1043, I ordered the wrong size.",
            "Refund order 1044, the lamp is broken.", "Do you ship to Norway?");

    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final String SERVICE = System.getenv().getOrDefault("SERVICE_URL", "http://localhost:8080");
    static final String MANAGEMENT = System.getenv().getOrDefault("MANAGEMENT_URL", "http://localhost:8081");
    static final String TOXIPROXY = System.getenv().getOrDefault("TOXIPROXY_URL", "http://localhost:8474");

    public static void main(String[] args) throws Exception {
        for (Phase phase : PHASES) {
            reset();
            if ("disable".equals(phase.toxiproxySetup())) {
                post(TOXIPROXY + "/proxies/ollama", "{\"enabled\":false}");
            } else if (phase.toxiproxySetup() != null) {
                post(TOXIPROXY + "/proxies/ollama/toxics", phase.toxiproxySetup());
            }
            String before = get(MANAGEMENT + "/actuator/prometheus");
            int answered = 0, degraded = 0, handedOver = 0, errors = 0;
            var millis = new ArrayList<Long>();
            long started = System.nanoTime();
            for (int i = 0; i < 12; i++) {
                long t = System.nanoTime();
                var response = HTTP.send(HttpRequest.newBuilder(URI.create(SERVICE + "/conversations/" + phase.name() + "-" + i
                                + "/messages")).header("X-Customer-Id", "C-100").header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(
                                java.util.Map.of("text", MESSAGES.get(i % MESSAGES.size()))))).build(),
                        HttpResponse.BodyHandlers.ofString());
                millis.add((System.nanoTime() - t) / 1_000_000);
                if (response.statusCode() != 200) {
                    errors++;
                    continue;
                }
                String text = JSON.readTree(response.body()).path("text").asString();
                if (text.contains("I can't add more right now")) {
                    degraded++;
                } else if (text.startsWith("I couldn't confirm") || text.startsWith("I could not finish")) {
                    handedOver++;
                } else {
                    answered++;
                }
            }
            long total = (System.nanoTime() - started) / 1_000_000;
            String after = get(MANAGEMENT + "/actuator/prometheus");
            var sorted = millis.stream().sorted().toList();
            long calls = delta(before, after, "assistant_model_calls_total", "");
            long unavailable = delta(before, after, "assistant_model_calls_total", "result=\"unavailable\"");
            long retries = delta(before, after, "assistant_model_retries_total", "");
            long tokens = delta(before, after, "assistant_model_prompt_tokens_total", "");
            long deadlineStops = delta(before, after, "assistant_budget_stops_total", "reason=\"deadline\"");
            long fallbackRoutes = delta(before, after, "assistant_routing_total", "source=\"RULES\"")
                    + delta(before, after, "assistant_routing_total", "source=\"PERSON\"");
            System.out.printf("%-9s answered=%2d degraded=%2d handed_over=%2d errors=%d  median %5d ms  max %5d ms  "
                            + "model calls %3d (unavailable %2d, retries %2d)  routing fallbacks %2d  deadline stops %2d  prompt tokens %d%n",
                    phase.name(), answered, degraded, handedOver, errors, sorted.get(sorted.size() / 2), sorted.getLast(),
                    calls, unavailable, retries, fallbackRoutes, deadlineStops, tokens);
            new CostLedger(Path.of("docs/cost-ledger.csv")).append(new CostLedger.Row(LocalDate.now(), "chaos:" + phase.name(),
                    System.getenv().getOrDefault("OLLAMA_MODEL", "gemma4:e2b"), (int) calls, 0, tokens, 0, total,
                    "ChaosRun, 12 requests: answered " + answered + ", degraded " + degraded + ", handed over " + handedOver
                            + ", model unavailable " + unavailable + ", retries " + retries));
        }
        reset();
    }

    /** No toxics, proxy enabled. */
    static void reset() throws IOException, InterruptedException {
        for (String name : List.of("slow", "hanging")) {
            HTTP.send(HttpRequest.newBuilder(URI.create(TOXIPROXY + "/proxies/ollama/toxics/" + name)).DELETE().build(),
                    HttpResponse.BodyHandlers.discarding());
        }
        post(TOXIPROXY + "/proxies/ollama", "{\"enabled\":true}");
    }

    static void post(String url, String body) throws IOException, InterruptedException {
        HTTP.send(HttpRequest.newBuilder(URI.create(url)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.discarding());
    }

    static String get(String url) throws IOException, InterruptedException {
        return HTTP.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofString()).body();
    }

    /** The increase of a Prometheus counter between two scrapes, summed over the series whose labels contain the filter. */
    static long delta(String before, String after, String name, String labelFilter) {
        return Math.round(sum(after, name, labelFilter) - sum(before, name, labelFilter));
    }

    static double sum(String scrape, String name, String labelFilter) {
        var line = Pattern.compile("^" + name + "(\\{[^}]*})? ([0-9.eE+-]+)$", Pattern.MULTILINE).matcher(scrape);
        double total = 0;
        while (line.find()) {
            if (line.group(1) == null ? labelFilter.isEmpty() : line.group(1).contains(labelFilter)) {
                total += Double.parseDouble(line.group(2));
            }
        }
        return total;
    }
}
