package de.tum.cit.aet.artemis.plagiarism.api;

import java.time.Instant;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismAccessService;

@Controller
@Conditional(PlagiarismEnabled.class)
@Lazy
public class PlagiarismAccessApi extends AbstractPlagiarismApi {

    private final PlagiarismAccessService plagiarismAccessService;

    public PlagiarismAccessApi(PlagiarismAccessService plagiarismAccessService) {
        this.plagiarismAccessService = plagiarismAccessService;
    }

    /**
     * Check if the user has access to the submission.
     * This method also checks if the submission is before due date.
     *
     * @param exerciseId    the id of the exercise the submission belongs to
     * @param submissionId  the id of the submission
     * @param userLogin     the login of the user
     * @param participation the participation of the user
     * @return true if the user has access to the submission, false otherwise
     */
    public boolean hasAccessToSubmission(Long exerciseId, Long submissionId, String userLogin, Participation participation) {
        return plagiarismAccessService.hasAccessToSubmission(exerciseId, submissionId, userLogin, participation);
    }

    /**
     * Check if a student may see the submission of another student it was compared with, which requires that its plagiarism case was communicated by a post.
     *
     * @param exerciseId   the id of the exercise the submission belongs to
     * @param submissionId the id of the submission of the other student
     * @param userLogin    the login of the student
     * @param afterDueDate whether the due date of the participation of the submission has passed, only evaluated for the submission of another student
     * @return true if the student has access to the submission, false otherwise
     */
    public boolean hasAccessToComparedSubmission(Long exerciseId, Long submissionId, String userLogin, BooleanSupplier afterDueDate) {
        return plagiarismAccessService.hasAccessToComparedSubmission(exerciseId, submissionId, userLogin, afterDueDate);
    }

    /**
     * Finds the commit that was compared for a participation of a programming exercise.
     *
     * @param exerciseId             the id of the programming exercise
     * @param participationId        the id of the participation
     * @param studentLogin           the login of the student who asks for the compared state
     * @param plagiarismSubmissionId the id of the compared submission the student looks at, null considers all comparisons of the case
     * @return the hash of the most recently compared commit, empty if none was stored
     */
    public Optional<String> findComparedCommitHash(long exerciseId, long participationId, String studentLogin, @Nullable Long plagiarismSubmissionId) {
        return plagiarismAccessService.findComparedCommitHash(exerciseId, participationId, studentLogin, plagiarismSubmissionId);
    }

    /**
     * Finds when the most recent plagiarism check that compared a participation of a programming exercise was created.
     *
     * @param exerciseId             the id of the programming exercise
     * @param participationId        the id of the participation
     * @param studentLogin           the login of the student who asks for the compared state
     * @param plagiarismSubmissionId the id of the compared submission the student looks at, null considers all comparisons of the case
     * @return the creation date of the most recent result, empty if the participation was not compared
     */
    public Optional<Instant> findComparisonCreatedDate(long exerciseId, long participationId, String studentLogin, @Nullable Long plagiarismSubmissionId) {
        return plagiarismAccessService.findComparisonCreatedDate(exerciseId, participationId, studentLogin, plagiarismSubmissionId);
    }

    /**
     * Check if the user is involved in a plagiarism case and was notified by the instructor about the plagiarism result.
     *
     * @param exerciseId   the id of the exercise the submission belongs to
     * @param submissionId the id of the submission
     * @param userLogin    the login of the user
     * @return true if the user is involved in a plagiarism case and was notified by the instructor, false otherwise
     */
    public boolean wasUserNotifiedByInstructor(Long exerciseId, Long submissionId, String userLogin) {
        return plagiarismAccessService.wasUserNotifiedByInstructor(exerciseId, submissionId, userLogin);
    }
}
