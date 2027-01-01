package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.evaluation.SuiteCase;
import com.tarkev.ordersupport.evaluation.SuiteCases;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import tools.jackson.databind.json.JsonMapper;

/**
 * Two instances of the service on one machine, one Ollama, one PostgreSQL, one Temporal (13.06). Three questions:
 * what state is per process, what happens to a keyed message when its instance dies, and what two instances'
 * admission limits do to a model they share.
 */
public final class TopologyExperiment {
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final JsonMapper JSON = JsonMapper.builder().build();

    public static void main(String[] args) throws Exception {
        String a = args[1];
        String b = args[2];
        switch (args[0]) {
            case "refund-twice" -> {
                System.out.println("instance A: " + send(a, "t-1", "k-1", "Order 1044 arrived broken, please refund it.", 30).body());
                System.out.println("instance B: " + send(b, "t-2", "k-2", "Order 1044 arrived broken, please refund it.", 30).body());
            }
            case "takeover" -> takeover(a, b, Long.parseLong(args[3]));
            default -> burst(a, b, Integer.parseInt(args[3]));
        }
    }

    /** A keyed message to A, A killed a second later, the same key retried on B every two seconds. */
    static void takeover(String a, String b, long pidOfA) throws Exception {
        String text = "Where is order 1042?";
        long started = System.nanoTime();
        try {
            send(a, "t-3", "k-3", text, 1);
        } catch (HttpTimeoutException expected) {
        }
        ProcessHandle.of(pidOfA).ifPresent(ProcessHandle::destroyForcibly);
        System.out.printf("%5.1f s  instance A killed while answering%n", seconds(started));
        while (true) {
            var response = send(b, "t-3", "k-3", text, 15);
            System.out.printf("%5.1f s  instance B: HTTP %d %s%n", seconds(started), response.statusCode(),
                    response.statusCode() == 200 ? response.body() : "");
            if (response.statusCode() == 200) {
                return;
            }
            Thread.sleep(Duration.ofSeconds(2));
        }
    }

    /** The suite's first messages at once, alternating between the instances, one attempt each. */
    static void burst(String a, String b, int size) throws Exception {
        var futures = new ArrayList<Future<String>>();
        List<SuiteCase> cases = SuiteCases.load().subList(0, size);
        long started = System.nanoTime();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < size; i++) {
                SuiteCase c = cases.get(i);
                String instance = i % 2 == 0 ? a : b;
                futures.add(executor.submit(() -> {
                    var response = send(instance, "burst-" + c.id(), "burst-" + c.id(), c.input(), 15);
                    return String.format("%-24s %s  HTTP %d after %4.1f s  %s", c.id(), instance.equals(a) ? "A" : "B",
                            response.statusCode(), seconds(started), response.statusCode() == 200
                                    ? JSON.readTree(response.body()).path("text").asString().replaceAll("(.{60}).+", "$1...") : "");
                }));
            }
        }
        for (var future : futures) {
            System.out.println(future.resultNow());
        }
    }

    static HttpResponse<String> send(String instance, String conversation, String key, String text, int timeoutSeconds)
            throws Exception {
        var request = HttpRequest.newBuilder(URI.create(instance + "/conversations/" + conversation + "/messages"))
                .timeout(Duration.ofSeconds(timeoutSeconds)).header("X-Customer-Id", "C-100").header("Idempotency-Key", key)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of("text", text)))).build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
    }

    static double seconds(long started) {
        return (System.nanoTime() - started) / 1e9;
    }
}
