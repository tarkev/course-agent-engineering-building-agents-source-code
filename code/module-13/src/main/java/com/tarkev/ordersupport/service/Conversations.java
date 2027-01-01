package com.tarkev.ordersupport.service;

import com.tarkev.ordersupport.conversation.Conversation;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Scope;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Conversations in PostgreSQL, read per request: any instance continues any conversation, and a restart loses none. */
public final class Conversations {
    private final JdbcClient jdbc;
    private final int historyTokenBudget;
    private final Tracer tracer;

    public Conversations(JdbcClient jdbc, int historyTokenBudget, Tracer tracer) {
        this.jdbc = jdbc;
        this.historyTokenBudget = historyTokenBudget;
        this.tracer = tracer;
    }

    /** The conversation with its earlier turns, started for this customer if new; empty if it belongs to someone else. */
    public Optional<Conversation> of(String conversationId, String customerId) {
        Span span = tracer.spanBuilder("conversation.load").startSpan();
        try (Scope ignored = span.makeCurrent()) {
            jdbc.sql("insert into conversation (id, customer_id) values (?, ?) on conflict (id) do nothing")
                    .params(conversationId, customerId).update();
            String owner = jdbc.sql("select customer_id from conversation where id = ?").param(conversationId)
                    .query(String.class).single();
            if (!owner.equals(customerId)) {
                span.setAttribute("conversation.owner_mismatch", true);
                return Optional.empty();
            }
            var conversation = new Conversation(historyTokenBudget);
            jdbc.sql("select question, answer from conversation_turn where conversation_id = ? order by id")
                    .param(conversationId)
                    .query(rows -> {
                        conversation.record(rows.getString("question"), rows.getString("answer"));
                    });
            span.setAttribute("conversation.turns_loaded", conversation.turnCount());
            return Optional.of(conversation);
        } finally {
            span.end();
        }
    }

    /** Stores the turns this request added, from turn {@code before} on. */
    public void saveTurns(String conversationId, Conversation conversation, int before) {
        for (int i = before; i < conversation.turnCount(); i++) {
            var turn = conversation.turn(i);
            jdbc.sql("insert into conversation_turn (conversation_id, question, answer) values (?, ?, ?)")
                    .params(conversationId, turn.get(0).content(), turn.get(1).content()).update();
        }
    }
}
