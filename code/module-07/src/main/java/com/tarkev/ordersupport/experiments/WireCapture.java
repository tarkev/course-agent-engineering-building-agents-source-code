package com.tarkev.ordersupport.experiments;

import com.sun.net.httpserver.HttpServer;
import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelRequest;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.tools.OrderToolSpecs;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.ollama.OllamaChatModel;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/** The same model request, sent by the hand-built client and by LangChain4j, as Ollama receives it. */
public final class WireCapture {
    static final List<String> BODIES = new ArrayList<>();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    public static void main(String[] args) throws IOException {
        var upstream = HttpClient.newHttpClient();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 11435), 0);
        server.createContext("/", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            BODIES.add(exchange.getRequestURI().getPath() + " " + new String(body));
            try {
                var response = upstream.send(HttpRequest.newBuilder(URI.create("http://localhost:11434" + exchange.getRequestURI()))
                        .header("Content-Type", "application/json")
                        .method(exchange.getRequestMethod(), HttpRequest.BodyPublishers.ofByteArray(body)).build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                exchange.sendResponseHeaders(response.statusCode(), response.body().length);
                exchange.getResponseBody().write(response.body());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            String system = "You are the Order Support Assistant.";
            String question = "Where is my order 1042?";

            new OllamaModelClient("http://127.0.0.1:11435", "gemma4:e2b", 8192).chat(ModelRequest.of(
                    List.of(Message.system(system), Message.user(question)), List.of(OrderToolSpecs.GET_ORDER_STATUS),
                    GenerationOptions.ANSWER));

            var tool = ToolSpecification.fromJson(JSON.writeValueAsString(OrderToolSpecs.GET_ORDER_STATUS));
            var request = ChatRequest.builder().messages(SystemMessage.from(system), UserMessage.from(question))
                    .toolSpecifications(tool).build();
            var defaults = OllamaChatModel.builder().baseUrl("http://127.0.0.1:11435").modelName("gemma4:e2b").build();
            var configured = OllamaChatModel.builder().baseUrl("http://127.0.0.1:11435").modelName("gemma4:e2b")
                    .think(false).numCtx(8192).temperature(0.0).numPredict(400).build();
            for (var model : List.of(defaults, configured)) {
                long started = System.nanoTime();
                var response = model.chat(request);
                System.out.printf("%s: %d prompt, %d output tokens, %d ms, tool calls %s, text %s%n",
                        model == defaults ? "langchain4j defaults" : "langchain4j configured",
                        response.tokenUsage().inputTokenCount(), response.tokenUsage().outputTokenCount(),
                        (System.nanoTime() - started) / 1_000_000, response.aiMessage().toolExecutionRequests(),
                        response.aiMessage().text());
            }
        } finally {
            server.stop(0);
        }
        System.out.println("hand-built: " + BODIES.get(0));
        System.out.println("langchain4j defaults: " + BODIES.get(1).replaceAll("\\s+", " "));
        System.out.println("langchain4j configured: " + BODIES.get(2).replaceAll("\\s+", " "));
    }
}
