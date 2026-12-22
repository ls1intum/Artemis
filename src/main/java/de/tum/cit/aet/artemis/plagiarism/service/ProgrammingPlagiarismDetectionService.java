package de.tum.cit.aet.artemis.plagiarism.service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.localvc.service.GitService;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCheckState;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.service.cache.PlagiarismCacheService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.Repository;
import de.tum.cit.aet.artemis.programming.exception.GitException;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;

@Conditional(PlagiarismEnabled.class)
@Lazy
@Service
public class ProgrammingPlagiarismDetectionService {

    @Value("${artemis.repo-download-clone-path}")
    private Path repoDownloadClonePath;

    private static final Logger log = LoggerFactory.getLogger(ProgrammingPlagiarismDetectionService.class);

    private final TempFileUtilService tempFileUtilService;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final PlagiarismService plagiarismService;

    private final GitService gitService;

    private final StudentParticipationRepository studentParticipationRepository;

    private final JPlagService jplagService;

    private final PlagiarismWebsocketService plagiarismWebsocketService;

    private final PlagiarismCacheService plagiarismCacheService;

    public ProgrammingPlagiarismDetectionService(TempFileUtilService tempFileUtilService, ProgrammingExerciseRepository programmingExerciseRepository,
            PlagiarismService plagiarismService, GitService gitService, StudentParticipationRepository studentParticipationRepository, JPlagService jplagService,
            PlagiarismWebsocketService plagiarismWebsocketService, PlagiarismCacheService plagiarismCacheService) {
        this.tempFileUtilService = tempFileUtilService;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.plagiarismService = plagiarismService;
        this.gitService = gitService;
        this.studentParticipationRepository = studentParticipationRepository;
        this.jplagService = jplagService;
        this.plagiarismWebsocketService = plagiarismWebsocketService;
        this.plagiarismCacheService = plagiarismCacheService;
    }

    /**
     * downloads all repos of the exercise and runs JPlag
     *
     * @param programmingExerciseId the id of the programming exercises which should be checked
     * @param similarityThreshold   ignore comparisons whose similarity is below this threshold (in % between 0 and 100)
     * @param minimumScore          consider only submissions whose score is greater or equal to this value
     * @param minimumSize           consider only submissions whose number of lines in diff to template is greater or equal to this value
     * @return the text plagiarism result container with up to 500 comparisons with the highest similarity values
     * @throws IOException is thrown for file handling errors
     */
    public PlagiarismResult checkPlagiarism(long programmingExerciseId, float similarityThreshold, int minimumScore, int minimumSize) throws IOException {
        long start = System.nanoTime();
        var topic = plagiarismWebsocketService.getProgrammingExercisePlagiarismCheckTopic(programmingExerciseId);

        final var programmingExercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(programmingExerciseId);

        var courseId = claimCourse(programmingExercise);
        try {
            Map<Long, String> comparedCommitHashes = new ConcurrentHashMap<>();
            var result = withRepositories(programmingExercise, minimumScore, minimumSize, comparedCommitHashes,
                    (sources, template) -> jplagService.compare(programmingExercise, sources, programmingExercise.getProgrammingLanguage().name(), similarityThreshold, template));
            assignComparedCommitHashes(result, comparedCommitHashes);

            log.info("JPlag programming comparison done in {}", TimeLogUtil.formatDurationFrom(start));
            plagiarismWebsocketService.notifyInstructorAboutPlagiarismState(topic, PlagiarismCheckState.COMPLETED, List.of());
            return result;
        }
        finally {
            plagiarismCacheService.finishPlagiarismCheck(courseId);
        }
    }

    /**
     * downloads all repos of the exercise and runs JPlag
     *
     * @param programmingExerciseId the id of the programming exercises which should be checked
     * @param similarityThreshold   ignore comparisons whose similarity is below this threshold (in % between 0 and 100)
     * @param minimumScore          consider only submissions whose score is greater or equal to this value
     * @param minimumSize           consider only submissions whose number of lines in diff to template is greater or equal to this value
     * @return a zip file that can be returned to the client
     */
    public File checkPlagiarismWithJPlagReport(long programmingExerciseId, float similarityThreshold, int minimumScore, int minimumSize) {
        var exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationElseThrow(programmingExerciseId);
        var courseId = claimCourse(exercise);
        try {
            return withRepositories(exercise, minimumScore, minimumSize, new ConcurrentHashMap<>(),
                    (sources, template) -> jplagService.report(exercise, sources, similarityThreshold, template));
        }
        finally {
            plagiarismCacheService.finishPlagiarismCheck(courseId);
        }
    }

    // Always claim before entering the try block. A refused caller must never release the active check.
    private Long claimCourse(ProgrammingExercise exercise) {
        var courseId = exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId();
        if (!plagiarismCacheService.tryStartPlagiarismCheck(courseId)) {
            throw new BadRequestAlertException("Only one active plagiarism check per course allowed", "PlagiarismCheck", "oneActivePlagiarismCheck");
        }
        return courseId;
    }

