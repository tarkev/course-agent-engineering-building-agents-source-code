package com.tarkev.ordersupport.experiments;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * A nightly retention delete at 2,000 messages a day: 31 days of conversations (200 a day, 10 turns each)
 * in a schema of its own, then everything whose last turn is older than 30 days is deleted, two ways.
 */
public final class RetentionExperiment {
    static final String DATABASE = "jdbc:postgresql://localhost:25432/assistant";

    public static void main(String[] args) throws SQLException {
        try (var db = DriverManager.getConnection(DATABASE, "assistant", "assistant")) {
            populate(db);
            System.out.println("31 days: " + count(db, "conversation") + " conversations, "
                    + count(db, "conversation_turn") + " turns, " + size(db));
            timed(db, "delete where the newest turn is older than 30 days", """
                    delete from retention.conversation where id in (
                        select conversation_id from retention.conversation_turn
                        group by conversation_id having max(recorded_at) < now() - interval '30 days')""");
            System.out.println("  then: " + size(db));
            timed(db, "vacuum", "vacuum retention.conversation_turn");
            System.out.println("  then: " + size(db));
            timed(db, "vacuum full", "vacuum full retention.conversation_turn");
            System.out.println("  then: " + size(db));

            populate(db);
            // the time of the newest turn kept on the conversation, indexed, so the delete need not read every turn
            execute(db, "alter table retention.conversation add column last_turn_at timestamptz");
            execute(db, """
                    update retention.conversation c set last_turn_at = (select max(recorded_at)
                        from retention.conversation_turn t where t.conversation_id = c.id)""");
            execute(db, "create index on retention.conversation (last_turn_at)");
            timed(db, "delete by an indexed last_turn_at", """
                    delete from retention.conversation where last_turn_at < now() - interval '30 days'""");
            execute(db, "drop schema retention cascade");
        }
    }

    static void populate(Connection db) throws SQLException {
        execute(db, "drop schema if exists retention cascade");
        execute(db, "create schema retention");
        execute(db, "create table retention.conversation (like public.conversation including all)");
        execute(db, "create table retention.conversation_turn (like public.conversation_turn including all)");
        execute(db, """
                alter table retention.conversation_turn add foreign key (conversation_id)
                    references retention.conversation (id) on delete cascade""");
        execute(db, """
                insert into retention.conversation (id, customer_id, started_at)
                select 'c-' || d || '-' || n, 'C-' || (n % 5000), now() - make_interval(days => d, hours => 1)
                from generate_series(0, 30) d, generate_series(1, 200) n""");
        execute(db, """
                insert into retention.conversation_turn (conversation_id, question, answer, recorded_at)
                select c.id, repeat('q', 120), repeat('a', 180), c.started_at + make_interval(mins => t)
                from retention.conversation c, generate_series(1, 10) t""");
        execute(db, "analyze retention.conversation, retention.conversation_turn");
    }

    static void timed(Connection db, String what, String sql) throws SQLException {
        long start = System.nanoTime();
        int rows;
        try (var statement = db.createStatement()) {
            statement.execute(sql);
            rows = statement.getUpdateCount();
        }
        System.out.printf("%s: %d ms%s%n", what, (System.nanoTime() - start) / 1_000_000,
                rows > 0 ? ", " + rows + " conversations" : "");
    }

    static void execute(Connection db, String sql) throws SQLException {
        try (var statement = db.createStatement()) {
            statement.execute(sql);
        }
    }

    static long count(Connection db, String table) throws SQLException {
        try (var result = db.createStatement().executeQuery("select count(*) from retention." + table)) {
            result.next();
            return result.getLong(1);
        }
    }

    static String size(Connection db) throws SQLException {
        try (var result = db.createStatement().executeQuery(
                "select pg_size_pretty(pg_total_relation_size('retention.conversation_turn'))")) {
            result.next();
            return "turns table " + result.getString(1);
        }
    }
}
