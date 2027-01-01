package com.tarkev.ordersupport.returns;

import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.refunds.RefundPolicy;
import com.tarkev.ordersupport.refunds.RefundRequest;
import com.tarkev.ordersupport.refunds.RefundRequests;
import java.time.Clock;
import java.util.List;

/**
 * The return flow by hand: each call does at most one step, and saves the case right after it. A crash between a side
 * effect and its save repeats the step on resume, so every side effect carries a key (6.03).
 */
public final class ReturnFlow {
    /** Where to stop on purpose, to rehearse a crash. */
    public enum CrashPoint { NONE, AFTER_LABEL_BEFORE_SAVE, AFTER_REFUND_BEFORE_SAVE }

    private final CheckpointStore store;
    private final Carrier carrier;
    private final OrderStore orders;
    private final RefundRequests refunds;
    private final Clock clock;
    private CrashPoint crashAt = CrashPoint.NONE;

    public ReturnFlow(CheckpointStore store, Carrier carrier, OrderStore orders, RefundRequests refunds, Clock clock) {
        this.store = store;
        this.carrier = carrier;
        this.orders = orders;
        this.refunds = refunds;
        this.clock = clock;
    }

    /** Rehearses a crash: the next time the flow reaches this point, it stops before saving. */
    public void crashBeforeSaving(CrashPoint point) {
        this.crashAt = point;
    }

    public ReturnCase start(String caseId, String orderId, String customerId) {
        var opened = ReturnCase.open(caseId, orderId, customerId, clock.instant());
        store.save(opened);
        return advance(caseId);
    }

    /** Runs the next automatic step of the case, if it has one: issuing the label, or refunding after an approval. */
    public ReturnCase advance(String caseId) {
        var current = store.load(caseId).orElseThrow();
        return switch (current.status()) {
            case REQUESTED -> {
                String label = carrier.issueLabel(caseId + ":label", current.orderId());
                crash(CrashPoint.AFTER_LABEL_BEFORE_SAVE);
                yield saved(current.next(ReturnCase.Status.LABEL_SENT, label, null, clock.instant()));
            }
            case INSPECTED -> {
                if (Boolean.TRUE.equals(current.approved())) {
                    var order = orders.find(current.orderId()).orElseThrow();
                    refunds.addIfFirst(new RefundRequest(caseId + ":refund", order.id(), current.customerId(),
                            order.totalCents(), "Return " + caseId + " received and approved", RefundPolicy.Decision.APPROVED));
                    crash(CrashPoint.AFTER_REFUND_BEFORE_SAVE);
                    yield saved(current.next(ReturnCase.Status.REFUNDED, current.label(), true, clock.instant()));
                }
                yield saved(current.next(ReturnCase.Status.CLOSED, current.label(), false, clock.instant()));
            }
            case REFUNDED -> saved(current.next(ReturnCase.Status.CLOSED, current.label(), true, clock.instant()));
            default -> current;
        };
    }

    /** Events from outside: the warehouse received the parcel; an inspector decided. */
    public ReturnCase parcelReceived(String caseId) {
        var current = store.load(caseId).orElseThrow();
        if (current.status() != ReturnCase.Status.LABEL_SENT) {
            return current;
        }
        return saved(current.next(ReturnCase.Status.PARCEL_RECEIVED, current.label(), null, clock.instant()));
    }

    public ReturnCase inspected(String caseId, boolean approved) {
        var current = store.load(caseId).orElseThrow();
        if (current.status() != ReturnCase.Status.PARCEL_RECEIVED) {
            return current;
        }
        saved(current.next(ReturnCase.Status.INSPECTED, current.label(), approved, clock.instant()));
        return advance(caseId);
    }

    /** After a restart: every case with an automatic step left is advanced. */
    public List<ReturnCase> resumeAll() {
        return store.all().stream()
                .filter(c -> c.status() == ReturnCase.Status.REQUESTED || c.status() == ReturnCase.Status.INSPECTED
                        || c.status() == ReturnCase.Status.REFUNDED)
                .map(c -> advance(c.caseId())).toList();
    }

    private ReturnCase saved(ReturnCase next) {
        if (!store.save(next)) {
            throw new IllegalStateException("case " + next.caseId() + " was saved by someone else; reload and retry");
        }
        return next;
    }

    private void crash(CrashPoint point) {
        if (crashAt == point) {
            crashAt = CrashPoint.NONE;
            throw new IllegalStateException("crashed at " + point);
        }
    }
}
