package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.orders.Order;
import com.tarkev.ordersupport.orders.OrderStatus;
import com.tarkev.ordersupport.refunds.RefundPolicy;
import com.tarkev.ordersupport.refunds.RefundRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;

public final class ToolResults {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** What a return's state means for the customer, in the shop's words: the model repeats it, never infers it. */
    static final Map<String, String> RETURN_MEANINGS = Map.of(
            "NONE", "No return has been opened for this order.",
            "UNKNOWN", "The return system did not answer, so it is not known whether a return is open.",
            "REQUESTED", "The return is registered; the label is being prepared.",
            "LABEL_SENT", "The return label was sent to the customer; the parcel has not reached us yet.",
            "PARCEL_RECEIVED", "The parcel has reached us and waits to be inspected; the refund follows an approved inspection.",
            "APPROVED", "The inspection approved the return; the refund is being paid.",
            "REFUNDED", "The return is complete and the refund was paid.",
            "REJECTED", "The inspection did not approve a refund; the support team will contact the customer.",
            "CLOSED_NO_PARCEL", "No parcel arrived in time, so the return was closed.",
            "CANCELLED", "The return was cancelled.");

    private ToolResults() {
    }

    public static ToolResult of(String outcome, Map<String, Object> fields) {
        var content = new LinkedHashMap<String, Object>();
        content.put("outcome", outcome);
        content.putAll(StableOrder.of(fields));
        return new ToolResult(outcome, JSON.writeValueAsString(content));
    }

    public static ToolResult message(String outcome, String message) {
        return of(outcome, Map.of("message", message));
    }

    public static Map<String, Object> order(Order order) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("orderId", order.id());
        fields.put("status", order.status().name());
        fields.put("open", order.status() == OrderStatus.PROCESSING || order.status() == OrderStatus.SHIPPED);
        fields.put("expectedDelivery", order.expectedDelivery().toString());
        if (order.deliveredOn() != null) {
            fields.put("deliveredOn", order.deliveredOn().toString());
        }
        return fields;
    }

    public static String messageOf(ToolResult result) {
        return JSON.readTree(result.content()).path("message").asString("");
    }

    /** What the record says about an order's refund request; approved is not paid, and nothing here says when. */
    public static Map<String, Object> refund(RefundRequest request) {
        return Map.of("state", request.decision() == RefundPolicy.Decision.APPROVED ? "approved" : "waiting_for_review",
                "amount", "%d.%02d EUR".formatted(request.amountCents() / 100, request.amountCents() % 100));
    }

    public static Map<String, Object> returnState(String state) {
        return Map.of("state", state.toLowerCase(java.util.Locale.ROOT),
                "meaning", RETURN_MEANINGS.getOrDefault(state, RETURN_MEANINGS.get("UNKNOWN")));
    }
}
