package de.tum.cit.aet.jplag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.OptionalInt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EmbeddedJplagTest {

    @TempDir
    Path root;

    @Test
    void explainsHowToInstallAMissingEngine() {
        var embedded = new EmbeddedJplag(root.resolve("artemis-jplag"), "256m", Duration.ofSeconds(5));

        String problem = embedded.problem().orElseThrow();

        assertTrue(problem.contains(root.resolve("artemis-jplag").toString()));
        assertTrue(problem.contains("./gradlew -p services/jplag :worker:installDist"));
        assertTrue(problem.contains("artemis-jplag.zip"));
    }

    @Test
    void refusesAnAnalysisWithTheSameExplanationWhileTheEngineIsMissing() {
        var embedded = new EmbeddedJplag(root.resolve("artemis-jplag"), "256m", Duration.ofSeconds(5));

        var thrown = assertThrows(WorkerUnavailableException.class, () -> embedded.submit(null, root, root.resolve("result.json")));

        assertEquals(embedded.problem().orElseThrow(), thrown.getMessage());
    }

    @Test
    void reportsNoProblemOnceTheEngineIsInstalled() throws Exception {
        Files.createDirectories(root.resolve("artemis-jplag").resolve("lib"));
        var embedded = new EmbeddedJplag(root.resolve("artemis-jplag"), "256m", Duration.ofSeconds(5));

        assertFalse(embedded.problem().isPresent());
        assertEquals(OptionalInt.empty(), embedded.liveWorkers());
    }
}
