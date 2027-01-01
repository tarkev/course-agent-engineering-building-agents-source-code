package com.tarkev.ordersupport.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.opentelemetry.api.trace.TracerProvider;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "management.tracing.export.enabled=false")
class PolicyIndexTest {
    /** Each word switches on one dimension: texts that share words are close. No model needed. */
    static final Embeddings WORDS = new Embeddings() {
        public float[] embed(String text, Purpose purpose) {
            var vector = new float[768];
            for (String word : text.toLowerCase().split("\\W+")) {
                vector[Math.floorMod(word.hashCode(), 768)] += 1;
            }
            return vector;
        }

        public String model() {
            return "words";
        }
    };

    @Autowired
    DataSource database;

    @Test
    void reEmbedsOnlyWhatChangedAndFindsTheClosestDocument() throws Exception {
        var index = new PolicyIndex(database, WORDS, Chunking.WHOLE_DOCUMENT, TracerProvider.noop().get("test"));
        var refunds = new PolicyDocument("refunds", "Refunds", "The money arrives in 3 to 5 days.");
        var shipping = new PolicyDocument("shipping", "Shipping", "We deliver to Switzerland.");
        assertEquals(2, index.refresh(List.of(refunds, shipping)));
        assertEquals(0, index.refresh(List.of(refunds, shipping)));
        var changed = new PolicyDocument("shipping", "Shipping", "We deliver to Switzerland and Norway.");
        assertEquals(1, index.refresh(List.of(refunds, changed)));
        assertEquals("shipping", index.search("Do you deliver to Norway?", 1).getFirst().id());
        assertEquals("refunds", index.search("When does the money arrive?", 1).getFirst().id());
    }

    @Test
    void cutsBySectionAndForgetsDocumentsThatAreGone() throws Exception {
        var index = new PolicyIndex(database, WORDS, Chunking.BY_SECTION, TracerProvider.noop().get("test"));
        var returns = new PolicyDocument("returns", "Returns",
                "# Returns\n\n## Return Window\n\nWithin 30 days.\n\n## Return Shipping Costs\n\n4.95 EUR is deducted.");
        assertEquals(2, index.refresh(List.of(returns)));
        assertEquals("returns#Return Shipping Costs", index.search("What are the shipping costs of a return?", 1).getFirst().id());
        assertEquals(2, index.dropOthers(List.of()));
        assertEquals(0, index.search("What are the shipping costs of a return?", 1).size());
    }
}
