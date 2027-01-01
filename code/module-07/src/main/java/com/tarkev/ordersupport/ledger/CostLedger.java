package com.tarkev.ordersupport.ledger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;

public final class CostLedger {
    public record Row(LocalDate date, String requestType, String model, int modelCalls, int toolCalls,
            long promptTokens, long outputTokens, long durationMillis, String notes) {
        String csv() {
            return String.join(",", date.toString(), requestType, model, String.valueOf(modelCalls),
                    String.valueOf(toolCalls), String.valueOf(promptTokens), String.valueOf(outputTokens),
                    String.valueOf(durationMillis), "\"" + notes.replace("\"", "\"\"") + "\"");
        }
    }

    private final Path file;

    public CostLedger(Path file) {
        this.file = file;
    }

    public void append(Row row) throws IOException {
        Files.writeString(file, row.csv() + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }
}
