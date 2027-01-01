package com.tarkev.ordersupport.refunds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RefundJournalTest {
    @TempDir
    Path dir;

    @Test
    void theOneRefundPerOrderSurvivesANewProcess() {
        var journal = dir.resolve("refund-requests.jsonl");
        assertTrue(new RefundRequests(journal).addIfFirst(request("return-1044:refund")).isEmpty());

        var afterCrash = new RefundRequests(journal);   // what a restarted process reads
        assertEquals("return-1044:refund", afterCrash.addIfFirst(request("return-1044:refund")).orElseThrow().id());
        assertEquals(1, afterCrash.all().size());
    }

    private static RefundRequest request(String id) {
        return new RefundRequest(id, "1044", "C-100", 8990, "Return received and approved", RefundPolicy.Decision.APPROVED);
    }
}
