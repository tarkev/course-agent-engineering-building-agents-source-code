package com.tarkev.ordersupport.retrieval;

import com.pgvector.PGvector;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeSet;
import javax.sql.DataSource;

/** The policy chunks with their vectors in PostgreSQL: derived state, rebuilt from the documents when they change. */
public final class PolicyIndex {
    public record Hit(String id, String text, double score) {
    }

    private final DataSource database;
    private final Embeddings embeddings;
    private final Chunking chunking;
    private final Tracer tracer;

    public PolicyIndex(DataSource database, Embeddings embeddings, Chunking chunking, Tracer tracer) {
        this.database = database;
        this.embeddings = embeddings;
        this.chunking = chunking;
        this.tracer = tracer;
    }

    /** Re-embeds every document whose chunks or embedding model changed, one transaction per document. */
    public int refresh(List<PolicyDocument> documents) throws SQLException {
        int embedded = 0;
        try (Connection db = database.getConnection()) {
            db.setAutoCommit(false);
            for (PolicyDocument document : documents) {
                var chunks = chunking.split(document);
                String hash = hash(embeddings.model() + "\n" + chunks);
                try (var same = db.prepareStatement("select 1 from policy_chunk where document = ? and content_hash = ?")) {
                    same.setString(1, document.id());
                    same.setString(2, hash);
                    if (same.executeQuery().next()) {
                        continue;
                    }
                }
                try (var delete = db.prepareStatement("delete from policy_chunk where document = ?");
                        var insert = db.prepareStatement("insert into policy_chunk (document, section, content, "
                                + "content_hash, embedding_model, embedding) values (?, ?, ?, ?, ?, ?)")) {
                    delete.setString(1, document.id());
                    delete.executeUpdate();
                    for (PolicyChunk chunk : chunks) {
                        insert.setString(1, chunk.document());
                        insert.setString(2, chunk.section());
                        insert.setString(3, chunk.text());
                        insert.setString(4, hash);
                        insert.setString(5, embeddings.model());
                        insert.setObject(6, new PGvector(embed(chunk.text(), Embeddings.Purpose.DOCUMENT)));
                        insert.executeUpdate();
                        embedded++;
                    }
                }
                db.commit();
            }
        }
        return embedded;
    }

    /** The k chunks closest to the query by cosine distance, from vectors of the current embedding model only. */
    public List<Hit> search(String query, int k) throws SQLException {
        Span span = tracer.spanBuilder("retrieval.search").setAttribute("retrieval.kind", "semantic")
                .setAttribute("retrieval.k", k).startSpan();
        try (Scope ignored = span.makeCurrent(); Connection db = database.getConnection();
                var select = db.prepareStatement("""
                        select document, section, content, 1 - (embedding <=> ?) as score, indexed_at from policy_chunk
                        where embedding_model = ? order by embedding <=> ? limit ?""")) {
            var vector = new PGvector(embed(query, Embeddings.Purpose.QUERY));
            select.setObject(1, vector);
            select.setString(2, embeddings.model());
            select.setObject(3, vector);
            select.setInt(4, k);
            var hits = new ArrayList<Hit>();
            var indexed = new TreeSet<String>();
            try (var rows = select.executeQuery()) {
                while (rows.next()) {
                    var chunk = new PolicyChunk(rows.getString(1), rows.getString(2), rows.getString(3));
                    hits.add(new Hit(chunk.id(), chunk.text(), rows.getDouble(4)));
                    // when the text the model will read entered the index: a release that changed it shows here
                    indexed.add(chunk.document() + "@" + rows.getTimestamp(5).toInstant().truncatedTo(ChronoUnit.SECONDS));
                }
            }
            span.setAttribute("retrieval.results", hits.stream().map(Hit::id).toList().toString());
            span.setAttribute("retrieval.indexed_at", String.join(", ", indexed));
            span.setAttribute("retrieval.top_score", hits.isEmpty() ? 0 : hits.getFirst().score());
            return hits;
        } finally {
            span.end();
        }
    }

    private float[] embed(String text, Embeddings.Purpose purpose) {
        Span span = tracer.spanBuilder("embedding.call").setAttribute("embedding.model", embeddings.model())
                .setAttribute("embedding.purpose", purpose.name()).setAttribute("embedding.input_chars", text.length())
                .startSpan();
        try (Scope ignored = span.makeCurrent()) {
            return embeddings.embed(text, purpose);
        } finally {
            span.end();
        }
    }

    static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Drops the chunks of every document not in the list: a policy deleted from the directory is not searched. */
    public int dropOthers(List<PolicyDocument> documents) throws SQLException {
        try (Connection db = database.getConnection();
                var gone = db.prepareStatement("delete from policy_chunk where not (document = any (?))")) {
            gone.setArray(1, db.createArrayOf("text", documents.stream().map(PolicyDocument::id).toArray()));
            return gone.executeUpdate();
        }
    }
}
