package com.tarkev.ordersupport.model;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Replies from a file instead of a model. Recording, it asks the real model and keeps each reply under a key made
 * from everything the request sends; replaying, it answers only requests it has seen and fails on any other, so a
 * changed prompt, tool description or tool result is a failure, not a stale reply.
 */
public final class CassetteModelClient implements ModelClient {
    /** One recorded call: the request's key, the last message it sent (for people reading the file), the reply. */
    public record Entry(String key, String lastMessage, Reply reply) {
    }

    /** A request the cassette has no reply for. */
    public static final class Miss extends RuntimeException {
        Miss(String key, String lastMessage) {
            super("No recorded reply for request " + key.substring(0, 12) + ", last message: " + lastMessage);
        }
    }

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

    private final ModelClient model;
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private int failed;

    private CassetteModelClient(ModelClient model, List<Entry> recorded) {
        this.model = model;
        recorded.forEach(entry -> entries.put(entry.key(), entry));
    }

    public static CassetteModelClient recording(ModelClient model) {
        return new CassetteModelClient(model, List.of());
    }

    public static CassetteModelClient replaying(Path file) {
        try {
            return new CassetteModelClient(null, JSON.readValue(Files.readString(file), new TypeReference<List<Entry>>() {
            }));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public synchronized Reply chat(ModelRequest request) {
        String key = key(request);
        var entry = entries.get(key);
        if (entry != null) {
            return entry.reply();
        }
        String last = request.messages().getLast().content();
        if (model == null) {
            throw new Miss(key, last);
        }
        try {
            var reply = model.chat(request);
            entries.put(key, new Entry(key, last, reply));
            return reply;
        } catch (RuntimeException e) {
            failed++;
            throw e;
        }
    }

    /** Saves what was recorded; a run in which a call failed took a path the cassette must not keep. */
    public void save(Path file) throws IOException {
        if (failed > 0) {
            throw new IllegalStateException(failed + " model call(s) failed while recording; record again");
        }
        Files.createDirectories(file.getParent());
        Files.writeString(file, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(List.copyOf(entries.values())));
    }

    /** Everything that reaches the model, in a stable order: messages, tools, options, response format. */
    static String key(ModelRequest request) {
        try {
            byte[] bytes = JSON.writeValueAsString(request).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
