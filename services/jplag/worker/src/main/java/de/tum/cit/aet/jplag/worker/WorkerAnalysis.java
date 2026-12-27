package de.tum.cit.aet.jplag.worker;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import java.util.zip.ZipOutputStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.jplag.JPlag;
import de.jplag.JPlagResult;
import de.jplag.Language;
import de.jplag.Submission;
import de.jplag.Token;
import de.jplag.c.CLanguage;
import de.jplag.clustering.ClusteringOptions;
import de.jplag.cpp.CPPLanguage;
import de.jplag.csharp.CSharpLanguage;
import de.jplag.exceptions.BasecodeException;
import de.jplag.exceptions.ExitException;
import de.jplag.golang.GoLanguage;
import de.jplag.java.JavaLanguage;
import de.jplag.javascript.JavaScriptLanguage;
import de.jplag.kotlin.KotlinLanguage;
import de.jplag.options.JPlagOptions;
import de.jplag.python3.PythonLanguage;
import de.jplag.reporting.reportobject.ReportObjectFactory;
import de.jplag.rlang.RLanguage;
import de.jplag.rust.RustLanguage;
import de.jplag.swift.SwiftLanguage;
import de.jplag.text.NaturalLanguage;
import de.jplag.typescript.TypeScriptLanguage;
import de.tum.cit.aet.jplag.AnalysisRejectedException;
import de.tum.cit.aet.jplag.AnalysisResult;
import de.tum.cit.aet.jplag.EngineProcess;
import de.tum.cit.aet.jplag.JobOptions;
import de.tum.cit.aet.jplag.SourceArchive;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

public final class WorkerAnalysis {

    private static final Logger log = LoggerFactory.getLogger(WorkerAnalysis.class);
    private static final JsonMapper mapper = JsonMapper.builder().build();
    private static final int MAX_COMPARISONS = 500;

    private WorkerAnalysis() {
    }

    /** Arguments: language, similarity threshold, native report, sources, output, and optionally the base code directory. */
    public static void main(String[] args) throws IOException {
        JobOptions options = new JobOptions(args[0], Double.parseDouble(args[1]), args.length > 5 ? args[5] : null, Boolean.parseBoolean(args[2]));
        try {
            execute(options, Path.of(args[3]), Path.of(args[4]));
        }
        catch (AnalysisRejectedException exception) {
            Files.writeString(Path.of(EngineProcess.REJECTION_FILE), exception.getMessage());
            System.exit(EngineProcess.INPUT_REJECTED);
        }
    }

    private static void execute(JobOptions job, Path sources, Path output) throws IOException {
        if (!Double.isFinite(job.similarityThreshold()) || job.similarityThreshold() < 0 || job.similarityThreshold() > 100) {
            throw new AnalysisRejectedException("Similarity threshold must be a percentage between 0 and 100");
        }
        Language language = language(job.language());
        JPlagOptions options = new JPlagOptions(language, Set.of(sources.toFile()), Set.of())
                .withSimilarityThreshold(job.similarityThreshold() / 100.0)
                .withClusteringOptions(new ClusteringOptions().withEnabled(false));
        if (job.baseCodeDirectory() != null) {
            String name = job.baseCodeDirectory();
            if (name.isBlank() || name.equals(".") || name.equals("..") || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0) {
                throw new AnalysisRejectedException("Expected a repository name for the base code directory");
            }
            options = options.withBaseCodeSubmissionDirectory(sources.resolve(name).toFile());
        }

        JPlagResult result;
        try {
            result = run(options);
        }
        catch (ExitException exception) {
            throw new AnalysisRejectedException(exception.getMessage(), exception);
        }

        try (var stream = SourceArchive.boundedFile(output)) {
            if (job.report()) {
                try (var zip = new ZipOutputStream(stream)) {
                    new ReportObjectFactory(new NativeReportWriter(zip)).createAndSaveReport(result);
                }
                catch (UncheckedIOException e) {
                    throw e.getCause();
                }
            }
            else {
                writeResult(stream, toAnalysis(result, language instanceof NaturalLanguage));
            }
        }
    }

