package de.tum.cit.aet.jplag.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.tum.cit.aet.jplag.AnalysisRejectedException;
import de.tum.cit.aet.jplag.AnalysisResult;
import de.tum.cit.aet.jplag.EmbeddedJplag;
import de.tum.cit.aet.jplag.JobOptions;
import de.tum.cit.aet.jplag.WorkerUnavailableException;
import tools.jackson.databind.json.JsonMapper;

/** A single-process server starts the engine from the unpacked distribution, which is absent from its own classpath. */
class EmbeddedJplagTest {

    private static final Path DISTRIBUTION = Path.of(System.getProperty("engine.distribution"));

    @TempDir
    Path temporary;

    @Test
    void analysesWithTheInstalledDistributionAndLeavesOnlyTheResult() throws IOException {
        Path sources = Files.createDirectory(temporary.resolve("Übungen"));
        for (String name : List.of("123-alice", "456-bob")) {
            Files.writeString(sources.resolve(name + ".txt"), "The quick brown fox jumps over the lazy dog and keeps running through the forest until the evening.");
        }
        Path result = temporary.resolve("result.json");
        try (var jplag = new EmbeddedJplag(DISTRIBUTION, "256m", Duration.ofMinutes(1))) {
            jplag.submit(new JobOptions("TEXT", 0, null, false), sources, result);
        }
        var analysis = JsonMapper.builder().build().readValue(result.toFile(), AnalysisResult.class);
        assertEquals(1, analysis.comparisons().size());
        assertEquals(100, analysis.comparisons().getFirst().similarity(), 0.001);
        try (var remaining = Files.list(temporary)) {
            assertEquals(List.of("result.json", "Übungen"), remaining.map(path -> path.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    void preservesAPriorResultWhenTheInputIsRejected() throws IOException {
        Path sources = Files.createDirectory(temporary.resolve("sources"));
        Path result = Files.writeString(temporary.resolve("result.json"), "prior");
        try (var jplag = new EmbeddedJplag(DISTRIBUTION, "256m", Duration.ofMinutes(1))) {
            var rejection = assertThrows(AnalysisRejectedException.class, () -> jplag.submit(new JobOptions("COBOL", 0, null, false), sources, result));
            assertTrue(rejection.getMessage().contains("COBOL"));
        }
        assertEquals("prior", Files.readString(result));
    }

    @Test
    void namesTheMissingInstallation() {
        Path missing = temporary.resolve("not-installed");
        try (var jplag = new EmbeddedJplag(missing, "256m", Duration.ofMinutes(1))) {
            var failure = assertThrows(WorkerUnavailableException.class, () -> jplag.submit(new JobOptions("TEXT", 0, null, false), temporary, temporary.resolve("result")));
            assertTrue(failure.getMessage().contains(missing.toString()));
            assertThrows(WorkerUnavailableException.class, jplag::requireCapacity);
        }
        assertFalse(Files.exists(missing));
    }
}
