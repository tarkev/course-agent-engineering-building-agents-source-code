package com.tarkev.ordersupport.retrieval;

/** Text to vectors. Vectors from different models, or different versions of one, are never compared (2.08). */
public interface Embeddings {
    enum Purpose { QUERY, DOCUMENT }

    float[] embed(String text, Purpose purpose);

    String model();
}