    static void writeResult(OutputStream output, AnalysisResult result) throws AnalysisRejectedException {
        try {
            mapper.writeValue(output, result);
        }
        catch (JacksonException e) {
            for (Throwable cause = e.getCause(); cause != null; cause = cause.getCause()) {
                if (cause instanceof AnalysisRejectedException rejected) {
                    throw rejected;
                }
            }
            throw e;
        }
    }

    private static JPlagResult run(JPlagOptions options) throws ExitException {
        try {
            return JPlag.run(options);
        }
        catch (BasecodeException exception) {
            // A missing, unparsable or too-small template must not prevent comparing the student submissions.
            log.warn("Retrying the comparison without the template: {}", exception.getMessage());
            return JPlag.run(options.withBaseCodeSubmissionDirectory(null));
        }
    }

    static Language language(String name) throws AnalysisRejectedException {
        return switch (name) {
            case "C" -> new CLanguage();
            case "C_PLUS_PLUS" -> new CPPLanguage();
            case "C_SHARP" -> new CSharpLanguage();
            case "GO" -> new GoLanguage();
            case "JAVA" -> new JavaLanguage();
            case "JAVASCRIPT" -> new JavaScriptLanguage();
            case "KOTLIN" -> new KotlinLanguage();
            case "PYTHON" -> new PythonLanguage();
            case "R" -> new RLanguage();
            case "RUST" -> new RustLanguage();
            case "SWIFT" -> new SwiftLanguage();
            case "TYPESCRIPT" -> new TypeScriptLanguage();
            case "TEXT" -> new NaturalLanguage();
            case null, default -> throw new AnalysisRejectedException("Unsupported JPlag language: " + name);
        };
    }

    private static AnalysisResult toAnalysis(JPlagResult result, boolean text) {
        var submissions = new HashMap<String, AnalysisResult.Submission>();
        List<AnalysisResult.Comparison> comparisons = new ArrayList<>();
        for (var comparison : result.getComparisons(MAX_COMPARISONS)) {
            Submission first = comparison.firstSubmission();
            Submission second = comparison.secondSubmission();
            submissions.computeIfAbsent(first.getName(), name -> toSubmission(first, text));
            submissions.computeIfAbsent(second.getName(), name -> toSubmission(second, text));
            var matches = comparison.matches().stream().map(match -> new AnalysisResult.Match(match.startOfFirst(), match.startOfSecond(), match.minimumLength())).toList();
            comparisons.add(new AnalysisResult.Comparison(first.getName(), second.getName(), comparison.similarity() * 100, matches));
        }

        int[] distribution = new int[10];
        int[] percentiles = result.getSimilarityDistribution();
        for (int index = 0; index < percentiles.length; index++) {
            distribution[index / 10] += percentiles[index];
        }
        return new AnalysisResult(result.getDuration(), distribution, comparisons, submissions);
    }

    private static AnalysisResult.Submission toSubmission(Submission submission, boolean text) {
        var root = submission.getRoot().toPath();
        var elements = submission.getTokenList().stream().filter(Objects::nonNull).map(token -> toElement(root, token, text)).toList();
        return new AnalysisResult.Submission(submission.getNumberOfTokens(), elements);
    }

    private static AnalysisResult.Element toElement(Path root, Token token, boolean text) {
        // The path is compared with paths of the Git repository, which separate their parts with a slash on every platform
        String file = text ? null : root.relativize(token.getFile().toPath()).toString().replace(File.separatorChar, '/');
        // Keep the legacy length alongside the explicit end position for existing Artemis clients.
        @SuppressWarnings("removal")
        int length = token.getLength();
        return new AnalysisResult.Element(file, token.getStartLine(), token.getStartColumn(), length, token.getEndLine(), token.getEndColumn());
    }
}