    private <T> T withRepositories(ProgrammingExercise exercise, int minimumScore, int minimumSize, Map<Long, String> comparedCommitHashes, BiFunction<Path, String, T> compare) {
        var participations = findStudentParticipationsForComparison(exercise, minimumScore);
        if (participations.size() < 2) {
            throw new BadRequestAlertException("Insufficient amount of valid submissions available for comparison after applying minimum score filter", "Plagiarism Check",
                    "notEnoughSubmissions");
        }

        final Path target;
        try {
            target = tempFileUtilService.createTempDirectory(repoDownloadClonePath, "jplag-repos-");
        }
        catch (IOException ex) {
            throw new InternalServerErrorException("Could not create the working directory for the plagiarism check", ex);
        }

        List<Repository> repositories = new ArrayList<>();
        try {
            var template = cloneTemplateRepository(exercise, target);
            template.ifPresent(repositories::add);
            var students = downloadStudentRepositories(exercise, participations, target, minimumSize, comparedCommitHashes);
            repositories.addAll(students);
            if (students.size() < 2) {
                throw new BadRequestAlertException(
                        "Insufficient amount of valid and long enough submissions available for comparison after applying minimum score and minimum size filters",
                        "Plagiarism Check", "notEnoughSubmissions");
            }

            var topic = plagiarismWebsocketService.getProgrammingExercisePlagiarismCheckTopic(exercise.getId());
            plagiarismWebsocketService.notifyInstructorAboutPlagiarismState(topic, PlagiarismCheckState.RUNNING, List.of("Running JPlag..."));
            return compare.apply(target.resolve(exercise.getProjectKey()), template.map(repo -> repo.getLocalPath().getFileName().toString()).orElse(null));
        }
        finally {
            deleteLocalRepositories(repositories);
            if (!FileSystemUtils.deleteRecursively(target.toFile())) {
                log.warn("Could not delete JPlag working directory {}", target);
            }
        }
    }

    private void deleteLocalRepositories(List<Repository> repositories) {
        repositories.parallelStream().forEach(repository -> {
            var localPath = repository.getLocalPath();
            try {
                deleteTempLocalRepository(repository);
            }
            catch (GitException ex) {
                log.error("Delete repository {} did not work as expected: {}", localPath, ex.getMessage());
            }
        });
    }

    /**
     * Deletes the locally checked out repository.
     *
     * @param repository The repository that should get deleted
     */
    public void deleteTempLocalRepository(@Nullable Repository repository) {
        // we do some cleanup here to prevent future errors with file handling
        // We can always delete the repository as it won't be used by the student (separate path)
        if (repository != null) {
            try {
                gitService.deleteLocalRepository(repository);
            }
            catch (IOException ex) {
                log.warn("Could not delete temporary repository {}: {}", repository.getLocalPath().toString(), ex.getMessage());
            }
        }
    }

    /**
     * Find all studentParticipations of the given exercise for plagiarism comparison.
     * Filter out participations without submissions (i.e. empty submissions)
     *
     * @param programmingExercise ProgrammingExercise to fetch the participations for
     * @param minimumScore        consider only submissions whose score is greater or equal to this value
     * @return an unmodifiable list containing the latest text submission for every participation
     */
    public List<ProgrammingExerciseParticipation> findStudentParticipationsForComparison(ProgrammingExercise programmingExercise, int minimumScore) {
        long start = System.nanoTime();
        var studentParticipations = studentParticipationRepository.findAllForPlagiarism(programmingExercise.getId(), minimumScore);
        log.info("findAllForPlagiarism took {}", TimeLogUtil.formatDurationFrom(start));

        return studentParticipations.parallelStream().filter(participation -> !participation.isPracticeMode())
                .filter(participation -> participation instanceof ProgrammingExerciseStudentParticipation).filter(plagiarismService.filterForStudents())
                .map(participation -> (ProgrammingExerciseParticipation) participation).filter(participation -> participation.getVcsRepositoryUri() != null).toList();
    }

