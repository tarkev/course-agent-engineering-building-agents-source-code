package com.tarkev.ordersupport.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.api.trace.TracerProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest(properties = "management.tracing.export.enabled=false")
class ConversationsTest {
    @Autowired
    JdbcClient jdbc;

    private final Tracer tracer = TracerProvider.noop().get("test");

    @Test
    void anotherInstanceContinuesTheConversationAndOnlyItsCustomerSeesIt() {
        var first = new Conversations(jdbc, 2000, tracer);
        var conversation = first.of("c-90", "C-100").orElseThrow();
        conversation.record("Where is my lamp, order 1044?", "Order 1044 was delivered on 2026-10-10.");
        first.saveTurns("c-90", conversation, 0);

        var second = new Conversations(jdbc, 2000, tracer);   // a second instance, or the first after a restart
        var continued = second.of("c-90", "C-100").orElseThrow();
        assertEquals(1, continued.turnCount());
        assertEquals("Where is my lamp, order 1044?", continued.turn(0).get(0).content());
        assertTrue(second.of("c-90", "C-200").isEmpty());
    }
}
