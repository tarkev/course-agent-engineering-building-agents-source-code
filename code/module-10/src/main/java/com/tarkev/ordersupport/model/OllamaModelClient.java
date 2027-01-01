package com.tarkev.ordersupport.model;

import com.tarkev.ordersupport.tools.ToolSpec;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class OllamaModelClient implements ModelClient {
    private static final TypeReference<Map<String, Object>> ARGUMENTS = new TypeReference<>() {
    };
    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();
    private final URI chatUri;
    private final String model;
    private static final int RESERVED_FOR_REPLY = 1024;
    private final int contextLength;

    public OllamaModelClient(String baseUrl, String model, int contextLength) {
        this.chatUri = URI.create(baseUrl + "/api/chat");
        this.model = model;
        this.contextLength = contextLength;
    }

    @Override
    public Reply chat(ModelRequest request) {
        int estimate = TokenEstimate.of(request.messages(), request.tools());
        if (estimate > contextLength - RESERVED_FOR_REPLY) {
            throw new ContextOverflow(estimate, contextLength);
        }
        var body = new HashMap<String, Object>(Map.of("model", model, "stream", false, "think", false,
                "options", Map.of("temperature", request.options().temperature(),
                        "num_predict", request.options().maxOutputTokens(), "num_ctx", contextLength),
                "messages", request.messages().stream().map(OllamaModelClient::toOllama).toList()));
        if (!request.tools().isEmpty()) {
            body.put("tools", request.tools().stream().map(tool -> Map.of("type", "function", "function", tool)).toList());
        }
        if (request.responseFormat() != null) {
            body.put("format", request.responseFormat());
        }
        var httpRequest = HttpRequest.newBuilder(chatUri)
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(120))
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)))
                .build();
        return parse(send(httpRequest));
    }

    private String send(HttpRequest request) {
        try {
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new ModelCallFailed(response.statusCode(), "Ollama returned " + response.statusCode() + ": "
                        + response.body(), null);
            }
            return response.body();
        } catch (IOException e) {
            throw new ModelCallFailed(0, "Model call to " + chatUri + " failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while calling the model", e);
        }
    }

    private static Map<String, Object> toOllama(Message message) {
        var out = new HashMap<String, Object>(Map.of("role", message.role(), "content", message.content()));
        if (message.toolName() != null) {
            out.put("tool_name", message.toolName());
        }
        if (!message.toolCalls().isEmpty()) {
            out.put("tool_calls", message.toolCalls().stream().map(call -> Map.of("function",
                    Map.of("name", call.name(), "arguments", call.arguments()))).toList());
        }
        return out;
    }

    Reply parse(String responseBody) {
        JsonNode reply = json.readTree(responseBody);
        JsonNode message = reply.path("message");
        var calls = new ArrayList<ToolCall>();
        for (JsonNode call : message.path("tool_calls")) {
            JsonNode function = call.path("function");
            calls.add(new ToolCall(function.path("name").asString(),
                    json.convertValue(function.path("arguments"), ARGUMENTS)));
        }
        return new Reply(new Message("assistant", message.path("content").asString(), calls, null),
                reply.path("model").asString(model), reply.path("prompt_eval_count").asInt(),
                reply.path("eval_count").asInt(), reply.path("done_reason").asString(),
                reply.path("load_duration").asLong() / 1_000_000);
    }
}
