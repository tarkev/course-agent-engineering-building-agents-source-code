package com.tarkev.ordersupport.operations;

import com.tarkev.ordersupport.evaluation.SuiteCase;
import com.tarkev.ordersupport.evaluation.SuiteCases;
import com.tarkev.ordersupport.service.CallerTokens;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import tools.jackson.databind.json.JsonMapper;

/**
 * The suite's first messages sent at the same moment, each by a caller that keeps docs/api.md: a key, a 15-second
 * timeout, a retry after 503 or a timeout, a fetch after 202. Prints what each customer got, and after how long.
 */
public final class Burst {
    record Result(String caseId, int status, int attempts, long millis, String traceId) {
    }

    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final JsonMapper JSON = JsonMapper.builder().build();

    public static void main(String[] args) throws Exception {
        String label = args[0];
        List<Future<Result>> futures;
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {   // closing it waits for every message
            futures = SuiteCases.load().subList(0, Integer.parseInt(args[1])).stream()
                    .map(c -> executor.submit(() -> send(label, c))).toList();
        }
        var results = futures.stream().map(Future::resultNow).sorted(Comparator.comparingLong(Result::millis)).toList();
        Thread.sleep(Duration.ofSeconds(5));   // the batch exporter's delay
        System.out.printf("%-24s %6s %8s %7s  %-8s %s%n", "case", "status", "attempts", "seconds", "routing", "outcome");
        for (Result r : results) {
            var spans = r.traceId() == null ? List.<JaegerTraces.Span>of() : JaegerTraces.trace(r.traceId());
            System.out.printf("%-24s %6d %8d %7.1f  %-8s %s%n", r.caseId(), r.status(), r.attempts(), r.millis() / 1000.0,
                    value(spans, "routing", "routing.source"), value(spans, "assistant.request", "assistant.outcome"));
        }
    }

    static String value(List<JaegerTraces.Span> spans, String name, String key) {
        return spans.stream().filter(s -> s.name().equals(name)).map(s -> s.get(key)).findFirst().orElse("-");
    }

    /** One customer's message, retried and fetched as the contract says, for at most a minute. */
    static Result send(String label, SuiteCase c) throws Exception {
        String path = TrafficReplay.SERVICE + "/conversations/" + label + "-" + c.id() + "/messages";
        String key = label + "-" + c.id();
        var post = HttpRequest.newBuilder(URI.create(path)).timeout(Duration.ofSeconds(15))
                .header("X-Customer-Id", c.customerId()).header("Idempotency-Key", key)
                .header("Authorization", CallerTokens.bearer(c.customerId(), "customer"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("text", c.input())))).build();
        var get = HttpRequest.newBuilder(URI.create(path + "/" + key)).header("X-Customer-Id", c.customerId())
                .header("Authorization", CallerTokens.bearer(c.customerId(), "customer")).build();
        long started = System.nanoTime();
        int attempts = 0;
        int status = 0;
        while (System.nanoTime() - started < Duration.ofSeconds(60).toNanos()) {
            attempts++;
            try {
                var response = HTTP.send(status == 202 ? get : post, HttpResponse.BodyHandlers.ofString());
                status = response.statusCode();
                if (status == 200) {
                    return new Result(c.id(), status, attempts, (System.nanoTime() - started) / 1_000_000,
                            JSON.readTree(response.body()).path("traceId").asString());
                }
                Thread.sleep(Duration.ofSeconds(response.headers().firstValueAsLong("Retry-After").orElse(2)));
            } catch (HttpTimeoutException e) {
                status = 0;
            }
        }
        return new Result(c.id(), status, attempts, (System.nanoTime() - started) / 1_000_000, null);
    }
}
