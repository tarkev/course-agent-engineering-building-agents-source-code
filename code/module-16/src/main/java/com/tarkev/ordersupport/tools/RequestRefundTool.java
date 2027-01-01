package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.orders.OrderStore;
import com.tarkev.ordersupport.refunds.RefundPolicy;
import com.tarkev.ordersupport.refunds.RefundRequest;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.returns.Returns;
import io.opentelemetry.api.trace.Span;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class RequestRefundTool implements Tool {
    static final int MAX_REASON = 300;

    private final OrderStore orders;
    private final RefundRequests refunds;
    private final Clock clock;
    static final List<String> PROBLEMS = List.of("damaged_or_wrong", "not_arrived", "wrong_charge", "sending_back");
    private final Returns returns;

    public RequestRefundTool(OrderStore orders, RefundRequests refunds, Clock clock) {
        this(orders, refunds, clock, Returns.NONE);
    }

    public RequestRefundTool(OrderStore orders, RefundRequests refunds, Clock clock, Returns returns) {
        this.orders = orders;
        this.refunds = refunds;
        this.clock = clock;
        this.returns = returns;
    }

    @Override
    public ToolSpec spec() {
        return OrderToolSpecs.REQUEST_REFUND;
    }

    @Override
    public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
        String orderId = ToolArguments.orderId(arguments);
        String problem = ToolArguments.text(arguments, "problem", 20);
        if (!PROBLEMS.contains(problem)) {
            throw new InvalidArguments("problem must be one of " + String.join(", ", PROBLEMS) + ".");
        }
        String reason = ToolArguments.text(arguments, "reason", MAX_REASON);
        Span.current().setAttribute("refund.problem", problem);
        var found = orders.find(orderId).filter(order -> order.customerId().equals(context.customerId()));
        if (found.isEmpty()) {
            return ToolResults.message("not_found", "No order " + orderId + " was found for this customer.");
        }
        var order = found.get();
        if (!RefundPolicy.refundable(order)) {
            return ToolResults.message("not_refundable", "Order " + orderId + " has not been delivered yet ("
                    + order.status().name() + "), so it cannot be refunded. It may be possible to cancel it instead.");
        }
        if (problem.equals("sending_back")) {
            if (!RefundPolicy.returnable(order, LocalDate.now(clock))) {
                return ToolResults.message("outside_return_window", "Order " + orderId + " was delivered on "
                        + order.deliveredOn() + ". Returns are accepted within " + RefundPolicy.RETURN_DAYS
                        + " days of delivery, so it cannot be returned. A member of the support team can look at "
                        + "an exception.");
            }
            var opened = returns.start(orderId, context.customerId());
            if (opened.isPresent()) {
                Span.current().setAttribute("return.case_id", opened.get());
                return ToolResults.of("return_started", Map.of("orderId", orderId, "caseId", opened.get(), "message",
                        "A return is open for order " + orderId + " (" + opened.get() + "). The customer will receive a return "
                                + "label; the money is paid back once the item has reached us and been inspected."));
            }
            return ToolResults.message("return_required", "Order " + orderId + " would be a return: the money is paid "
                    + "back once the item has reached us. A member of the support team will reply with how to send it back.");
        }
        var automatic = RefundPolicy.decide(order, LocalDate.now(clock));
        var decision = RefundPolicy.limitedToOneAutomatic(automatic, refunds.all().stream()
                .filter(request -> request.customerId().equals(context.customerId())).toList());
        Span.current().setAttribute("refund.held_for_review", decision != automatic);
        var earlier = refunds.addIfFirst(new RefundRequest(UUID.randomUUID().toString(), orderId, context.customerId(),
                order.totalCents(), reason, decision));
        if (earlier.isPresent()) {
            // the same refund asked for again: report the first one, never pay twice
            Span.current().setAttribute("refund.duplicate", true);
            return ToolResults.of("already_requested", Map.of("orderId", orderId, "message", "A refund for order "
                    + orderId + " was already requested and " + (earlier.get().decision() == RefundPolicy.Decision.APPROVED
                    ? "approved" : "is waiting for review") + ". No second refund was made."));
        }
        Span.current().setAttribute("refund.amount_cents", order.totalCents());
        Span.current().setAttribute("refund.decision", decision.name());
        String amount = "%d.%02d EUR".formatted(order.totalCents() / 100, order.totalCents() % 100);
        return decision == RefundPolicy.Decision.APPROVED
                ? ToolResults.of("approved", Map.of("orderId", orderId, "amount", amount,
                        "message", "A refund of " + amount + " has been approved for order " + orderId + "."))
                : ToolResults.of("queued_for_review", Map.of("orderId", orderId, "amount", amount,
                        "message", "The refund request for order " + orderId + " will be reviewed by a person."));
    }

    @Override
    public boolean sideEffects() {
        return true;
    }
}
