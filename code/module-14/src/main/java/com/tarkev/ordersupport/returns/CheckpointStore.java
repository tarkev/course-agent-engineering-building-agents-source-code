package com.tarkev.ordersupport.returns;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import tools.jackson.databind.json.JsonMapper;

/** Return cases as one JSON file each, written atomically, with a version check so two resumers cannot both win. */
public final class CheckpointStore {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Path directory;

    public CheckpointStore(Path directory) {
        this.directory = directory;
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public Optional<ReturnCase> load(String caseId) {
        Path file = directory.resolve(caseId + ".json");
        return Files.exists(file) ? Optional.of(read(file)) : Optional.empty();
    }

    /** Saves the case if the stored version is the one it was read at; false if someone else saved first. */
    public synchronized boolean save(ReturnCase next) {
        var current = load(next.caseId());
        int stored = current.map(ReturnCase::version).orElse(-1);
        if (stored != next.version() - 1 && !(current.isEmpty() && next.version() == 0)) {
            return false;
        }
        try {
            Path temp = Files.createTempFile(directory, next.caseId(), ".tmp");
            Files.writeString(temp, JSON.writeValueAsString(next));
            try {
                Files.move(temp, directory.resolve(next.caseId() + ".json"), StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, directory.resolve(next.caseId() + ".json"), StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public List<ReturnCase> all() {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(f -> f.toString().endsWith(".json")).map(CheckpointStore::read).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static ReturnCase read(Path file) {
        try {
            return JSON.readValue(Files.readString(file), ReturnCase.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
