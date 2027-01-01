package com.tarkev.ordersupport.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tarkev.ordersupport.classification.SupportCategory;
import java.time.Duration;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DeadlineTest {
    @Test
    void noStepStartsWithLessThanASecondLeft() {
        var status = RequestBudgets.forCategory(SupportCategory.ORDER_STATUS);
        try (var deadline = Deadline.start(Duration.ofMillis(900))) {
            assertEquals(Optional.of("deadline"), new Budget(status).beforeStep());
        }
        assertEquals(Optional.empty(), new Budget(status).beforeStep());
    }
}
