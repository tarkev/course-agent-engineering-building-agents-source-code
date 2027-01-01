package com.tarkev.ordersupport.operations;

import com.tarkev.ordersupport.evaluation.SuiteCase;
import com.tarkev.ordersupport.evaluation.SuiteCases;
import com.tarkev.ordersupport.service.CallerTokens;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.json.JsonMapper;

/** The suite's messages sent to the running service, one new conversation each, as production traffic. */
public final class TrafficReplay {
    static final String SERVICE = System.getenv().getOrDefault("SERVICE_URL", "http://localhost:8080");
    static final Path REPLAYS = Path.of("build/replays.csv");

    public static void main(String[] args) throws Exception {
        String label = args.length > 0 ? args[0] : "replay";
        var http = HttpClient.newHttpClient();
        var json = JsonMapper.builder().build();
        var statuses = new TreeMap<Integer, Integer>();
        Instant started = Instant.now();
        for (SuiteCase c : SuiteCases.load()) {
            var request = HttpRequest.newBuilder(URI.create(SERVICE + "/conversations/" + label + "-" + c.id() + "/messages"))
                    .header("X-Customer-Id", c.customerId()).header("Content-Type", "application/json")
                    .header("Authorization", CallerTokens.bearer(c.customerId(), "customer"))
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("text", c.input()))))
                    .build();
            statuses.merge(http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode(), 1, Integer::sum);
        }
        Instant ended = Instant.now();
        System.out.printf("%s: %d messages in %d s, HTTP status %s%n", label,
                statuses.values().stream().mapToInt(Integer::intValue).sum(), ended.getEpochSecond() - started.getEpochSecond(),
                statuses);
        Files.createDirectories(REPLAYS.getParent());
        Files.writeString(REPLAYS, label + "," + started.getEpochSecond() + "," + ended.getEpochSecond() + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
