package de.tum.cit.aet.jplag.worker;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import de.jplag.ParsingException;
import de.jplag.util.FileUtils;
import de.tum.cit.aet.jplag.AnalysisRejectedException;
import de.tum.cit.aet.jplag.AnalysisResult;
import de.tum.cit.aet.jplag.EngineProcess;
import de.tum.cit.aet.jplag.JobOptions;
import tools.jackson.databind.json.JsonMapper;

class WorkerAnalysisTest {

    private static final String JAVA_SOURCE = """
            class Calculator {
                int sumPositive(int[] values) {
                    int total = 0;
                    for (int value : values) {
                        if (value > 0) {
                            total += value;
                        }
                    }
                    return total;
                }
            }
            """;

    private static final String TEXT = "A careful comparison of the two manuscripts reveals repeated phrases and extensive agreement throughout the introductory discussion.";

    @TempDir
    Path temporary;

    @Test
    void reportsOutputSizeRejectionWhenWritingJson() {
        var output = new OutputStream() {
            @Override
            public void write(int value) throws IOException {
                throw new AnalysisRejectedException("Result size limit exceeded");
            }
        };
        var result = new AnalysisResult(0, new int[10], List.of(), Map.of());
        var rejected = assertThrows(AnalysisRejectedException.class, () -> WorkerAnalysis.writeResult(output, result));
        assertEquals("Result size limit exceeded", rejected.getMessage());
    }

    private Path javaSubmissions() throws IOException {
        Path sources = Files.createDirectory(temporary.resolve("sources"));
        for (String name : List.of("123-alice", "456-bob")) {
            Files.writeString(Files.createDirectories(sources.resolve(name).resolve("src")).resolve("Calculator.java"), JAVA_SOURCE);
        }
        return sources;
    }

    private Path analyze(JobOptions options, Path sources) throws Exception {
        Path result = temporary.resolve("result");
        try (var analysis = new EngineProcess(System.getProperty("engine.classpath"), List.of("-Xmx256m"))) {
            analysis.execute(options, sources, result, Duration.ofMinutes(1));
        }
        return result;
    }

    private AnalysisResult readAnalysis(Path result) {
        return JsonMapper.builder().build().readValue(result.toFile(), AnalysisResult.class);
    }

    @Test
    void producesMatchesAndRelativeTokenPositionsWithAnUndersizedTemplate() throws Exception {
        var sources = javaSubmissions();
        Files.writeString(Files.createDirectories(sources.resolve("template")).resolve("Empty.java"), "class Empty {}");
        var result = readAnalysis(analyze(new JobOptions("JAVA", 75, "template", false), sources));
        assertEquals(Set.of("123-alice", "456-bob"), result.submissions().keySet());
        var comparison = result.comparisons().getFirst();
        assertEquals(100, comparison.similarity());
        assertEquals(Set.of("123-alice", "456-bob"), Set.of(comparison.first(), comparison.second()));
        assertFalse(comparison.matches().isEmpty());
        for (var match : comparison.matches()) {
            assertTrue(match.startA() >= 0 && match.startA() + match.length() <= result.submissions().get(comparison.first()).size());
            assertTrue(match.startB() >= 0 && match.startB() + match.length() <= result.submissions().get(comparison.second()).size());
        }
        for (var submission : result.submissions().values()) {
            assertEquals(submission.size(), submission.elements().size());
            assertTrue(submission.elements().stream().allMatch(token -> token.file().equals("src/Calculator.java")));
            assertTrue(submission.elements().stream().anyMatch(token -> token.line() == 3 && token.endLine() == 3 && token.column() > 0 && token.endColumn() > token.column()));
        }
    }

    @Test
    void excludesTemplateMatchesFromTheComparison() throws Exception {
        Path sources = javaSubmissions();
        Files.writeString(Files.createDirectory(sources.resolve("template")).resolve("Calculator.java"), JAVA_SOURCE);
        var result = readAnalysis(analyze(new JobOptions("JAVA", 75, "template", false), sources));
        assertTrue(result.comparisons().isEmpty());
        assertTrue(result.submissions().isEmpty());
    }

    @Test
    void limitsTextComparisonsAndKeepsDistributionAcrossAllPairs() throws Exception {
        Path sources = Files.createDirectory(temporary.resolve("sources"));
        for (int index = 0; index < 33; index++) {
            Files.writeString(sources.resolve(index + "-author.txt"), TEXT);
        }

        AnalysisResult result = readAnalysis(analyze(new JobOptions("TEXT", 90, null, false), sources));
        assertEquals(500, result.comparisons().size());
        assertArrayEquals(new int[] { 0, 0, 0, 0, 0, 0, 0, 0, 0, 528 }, result.similarityDistribution());
        assertTrue(result.submissions().keySet().stream().allMatch(name -> name.endsWith("-author.txt")));
        for (var submission : result.submissions().values()) {
            assertTrue(submission.size() > 0);
            assertTrue(submission.elements().stream().allMatch(token -> token.file() == null));
        }
    }

    @Test
    void exportsANativeReportWithSubmissionSources() throws Exception {
        var report = analyze(new JobOptions("JAVA", 0, null, true), javaSubmissions());
        try (ZipFile zip = new ZipFile(report.toFile())) {
            assertNotNull(zip.getEntry("runInformation.json"));
            assertNotNull(zip.getEntry("topComparisons.json"));
            assertTrue(zip.stream().anyMatch(entry -> entry.getName().startsWith("files/") && entry.getName().endsWith("/src/Calculator.java")));
        }
    }

    @Test
    void rejectsUnsupportedLanguagesBeforeRetrying() throws IOException {
        var sources = javaSubmissions();
        var failure = assertThrows(AnalysisRejectedException.class, () -> analyze(new JobOptions("EMPTY", 0, null, false), sources));
        assertTrue(failure.getMessage().contains("EMPTY"));
    }

    @Test
    void enforcesTheRemainingJobLifetime() throws IOException {
        var sources = javaSubmissions();
        try (var analysis = new EngineProcess(System.getProperty("engine.classpath"), List.of("-Xmx256m"))) {
            var failure = assertThrows(IOException.class, () -> analysis.execute(new JobOptions("JAVA", 0, null, false), sources,
                    temporary.resolve("result"), Duration.ofNanos(1)));
            assertFalse(failure instanceof AnalysisRejectedException);
            assertTrue(failure.getMessage().contains("time limit"));
            assertFalse(Files.exists(temporary.resolve("result")));
        }
    }

    @ParameterizedTest
    @CsvSource({ "UTF-8, A multilingual submission with accents and punctuation — déjà écrit.",
            "windows-1252, L’été était déjà là et les élèves français préparaient leur dernière épreuve à l’école.", "Shift_JIS, これは日本語の文字コードを判定するための文章です。学校で新しい言語の勉強をしています。" })
    void decodesSubmissionEncodings(String encoding, String content) throws IOException, ParsingException {
        Path source = temporary.resolve("submission.txt");
        Files.writeString(source, content, Charset.forName(encoding));
        assertEquals(content, FileUtils.readFileContent(source.toFile(), true));
        var submissionEncoding = FileUtils.detectCharsetFromMultiple(List.of(source.toFile()), true);
        assertEquals(content, Files.readString(source, submissionEncoding));
    }
}
