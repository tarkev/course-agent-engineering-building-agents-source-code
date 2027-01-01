package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.returns.CheckpointStore;
import com.tarkev.ordersupport.returns.ReturnCase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;

/**
 * What the hand-built flow needs a sweep for (resume after a crash, the 14-day parcel deadline, finding waiting cases),
 * and what one sweep costs as the number of open cases grows.
 */
public final class SweepExperiment {
    public static void main(String[] args) throws IOException {
        Instant now = Instant.parse("2026-10-27T09:00:00Z");
        for (int cases : new int[] {1_000, 10_000}) {
            Path dir = Path.of("build/sweep-" + cases);
            if (Files.exists(dir)) {
                try (var files = Files.walk(dir)) {
                    files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                }
            }
            var store = new CheckpointStore(dir);
            for (int i = 0; i < cases; i++) {
                // most returns wait for a parcel; a few are overdue, a few need a step after a crash
                var status = i % 50 == 0 ? ReturnCase.Status.REQUESTED : ReturnCase.Status.LABEL_SENT;
                Instant updated = now.minus(Duration.ofHours(i % 24 * 24L));
                store.save(new ReturnCase("R-" + i, "1044", "C-100", status, "LBL-" + i, null, 0, updated));
            }
            long started = System.nanoTime();
            var all = store.all();
            long toResume = all.stream().filter(c -> c.status() == ReturnCase.Status.REQUESTED).count();
            long overdue = all.stream().filter(c -> c.status() == ReturnCase.Status.LABEL_SENT
                    && c.updatedAt().isBefore(now.minus(Duration.ofDays(14)))).count();
            long millis = (System.nanoTime() - started) / 1_000_000;
            long bytes;
            try (var files = Files.list(dir)) {
                bytes = files.mapToLong(p -> p.toFile().length()).sum();
            }
            System.out.printf("%,6d open cases: one sweep read %,d files (%,d KB) in %,d ms; %d to resume, %d past the 14-day deadline%n",
                    cases, all.size(), bytes / 1024, millis, toResume, overdue);
        }
    }
}
