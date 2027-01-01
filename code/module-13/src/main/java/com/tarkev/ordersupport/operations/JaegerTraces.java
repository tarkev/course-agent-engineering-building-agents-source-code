package com.tarkev.ordersupport.operations;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Traces as Jaeger stored them (query API v3, OTLP JSON): what an operator can read, not what the process held. */
public final class JaegerTraces {
    public record Span(String traceId, String spanId, String parentId, String name, long startNanos, long endNanos,
            Map<String, String> attributes, List<String> events, boolean error) {
        public long millis() {
            return (endNanos - startNanos) / 1_000_000;
        }

        public String get(String key) {
            return attributes.get(key);
        }
    }

    static final String JAEGER = System.getenv().getOrDefault("JAEGER_URL", "http://localhost:16686");
    static final String SERVICE = "order-support-assistant";
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static final JsonMapper JSON = JsonMapper.builder().build();

    private JaegerTraces() {
    }

    /** One trace's spans in start order; empty if Jaeger does not have it. */
    public static List<Span> trace(String traceId) throws Exception {
        return read(get("/api/v3/traces/" + traceId)).getOrDefault(traceId, List.of());
    }

    /** The service's traces that started in the window and have a span with every given attribute value. */
    public static Map<String, List<Span>> search(Instant from, Instant to, Map<String, String> attributes)
            throws Exception {
        String query = "query.service_name=" + SERVICE + "&query.start_time_min=" + from + "&query.start_time_max=" + to
                + "&query.search_depth=1000&query.attributes="
                + URLEncoder.encode(JSON.writeValueAsString(attributes), StandardCharsets.UTF_8);
        return read(get("/api/v3/traces?" + query));
    }

    private static JsonNode get(String path) throws Exception {
        var response = HTTP.send(HttpRequest.newBuilder(URI.create(JAEGER + path)).build(),
                HttpResponse.BodyHandlers.ofString());
        return response.statusCode() == 200 ? JSON.readTree(response.body()) : JSON.createObjectNode();
    }

    private static Map<String, List<Span>> read(JsonNode body) {
        var traces = new LinkedHashMap<String, List<Span>>();
        for (JsonNode resource : body.path("result").path("resourceSpans")) {
            for (JsonNode scope : resource.path("scopeSpans")) {
                for (JsonNode s : scope.path("spans")) {
                    var attributes = new TreeMap<String, String>();
                    for (JsonNode a : s.path("attributes")) {
                        // OTLP JSON wraps each value in its type; Jaeger's warnings are arrays, kept as JSON
                        JsonNode value = a.path("value").values().iterator().next();
                        attributes.put(a.path("key").asString(), value.isValueNode() ? value.asString() : value.toString());
                    }
                    var events = new ArrayList<String>();
                    s.path("events").forEach(e -> events.add(e.path("name").asString()));
                    traces.computeIfAbsent(s.path("traceId").asString(), id -> new ArrayList<>()).add(new Span(
                            s.path("traceId").asString(), s.path("spanId").asString(), s.path("parentSpanId").asString(""),
                            s.path("name").asString(), s.path("startTimeUnixNano").asLong(), s.path("endTimeUnixNano").asLong(),
                            attributes, events, s.path("status").path("code").asInt(0) == 2));
                }
            }
        }
        traces.values().forEach(spans -> spans.sort(Comparator.comparingLong(Span::startNanos)));
        return traces;
    }
}
