package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.ARTEMIS_FILE_PATH_PREFIX;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.io.FileUtils;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.service.ArchivalReportEntry;
import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.ZipFileService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.exercise.domain.BaseExercise;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseFieldsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionExportOptionsDTO;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;

/**
 * Service for exporting Exercises with the student submissions.
 */
// We cannot remove the abstract as this breaks the Spring Dependency Injection because then Spring doesn't know which bean to inject
@Profile(PROFILE_CORE)
@Lazy
@Service
public abstract class ExerciseWithSubmissionsExportService {

    public static final String EXPORTED_EXERCISE_DETAILS_FILE_PREFIX = "Exercise-Details";

    public static final String EXPORTED_EXERCISE_PROBLEM_STATEMENT_FILE_PREFIX = "Problem-Statement";

    // Dependency to ARTEMIS_FILE_PATH_PREFIX is OK because parsing problem statements is business logic
    private static final String API_MARKDOWN_FILE_PATH = "%smarkdown/".formatted(ARTEMIS_FILE_PATH_PREFIX);

    /**
     * An uploaded markdown file URL, with the file name as group 1. Applied only to rendered link destinations, never to Markdown source.
     */
    private static final Pattern EMBEDDED_FILE = Pattern.compile(Pattern.quote(API_MARKDOWN_FILE_PATH) + "([^\\s()\"'<>]+)");

    private static final Logger log = LoggerFactory.getLogger(ExerciseWithSubmissionsExportService.class);

    private final JsonMapper objectMapper;

    private final SubmissionExportService submissionExportService;

    private final TeamAssignmentConfigRepository teamAssignmentConfigRepository;

    private final PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    protected final FileService fileService;

    protected final ZipFileService zipFileService;

    protected ExerciseWithSubmissionsExportService(JsonMapper objectMapper, SubmissionExportService submissionExportService,
            TeamAssignmentConfigRepository teamAssignmentConfigRepository, PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository, FileService fileService,
            ZipFileService zipFileService) {
        this.objectMapper = objectMapper;
        this.submissionExportService = submissionExportService;
        this.teamAssignmentConfigRepository = teamAssignmentConfigRepository;
        this.plagiarismDetectionConfigRepository = plagiarismDetectionConfigRepository;
        this.fileService = fileService;
        this.zipFileService = zipFileService;
    }

