package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.service.CallerTokens;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.UUID;

/**
 * What the running service still does while one of its stores is unavailable (15.02). Each request is one kind of
 * work, each reading or writing a different store; run it healthy, then with a store stopped, then after recovery.
 * Arguments: a label, the customer and the order whose return this run starts.
 */
public final class StateOutageExperiment {
    static final String SERVICE = System.getenv().getOrDefault("SERVICE_URL", "http://localhost:8080");
    static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    public static void main(String[] args) throws Exception {
        String label = args[0];
        String customer = args[1];
        String order = args[2];
        message(label, "1. New conversation, status", "C-100", label + "-status", "Where is order 1042?");
        message(label, "2. Earlier conversation", "C-100", "state-base", "And order 1043?");
        message(label, "3. Policy question", "C-100", label + "-policy", "How many days do I have to return an item?");
        message(label, "4. Start a return", customer, label + "-return", "I want to return order " + order
                + ", it does not fit.");
        show(label, "5. Read return-1044", send(HttpRequest.newBuilder(URI.create(SERVICE + "/returns/return-1044"))
                .header("Authorization", CallerTokens.bearer("S-3", "support")).GET()));
        show(label, "6. Read return-" + order, send(HttpRequest.newBuilder(URI.create(SERVICE + "/returns/return-" + order))
                .header("Authorization", CallerTokens.bearer("S-3", "support")).GET()));
    }

    static void message(String label, String what, String customer, String conversation, String text) {
        var request = HttpRequest.newBuilder(URI.create(SERVICE + "/conversations/" + conversation + "/messages"))
                .header("Content-Type", "application/json").header("X-Customer-Id", customer)
                .header("Authorization", CallerTokens.bearer(customer, "customer"))
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString("{\"text\":\"" + text + "\"}"));
        show(label, what, send(request));
    }

    record Outcome(String status, long millis, String body) {
    }

    static Outcome send(HttpRequest.Builder request) {
        long started = System.nanoTime();
        try {
            var response = HTTP.send(request.timeout(Duration.ofSeconds(15)).build(), HttpResponse.BodyHandlers.ofString());
            return new Outcome("HTTP " + response.statusCode(), elapsed(started), response.body());
        } catch (HttpTimeoutException e) {
            return new Outcome("timeout", elapsed(started), "");
        } catch (Exception e) {
            return new Outcome(e.getClass().getSimpleName(), elapsed(started), "");
        }
    }

    static long elapsed(long started) {
        return (System.nanoTime() - started) / 1_000_000;
    }

    static void show(String label, String what, Outcome outcome) {
        String body = outcome.body().replaceAll("\"traceId\":\"[0-9a-f]+\",?", "").replace('\n', ' ');
        System.out.printf("%-8s %-27s %-9s %6d ms  %s%n", label, what, outcome.status(), outcome.millis(),
                body.length() > 120 ? body.substring(0, 120) + "..." : body);
    }
}
