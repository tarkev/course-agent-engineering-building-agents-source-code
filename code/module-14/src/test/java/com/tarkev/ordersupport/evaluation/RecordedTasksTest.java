package com.tarkev.ordersupport.evaluation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.tarkev.ordersupport.model.CassetteModelClient;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

class RecordedTasksTest {
    @Test
    void theDeskDoesWhatItDidWhenTheRepliesWereRecorded() throws Exception {
        assumeTrue(Files.exists(RecordedTasks.CASSETTE),
                "No cassette: ./gradlew run -Pmain=com.tarkev.ordersupport.evaluation.RecordedTasks");
        var replayed = RecordedTasks.run(CassetteModelClient.replaying(RecordedTasks.CASSETTE), RecordedTasks.tasks());

        var recorded = RecordedTasks.recorded();
        for (int i = 0; i < recorded.size(); i++) {
            assertEquals(recorded.get(i), replayed.get(i), recorded.get(i).id());
        }
    }
}