    /**
     * Exports the exercise definition for download by an instructor: the problem statement with its embedded files and
     * the exercise details, in the same layout as in a course archive, but without any submissions.
     *
     * @param exercise the exercise to export
     * @param details  the content of the exercise details file, which also reports the given settings that are stored outside the exercise
     * @return the path to the zip file, which is deleted again after a few minutes
     * @throws IOException if the export is incomplete, for example because an embedded file is missing, or the zip file could not be created
     */
    public Path exportExerciseForDownload(ExerciseDataDTO exercise, Function<ExerciseSettingsDTO, Record> details) throws IOException {
        ExerciseFieldsDTO fields = exercise.fields();
        Path exportDir = fileService.createTemporaryDirectory(FilePathConverter.getTempFilePath(), "exercise-export-", 5);
        List<Path> pathsToBeZipped = new ArrayList<>();
        List<String> exportErrors = new ArrayList<>();
        exportProblemStatementWithEmbeddedFiles(fields, exportErrors, exportDir, pathsToBeZipped);
        exportExerciseDetails(fields, details, exportDir, pathsToBeZipped);
        // An exercise without a problem statement has nothing to export there, which the archive reports but is complete for a download.
        // Any other error leaves out a part the import needs, so the instructor gets an error instead of a file that does not work.
        if (fields.problemStatement() != null && !exportErrors.isEmpty()) {
            throw new IOException(String.join(" ", exportErrors));
        }
        var timestamp = ZonedDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("yyyyMMdd-Hmss"));
        String zipFileName = exercise.courseOrExamCourse().shortName() + "-" + fields.title() + "-" + fields.id() + "-" + timestamp + ".zip";
        Path zipFilePath = exportDir.resolve(FileUtil.sanitizeFilename(zipFileName));
        zipFileService.createTemporaryZipFile(zipFilePath, pathsToBeZipped, 5);
        return zipFilePath;
    }

    /**
     * Exports the problem statement as markdown file and copies all embedded files to the export directory.
     *
     * @param exercise        the exercise that is exported
     * @param exportErrors    a list of errors that occurred during the export
     * @param exportDir       the directory where the content of the export is stored
     * @param pathsToBeZipped the paths that should be included in the zip file
     */
    protected void exportProblemStatementAndEmbeddedFilesAndExerciseDetails(Exercise exercise, List<String> exportErrors, Path exportDir, List<Path> pathsToBeZipped)
            throws IOException {
        ExerciseFieldsDTO fields = ExerciseFieldsDTO.of(exercise);
        exportProblemStatementWithEmbeddedFiles(fields, exportErrors, exportDir, pathsToBeZipped);
        exportExerciseDetails(fields, settings -> exerciseDetailsForExport(exercise, settings), exportDir, pathsToBeZipped);
    }

    private void exportProblemStatementWithEmbeddedFiles(ExerciseFieldsDTO exercise, List<String> exportErrors, Path exportDir, List<Path> pathsToBeZipped) throws IOException {
        var problemStatementFileExtension = ".md";
        String problemStatementFileName = EXPORTED_EXERCISE_PROBLEM_STATEMENT_FILE_PREFIX + "-" + BaseExercise.sanitizeExerciseTitle(exercise.id(), exercise.title())
                + problemStatementFileExtension;
        String cleanProblemStatementFileName = FileUtil.sanitizeFilename(problemStatementFileName);
        var problemStatementExportPath = exportDir.resolve(cleanProblemStatementFileName);
        if (exercise.problemStatement() != null) {
            FileUtils.writeStringToFile(problemStatementExportPath.toFile(), exercise.problemStatement(), StandardCharsets.UTF_8);
            copyEmbeddedFiles(exercise, exportDir, pathsToBeZipped, exportErrors);
            pathsToBeZipped.add(problemStatementExportPath);
        }
        else {
            exportErrors.add("Could not export problem statement for exercise " + exercise.id() + " because it is null.");
            log.warn("Could not export problem statement for exercise {} because it is null.", exercise.id());
        }
    }

    /**
     * In case the problem statement contains embedded files, they need to be part of the zip, so they can be imported again.
     *
     * @param exercise        the exercise that is exported
     * @param outputDir       the directory where the content of the export is stored
     * @param pathsToBeZipped the paths that should be included in the zip file
     * @param exportErrors    List of failures that occurred during the export
     */
    private void copyEmbeddedFiles(ExerciseFieldsDTO exercise, Path outputDir, List<Path> pathsToBeZipped, List<String> exportErrors) {
        Set<String> fileNames = findEmbeddedFileNames(exercise.problemStatement());
        log.debug("Found embedded files: {} ", fileNames);
        if (fileNames.isEmpty()) {
            return;
        }
        Path embeddedFilesDir = outputDir.resolve("files");
        try {
            Files.createDirectories(embeddedFilesDir);
        }
        catch (IOException e) {
            exportErrors.add("Could not create directory for embedded files: " + e.getMessage());
            log.warn("Could not create directory for embedded files. Won't include embedded files.", e);
            return;
        }
        pathsToBeZipped.add(embeddedFilesDir);
        for (String fileName : fileNames) {
            try {
                FileUtils.copyFile(FilePathConverter.getMarkdownFilePath().resolve(fileName).toFile(), embeddedFilesDir.resolve(fileName).toFile());
            }
            catch (IOException e) {
                exportErrors.add("Failed to copy embedded files: " + e.getMessage());
                log.warn("Could not copy embedded file {} for exercise with id {}", fileName, exercise.id());
            }
        }
    }

    private static Set<String> findEmbeddedFileNames(String problemStatement) {
        Set<String> fileNames = new LinkedHashSet<>();
        // Rendering escapes code spans and fenced/indented code blocks. Parsing the resulting HTML also distinguishes actual
        // attributes from comments and literal paths in prose, while supporting reference-style Markdown and raw HTML links.
        // This HTML is only used to discover files; the exported problem statement remains unchanged.
        String html = HtmlRenderer.builder().build().render(Parser.builder().build().parse(problemStatement));
        for (var element : Jsoup.parseBodyFragment(html).select("img[src], a[href]")) {
            if (element.closest("pre, code") != null) {
                continue;
            }
            String url = element.attr(element.normalName().equals("img") ? "src" : "href");
            findEmbeddedFileName(url).ifPresent(fileNames::add);
        }
        return fileNames;
    }

    private static Optional<String> findEmbeddedFileName(String url) {
        try {
            String path = URI.create(url).getPath();
            if (path == null) {
                return Optional.empty();
            }
            Matcher matcher = EMBEDDED_FILE.matcher(path);
            if (!matcher.find()) {
                return Optional.empty();
            }
            String fileName = matcher.group(1);
            // Uploaded markdown files lie directly in the markdown directory. A link with a path names none of them, and an editor must not
            // be able to make the export copy a file from outside that directory.
            if (fileName.contains("/") || fileName.contains("\\") || fileName.equals("..")) {
                return Optional.empty();
            }
            return Optional.of(fileName);
        }
        catch (IllegalArgumentException _) {
            // Malformed URLs cannot refer to a local embedded file.
            return Optional.empty();
        }
    }

    /**
     * Projects the exercise into the record written to the exercise details file. Each exercise type returns the same
     * record its REST endpoints return, so the exported JSON keeps the field names the import and the clients read.
     *
     * @param exercise the exercise that is exported
     * @param settings its team assignment and plagiarism detection settings, which are stored outside the exercise
     * @return the entity-free exercise details
     */
    protected abstract Record exerciseDetailsForExport(Exercise exercise, ExerciseSettingsDTO settings);

    /**
     * Exports the exercise details as json file.
     *
     * @param exercise        the exercise that is exported
     * @param details         the content of the file for the settings of the exercise
     * @param exportDir       the directory where the content of the export is stored
     * @param pathsToBeZipped the paths that should be included in the zip file
     */
    private void exportExerciseDetails(ExerciseFieldsDTO exercise, Function<ExerciseSettingsDTO, Record> details, Path exportDir, List<Path> pathsToBeZipped) {
        var exerciseDetailsFileExtension = ".json";
        String exerciseDetailsFileName = EXPORTED_EXERCISE_DETAILS_FILE_PREFIX + "-" + exercise.title() + exerciseDetailsFileExtension;
        String cleanExerciseDetailsFileName = FileUtil.sanitizeFilename(exerciseDetailsFileName);
        var exerciseDetailsExportPath = exportDir.resolve(cleanExerciseDetailsFileName);
        // The exported details report the team assignment and the plagiarism detection configuration, which an exercise does
        // not carry by itself.
        var settings = new ExerciseSettingsDTO(teamAssignmentConfigRepository.loadFor(exercise.id(), exercise.mode()), plagiarismDetectionConfigRepository.loadFor(exercise.id()),
                null);
        pathsToBeZipped.add(FileUtil.writeObjectToJsonFile(details.apply(settings), this.objectMapper, exerciseDetailsExportPath));
    }

    protected Path exportExerciseWithSubmissions(Exercise exercise, SubmissionExportOptionsDTO optionsDTO, Path exportDir, List<String> exportErrors,
            List<ArchivalReportEntry> reportEntries) {
        List<Path> pathsToBeZipped = new ArrayList<>();
        try {
            exportProblemStatementAndEmbeddedFilesAndExerciseDetails(exercise, exportErrors, exportDir, pathsToBeZipped);
        }
        // Jackson 3 exceptions are unchecked and no longer extend IOException, so a serialization failure would
        // otherwise unwind past here and drop the whole exercise from the archive instead of adding one line
        // to exportErrors and carrying on.
        catch (IOException | JacksonException e) {
            exportErrors.add("Failed to export problem statement and embedded files and exercise details for exercise " + exercise.getId() + ": " + e.getMessage());

        }
        submissionExportService.exportStudentSubmissions(exercise.getId(), optionsDTO, false, exportDir, exportErrors, reportEntries);
        return exportDir;
    }

}
