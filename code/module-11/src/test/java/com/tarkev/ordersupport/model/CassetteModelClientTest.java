package com.tarkev.ordersupport.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CassetteModelClientTest {
    private static final ModelRequest WHERE = ModelRequest.of(List.of(Message.user("Where is order 1042?")), List.of(),
            GenerationOptions.ANSWER);

    @TempDir
    Path dir;

    @Test
    void replaysWhatWasRecordedAndFailsOnAnythingElse() throws Exception {
        var recording = CassetteModelClient.recording(request -> new ModelClient.Reply(
                Message.assistant("It has shipped."), "recorded", 10, 4, "stop", 0));
        recording.chat(WHERE);
        recording.save(dir.resolve("cassette.json"));

        var replaying = CassetteModelClient.replaying(dir.resolve("cassette.json"));

        assertEquals("It has shipped.", replaying.chat(WHERE).message().content());
        assertThrows(CassetteModelClient.Miss.class, () -> replaying.chat(ModelRequest.of(
                List.of(Message.user("Where is order 1043?")), List.of(), GenerationOptions.ANSWER)));
    }

    @Test
    void doesNotSaveARecordingInWhichACallFailed() {
        var recording = CassetteModelClient.recording(request -> {
            throw new ModelUnavailable("timed out", null);
        });
        assertThrows(ModelUnavailable.class, () -> recording.chat(WHERE));

        assertThrows(IllegalStateException.class, () -> recording.save(dir.resolve("cassette.json")));
        assertFalse(Files.exists(dir.resolve("cassette.json")));
    }
}
