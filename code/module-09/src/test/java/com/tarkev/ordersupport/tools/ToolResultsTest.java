package com.tarkev.ordersupport.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.refunds.RefundPolicy;
import com.tarkev.ordersupport.refunds.RefundRequest;
import com.tarkev.ordersupport.refunds.RefundRequests;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ToolResultsTest {
    private final InMemoryOrders orders = new InMemoryOrders();
    private final ToolContext customer = new ToolContext("C-100", "r-1");

    @Test
    void anOrderResultCarriesNoIdentityOrAmount() {
        var content = new OrderStatusTool(orders).execute(customer, Map.of("orderId", "1044")).content();
        assertFalse(content.contains("C-100"));
        assertFalse(content.contains("8990"));
        assertTrue(content.contains("\"deliveredOn\":\"2026-10-10\""));
    }

    @Test
    void anotherCustomersOrderReadsExactlyLikeAMissingOne() {
        var tool = new OrderStatusTool(orders);
        var someoneElses = tool.execute(customer, Map.of("orderId", "2001"));
        var missing = tool.execute(customer, Map.of("orderId", "2002"));
        assertEquals("not_authorized", someoneElses.outcome());
        assertEquals(missing.content().replace("2002", "2001"), someoneElses.content());
    }

    @Test
    void theListMarksTheNewestOrderWhatIsOpenAndWhatArrivesNext() {
        var content = new ListOrdersTool(orders).execute(customer, Map.of()).content();
        assertTrue(content.contains("{\"orderId\":\"1043\",\"status\":\"PROCESSING\",\"open\":true,"
                + "\"expectedDelivery\":\"2026-11-03\",\"newest\":true,\"arrivesNext\":false,"
                + "\"items\":[\"winter jacket\",\"wool scarf\"]}"));
        assertTrue(content.contains("\"orderId\":\"1042\",\"status\":\"SHIPPED\",\"open\":true,"
                + "\"expectedDelivery\":\"2026-10-27\",\"newest\":false,\"arrivesNext\":true,"
                + "\"items\":[\"running shoes\"]}"));
        assertTrue(content.contains("\"notShown\":0"));
    }

    @Test
    void anOrderShowsItsRefundRequestAsTheRecordHasIt() {
        var refunds = new RefundRequests();
        refunds.addIfFirst(new RefundRequest("r-9", "1044", "C-100", 8990, "Lamp broken.", RefundPolicy.Decision.APPROVED));
        var content = new OrderStatusTool(orders, refunds).execute(customer, Map.of("orderId", "1044")).content();
        assertTrue(content.contains("\"refundRequest\":{"), content);
        assertTrue(content.contains("\"state\":\"approved\""), content);
        assertTrue(content.contains("\"amount\":\"89.90 EUR\""), content);
    }
}
