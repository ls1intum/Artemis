package de.tum.cit.aet.artemis.plagiarism.service;

import static de.tum.cit.aet.artemis.plagiarism.service.PlagiarismService.hasMinimumScore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.FileSystemUtils;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCheckState;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.service.cache.PlagiarismCacheService;
import de.tum.cit.aet.artemis.text.api.TextSubmissionExportApi;
import de.tum.cit.aet.artemis.text.config.TextApiNotPresentException;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

@Conditional(PlagiarismEnabled.class)
@Lazy
@Service
public class TextPlagiarismDetectionService {

    private static final Logger log = LoggerFactory.getLogger(TextPlagiarismDetectionService.class);

    private final Optional<TextSubmissionExportApi> textSubmissionExportApi;

    private final PlagiarismWebsocketService plagiarismWebsocketService;

    private final PlagiarismCacheService plagiarismCacheService;

    private final PlagiarismService plagiarismService;

    private final TempFileUtilService tempFileUtilService;

    private final JPlagService jplagService;

    public TextPlagiarismDetectionService(Optional<TextSubmissionExportApi> textSubmissionExportApi, PlagiarismWebsocketService plagiarismWebsocketService,
            PlagiarismCacheService plagiarismCacheService, PlagiarismService plagiarismService, TempFileUtilService tempFileUtilService, JPlagService jplagService) {
        this.textSubmissionExportApi = textSubmissionExportApi;
        this.plagiarismWebsocketService = plagiarismWebsocketService;
        this.plagiarismCacheService = plagiarismCacheService;
        this.plagiarismService = plagiarismService;
        this.tempFileUtilService = tempFileUtilService;
        this.jplagService = jplagService;
    }

    /**
     * Reduce a TextExercise Object to a list of latest text submissions. Filters the empty ones because they do not need to be compared
     *
     * @param exerciseWithParticipationsAndSubmissions TextExercise with fetched participations and submissions
     * @param minimumScore                             consider only submissions whose score is greater or equal to this value
     * @param minimumSize                              consider only submissions whose number of words is greater or equal to this value
     * @return List containing the latest text submission for every participation
     */
    public List<TextSubmission> textSubmissionsForComparison(TextExercise exerciseWithParticipationsAndSubmissions, int minimumScore, int minimumSize) {
        var textSubmissions = exerciseWithParticipationsAndSubmissions.getStudentParticipations().parallelStream().filter(plagiarismService.filterForStudents())
                .map(Participation::findLatestSubmission).filter(Optional::isPresent).map(Optional::get).filter(submission -> submission instanceof TextSubmission)
                .map(submission -> (TextSubmission) submission).filter(submission -> minimumSize == 0 || submission.getText() != null && submission.countWords() >= minimumSize)
                .filter(submission -> hasMinimumScore(submission, minimumScore)).toList();

        log.info("Found {} text submissions in exercise {}", textSubmissions.size(), exerciseWithParticipationsAndSubmissions.getId());

        return textSubmissions.parallelStream().filter(textSubmission -> !textSubmission.isEmpty()).toList();
    }

    /**
     * Download all submissions of the exercise, run JPlag, and return the result
     *
     * @param textExercise        to detect plagiarism for
     * @param similarityThreshold ignore comparisons whose similarity is below this threshold (in % between 0 and 100)
     * @param minimumScore        consider only submissions whose score is greater or equal to this value
     * @param minimumSize         consider only submissions whose size is greater or equal to this value
     * @return the similarities and matching text for the selected submissions
     */
    public PlagiarismResult checkPlagiarism(TextExercise textExercise, float similarityThreshold, int minimumScore, int minimumSize) {
        // Decide whether there is anything to compare before claiming the course: a request that cannot run must not
        // occupy the course for the instructor who could have started a real check instead.
        final List<TextSubmission> textSubmissions = textSubmissionsForComparison(textExercise, minimumScore, minimumSize);
        if (textSubmissions.size() < 2) {
            log.info("Insufficient amount of submissions for plagiarism detection. Inform the client with a bad request response.");
            throw new BadRequestAlertException("Insufficient amount of valid and long enough submissions available for comparison", "Plagiarism Check", "notEnoughSubmissions");
        }

        // Only one plagiarism check per course allowed. Claiming happens before the try block because the finally below
        // releases the course, and a caller that was refused must not release the check somebody else is running.
        var courseId = textExercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId();
        if (!plagiarismCacheService.tryStartPlagiarismCheck(courseId)) {
            throw new BadRequestAlertException("Only one active plagiarism check per course allowed", "PlagiarismCheck", "oneActivePlagiarismCheck");
        }

        Path workspace = null;
        try {
            long start = System.nanoTime();
            var topic = plagiarismWebsocketService.getTextExercisePlagiarismCheckTopic(textExercise.getId());
            workspace = tempFileUtilService.createTempDirectory("jplag-text-");
            Path sources = Files.createDirectory(workspace.resolve("submissions"));
            var exporter = textSubmissionExportApi.orElseThrow(() -> new TextApiNotPresentException(TextSubmissionExportApi.class));
            int processed = 0;
            for (var submission : textSubmissions) {
                var progressMessage = "Getting submission: " + (++processed) + "/" + textSubmissions.size();
                plagiarismWebsocketService.notifyInstructorAboutPlagiarismState(topic, PlagiarismCheckState.RUNNING, List.of(progressMessage));
                var participation = (StudentParticipation) submission.getParticipation();
                var identifier = participation.getParticipantIdentifier();
                exporter.saveSubmissionToFile(submission, identifier == null ? "unknown" : identifier, sources.toString());
            }

            var result = jplagService.compare(textExercise, sources, "TEXT", similarityThreshold, null);
            log.info("JPlag text comparison for {} submissions done in {}", textSubmissions.size(), TimeLogUtil.formatDurationFrom(start));
            plagiarismWebsocketService.notifyInstructorAboutPlagiarismState(topic, PlagiarismCheckState.COMPLETED, List.of());
            return result;
        }
        catch (IOException ex) {
            throw new InternalServerErrorException("Could not prepare text submissions for the plagiarism check", ex);
        }
        finally {
            if (workspace != null && !FileSystemUtils.deleteRecursively(workspace.toFile())) {
                log.warn("Could not delete JPlag working directory {}", workspace);
            }
            plagiarismCacheService.finishPlagiarismCheck(courseId);
        }
    }
}
