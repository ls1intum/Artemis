package de.tum.cit.aet.artemis.programming.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.repository.ExampleSubmissionRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.web.AssessmentResource;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exercise.domain.BaseExercise;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.SubmissionService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingAssessmentResultDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingAssessmentUpdateDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingManualResultRequestDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingSubmissionRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingAssessmentService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;

/**
 * REST controller for managing ProgrammingAssessment.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
@RestController
@RequestMapping("api/programming/")
public class ProgrammingAssessmentResource extends AssessmentResource {

    private static final String ENTITY_NAME = "programmingAssessment";

    private static final Logger log = LoggerFactory.getLogger(ProgrammingAssessmentResource.class);

    private final ProgrammingAssessmentService programmingAssessmentService;

    private final ProgrammingSubmissionRepository programmingSubmissionRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final SubmissionService submissionService;

    private final ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService;

    public ProgrammingAssessmentResource(AuthorizationCheckService authCheckService, UserRepository userRepository, ProgrammingAssessmentService programmingAssessmentService,
            ProgrammingSubmissionRepository programmingSubmissionRepository, ExerciseRepository exerciseRepository, ResultRepository resultRepository,
            StudentParticipationRepository studentParticipationRepository, ExampleSubmissionRepository exampleSubmissionRepository, SubmissionRepository submissionRepository,
            SubmissionService submissionService, ProgrammingFeedbackSynthesizerService programmingFeedbackSynthesizerService) {
        super(ENTITY_NAME, authCheckService, userRepository, exerciseRepository, programmingAssessmentService, resultRepository, exampleSubmissionRepository, submissionRepository);
        this.programmingAssessmentService = programmingAssessmentService;
        this.programmingSubmissionRepository = programmingSubmissionRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.submissionService = submissionService;
        this.programmingFeedbackSynthesizerService = programmingFeedbackSynthesizerService;
    }

    /**
     * Update an assessment after a complaint was accepted.
     *
     * @param submissionId     the id of the submission for which the assessment should be updated
     * @param assessmentUpdate the programing assessment update
     * @return the updated result
     */
    @ResponseStatus(HttpStatus.OK)
    @PutMapping("programming-submissions/{submissionId}/assessment-after-complaint")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ProgrammingAssessmentResultDTO> updateProgrammingManualResultAfterComplaint(@RequestBody ProgrammingAssessmentUpdateDTO assessmentUpdate,
            @PathVariable long submissionId) {
        log.debug("REST request to update the assessment of manual result for submission {} after complaint.", submissionId);
        User user = userRepository.getUserWithAuthorities();
        ProgrammingSubmission programmingSubmission = programmingSubmissionRepository.findByIdWithResultsFeedbacksAssessor(submissionId);
        ProgrammingExercise programmingExercise = (ProgrammingExercise) programmingSubmission.getParticipation().getExercise();
        checkAuthorization(programmingExercise, user);
        if (!programmingExercise.areManualResultsAllowed()) {
            throw new AccessForbiddenException();
        }

        // A submission can have several complained results and a pending rebuild. Only the stored response identifies the right result.
        if (assessmentUpdate.complaintResponse() == null || assessmentUpdate.complaintResponse().id() == null) {
            throw new BadRequestAlertException("A complaint response with an id is required", "complaintResponse", "notnull");
        }
        Result complainedResult = resultRepository.findResultIdByComplaintResponseIdAndSubmissionId(assessmentUpdate.complaintResponse().id(), submissionId)
                .flatMap(resultId -> programmingSubmission.getResults().stream().filter(result -> resultId.equals(result.getId())).findFirst())
                .orElseThrow(() -> new BadRequestAlertException("The complaint response does not belong to this submission", "complaintResponse", "complaintResultMismatch"));
        complainedResult.setSubmission(programmingSubmission);
        Result result = programmingAssessmentService.updateAssessmentAfterComplaint(complainedResult, programmingExercise, assessmentUpdate.toAssessmentUpdate());
        // Load the sub-graphs the response carries: the editor decides whether the current user may still override the
        // assessment from result.assessor, and it replaces its in-memory result with this one. Without the explicit
        // reload the assessor would arrive as null and the override controls would wrongly stay enabled.
        Result resultForResponse = resultRepository.findWithBidirectionalSubmissionAndFeedbackAndAssessorAndAssessmentNoteAndTeamStudentsByIdElseThrow(result.getId());
        // The reload dropped the synthesized views of the typed automatic feedback the service attached - re-attach
        // them so the editor keeps showing the automatic feedback next to the updated assessment.
        programmingFeedbackSynthesizerService.attachSynthesizedFeedback(resultForResponse, programmingExercise, false);

        return ResponseEntity.ok(ProgrammingAssessmentResultDTO.of(resultForResponse));
    }

    /**
     * Cancel an assessment of a given submission for the current user, i.e. delete the corresponding result / release the lock. Then the submission is available for assessment
     * again.
     *
     * @param submissionId the id of the submission for which the current assessment should be canceled
     * @param resultId     the id of the result to cancel; without it the newest correction round is released
     * @return 200 Ok response if canceling was successful, 403 Forbidden if current user is not the assessor of the submission
     */
    @PutMapping("programming-submissions/{submissionId}/cancel-assessment")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> cancelAssessment(@PathVariable Long submissionId, @RequestParam(value = "resultId", required = false) Long resultId) {
        return super.cancelAssessment(submissionId, resultId);
    }

    /**
     * Save or submit feedback for programming exercise.
     *
     * @param participationId  the id of the participation that should be sent to the client
     * @param submit           defines if assessment is submitted or saved
     * @param manualResultBody the assessment with its list of feedbacks to be saved to the database
     * @return the result saved to the database
     */
    @ResponseStatus(HttpStatus.OK)
    @PutMapping("participations/{participationId}/manual-results")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ProgrammingAssessmentResultDTO> saveProgrammingAssessment(@PathVariable Long participationId,
            @RequestParam(value = "submit", defaultValue = "false") boolean submit, @RequestBody ProgrammingManualResultRequestDTO manualResultBody) {
        log.debug("REST request to save a new result : {}", manualResultBody);
        final var participation = studentParticipationRepository.findByIdWithResultsElseThrow(participationId);

        User user = userRepository.getUserWithAuthorities();
        var exercise = participation.getExercise();
        checkAuthorization(exercise, user);
        if (!(exercise instanceof ProgrammingExercise programmingExercise)) {
            throw new BadRequestAlertException("The participation does not belong to a programming exercise", ENTITY_NAME, "invalidExerciseType");
        }
        // before the conversion, which rounds the score and fails on a non-finite one
        if (manualResultBody.score() != null) {
            BaseExercise.checkScoreIsFiniteElseThrow(manualResultBody.score());
        }
        Result newManualResult = manualResultBody.toEntity();

        // Write the manual result the tutor loaded. A submission can hold several manual results (correction rounds, overlapping
        // lock requests), and the feedback ids in the request only belong to the loaded one. Without an id, the most recent one is used.
        List<Result> manualResults = participation.getSubmissions().stream()
                .flatMap(submission -> submission.getResults().stream().filter(Objects::nonNull).filter(Result::isManual)).toList();
        Result existingManualResult;
        if (newManualResult.getId() != null) {
            Long requestedResultId = newManualResult.getId();
            existingManualResult = manualResults.stream().filter(result -> requestedResultId.equals(result.getId())).findFirst()
                    .orElseThrow(() -> new BadRequestAlertException("The result is not a manual result of this participation", ENTITY_NAME, "resultParticipationMismatch"));
        }
        else {
            existingManualResult = manualResults.stream().max(Comparator.comparing(Result::getId))
                    .orElseThrow(() -> new EntityNotFoundException("Manual result for participation with id " + participationId + " does not exist"));
        }

        // prevent that tutors create multiple manual results
        newManualResult.setId(existingManualResult.getId());
        // load assessor
        existingManualResult = resultRepository.findWithBidirectionalSubmissionAndFeedbackAndAssessorAndAssessmentNoteAndTeamStudentsByIdElseThrow(existingManualResult.getId());

        newManualResult.setSubmission(existingManualResult.getSubmission());
        // The correction round is server-owned state stamped at lock time; the entity binding used to smuggle it back
        // in from the client echo. Copy it from the stored result so the replace-by-id save cannot wipe it.
        newManualResult.setCorrectionRound(existingManualResult.getCorrectionRound());

        final boolean isAtLeastInstructor = authCheckService.isAtLeastInstructorForExercise(programmingExercise, user);
        checkNotAssessingOwnParticipation(participation, user, isAtLeastInstructor);
        if (!assessmentService.isAllowedToCreateOrOverrideResult(existingManualResult, programmingExercise, participation, user, isAtLeastInstructor)) {
            log.debug("The user {} is not allowed to override the assessment for the participation {} for User {}", user.getLogin(), participation.getId(), user.getLogin());
            throw new AccessForbiddenException("The user is not allowed to override the assessment");
        }

        submissionService.checkThatAssessmentIsPossibleElseThrow(programmingExercise, participation);
        if (!programmingExercise.areManualResultsAllowed()) {
            throw new AccessForbiddenException("Creating manual results is disabled for this exercise!");
        }
        if (!newManualResult.isRated()) {
            throw new BadRequestAlertException("Result is not rated", ENTITY_NAME, "resultNotRated");
        }
        if (newManualResult.getScore() == null) {
            throw new BadRequestAlertException("Score is required.", ENTITY_NAME, "scoreNull");
        }
        // the client calculates the score and the server stores it as it is, so the limit the client applies has to be enforced here as well
        programmingExercise.checkScoreWithinBoundsElseThrow(newManualResult.getScore());
        if (newManualResult.getScore() < 100 && newManualResult.isSuccessful()) {
            throw new BadRequestAlertException("Only result with score 100% can be successful.", ENTITY_NAME, "scoreAndSuccessfulNotMatching");
        }
        // All not automatically generated result must have a detail text
        if (!newManualResult.getFeedbacks().isEmpty() && newManualResult.getFeedbacks().stream()
                .anyMatch(feedback -> feedback.getType() == FeedbackType.MANUAL_UNREFERENCED && feedback.getGradingInstruction() == null && feedback.getDetailText() == null)) {
            // if unreferenced feedback is associated with grading instruction, detail text is not needed
            throw new BadRequestAlertException("In case tutor feedback is present, a feedback detail text is mandatory.", ENTITY_NAME, "feedbackDetailTextNull");
        }
        if (!newManualResult.getFeedbacks().isEmpty() && newManualResult.getFeedbacks().stream().anyMatch(feedback -> feedback.getCredits() == null)) {
            throw new BadRequestAlertException("In case feedback is present, a feedback must contain points.", ENTITY_NAME, "feedbackCreditsNull");
        }

        newManualResult = programmingAssessmentService.saveAndSubmitManualAssessment(participation, newManualResult, existingManualResult, user, submit);
        // The response carries the assessment only: neither the submission nor the participation is part of it, so
        // there is nothing left to strip for double-blind assessment and no managed entity is mutated to shape JSON.
        return ResponseEntity.ok(ProgrammingAssessmentResultDTO.of(newManualResult));
    }

    /**
     * Delete an assessment of a given submission.
     *
     * @param participationId - the id of the participation to the submission
     * @param submissionId    - the id of the submission for which the current assessment should be deleted
     * @param resultId        - the id of the result which should get deleted
     * @return 200 Ok response if canceling was successful, 403 Forbidden if current user is not an instructor of the course or an admin
     */
    @Override
    @DeleteMapping("participations/{participationId}/programming-submissions/{submissionId}/results/{resultId}")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> deleteAssessment(@PathVariable Long participationId, @PathVariable Long submissionId, @PathVariable Long resultId) {
        return super.deleteAssessment(participationId, submissionId, resultId);
    }

}
