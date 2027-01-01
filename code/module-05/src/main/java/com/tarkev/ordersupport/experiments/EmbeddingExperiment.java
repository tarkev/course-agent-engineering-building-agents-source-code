package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.classification.Sample;
import com.tarkev.ordersupport.classification.SupportCategory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class EmbeddingExperiment {
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final URI EMBED = URI.create("http://localhost:11434/api/embed");
    private static final Map<SupportCategory, String> DEFINITIONS = Map.of(
            SupportCategory.ORDER_STATUS, "The customer asks where one of their orders is, or when it will ship or arrive.",
            SupportCategory.CANCELLATION, "The customer wants to cancel or stop one of their orders.",
            SupportCategory.REFUND, "The customer asks about money back, or a wrong or double charge, for their own order.",
            SupportCategory.DELIVERY_PROBLEM, "An order arrived damaged, incomplete or wrong, or was marked delivered but did not arrive.",
            SupportCategory.OTHER, "A general question about the shop's policies, or a request that is not about an order.");

    public static void main(String[] args) throws Exception {
        List<Sample> samples = Sample.load(Path.of("data/support-requests.json"));
        long started = System.nanoTime();
        JsonNode reply = embed(samples.stream().map(Sample::text).toList());
        double seconds = (System.nanoTime() - started) / 1e9;
        List<double[]> vectors = vectors(reply);
        System.out.printf("1. Embedded %d messages: %d dimensions, %d tokens, %.2f s%n", samples.size(),
                vectors.get(0).length, reply.path("prompt_eval_count").asInt(), seconds);

        System.out.println("2. Nearest labelled neighbour (each message left out of its own search)");
        int right = 0;
        for (int i = 0; i < samples.size(); i++) {
            int self = i;
            int nearest = IntStream.range(0, samples.size()).filter(j -> j != self)
                    .boxed().max(Comparator.comparingDouble(j -> cosine(vectors.get(self), vectors.get(j)))).orElseThrow();
            boolean ok = samples.get(nearest).label() == samples.get(i).label();
            right += ok ? 1 : 0;
            if (!ok) {
                System.out.printf("   %s %-16s nearest %s %-16s %.2f%n", samples.get(i).id(), samples.get(i).label(),
                        samples.get(nearest).id(), samples.get(nearest).label(), cosine(vectors.get(i), vectors.get(nearest)));
            }
        }
        System.out.printf("   %d/%d right%n", right, samples.size());

        System.out.println("3. Closest category definition");
        var categories = List.of(SupportCategory.values());
        List<double[]> definitions = vectors(embed(categories.stream().map(DEFINITIONS::get).toList()));
        right = 0;
        for (int i = 0; i < samples.size(); i++) {
            int self = i;
            int best = IntStream.range(0, categories.size()).boxed()
                    .max(Comparator.comparingDouble(c -> cosine(vectors.get(self), definitions.get(c)))).orElseThrow();
            boolean ok = categories.get(best) == samples.get(i).label();
            right += ok ? 1 : 0;
            if (!ok) {
                System.out.printf("   %s %-16s closest %-16s %.2f%n", samples.get(i).id(), samples.get(i).label(),
                        categories.get(best), cosine(vectors.get(i), definitions.get(best)));
            }
        }
        System.out.printf("   %d/%d right%n", right, samples.size());

        System.out.println("4. Similar words, different meaning");
        var pairs = List.of(List.of("Can you cancel my newsletter subscription?", "Please cancel order 1043."),
                List.of("Can you cancel my newsletter subscription?", "Stop the order, I found it cheaper elsewhere."),
                List.of("Where is my order 1042?", "Where is order 1043?"),
                List.of("Where is my order 1042?", "Wo ist meine Bestellung 1042?"));
        for (var pair : pairs) {
            var v = vectors(embed(pair));
            System.out.printf("   %.2f  %s | %s%n", cosine(v.get(0), v.get(1)), pair.get(0), pair.get(1));
        }
    }

    private static JsonNode embed(List<String> texts) throws Exception {
        String body = JSON.writeValueAsString(Map.of("model", "embeddinggemma", "input", texts));
        var request = HttpRequest.newBuilder(EMBED).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return JSON.readTree(HTTP.send(request, HttpResponse.BodyHandlers.ofString()).body());
    }

    private static List<double[]> vectors(JsonNode reply) {
        var out = new ArrayList<double[]>();
        for (JsonNode embedding : reply.path("embeddings")) {
            double[] vector = new double[embedding.size()];
            for (int i = 0; i < vector.length; i++) {
                vector[i] = embedding.get(i).asDouble();
            }
            out.add(vector);
        }
        return out;
    }

    static double cosine(double[] a, double[] b) {
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        return dot / Math.sqrt(normA * normB);
    }
}
