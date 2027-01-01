package com.tarkev.ordersupport.evaluation;

import java.util.List;

/** A question and the ids of the chunks that answer it; none for a question no policy answers. */
public record RetrievalCase(String id, String question, List<String> relevant) {
}
