package de.tum.cit.aet.artemis.plagiarism.service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.commons.lang3.Strings;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableException;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismMatch;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmissionElement;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.jplag.AnalysisRejectedException;
import de.tum.cit.aet.jplag.AnalysisResult;
import de.tum.cit.aet.jplag.JobOptions;
import de.tum.cit.aet.jplag.JplagClient;
import de.tum.cit.aet.jplag.QueueFullException;
import de.tum.cit.aet.jplag.WorkerUnavailableException;

/** Submits prepared sources to the JPlag engine and converts its response into the exercise's comparison entities. */
@Lazy
@Service
@Conditional(PlagiarismEnabled.class)
public class JPlagService {

    private static final Logger log = LoggerFactory.getLogger(JPlagService.class);

    private final JplagClient jplag;

    private final JsonMapper mapper;

    private final TempFileUtilService tempFileUtilService;

    private final FileService fileService;

    public JPlagService(JplagClient jplag, JsonMapper mapper, TempFileUtilService tempFileUtilService, FileService fileService) {
        this.jplag = jplag;
        this.mapper = mapper;
        this.tempFileUtilService = tempFileUtilService;
        this.fileService = fileService;
    }

    PlagiarismResult compare(Exercise exercise, Path sources, String language, double threshold, @Nullable String baseCode) {
        // Each request owns the parent of its submission directory, including this sibling result file.
        Path output = sources.resolveSibling("result.json");
        // Bind both the ID and the login to an entry prepared by this core before contacting the worker.
        Set<String> exported;
        try (var entries = Files.list(sources)) {
            exported = entries
                    .filter(path -> exercise.getExerciseType() == ExerciseType.TEXT ? Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                            : Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .map(path -> path.getFileName().toString()).filter(name -> !name.equals(baseCode)).collect(Collectors.toSet());
        }
        catch (IOException ex) {
            throw new InternalServerErrorException("Could not read the exported JPlag submissions", ex);
        }
        submit(new JobOptions(language, threshold, baseCode, false), sources, output);
        final AnalysisResult response;
        try {
            response = mapper.readValue(output.toFile(), AnalysisResult.class);
        }
        catch (JacksonException ex) {
            throw new InternalServerErrorException("Could not read the JPlag worker response", ex);
        }
        if (response == null || response.comparisons() == null || response.submissions() == null || !exported.containsAll(response.submissions().keySet())) {
            throw new InternalServerErrorException("Invalid submissions in JPlag worker response");
        }
        var result = new PlagiarismResult();
        result.setExercise(exercise);
        result.setDuration(response.duration());
        result.setSimilarityDistribution(response.similarityDistribution());
        for (var pair : response.comparisons()) {
            if (pair == null || response.submissions().get(pair.first()) == null || response.submissions().get(pair.second()) == null || pair.first().equals(pair.second())) {
                throw new InternalServerErrorException("Invalid submission pair in JPlag worker response");
            }
            var comparison = new PlagiarismComparison();
            comparison.setSubmissionA(toSubmission(pair.first(), response.submissions().get(pair.first()), exercise));
            comparison.setSubmissionB(toSubmission(pair.second(), response.submissions().get(pair.second()), exercise));
            comparison.setMatches(pair.matches().stream().map(match -> {
                var entity = new PlagiarismMatch();
                entity.setStartA(match.startA());
                entity.setStartB(match.startB());
                entity.setLength(match.length());
                return entity;
            }).collect(Collectors.toSet()));
            comparison.setSimilarity(pair.similarity());
            comparison.setStatus(PlagiarismStatus.NONE);
            comparison.setPlagiarismResult(result);
            result.getComparisons().add(comparison);
        }
        return result;
    }

    File report(ProgrammingExercise exercise, Path sources, double threshold, @Nullable String baseCode) {
        final Path directory;
        try {
            directory = tempFileUtilService.createTempDirectory("jplag-report-");
        }
        catch (IOException ex) {
            throw new InternalServerErrorException("Could not create the JPlag report directory", ex);
        }

        Path output = directory.resolve(exercise.getProjectKey() + "-JPlag-Report.zip");
        try {
            submit(new JobOptions(exercise.getProgrammingLanguage().name(), threshold, baseCode, true), sources, output);
            fileService.scheduleDirectoryPathForRecursiveDeletion(directory, 5);
            return output.toFile();
        }
        catch (RuntimeException ex) {
            FileSystemUtils.deleteRecursively(directory.toFile());
            throw ex;
        }
    }

    /** Fails early if JPlag would refuse a check now, before the caller exports or clones any submissions. */
    void requireCapacity() {
        call(jplag::requireCapacity);
    }

    private void submit(JobOptions options, Path sources, Path output) {
        call(() -> jplag.submit(options, sources, output));
    }

    @FunctionalInterface
    private interface JplagCall {

        void run() throws IOException;
    }

    private static void call(JplagCall call) {
        try {
            call.run();
        }
        catch (AnalysisRejectedException ex) {
            throw new BadRequestAlertException(ex.getMessage(), "Plagiarism Check", "jplagException");
        }
        catch (QueueFullException ex) {
            throw new BadRequestAlertException("Other plagiarism checks are running at the moment. Try again after one of them finishes.", "Plagiarism Check",
                    "plagiarismCheckQueueFull");
        }
        catch (WorkerUnavailableException ex) {
            log.error("Plagiarism checks are unavailable: {}", ex.getMessage());
            throw new ServiceUnavailableException("Plagiarism checks are unavailable at the moment. Please contact your administrator.");
        }
        catch (IOException ex) {
            throw new InternalServerErrorException("Could not complete the JPlag request", ex);
        }
    }

    private static PlagiarismSubmission toSubmission(String name, AnalysisResult.Submission source, Exercise exercise) {
        var submission = new PlagiarismSubmission();
        String identifier = exercise.getExerciseType() == ExerciseType.TEXT ? Strings.CS.removeEnd(name, ".txt") : name;
        String[] idAndLogin = identifier.split("-", 2);
        submission.setStudentLogin(idAndLogin.length == 2 ? idAndLogin[1] : "unknown");
        if (idAndLogin.length == 2) {
            try {
                submission.setSubmissionId(Long.parseLong(idAndLogin[0]));
            }
            catch (NumberFormatException ex) {
                log.warn("Invalid submission ID in JPlag result: {}", idAndLogin[0]);
            }
        }

        submission.setSize(source.size());
        // Submissions and their elements belong to exactly one comparison in the database.
        var elements = new ArrayList<PlagiarismSubmissionElement>(source.elements().size());
        for (var token : source.elements()) {
            var element = new PlagiarismSubmissionElement();
            element.setFile(token.file());
            element.setLine(token.line());
            element.setColumn(token.column());
            element.setLength(token.length());
            element.setEndLine(token.endLine());
            element.setEndColumn(token.endColumn());
            element.setPlagiarismSubmission(submission);
            elements.add(element);
        }
        submission.setElements(elements);
        return submission;
    }
}
