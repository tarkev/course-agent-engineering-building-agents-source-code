package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.orders.InMemoryOrders;
import com.tarkev.ordersupport.refunds.RefundRequests;
import com.tarkev.ordersupport.returns.Carrier;
import com.tarkev.ordersupport.returns.CheckpointStore;
import com.tarkev.ordersupport.returns.ReturnFlow;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.util.List;

/**
 * A real crash: one process starts a return and halts the JVM right after the carrier issued the label, as kill -9
 * would; a second process resumes from the checkpoint files. The carrier writes its labels to a file so both
 * processes see them.
 */
public final class CheckpointCrashExperiment {
    static final Path DIR = Path.of("build/returns");

    /** The carrier's own record of labels, one line each; with a key, a second request for the key returns the first label. */
    record FileCarrier(boolean keyed) implements Carrier {
        public String issueLabel(String key, String orderId) {
            try {
                Path log = DIR.resolve("carrier-labels.txt");
                List<String> lines = Files.exists(log) ? Files.readAllLines(log) : List.of();
                if (keyed) {
                    var earlier = lines.stream().filter(l -> l.startsWith(key + " ")).findFirst();
                    if (earlier.isPresent()) {
                        return earlier.get().split(" ")[1];
                    }
                }
                String label = "LBL-" + orderId + "-" + (lines.size() + 1);
                Files.writeString(log, key + " " + label + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                return label;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    public static void main(String[] args) throws IOException {
        boolean keyed = args[1].equals("keyed");
        var flow = new ReturnFlow(new CheckpointStore(DIR.resolve("cases")), new FileCarrier(keyed), new InMemoryOrders(),
                new RefundRequests(), Clock.systemDefaultZone());
        if (args[0].equals("crash")) {
            flow.crashBeforeSaving(ReturnFlow.CrashPoint.AFTER_LABEL_BEFORE_SAVE);
            try {
                flow.start("R-1044", "1044", "C-100");
            } catch (IllegalStateException e) {
                System.out.println("process 1: " + e.getMessage() + "; halting the JVM");
                System.out.println("  checkpoint: " + Files.readString(DIR.resolve("cases/R-1044.json")));
                Runtime.getRuntime().halt(137);
            }
        }
        long started = System.nanoTime();
        var resumed = flow.resumeAll();
        System.out.printf("process 2: resumed %s in %d ms%n", resumed.stream().map(c -> c.caseId() + " " + c.status()
                + " " + c.label()).toList(), (System.nanoTime() - started) / 1_000_000);
        System.out.println("  carrier labels: " + Files.readAllLines(DIR.resolve("carrier-labels.txt")));
    }
}
