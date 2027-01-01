package com.tarkev.ordersupport.experiments;

import com.sun.net.httpserver.HttpServer;
import com.tarkev.ordersupport.classification.Classification;
import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.Sample;
import com.tarkev.ordersupport.model.OllamaModelClient;
import com.tarkev.ordersupport.prompts.Prompt;
import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;
import io.opentelemetry.api.trace.TracerProvider;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;

/** The classification of Module 2 by the hand-built classifier and by a LangChain4j AI service, on the same sample. */
public final class AiServiceExperiment {
    /** The whole declaration of the AI service: LangChain4j generates the implementation. */
    interface SupportClassifier {
        @UserMessage("Customer message:\n<<<\n{{message}}\n>>>")
        Classification classify(@V("message") String message);
    }

    static final List<String> BODIES = new ArrayList<>();
    static final Pattern FOUR_DIGITS = Pattern.compile("\\b[0-9]{4}\\b");

    public static void main(String[] args) throws IOException {
        var proxy = recordingProxy();
        try {
            var samples = Sample.load(Path.of("data/support-requests.json"));
            var prompt = Prompt.load("classify-json", 1);
            var tracer = TracerProvider.noop().get("experiment");
            var handBuilt = new ModelClassifier(new OllamaModelClient("http://127.0.0.1:11437", "gemma4:e2b", 8192), prompt, tracer);
            run("hand-built ModelClassifier", samples, message -> handBuilt.classify(message).outcome()
                    instanceof com.tarkev.ordersupport.classification.ClassificationOutcome.Valid valid ? valid.classification() : null);
            for (boolean schema : List.of(false, true)) {
                var builder = OllamaChatModel.builder().baseUrl("http://127.0.0.1:11437").modelName("gemma4:e2b")
                        .think(false).numCtx(8192).temperature(0.0).numPredict(64);
                if (schema) {
                    builder.supportedCapabilities(Capability.RESPONSE_FORMAT_JSON_SCHEMA);
                }
                var service = AiServices.builder(SupportClassifier.class).chatModel(builder.build())
                        .systemMessage(prompt.text()).build();
                run(schema ? "AI service, JSON schema" : "AI service, no schema capability", samples, service::classify);
            }
        } finally {
            proxy.stop(0);
        }
        System.out.println("hand-built request: " + BODIES.get(0).replaceAll("\\s+", " "));
        System.out.println("AI service, no schema: " + BODIES.get(20).replaceAll("\\s+", " "));
        System.out.println("AI service, schema: " + BODIES.get(40).replaceAll("\\s+", " "));
    }

    static void run(String name, List<Sample> samples, Function<String, Classification> classify) {
        int right = 0, idRight = 0, failed = 0, idNotInMessage = 0;
        for (Sample sample : samples) {
            Classification result;
            try {
                result = classify.apply(sample.text());
            } catch (RuntimeException e) {
                result = null;
            }
            if (result == null || result.category() == null) {
                failed++;
                continue;
            }
            var matcher = FOUR_DIGITS.matcher(sample.text());
            String expectedId = matcher.find() ? matcher.group() : null;
            right += result.category() == sample.label() ? 1 : 0;
            idRight += Objects.equals(expectedId, result.orderId()) ? 1 : 0;
            if (result.orderId() != null && !sample.text().contains(result.orderId())) {
                idNotInMessage++;
                System.out.printf("    %s invented order id %s for: %s%n", sample.id(), result.orderId(), sample.text());
            }
            if (result.category() != sample.label()) {
                System.out.printf("    %s %s -> %s%n", sample.id(), sample.label(), result.category());
            }
        }
        System.out.printf("%-34s category %2d/%d, order id %2d/%d, failed %d, order id not in the message %d%n", name, right,
                samples.size(), idRight, samples.size(), failed, idNotInMessage);
    }

    static HttpServer recordingProxy() throws IOException {
        var upstream = HttpClient.newHttpClient();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 11437), 0);
        server.createContext("/", exchange -> {
            byte[] body = exchange.getRequestBody().readAllBytes();
            BODIES.add(new String(body));
            try {
                var response = upstream.send(HttpRequest.newBuilder(URI.create("http://localhost:11434" + exchange.getRequestURI()))
                        .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(body)).build(),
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
        return server;
    }
}
