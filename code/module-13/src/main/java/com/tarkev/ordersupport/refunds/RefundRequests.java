package com.tarkev.ordersupport.refunds;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import tools.jackson.databind.json.JsonMapper;

/**
 * The shop's refund requests, one per order. In memory for tests and experiments; with a journal file, every request
 * is on disk before {@link #addIfFirst} returns, so the one-per-order key survives a crash (Incident Drill 1, 8.09).
 */
public final class RefundRequests {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Map<String, RefundRequest> byOrder = new ConcurrentHashMap<>();
    private final Path journal;

    public RefundRequests() {
        this.journal = null;
    }

    public RefundRequests(Path journal) {
        this.journal = journal;
        try {
            if (Files.exists(journal)) {
                for (String line : Files.readAllLines(journal)) {
                    var request = JSON.readValue(line, RefundRequest.class);
                    byOrder.putIfAbsent(request.orderId(), request);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Records the request unless the order already has one; returns the earlier request if it does. Atomic. */
    public synchronized Optional<RefundRequest> addIfFirst(RefundRequest request) {
        var earlier = byOrder.get(request.orderId());
        if (earlier != null) {
            return Optional.of(earlier);
        }
        if (journal != null) {
            append(JSON.writeValueAsString(request) + "\n");
        }
        byOrder.put(request.orderId(), request);
        return Optional.empty();
    }

    public List<RefundRequest> all() {
        return List.copyOf(byOrder.values());
    }

    private void append(String line) {
        try (var channel = FileChannel.open(journal, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                StandardOpenOption.APPEND)) {
            channel.write(StandardCharsets.UTF_8.encode(line));
            channel.force(true);   // on disk before the caller is told the refund is recorded
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The order's refund request, if it has one: the record a customer's "did my refund go through?" is answered from. */
    public Optional<RefundRequest> forOrder(String orderId) {
        return Optional.ofNullable(byOrder.get(orderId));
    }
}
