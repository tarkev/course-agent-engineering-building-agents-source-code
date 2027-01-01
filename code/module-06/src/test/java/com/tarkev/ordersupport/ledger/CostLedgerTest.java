package com.tarkev.ordersupport.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CostLedgerTest {
    @Test
    void appendsOneQuotedRowPerRun(@TempDir Path dir) throws Exception {
        var file = dir.resolve("cost-ledger.csv");
        var ledger = new CostLedger(file);
        ledger.append(new CostLedger.Row(LocalDate.of(2026, 10, 24), "classification", "gemma4:e2b", 20, 0,
                5226, 497, 16600, "prompt classify-json-v1, \"sample\" 20"));

        assertEquals(List.of("2026-10-24,classification,gemma4:e2b,20,0,5226,497,16600,"
                + "\"prompt classify-json-v1, \"\"sample\"\" 20\""), Files.readAllLines(file));
    }
}
