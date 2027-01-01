package com.tarkev.ordersupport.retrieval;

import java.util.ArrayList;
import java.util.List;

/** How a document is cut into chunks. */
public interface Chunking {
    /** One chunk per document: the simplest cut, and the one 9.06 measures against. */
    Chunking WHOLE_DOCUMENT = document -> List.of(new PolicyChunk(document.id(), null, document.text()));

    /** One chunk per {@code ##} section, headed by the document's title and the section's heading. */
    Chunking BY_SECTION = document -> sections(document, true);

    List<PolicyChunk> split(PolicyDocument document);

    static List<PolicyChunk> sections(PolicyDocument document, boolean headed) {
        var chunks = new ArrayList<PolicyChunk>();
        String[] parts = document.text().split("(?m)^## ");
        for (int i = 1; i < parts.length; i++) {
            String heading = parts[i].lines().findFirst().orElse("").strip();
            String body = parts[i].substring(parts[i].indexOf('\n') + 1).strip();
            // the heading and title say what the paragraph is about; the paragraph alone often does not
            String text = headed ? document.title() + ": " + heading + "\n\n" + body : body;
            chunks.add(new PolicyChunk(document.id(), heading, text));
        }
        return chunks;
    }
}