    private Optional<Repository> cloneTemplateRepository(ProgrammingExercise programmingExercise, Path targetPath) {
        try {
            var templateRepo = gitService.getOrCheckoutRepository(programmingExercise.getTemplateParticipation(), targetPath, false);
            gitService.resetToOriginHead(templateRepo); // start with clean state
            return Optional.of(templateRepo);
        }
        catch (GitException | GitAPIException ex) {
            log.error("Clone template repository {} in exercise '{}' did not work as expected: {}", programmingExercise.getTemplateParticipation().getVcsRepositoryUri(),
                    programmingExercise.getTitle(), ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Stores the commit that was compared for each participation, so that a later view of the comparison shows exactly the compared state.
     * The compared ids of a programming comparison are participation ids.
     */
    private static void assignComparedCommitHashes(PlagiarismResult result, Map<Long, String> comparedCommitHashes) {
        for (PlagiarismComparison comparison : result.getComparisons()) {
            for (PlagiarismSubmission submission : comparison.getSubmissions()) {
                if (submission != null) {
                    submission.setCommitHash(comparedCommitHashes.get(submission.getSubmissionId()));
                }
            }
        }
    }

    private static String headCommitHash(Repository repository) {
        try {
            ObjectId head = repository.resolve(Constants.HEAD);
            return head == null ? null : head.getName();
        }
        catch (IOException e) {
            log.warn("Could not resolve the head commit of repository {}: {}", repository.getLocalPath(), e.getMessage());
            return null;
        }
    }

    private List<Repository> downloadStudentRepositories(ProgrammingExercise programmingExercise, List<ProgrammingExerciseParticipation> participations, Path targetPath,
            int minimumTokenSize, Map<Long, String> comparedCommitHashes) {
        // Used for sending progress notifications
        var topic = plagiarismWebsocketService.getProgrammingExercisePlagiarismCheckTopic(programmingExercise.getId());

        int maxRepositories = participations.size();

        plagiarismWebsocketService.notifyInstructorAboutPlagiarismState(topic, PlagiarismCheckState.RUNNING, List.of("Downloading repositories: 0/" + maxRepositories));

        List<Repository> studentRepositories = participations.parallelStream().map(participation -> {
            try {
                Repository repo = gitService.getOrCheckoutRepositoryForJPlag(participation, targetPath);
                gitService.resetToOriginHead(repo); // start with clean state
                String comparedCommitHash = headCommitHash(repo);
                if (comparedCommitHash != null) {
                    comparedCommitHashes.put(participation.getId(), comparedCommitHash);
                }

                // Check if repository meets minimum size requirement
                if (minimumTokenSize > 0) {
                    boolean meetsMinimumSize = meetsMinimumSize(repo, programmingExercise, minimumTokenSize);

                    if (meetsMinimumSize) {
                        log.debug("Repository {} meets minimum size requirement ({} tokens), including in plagiarism check", participation.getVcsRepositoryUri(), minimumTokenSize);
                        return repo;
                    }
                    else {
                        log.info("Repository {} does not meet minimum size requirement ({} tokens), excluding from plagiarism check", participation.getVcsRepositoryUri(),
                                minimumTokenSize);
                        // Clean up the repository since we won't use it
                        try {
                            deleteTempLocalRepository(repo);
                        }
                        catch (Exception e) {
                            log.warn("Failed to delete filtered repository {}: {}", repo.getLocalPath(), e.getMessage());
                        }
                        return null;
                    }
                }
                else {
                    // If no minimum size is specified, include all repositories
                    return repo;
                }
            }
            catch (GitException | GitAPIException | InvalidPathException ex) {
                log.error("Clone student repository {} in exercise '{}' did not work as expected: {}", participation.getVcsRepositoryUri(), programmingExercise.getTitle(),
                        ex.getMessage());
                return null;
            }
        }).filter(Objects::nonNull).toList();

        // Update progress message
        var progressMessage = "Processing repositories: " + studentRepositories.size() + " valid out of " + maxRepositories + " total";
        plagiarismWebsocketService.notifyInstructorAboutPlagiarismState(topic, PlagiarismCheckState.RUNNING, List.of(progressMessage));

        log.info("Downloaded and filtered {} repositories out of {} participations for exercise {} (minimum token size: {} tokens)", studentRepositories.size(),
                participations.size(), programmingExercise.getId(), minimumTokenSize);

        return studentRepositories;
    }

    /**
     * Checks if a repository meets the minimum size requirement by counting tokens in relevant files.
     * Returns true as soon as the minimum token count is reached across all files.
     * Returns true in case of any errors to be INCLUSIVE. I/O errors should not prevent plagiarism check.
     *
     * @param repository          The repository to check
     * @param programmingExercise The programming exercise
     * @param minimumTokenSize    The minimum number of tokens required
     * @return true if the repository meets the minimum size requirement or if there are any errors
     */
    public static boolean meetsMinimumSize(Repository repository, ProgrammingExercise programmingExercise, int minimumTokenSize) {
        try {
            Path repoPath = repository.getLocalPath();
            if (!Files.exists(repoPath) || !Files.isDirectory(repoPath)) {
                log.warn("Repository path does not exist or is not a directory: {}", repoPath);
                return true;
            }

            // Get file extensions for the programming language for filtering
            Set<String> fileExtensions = programmingExercise.getProgrammingLanguage().getFileExtensions().stream().map(ext -> "." + ext).collect(Collectors.toSet());

            try (Stream<Path> paths = Files.walk(repoPath)) {
                List<Path> relevantFiles = paths.filter(Files::isRegularFile).filter(path -> {
                    // Only consider files with the correct file extension
                    String fileName = path.getFileName().toString().toLowerCase(Locale.ROOT);
                    return fileExtensions.stream().anyMatch(fileName::endsWith);
                }).toList();

                int totalTokenCount = 0;
                for (Path path : relevantFiles) {
                    totalTokenCount = FileUtil.countTokensInFile(path, minimumTokenSize, totalTokenCount);
                    if (totalTokenCount >= minimumTokenSize) {
                        // Return true as soon as the minimum token size is reached
                        return true;
                    }
                }

                // Return false if minimum token size was not reached after checking all files
                return false;
            }
        }
        catch (IOException e) {
            // Check for plagiarism if there is an error reading the repository
            log.warn("Failed to check repository token count {}: {}", repository.getLocalPath(), e.getMessage());
            return true;
        }
    }
}
