package com.tarkev.ordersupport.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ResilientModelClientTest {
    private final ModelRequest request = ModelRequest.of(List.of(Message.user("Where is order 1042?")), List.of(),
            GenerationOptions.ANSWER);
    private final ModelClient.Reply ok = new ModelClient.Reply(Message.assistant("Shipped."), "scripted", 10, 2, "stop", 0);
    private final AtomicInteger calls = new AtomicInteger();

    @Test
    void retriesAFailureThatMayPassOnce() {
        ModelClient flaky = r -> {
            if (calls.incrementAndGet() == 1) {
                throw new ModelCallFailed(503, "busy", null);
            }
            return ok;
        };
        assertEquals(ok, new ResilientModelClient(flaky, Duration.ofSeconds(1), 2).chat(request));
        assertEquals(2, calls.get());
    }

    @Test
    void doesNotRetryAFailureThatWillNotPass() {
        ModelClient missing = r -> {
            calls.incrementAndGet();
            throw new ModelCallFailed(404, "model not found", null);
        };
        var e = assertThrows(ModelUnavailable.class, () -> new ResilientModelClient(missing, Duration.ofSeconds(1), 2).chat(request));
        assertEquals("status_404", e.reason());
        assertEquals(1, calls.get());
    }

    @Test
    void givesUpOnACallThatHangs() {
        ModelClient hanging = r -> {
            calls.incrementAndGet();
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ok;
        };
        var e = assertThrows(ModelUnavailable.class, () -> new ResilientModelClient(hanging, Duration.ofMillis(100), 2).chat(request));
        assertEquals("timeout", e.reason());
        assertEquals(2, calls.get());
    }
}
