package com.tarkev.ordersupport.evaluation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class RetrievalMetricsTest {
    private final List<String> retrieved = List.of("returns#How to Return an Item", "returns#Return Window", "refunds#X");

    @Test
    void theAnswerSecondCountsForRecallAtThreeAndHalfForRank() {
        var relevant = List.of("returns#Return Window");
        assertEquals(0.0, RetrievalMetrics.recall(relevant, retrieved, 1));
        assertEquals(1.0, RetrievalMetrics.recall(relevant, retrieved, 3));
        assertEquals(1 / 3.0, RetrievalMetrics.precision(relevant, retrieved, 3), 1e-9);
        assertEquals(0.5, RetrievalMetrics.reciprocalRank(relevant, retrieved));
    }

    @Test
    void twoRelevantChunksAndOneFoundIsHalfTheRecall() {
        var relevant = List.of("returns#Return Window", "refunds#Refunds for Returns");
        assertEquals(0.5, RetrievalMetrics.recall(relevant, retrieved, 3));
    }
}
