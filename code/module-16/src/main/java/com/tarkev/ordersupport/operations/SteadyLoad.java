package com.tarkev.ordersupport.operations;

import com.tarkev.ordersupport.evaluation.SuiteCase;
import com.tarkev.ordersupport.evaluation.SuiteCases;
import java.time.Duration;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;

/**
 * Load at a steady arrival rate (13.07): one of the suite's messages every {@code interval}, whether or not earlier
 * ones are answered, each sent by a caller that keeps docs/api.md (Burst.send). Prints a line per minute.
 */
public final class SteadyLoad {
    public static void main(String[] args) throws Exception {
        String label = args[0];
        Duration interval = Duration.ofMillis(Long.parseLong(args[1]));
        int minutes = Integer.parseInt(args[2]);
        List<SuiteCase> cases = SuiteCases.load();
        var done = new ConcurrentLinkedQueue<Burst.Result>();
        long started = System.nanoTime();
        int sent = 0;
        System.out.println("time     minute  sent  answered  median s  slowest s  attempts>1  no answer");
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int minute = 1; minute <= minutes; minute++) {
                long end = started + Duration.ofMinutes(minute).toNanos();
                int sentThisMinute = 0;
                while (System.nanoTime() < end) {
                    SuiteCase c = cases.get(sent % cases.size());
                    String id = label + "-" + sent++;
                    executor.submit(() -> done.add(Burst.send(id, c)));
                    sentThisMinute++;
                    Thread.sleep(interval);
                }
                report(minute, sentThisMinute, done);
            }
        }
        report(minutes + 1, 0, done);   // the answers that arrived after the last message was sent
    }

    static void report(int minute, int sent, ConcurrentLinkedQueue<Burst.Result> done) {
        var results = new ArrayList<Burst.Result>();
        for (Burst.Result r; (r = done.poll()) != null; ) {
            results.add(r);
        }
        var answered = results.stream().filter(r -> r.status() == 200).mapToLong(Burst.Result::millis).sorted().toArray();
        System.out.printf("%s %3d  %4d  %8d  %8.1f  %9.1f  %10d  %9d%n", LocalTime.now().truncatedTo(ChronoUnit.SECONDS),
                minute, sent, answered.length, answered.length == 0 ? 0 : answered[answered.length / 2] / 1000.0,
                answered.length == 0 ? 0 : answered[answered.length - 1] / 1000.0,
                results.stream().filter(r -> r.attempts() > 1).count(), results.size() - answered.length);
    }
}
