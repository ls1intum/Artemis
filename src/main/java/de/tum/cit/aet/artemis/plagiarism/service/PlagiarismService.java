package de.tum.cit.aet.artemis.plagiarism.service;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismResultRepository;

@Conditional(PlagiarismEnabled.class)
@Lazy
@Service
public class PlagiarismService {

    private final PlagiarismComparisonRepository plagiarismComparisonRepository;

    private final PlagiarismCaseService plagiarismCaseService;

    private final AuthorizationCheckService authCheckService;

    private final ExerciseRepository exerciseRepository;

    private final UserRepository userRepository;

    private final PlagiarismResultRepository plagiarismResultRepository;

    public PlagiarismService(PlagiarismComparisonRepository plagiarismComparisonRepository, PlagiarismCaseService plagiarismCaseService, AuthorizationCheckService authCheckService,
            ExerciseRepository exerciseRepository, UserRepository userRepository, PlagiarismResultRepository plagiarismResultRepository) {
        this.plagiarismResultRepository = plagiarismResultRepository;
        this.plagiarismComparisonRepository = plagiarismComparisonRepository;
        this.plagiarismCaseService = plagiarismCaseService;
        this.authCheckService = authCheckService;
        this.exerciseRepository = exerciseRepository;
        this.userRepository = userRepository;
    }

    /**
     * Update the status of the plagiarism comparison.
     *
     * @param plagiarismComparisonId the ID of the plagiarism comparison
     * @param plagiarismStatus       the status to be set
     * @throws de.tum.cit.aet.artemis.core.exception.ConflictException if the comparison is denied or reset but belongs to a plagiarism case with a verdict
     */
    public void updatePlagiarismComparisonStatus(long plagiarismComparisonId, PlagiarismStatus plagiarismStatus) {
        if (plagiarismStatus.equals(PlagiarismStatus.DENIED)) {
            // denying checks the verdicts of the cases and changes the cases and the status together
            plagiarismCaseService.denyComparisonAndRemoveSubmissionsFromCases(plagiarismComparisonId);
            return;
        }
        if (plagiarismStatus.equals(PlagiarismStatus.NONE)) {
            // resetting checks the verdicts of the cases like denying
            plagiarismCaseService.resetComparisonStatus(plagiarismComparisonId);
            return;
        }
        plagiarismComparisonRepository.updatePlagiarismComparisonStatus(plagiarismComparisonId, plagiarismStatus);
        if (plagiarismStatus.equals(PlagiarismStatus.CONFIRMED)) {
            plagiarismCaseService.createOrAddToPlagiarismCasesForComparison(plagiarismComparisonId);
        }
    }

    /**
     * Deletes a plagiarism result, but keeps its comparisons that are the evidence for a plagiarism case with a verdict, see
     * {@link PlagiarismComparisonRepository#deleteComparisonsExceptEvidenceOfVerdicts}. The result is only deleted if none of its comparisons is kept; otherwise it
     * stays with these comparisons as an archive, which is never the latest result, because it is not modified.
     *
     * @param plagiarismResultId the id of the plagiarism result
     */
    public void deletePlagiarismResultKeepingEvidenceOfVerdicts(long plagiarismResultId) {
        if (!plagiarismComparisonRepository.deleteComparisonsExceptEvidenceOfVerdicts(plagiarismResultId)) {
            plagiarismResultRepository.deleteById(plagiarismResultId);
        }
    }

    /**
     * Retrieves the number of potential plagiarism cases by considering the plagiarism submissions of the latest plagiarism result of the exercise.
     * Earlier results only keep the evidence of verdicts, see {@link #deletePlagiarismResultKeepingEvidenceOfVerdicts}, and are not counted again.
     * Additionally, it filters out cases for deleted user --> deleted = true because we do not delete the user entity entirely.
     *
     * @param exerciseId the exercise id for which the potential plagiarism cases should be retrieved
     * @return the number of potential plagiarism cases
     */
    public long getNumberOfPotentialPlagiarismCasesForExercise(long exerciseId) {
        var latestResult = plagiarismResultRepository.findFirstByExerciseIdOrderByLastModifiedDateDesc(exerciseId);
        if (latestResult.isEmpty()) {
            return 0;
        }
        // a team is identified by its short name, not by a login, and is not deleted together with a user
        boolean teamMode = exerciseRepository.findByIdElseThrow(exerciseId).isTeamMode();
        var comparisons = plagiarismComparisonRepository.findAllByPlagiarismResultId(latestResult.get().getId());
        Set<PlagiarismSubmission> submissionsWithoutDeletedUsers = new HashSet<>();
        for (var comparison : comparisons) {
            for (var plagiarismSubmission : comparison.getSubmissions()) {
                if (teamMode || !userDeleted(plagiarismSubmission.getStudentLogin())) {
                    submissionsWithoutDeletedUsers.add(plagiarismSubmission);
                }
            }
        }
        return submissionsWithoutDeletedUsers.size();
    }

    /**
     * Checks whether the user with the login stored in a plagiarism submission has been deleted.
     * The stored login is used instead of the submission id, because programming plagiarism submissions store the id of the participation.
     *
     * @param login the login stored in the plagiarism submission
     * @return true if the user is marked as deleted or no longer exists, false otherwise
     */
    private boolean userDeleted(String login) {
        return userRepository.findOneByLogin(login).map(User::isDeleted).orElse(true);
    }

    /**
     * filter a submission so that the last result - if available - has a minimum score - in case this is larger than 0
     *
     * @param submission   the submission which latest result should be tested for filtering
     * @param minimumScore the minimum score
     * @return a predicate that can be used in streams for filtering
     */
    public static boolean hasMinimumScore(Submission submission, int minimumScore) {
        return minimumScore == 0
                || submission.getLatestResult() != null && submission.getLatestResult().getScore() != null && submission.getLatestResult().getScore() >= minimumScore;
    }

    /**
     * filter a student participation so that it includes a student that is not at least a tutor, in case of team participations no filter is applied
     *
     * @return a predicate that can be used in streams for filtering
     */
    @NonNull
    public Predicate<StudentParticipation> filterForStudents() {
        return participation -> {
            // this filter excludes individual participations that are not from students
            if (participation.getStudent().isPresent()) {
                return !authCheckService.isAtLeastTeachingAssistantForExercise(participation.getExercise(), participation.getStudent().get());
            }
            // however, we make sure that team participations are included (in the unlikely case, neither student and team is defined, we filter)
            else {
                return participation.getTeam().isPresent();
            }
        };
    }
}
