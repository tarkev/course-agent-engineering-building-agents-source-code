package com.tarkev.ordersupport.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import com.tarkev.ordersupport.tools.ToolSpec;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class FallbackModelClientTest {
    private final AtomicInteger primaryCalls = new AtomicInteger();
    private final ModelClient rateLimited = request -> {
        primaryCalls.incrementAndGet();
        throw new ModelCallFailed(429, "too many requests", null);
    };
    private final ModelClient secondary = request -> new ModelClient.Reply(Message.assistant("ok"), "qwen3:8b", 10, 2, "stop", 0);
    private final ModelRequest request = ModelRequest.of(List.of(Message.user("Where is order 1042?")), List.of(),
            GenerationOptions.ANSWER);

    @Test
    void aRateLimitIsNotRetriedAndThreeFailuresSkipThePrimaryUntilTheCoolDownEnds() {
        var clock = new MutableClock();
        var client = new FallbackModelClient(new ResilientModelClient(rateLimited, Duration.ofSeconds(10), 2), secondary,
                r -> true, 3, Duration.ofSeconds(30), clock);

        for (int i = 0; i < 5; i++) {
            assertEquals("qwen3:8b", client.chat(request).model());
        }
        assertEquals(3, primaryCalls.get());   // one attempt each, then the circuit is open

        clock.now = clock.now.plusSeconds(31);
        client.chat(request);
        assertEquals(4, primaryCalls.get());   // one trial after the cool-down, which opens it again
        client.chat(request);
        assertEquals(4, primaryCalls.get());
    }

    @Test
    void aRequestTheFallbackMayNotTakeFailsAsUnavailable() {
        var client = new FallbackModelClient(new ResilientModelClient(rateLimited, Duration.ofSeconds(10), 2), secondary,
                r -> r.tools().isEmpty(), 3, Duration.ofSeconds(30), new MutableClock());
        var write = ModelRequest.of(List.of(Message.user("Cancel order 1043.")),
                List.of(new ToolSpec("cancel_order", "Cancels an order.", Map.of())), GenerationOptions.ANSWER);

        assertThrows(ModelUnavailable.class, () -> client.chat(write));
        assertEquals("qwen3:8b", client.chat(request).model());
    }

    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-10-28T10:00:00Z");

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    @Test
    void afterTheCoolDownOneCallTriesThePrimaryWhileTheOthersUseTheFallback() throws Exception {
        var clock = new MutableClock();
        var trialStarted = new CountDownLatch(1);
        var release = new Semaphore(0);
        var hanging = new AtomicBoolean();
        ModelClient primary = request -> {
            primaryCalls.incrementAndGet();
            if (hanging.get()) {
                trialStarted.countDown();
                release.acquireUninterruptibly();
            }
            throw new ModelUnavailable("timeout", null);
        };
        var client = new FallbackModelClient(primary, secondary, r -> true, 3, Duration.ofSeconds(30), clock);
        for (int i = 0; i < 3; i++) {
            client.chat(request);
        }
        clock.now = clock.now.plusSeconds(31);
        hanging.set(true);
        var trial = Thread.ofVirtual().start(() -> client.chat(request));
        trialStarted.await();

        assertEquals("qwen3:8b", client.chat(request).model());   // not a second wait on the hanging primary
        assertEquals(4, primaryCalls.get());
        release.release();
        trial.join();
    }
}
