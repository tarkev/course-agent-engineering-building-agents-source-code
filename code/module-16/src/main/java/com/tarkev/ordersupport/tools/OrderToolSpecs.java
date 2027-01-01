package com.tarkev.ordersupport.tools;

import java.util.List;
import java.util.Map;

public final class OrderToolSpecs {
    private static final Map<String, Object> ORDER_ID = Map.of("type", "string",
            "description", "The four-digit order number exactly as the customer wrote it, for example 1042.");

    public static final ToolSpec GET_ORDER_STATUS = new ToolSpec("get_order_status",
            "Look up the status, expected delivery date, refund request and return, if any, of ONE of the "
                    + "customer's orders. Use it when the customer names an order number, also to check on a refund or "
                    + "a return they asked for earlier. Do not guess numbers: if no order number is given, use "
                    + "list_orders instead.",
            Map.of("type", "object", "properties", Map.of("orderId", ORDER_ID), "required", List.of("orderId")));

    public static final ToolSpec LIST_ORDERS = new ToolSpec("list_orders",
            "List the customer's own orders, newest first, with status, expected delivery and the items in each. "
                    + "Use it when the customer asks about their orders without giving an order number, asks which "
                    + "orders are open, or names an item instead of an order (\"the lamp\").",
            Map.of("type", "object", "properties", Map.of()));

    public static final ToolSpec CANCEL_ORDER = new ToolSpec("cancel_order",
            "Cancel ONE of the customer's orders that has not shipped yet. Use it only when the customer asks to "
                    + "cancel a specific order. Orders that have shipped or been delivered cannot be cancelled.",
            Map.of("type", "object", "properties", Map.of("orderId", ORDER_ID), "required", List.of("orderId")));

    public static final ToolSpec REQUEST_REFUND = new ToolSpec("request_refund",
            "Ask for a refund of ONE of the customer's delivered orders. Use it when the customer asks for their "
                    + "money back for a specific order. The amount is calculated by the shop, not by you; small refunds "
                    + "for recent deliveries are approved at once, others are reviewed by a person. A customer who "
                    + "wants to send an item back is starting a return, which is not paid here. To check on a refund asked "
                    + "for earlier, use get_order_status instead.",
            Map.of("type", "object", "properties", Map.of("orderId", ORDER_ID,
                    "problem", Map.of("type", "string", "enum", RequestRefundTool.PROBLEMS,
                            "description", "What the customer says went wrong: damaged_or_wrong (arrived damaged, "
                                    + "incomplete or not what was ordered), not_arrived, wrong_charge, or sending_back "
                                    + "(the customer wants to return the item, for example because it does not fit)."),
                    "reason", Map.of("type", "string",
                            "description", "One sentence: why the customer wants the refund, in their words.")),
                    "required", List.of("orderId", "problem", "reason")));

    public static final List<ToolSpec> ALL = List.of(GET_ORDER_STATUS, LIST_ORDERS, CANCEL_ORDER, REQUEST_REFUND);

    private OrderToolSpecs() {
    }
}
