package com.tarkev.ordersupport.returns;

import static org.junit.jupiter.api.Assumptions.assumeFalse;

import io.temporal.testing.WorkflowReplayer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Histories of returns that were running when they were exported (temporal workflow show --output json), replayed
 * against today's workflow code: a change that would break an in-flight return fails here, not in production. The
 * histories are exported from your own Temporal and committed; without any, the test is skipped.
 */
class ReturnHistoriesTest {
    static final Path HISTORIES = Path.of("src/test/resources/histories");

    @Test
    void everyExportedReturnReplaysOnTodaysCode() throws Exception {
        List<Path> files = histories();
        assumeFalse(files.isEmpty(), "no exported histories in " + HISTORIES);
        for (Path file : files) {
            WorkflowReplayer.replayWorkflowExecution(file.toFile(), ReturnWorkflowImpl.class);
        }
    }

    static List<Path> histories() throws IOException {
        if (!Files.isDirectory(HISTORIES)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(HISTORIES)) {
            return files.filter(f -> f.toString().endsWith(".json")).sorted().toList();
        }
    }
}
