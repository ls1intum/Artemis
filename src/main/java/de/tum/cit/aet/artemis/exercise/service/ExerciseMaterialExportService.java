package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.ARTEMIS_FILE_PATH_PREFIX;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.ZipFileService;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.exercise.domain.BaseExercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;

/**
 * Writes the material of an exercise into a directory: the problem statement with its embedded files and the exercise details. It works on plain values, so a caller does not
 * have to load the exercise.
 */
public abstract class ExerciseMaterialExportService {

    public static final String EXPORTED_EXERCISE_DETAILS_FILE_PREFIX = "Exercise-Details";

    public static final String EXPORTED_EXERCISE_PROBLEM_STATEMENT_FILE_PREFIX = "Problem-Statement";

    // Dependency to ARTEMIS_FILE_PATH_PREFIX is OK because parsing problem statements is business logic
    private static final String API_MARKDOWN_FILE_PATH = "%smarkdown/".formatted(ARTEMIS_FILE_PATH_PREFIX);

    /**
     * An uploaded markdown file URL, with the file name as group 1. Applied only to rendered link destinations, never to Markdown source.
     */
    private static final Pattern EMBEDDED_FILE = Pattern.compile(Pattern.quote(API_MARKDOWN_FILE_PATH) + "([^\\s()\"'<>]+)");

    private static final Logger log = LoggerFactory.getLogger(ExerciseMaterialExportService.class);

    private final JsonMapper objectMapper;

    private final TeamAssignmentConfigRepository teamAssignmentConfigRepository;

    private final PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    protected final FileService fileService;

    protected final ZipFileService zipFileService;

    protected ExerciseMaterialExportService(JsonMapper objectMapper, TeamAssignmentConfigRepository teamAssignmentConfigRepository,
            PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository, FileService fileService, ZipFileService zipFileService) {
        this.objectMapper = objectMapper;
        this.teamAssignmentConfigRepository = teamAssignmentConfigRepository;
        this.plagiarismDetectionConfigRepository = plagiarismDetectionConfigRepository;
        this.fileService = fileService;
        this.zipFileService = zipFileService;
    }

    /**
     * Exports the problem statement as markdown file, copies all embedded files to the export directory and writes the exercise details as json file.
     *
     * @param exerciseId       the id of the exercise that is exported
     * @param title            its title
     * @param mode             whether teams or single students participate
     * @param problemStatement its problem statement, may be null
     * @param exerciseDetails  creates the entity-free exercise details from the team assignment and plagiarism detection settings, which are stored outside the exercise
     * @param exportErrors     a list of errors that occurred during the export
     * @param exportDir        the directory where the content of the export is stored
     * @param pathsToBeZipped  the paths that should be included in the zip file
     * @throws IOException if the problem statement cannot be written
     */
    protected void exportProblemStatementAndEmbeddedFilesAndExerciseDetails(Long exerciseId, String title, ExerciseMode mode, @Nullable String problemStatement,
            Function<ExerciseSettingsDTO, Record> exerciseDetails, List<String> exportErrors, Path exportDir, List<Path> pathsToBeZipped) throws IOException {
        exportProblemStatementWithEmbeddedFiles(exerciseId, title, problemStatement, exportErrors, exportDir, pathsToBeZipped);

        String cleanExerciseDetailsFileName = FileUtil.sanitizeFilename(EXPORTED_EXERCISE_DETAILS_FILE_PREFIX + "-" + title + ".json");
        // The exported details report the team assignment and the plagiarism detection configuration, which an exercise does
        // not carry by itself.
        var settings = new ExerciseSettingsDTO(teamAssignmentConfigRepository.loadFor(exerciseId, mode), plagiarismDetectionConfigRepository.loadFor(exerciseId), null);
        pathsToBeZipped.add(FileUtil.writeObjectToJsonFile(exerciseDetails.apply(settings), this.objectMapper, exportDir.resolve(cleanExerciseDetailsFileName)));
    }

    private void exportProblemStatementWithEmbeddedFiles(Long exerciseId, String title, @Nullable String problemStatement, List<String> exportErrors, Path exportDir,
            List<Path> pathsToBeZipped) throws IOException {
        var problemStatementFileExtension = ".md";
        String problemStatementFileName = EXPORTED_EXERCISE_PROBLEM_STATEMENT_FILE_PREFIX + "-" + BaseExercise.sanitizeExerciseTitle(exerciseId, title)
                + problemStatementFileExtension;
        String cleanProblemStatementFileName = FileUtil.sanitizeFilename(problemStatementFileName);
        var problemStatementExportPath = exportDir.resolve(cleanProblemStatementFileName);
        if (problemStatement != null) {
            FileUtils.writeStringToFile(problemStatementExportPath.toFile(), problemStatement, StandardCharsets.UTF_8);
            copyEmbeddedFiles(exerciseId, problemStatement, exportDir, pathsToBeZipped, exportErrors);
            pathsToBeZipped.add(problemStatementExportPath);
        }
        else {
            exportErrors.add("Could not export problem statement for exercise " + exerciseId + " because it is null.");
            log.warn("Could not export problem statement for exercise {} because it is null.", exerciseId);
        }
    }

    /**
     * In case the problem statement contains embedded files, they need to be part of the zip, so they can be imported again.
     *
     * @param exerciseId       the id of the exercise that is exported
     * @param problemStatement its problem statement
     * @param outputDir        the directory where the content of the export is stored
     * @param pathsToBeZipped  the paths that should be included in the zip file
     * @param exportErrors     List of failures that occurred during the export
     */
    private void copyEmbeddedFiles(Long exerciseId, String problemStatement, Path outputDir, List<Path> pathsToBeZipped, List<String> exportErrors) {
        Set<String> fileNames = findEmbeddedFileNames(problemStatement);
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
                log.warn("Could not copy embedded file {} for exercise with id {}", fileName, exerciseId);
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
}
