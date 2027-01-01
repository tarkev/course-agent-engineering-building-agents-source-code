package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.TokenEstimate;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.Embeddings;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyChunk;
import com.tarkev.ordersupport.retrieval.PolicyDocument;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import io.opentelemetry.api.trace.TracerProvider;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Fourteen questions, four ways to cut the documents: is the sentence that answers in the first chunk, in the top 3? */
public final class ChunkingExperiment {
    /** A question and the words of each sentence that answers it; a chunk answers if it contains one of them. */
    record Question(String text, String... answers) {
        boolean answeredBy(String chunk) {
            return java.util.Arrays.stream(answers).anyMatch(chunk::contains);
        }
    }

    static final List<Question> QUESTIONS = List.of(
            new Question("When will I get my money back?", "card payments 3 to 5 business days"),
            new Question("I paid by invoice. How do I get my refund?", "the invoice is reduced instead"),
            new Question("Do you refund the shipping costs too?", "Shipping costs are refunded when"),
            new Question("How long do I have to send something back?", "within 30 days of delivery"),
            new Question("I bought a jacket in the sale three weeks ago. Can I still return it?",
                    "Items bought in a sale can be returned within 14 days"),
            new Question("Can I return earbuds I opened?", "opened earbuds"),
            new Question("Do I have to pay for sending a return?", "4.95 EUR is deducted from the refund"),
            new Question("When do I get the money for an item I sent back?", "We inspect returned items within 5",
                    "the money is paid back after the parcel"),
            new Question("Do you ship to Switzerland?", "to Switzerland and to the United Kingdom"),
            new Question("How much does delivery to Austria cost?", "Delivery to other countries costs 9.95 EUR"),
            new Question("The tracking says delivered but there is no parcel.", "mark a parcel delivered early"),
            new Question("My parcel arrived broken, what should I do?", "send us photos of the damage"),
            new Question("Can I still cancel after it has shipped?", "A shipped order cannot be cancelled"),
            new Question("When does the tracking link start working?", "Tracking starts within 24 hours"));

    /** Windows of a fixed size, cut wherever the count says, overlapping by a fifth. */
    static Chunking windows(int size) {
        return document -> {
            var chunks = new ArrayList<PolicyChunk>();
            String text = document.text();
            for (int start = 0, n = 0; start < text.length(); start += size * 4 / 5, n++) {
                chunks.add(new PolicyChunk(document.id(), "window " + n,
                        text.substring(start, Math.min(text.length(), start + size))));
            }
            return chunks;
        };
    }

    public static void main(String[] args) throws Exception {
        var ollama = new OllamaEmbeddings(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"),
                "embeddinggemma");
        var documents = PolicyDocument.loadAll(Path.of("policies"));
        var cuts = new LinkedHashMap<String, Chunking>();
        cuts.put("whole document", Chunking.WHOLE_DOCUMENT);
        cuts.put("windows of 300 characters", windows(300));
        cuts.put("sections, paragraph only", document -> Chunking.sections(document, false));
        cuts.put("sections, with title and heading", Chunking.BY_SECTION);
        for (Map.Entry<String, Chunking> cut : cuts.entrySet()) {
            // its own model name per cut, so each cut's vectors are searched only with each other
            Embeddings embeddings = new Embeddings() {
                public float[] embed(String text, Purpose purpose) {
                    return ollama.embed(text, purpose);
                }

                public String model() {
                    return "embeddinggemma, " + cut.getKey();
                }
            };
            var index = new PolicyIndex(SemanticSearchExperiment.database(), embeddings, cut.getValue(),
                    TracerProvider.noop().get("x"));
            index.refresh(documents);
            int first = 0;
            int inThree = 0;
            int tokens = 0;
            var misses = new ArrayList<String>();
            for (Question question : QUESTIONS) {
                var hits = index.search(question.text(), 3);
                first += question.answeredBy(hits.getFirst().text()) ? 1 : 0;
                boolean found = hits.stream().anyMatch(hit -> question.answeredBy(hit.text()));
                inThree += found ? 1 : 0;
                if (!found) {
                    misses.add(question.text() + " -> " + hits.stream().map(PolicyIndex.Hit::id).toList());
                }
                tokens += hits.stream().mapToInt(hit -> TokenEstimate.of(List.of(Message.user(hit.text())), List.of())).sum();
            }
            System.out.printf("%-34s answer first %2d/%d, in top 3 %2d/%d, %4d tokens per top 3%n", cut.getKey(),
                    first, QUESTIONS.size(), inThree, QUESTIONS.size(), tokens / QUESTIONS.size());
            misses.forEach(miss -> System.out.println("    missed: " + miss));
        }
    }
}
