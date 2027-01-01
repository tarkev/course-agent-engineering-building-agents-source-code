package com.tarkev.ordersupport.experiments;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

/**
 * Plants two details in a conversation with the running service, erases the conversation the way a deletion
 * request would be handled today (its rows), and looks for the details everywhere the service copies text.
 */
public final class ErasureExperiment {
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final String DATABASE = "jdbc:postgresql://localhost:25432/assistant";
    static final String CONVERSATION = "c-erase-" + System.currentTimeMillis();
    static final List<String> DETAILS = List.of("Okafor-Brandt", "zigzag");
    static final List<String> MESSAGES = List.of(
            "Hello, this is Wilhelmina Okafor-Brandt. Where is my lamp, order 1044?",
            "Refund order 1044 please, the shade arrived cracked in a zigzag from top to bottom.");

    public static void main(String[] args) throws Exception {
        var traceIds = new ArrayList<String>();
        for (String message : MESSAGES) {
            var body = JsonMapper.builder().build().writeValueAsString(Map.of("text", message));
            var response = HTTP.send(HttpRequest.newBuilder(URI.create("http://localhost:8080/conversations/"
                            + CONVERSATION + "/messages")).header("X-Customer-Id", "C-100")
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.ofString());
            var answer = JsonMapper.builder().build().readTree(response.body());
            traceIds.add(answer.path("traceId").asString());
            System.out.println("-> " + answer.path("text").asString());
        }
        Thread.sleep(6000);   // the batch exporter sends spans every few seconds
        report("before erasure", traceIds);

        try (var db = DriverManager.getConnection(DATABASE, "assistant", "assistant")) {
            var delete = db.prepareStatement("delete from conversation where id = ?");
            delete.setString(1, CONVERSATION);
            int deleted = delete.executeUpdate();
            System.out.println("\nerased: " + deleted + " conversation and its turns (on delete cascade)");
        }
        report("after delete", traceIds);
        sql("vacuum conversation_turn", "checkpoint");
        report("after vacuum and checkpoint", traceIds);
        sql("vacuum full conversation_turn", "checkpoint");
        report("after vacuum full and checkpoint", traceIds);
    }

    static void report(String when, List<String> traceIds) throws Exception {
        System.out.println("\n" + when);
        var places = new LinkedHashMap<String, String>();
        places.put("conversation_turn rows", rows());
        places.put("context log (/actuator/context)", fetch("http://localhost:8081/actuator/context/", traceIds));
        places.put("traces (Jaeger)", fetch("http://localhost:16686/api/v3/traces/", traceIds));
        places.put("refund journal", Files.exists(Path.of("build/refund-requests.jsonl"))
                ? Files.readString(Path.of("build/refund-requests.jsonl")) : "");
        places.put("database table files", inContainer("/var/lib/postgresql/data/base"));
        places.put("write-ahead log", inContainer("/var/lib/postgresql/data/pg_wal"));
        places.forEach((place, text) -> System.out.printf("  %-34s %s%n", place,
                DETAILS.stream().map(d -> d + (text.contains(d) ? ": found" : ": -")).toList()));
    }

    static String rows() throws SQLException {
        try (var db = DriverManager.getConnection(DATABASE, "assistant", "assistant");
                var result = db.createStatement().executeQuery("select question || ' ' || answer from conversation_turn")) {
            var text = new StringBuilder();
            while (result.next()) {
                text.append(result.getString(1)).append('\n');
            }
            return text.toString();
        }
    }

    static String fetch(String prefix, List<String> traceIds) throws Exception {
        var text = new StringBuilder();
        for (String id : traceIds) {
            text.append(HTTP.send(HttpRequest.newBuilder(URI.create(prefix + id)).build(),
                    HttpResponse.BodyHandlers.ofString()).body());
        }
        return text.toString();
    }

    /** The details as they appear in PostgreSQL's files, found with grep inside the container. */
    static String inContainer(String directory) throws IOException, InterruptedException {
        var found = new StringBuilder();
        for (String detail : DETAILS) {
            var grep = new ProcessBuilder("docker", "compose", "exec", "-T", "postgres",
                    "grep", "-rlaF", detail, directory).start();
            if (!new String(grep.getInputStream().readAllBytes()).isBlank()) {
                found.append(detail);
            }
            grep.waitFor();
        }
        return found.toString();
    }

    static void sql(String... statements) throws SQLException {
        try (var db = DriverManager.getConnection(DATABASE, "assistant", "assistant")) {
            for (String statement : statements) {
                db.createStatement().execute(statement);
            }
        }
    }
}
