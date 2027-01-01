package com.tarkev.ordersupport.returns;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.refunds.RefundRequests;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReturnFlowTest {
    /** A carrier that keeps one label per key and counts how often it was asked. */
    static final class KeyedCarrier implements Carrier {
        final Map<String, String> labels = new HashMap<>();
        int calls;

        public String issueLabel(String key, String orderId) {
            calls++;
            return labels.computeIfAbsent(key, k -> "LBL-" + orderId + "-" + labels.size());
        }
    }

    @TempDir
    Path directory;
    private final Clock clock = Clock.fixed(Instant.parse("2026-10-27T09:00:00Z"), ZoneOffset.UTC);
    private final InMemoryOrders orders = new InMemoryOrders();
    private final RefundRequests refunds = new RefundRequests();
    private final KeyedCarrier carrier = new KeyedCarrier();

    private ReturnFlow flow() {
        return new ReturnFlow(new CheckpointStore(directory), carrier, orders, refunds, clock);
    }

    @Test
    void aReturnGoesFromRequestToRefundOneStepAtATime() {
        var flow = flow();
        assertEquals(ReturnCase.Status.LABEL_SENT, flow.start("R-1", "1044", "C-100").status());
        assertEquals(ReturnCase.Status.PARCEL_RECEIVED, flow.parcelReceived("R-1").status());
        assertEquals(ReturnCase.Status.REFUNDED, flow.inspected("R-1", true).status());
        assertEquals(8990, refunds.all().getFirst().amountCents());
        assertEquals(ReturnCase.Status.CLOSED, flow.resumeAll().getFirst().status());
    }

    @Test
    void aCrashBetweenTheLabelAndTheSaveRepeatsTheStepAndTheKeyKeepsOneLabel() {
        var first = flow();
        first.crashBeforeSaving(ReturnFlow.CrashPoint.AFTER_LABEL_BEFORE_SAVE);
        assertThrows(IllegalStateException.class, () -> first.start("R-2", "1044", "C-100"));

        var afterRestart = flow();
        assertEquals(ReturnCase.Status.LABEL_SENT, afterRestart.resumeAll().getFirst().status());
        assertEquals(2, carrier.calls);
        assertEquals(1, carrier.labels.size());
    }

    @Test
    void aCrashBetweenTheRefundAndTheSaveRefundsOnce() {
        var first = flow();
        first.start("R-3", "1044", "C-100");
        first.parcelReceived("R-3");
        first.crashBeforeSaving(ReturnFlow.CrashPoint.AFTER_REFUND_BEFORE_SAVE);
        assertThrows(IllegalStateException.class, () -> first.inspected("R-3", true));

        flow().resumeAll();
        assertEquals(1, refunds.all().size());
    }

    @Test
    void twoResumersCannotBothSaveTheSameVersion() {
        var store = new CheckpointStore(directory);
        var opened = ReturnCase.open("R-4", "1044", "C-100", clock.instant());
        store.save(opened);
        var one = opened.next(ReturnCase.Status.LABEL_SENT, "LBL-a", null, clock.instant());
        var other = opened.next(ReturnCase.Status.LABEL_SENT, "LBL-b", null, clock.instant());
        store.save(one);
        assertFalse(store.save(other));
    }
}
