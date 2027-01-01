package com.tarkev.ordersupport.experiments;

import com.pgvector.PGvector;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

/**
 * Nearest neighbours among n random unit vectors of 768 dimensions: in Java, exactly in PostgreSQL, and through
 * pgvector's HNSW index, which is approximate. Random vectors are harder for HNSW than text embeddings are.
 */
public final class VectorStoreExperiment {
    static final int DIMENSIONS = 768;
    static final int QUERIES = 100;
    static final int K = 10;

    public static void main(String[] args) throws SQLException {
        int n = args.length > 0 ? Integer.parseInt(args[0]) : 10_000;
        var random = new Random(42);
        var vectors = IntStream.range(0, n).mapToObj(i -> unit(random)).toList();
        var queries = IntStream.range(0, QUERIES).mapToObj(i -> unit(random)).toList();

        long start = System.nanoTime();
        var exact = queries.stream().map(q -> nearestInJava(vectors, q)).toList();
        System.out.printf("%,d vectors%n  in Java, exact:                  %5.2f ms per query%n", n, perQuery(start));

        try (var db = DriverManager.getConnection("jdbc:postgresql://localhost:25432/assistant", "assistant", "assistant")) {
            execute(db, "drop table if exists vector_experiment");
            // a category per vector, one in ten each, to filter on as a query by customer or document would
            execute(db, "create table vector_experiment (id int primary key, category int, embedding vector(768))");
            db.setAutoCommit(false);
            try (var insert = db.prepareStatement("insert into vector_experiment values (?, ?, ?)")) {
                for (int i = 0; i < n; i++) {
                    insert.setInt(1, i);
                    insert.setInt(2, i % 10);
                    insert.setObject(3, new PGvector(vectors.get(i)));
                    insert.addBatch();
                }
                insert.executeBatch();
            }
            db.commit();
            db.setAutoCommit(true);
            execute(db, "analyze vector_experiment");

            start = System.nanoTime();
            for (float[] q : queries) {
                nearestInDatabase(db, q, "");
            }
            System.out.printf("  PostgreSQL, exact:               %5.2f ms per query%n", perQuery(start));

            start = System.nanoTime();
            execute(db, "create index on vector_experiment using hnsw (embedding vector_cosine_ops)");
            System.out.printf("  HNSW index built in             %5d ms%n", (System.nanoTime() - start) / 1_000_000);
            for (int efSearch : List.of(40, 200)) {
                // ef_search: how many candidates the index walk keeps; 40 is pgvector's default
                execute(db, "set hnsw.ef_search = " + efSearch);
                start = System.nanoTime();
                var approximate = new ArrayList<List<Integer>>();
                for (float[] q : queries) {
                    approximate.add(nearestInDatabase(db, q, ""));
                }
                double perQuery = perQuery(start);
                double recall = IntStream.range(0, QUERIES).mapToDouble(i -> {
                    var found = new HashSet<>(approximate.get(i));
                    found.retainAll(exact.get(i));
                    return found.size() / (double) K;
                }).average().orElse(0);
                System.out.printf("  PostgreSQL, HNSW, ef_search %3d: %5.2f ms per query, recall@%d %.2f%n",
                        efSearch, perQuery, K, recall);
            }
            // the ten nearest in categories 0 and 1, a fifth of the rows: the planner keeps the index for this
            // filter and applies it to what the index walk found, unless the scan is iterative
            var exactInCategory = queries.stream().map(q -> nearestInJava(vectors, q, 2)).toList();
            execute(db, "set hnsw.ef_search = 40");
            for (String scan : List.of("off", "relaxed_order")) {
                execute(db, "set hnsw.iterative_scan = " + scan);
                start = System.nanoTime();
                var filtered = new ArrayList<List<Integer>>();
                for (float[] q : queries) {
                    filtered.add(nearestInDatabase(db, q, "where category < 2"));
                }
                double perQuery = perQuery(start);
                double returned = filtered.stream().mapToInt(List::size).average().orElse(0);
                double recall = IntStream.range(0, QUERIES).mapToDouble(i -> {
                    var found = new HashSet<>(filtered.get(i));
                    found.retainAll(exactInCategory.get(i));
                    return found.size() / (double) K;
                }).average().orElse(0);
                System.out.printf("  filtered, iterative scan %-13s %5.2f ms per query, %.1f of %d rows, recall@%d %.2f%n",
                        scan + ":", perQuery, returned, K, K, recall);
            }
            execute(db, "drop table vector_experiment");
        }
    }

    static List<Integer> nearestInJava(List<float[]> vectors, float[] query) {
        return nearestInJava(vectors, query, -1);
    }

    /** The exact k nearest, of all vectors or of the categories below {@code categories} (-1 for all). */
    static List<Integer> nearestInJava(List<float[]> vectors, float[] query, int categories) {
        var scores = new double[vectors.size()];
        for (int i = 0; i < scores.length; i++) {
            scores[i] = dot(vectors.get(i), query);   // unit vectors: the dot product is the cosine
        }
        return IntStream.range(0, scores.length).filter(i -> categories < 0 || i % 10 < categories).boxed()
                .sorted(Comparator.comparingDouble(i -> -scores[i])).limit(K).toList();
    }

    static List<Integer> nearestInDatabase(Connection db, float[] query, String where) throws SQLException {
        try (var select = db.prepareStatement("select id from vector_experiment " + where
                + " order by embedding <=> ? limit ?")) {
            select.setObject(1, new PGvector(query));
            select.setInt(2, K);
            var ids = new ArrayList<Integer>();
            try (var rows = select.executeQuery()) {
                while (rows.next()) {
                    ids.add(rows.getInt(1));
                }
            }
            return ids;
        }
    }

    static float[] unit(Random random) {
        var v = new float[DIMENSIONS];
        double norm = 0;
        for (int i = 0; i < DIMENSIONS; i++) {
            v[i] = (float) random.nextGaussian();
            norm += v[i] * v[i];
        }
        for (int i = 0; i < DIMENSIONS; i++) {
            v[i] /= (float) Math.sqrt(norm);
        }
        return v;
    }

    static double dot(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    static double perQuery(long start) {
        return (System.nanoTime() - start) / 1e6 / QUERIES;
    }

    static void execute(Connection db, String sql) throws SQLException {
        try (var statement = db.createStatement()) {
            statement.execute(sql);
        }
    }
}
