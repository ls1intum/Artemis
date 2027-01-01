package de.tum.cit.aet.artemis.exercise.web;

import java.util.List;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.dto.SubmissionWithResultsRowDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.SubmissionService;

/**
 * Abstract class that allows reuse
 */
public abstract class AbstractSubmissionResource {

    protected final SubmissionRepository submissionRepository;

    protected final AuthorizationCheckService authCheckService;

    protected final UserRepository userRepository;

    protected final ExerciseRepository exerciseRepository;

    protected final SubmissionService submissionService;

    protected final StudentParticipationRepository studentParticipationRepository;

    public AbstractSubmissionResource(SubmissionRepository submissionRepository, AuthorizationCheckService authCheckService, UserRepository userRepository,
            ExerciseRepository exerciseRepository, SubmissionService submissionService, StudentParticipationRepository studentParticipationRepository) {
        this.submissionRepository = submissionRepository;
        this.exerciseRepository = exerciseRepository;
        this.authCheckService = authCheckService;
        this.userRepository = userRepository;
        this.submissionService = submissionService;
        this.studentParticipationRepository = studentParticipationRepository;
    }

    /**
     * Loads submissions for a list endpoint, excluding exam test runs and course Athena results for the self selection.
     * Endpoint annotations enforce access; the endpoint's DTO projection determines participant visibility.
     *
     * @param exerciseId      the exercise to load submissions for
     * @param expectedType    the exercise type of the endpoint
     * @param submittedOnly   whether to select only submitted submissions in the all-submissions selection
     * @param assessedByMe    whether to select only the current user's assessments
     * @param correctionRound the correction round for the self selection
     * @return the submissions for the requested selection
     * @throws BadRequestAlertException if the exercise has another type
     */
    protected List<SubmissionWithResultsRowDTO> getSubmissionsForList(long exerciseId, ExerciseType expectedType, boolean submittedOnly, boolean assessedByMe,
            int correctionRound) {
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (exercise.getExerciseType() != expectedType) {
            throw new BadRequestAlertException("The exerciseId does not belong to an exercise of the type " + expectedType, "submission", "wrongExerciseType");
        }
        final boolean examMode = exercise.isExamExercise();
        if (!assessedByMe) {
            return submissionService.getAllSubmissionsForExercise(exerciseId, submittedOnly, examMode);
        }
        var submissions = submissionService.getAllSubmissionsAssessedByTutorForCorrectionRoundAndExerciseIgnoreTestRuns(exerciseId, userRepository.getUserIdElseThrow(), examMode,
                correctionRound);
        return examMode ? submissions : submissions.stream().map(submission -> submission.withResults(result -> !result.isAthenaBased())).toList();
    }
}
