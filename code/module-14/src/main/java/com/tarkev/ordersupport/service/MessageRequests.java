package com.tarkev.ordersupport.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Messages under the id the chat backend chose (its Idempotency-Key): a retry after a timeout finds the first
 * attempt instead of running the assistant again, and the answer can be fetched after the caller gave up.
 */
public final class MessageRequests {
    /** What a message id found: nothing yet (run it), an answer, or an attempt that is still running. */
    public sealed interface Claim {
        record Run() implements Claim {
        }

        record Answered(String text, String traceId) implements Claim {
        }

        record Running() implements Claim {
        }
    }

    private final JdbcClient jdbc;
    private final Duration abandonedAfter;

    /** An attempt running longer than {@code abandonedAfter} belongs to an instance that died; a retry takes it over. */
    public MessageRequests(JdbcClient jdbc, Duration abandonedAfter) {
        this.jdbc = jdbc;
        this.abandonedAfter = abandonedAfter;
    }

    public Claim claim(String conversationId, String messageId) {
        int inserted = jdbc.sql("insert into message_request (conversation_id, message_id) values (?, ?) on conflict do nothing")
                .params(conversationId, messageId).update();
        if (inserted == 1) {
            return new Claim.Run();
        }
        int takenOver = jdbc.sql("""
                        update message_request set started_at = now()
                        where conversation_id = ? and message_id = ? and answer is null
                          and started_at < now() - make_interval(secs => ?)""")
                .params(conversationId, messageId, abandonedAfter.toSeconds()).update();
        if (takenOver == 1) {
            return new Claim.Run();
        }
        return jdbc.sql("select answer, trace_id from message_request where conversation_id = ? and message_id = ?")
                .params(conversationId, messageId).query(MessageRequests::claimOf).optional()
                .orElse(new Claim.Run());
    }

    /** The answer to a message, for its own customer only; another customer's message looks like one that does not exist. */
    public Optional<Claim> find(String conversationId, String messageId, String customerId) {
        return jdbc.sql("""
                        select r.answer, r.trace_id from message_request r join conversation c on c.id = r.conversation_id
                        where r.conversation_id = ? and r.message_id = ? and c.customer_id = ?""")
                .params(conversationId, messageId, customerId).query(MessageRequests::claimOf).optional();
    }

    public void answered(String conversationId, String messageId, String text, String traceId) {
        jdbc.sql("update message_request set answer = ?, trace_id = ? where conversation_id = ? and message_id = ?")
                .params(text, traceId, conversationId, messageId).update();
    }

    /** The attempt failed without an answer: the next retry runs the message again. */
    public void release(String conversationId, String messageId) {
        jdbc.sql("delete from message_request where conversation_id = ? and message_id = ? and answer is null")
                .params(conversationId, messageId).update();
    }

    private static Claim claimOf(ResultSet row, int number) throws SQLException {
        String answer = row.getString("answer");
        return answer == null ? new Claim.Running() : new Claim.Answered(answer, row.getString("trace_id"));
    }
}
