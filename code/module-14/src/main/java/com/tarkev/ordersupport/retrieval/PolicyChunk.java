package com.tarkev.ordersupport.retrieval;

/** The unit that is embedded, searched and put into a context: a whole document until 9.05. */
public record PolicyChunk(String document, String section, String text) {
    public String id() {
        return section == null ? document : document + "#" + section;
    }
}
