package com.tarkev.ordersupport.classification;

public sealed interface ClassificationOutcome {
    record Valid(Classification classification) implements ClassificationOutcome {
    }

    record Invalid(String reason, String raw) implements ClassificationOutcome {
    }
}
