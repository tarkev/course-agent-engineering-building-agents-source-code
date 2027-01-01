package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.experiments.ChunkingExperiment.Question;
import com.tarkev.ordersupport.retrieval.Chunking;
import com.tarkev.ordersupport.retrieval.OllamaEmbeddings;
import com.tarkev.ordersupport.retrieval.PolicyDocument;
import com.tarkev.ordersupport.retrieval.PolicyIndex;
import com.tarkev.ordersupport.retrieval.PolicyIndex.Hit;
import io.opentelemetry.api.trace.TracerProvider;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;

/** The fourteen questions of 9.06 and six that turn on one exact term, searched by meaning, by words, and both. */
public final class RetrievalKindsExperiment {
    interface Search {
        List<Hit> find(String query) throws SQLException;
    }

    static final List<Question> EXACT_TERMS = List.of(
            new Question("How long does a PayPal refund take?", "PayPal 1 business day"),
            new Question("Do you deliver to parcel lockers?", "post office boxes or parcel lockers"),
            new Question("Who pays customs for the UK?", "Customs duties for Switzerland and the United Kingdom"),
            new Question("Can I cancel a personalised mug?", "Personalised items are made for you"),
            new Question("Can I send back a gift card?", "gift cards cannot be returned"),
            new Question("I got a blue kettle instead of a red one.", "send the right item and a return label"));

    public static void main(String[] args) throws Exception {
        var database = SemanticSearchExperiment.database();
        var embeddings = new OllamaEmbeddings(System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434"),
                "embeddinggemma");
        var index = new PolicyIndex(database, embeddings, Chunking.BY_SECTION, TracerProvider.noop().get("x"));
        index.refresh(PolicyDocument.loadAll(Path.of("policies")));
        var questions = new ArrayList<>(ChunkingExperiment.QUESTIONS);
        questions.addAll(EXACT_TERMS);
        report("semantic", questions, query -> index.search(query, 3));
        report("lexical", questions, query -> lexical(database, query, 3));
        report("hybrid", questions, query -> hybrid(index, database, query, 3));
    }

    /** Chunks ranked by the words they share with the query, stemmed by PostgreSQL's English configuration. */
    static List<Hit> lexical(DataSource database, String query, int k) throws SQLException {
        try (var db = database.getConnection(); var select = db.prepareStatement("""
                select document || '#' || section, content, ts_rank(to_tsvector('english', content), words)
                from policy_chunk, cast(replace(cast(plainto_tsquery('english', ?) as text), '&', '|') as tsquery) words
                where to_tsvector('english', content) @@ words and embedding_model = 'embeddinggemma'
                order by 3 desc limit ?""")) {
            select.setString(1, query);   // the words joined with OR, so that a chunk needs only some of them
            select.setInt(2, k);
            var hits = new ArrayList<Hit>();
            try (var rows = select.executeQuery()) {
                while (rows.next()) {
                    hits.add(new Hit(rows.getString(1), rows.getString(2), rows.getDouble(3)));
                }
            }
            return hits;
        }
    }

    /** Reciprocal rank fusion: each list gives a chunk 1 / (60 + rank); ranks, because the two scores share no scale. */
    static List<Hit> hybrid(PolicyIndex index, DataSource database, String query, int k) throws SQLException {
        var fused = new LinkedHashMap<String, Double>();
        var texts = new HashMap<String, String>();
        for (List<Hit> ranked : List.of(index.search(query, 10), lexical(database, query, 10))) {
            for (int rank = 0; rank < ranked.size(); rank++) {
                fused.merge(ranked.get(rank).id(), 1.0 / (60 + rank + 1), Double::sum);
                texts.put(ranked.get(rank).id(), ranked.get(rank).text());
            }
        }
        return fused.entrySet().stream().sorted(Map.Entry.<String, Double>comparingByValue().reversed()).limit(k)
                .map(e -> new Hit(e.getKey(), texts.get(e.getKey()), e.getValue())).toList();
    }

    static void report(String kind, List<Question> questions, Search search) throws SQLException {
        int first = 0;
        int inThree = 0;
        int exactFirst = 0;
        var misses = new ArrayList<String>();
        for (Question question : questions) {
            var hits = search.find(question.text());
            boolean top = !hits.isEmpty() && question.answeredBy(hits.getFirst().text());
            first += top ? 1 : 0;
            exactFirst += top && EXACT_TERMS.contains(question) ? 1 : 0;
            if (hits.stream().anyMatch(hit -> question.answeredBy(hit.text()))) {
                inThree++;
            } else {
                misses.add(question.text() + " -> " + hits.stream().map(Hit::id).toList());
            }
        }
        System.out.printf("%-9s answer first %2d/%d (exact-term questions %d/%d), in top 3 %2d/%d%n", kind, first,
                questions.size(), exactFirst, EXACT_TERMS.size(), inThree, questions.size());
        misses.forEach(miss -> System.out.println("    missed: " + miss));
    }
}
