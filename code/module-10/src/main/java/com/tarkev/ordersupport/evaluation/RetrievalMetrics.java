package com.tarkev.ordersupport.evaluation;

import java.util.List;

/** Ranking metrics for one question, from the relevant ids and the ids search returned, in order. */
public final class RetrievalMetrics {
    private RetrievalMetrics() {
    }

    /** The share of the relevant chunks that are in the first k results. */
    public static double recall(List<String> relevant, List<String> retrieved, int k) {
        long found = retrieved.stream().limit(k).filter(relevant::contains).count();
        return relevant.isEmpty() ? 1 : found / (double) relevant.size();
    }

    /** The share of the first k results that are relevant: what else the model has to read past. */
    public static double precision(List<String> relevant, List<String> retrieved, int k) {
        long shown = Math.min(k, retrieved.size());
        long found = retrieved.stream().limit(k).filter(relevant::contains).count();
        return shown == 0 ? 0 : found / (double) shown;
    }

    /** 1 / the rank of the first relevant result, 0 if none: how high the answer is. */
    public static double reciprocalRank(List<String> relevant, List<String> retrieved) {
        for (int i = 0; i < retrieved.size(); i++) {
            if (relevant.contains(retrieved.get(i))) {
                return 1.0 / (i + 1);
            }
        }
        return 0;
    }
}
