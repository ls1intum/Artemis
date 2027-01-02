package de.tum.cit.aet.artemis.text.web;

import static java.util.stream.Collectors.toSet;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintResponse;
import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.LongFeedbackText;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.AssessmentUpdateBaseDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackDTO;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.assessment.dto.ResultDTO;
import de.tum.cit.aet.artemis.assessment.dto.StoredFeedbackDTO;
import de.tum.cit.aet.artemis.assessment.repository.ExampleParticipationRepository;
import de.tum.cit.aet.artemis.assessment.repository.FeedbackRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.assessment.repository.LongFeedbackTextRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.assessment.web.AssessmentResource;
import de.tum.cit.aet.artemis.athena.api.AthenaFeedbackApi;
import de.tum.cit.aet.artemis.core.config.openapi.NullableSuccessBody;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.text.config.TextEnabled;
import de.tum.cit.aet.artemis.text.domain.TextBlock;
import de.tum.cit.aet.artemis.text.domain.TextBlockType;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.dto.ComplaintResponseRequestDTO;
import de.tum.cit.aet.artemis.text.dto.TextAssessmentDTO;
import de.tum.cit.aet.artemis.text.dto.TextAssessmentUpdateDTO;
import de.tum.cit.aet.artemis.text.dto.TextBlockDTO;
import de.tum.cit.aet.artemis.text.dto.TextExampleResultDTO;
import de.tum.cit.aet.artemis.text.dto.TextExampleSubmissionDTO;
import de.tum.cit.aet.artemis.text.dto.TextExerciseResponseDTO;
import de.tum.cit.aet.artemis.text.dto.TextParticipationDTO;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.repository.TextSubmissionRepository;
import de.tum.cit.aet.artemis.text.service.TextAssessmentService;
import de.tum.cit.aet.artemis.text.service.TextBlockService;
import de.tum.cit.aet.artemis.text.service.TextSubmissionService;

/**
 * REST controller for managing TextAssessment.
 */
@Conditional(TextEnabled.class)
@Lazy
@FeatureUsage(UserFeature.MANUAL_ASSESSMENT)
@RestController
@RequestMapping("api/text/")
public class TextAssessmentResource extends AssessmentResource {

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private static final String ENTITY_NAME = "textAssessment";

    private static final Logger log = LoggerFactory.getLogger(TextAssessmentResource.class);

    private final TextBlockService textBlockService;

    private final TextAssessmentService textAssessmentService;

    private final TextExerciseRepository textExerciseRepository;

    private final TextSubmissionService textSubmissionService;

    private final TextSubmissionRepository textSubmissionRepository;

    private final GradingCriterionRepository gradingCriterionRepository;

    private final FeedbackRepository feedbackRepository;

    private final LongFeedbackTextRepository longFeedbackTextRepository;

    private final ResultService resultService;

    private final Optional<AthenaFeedbackApi> athenaFeedbackApi;

    private final CourseAthenaConfigRepository courseAthenaConfigRepository;

    public TextAssessmentResource(AuthorizationCheckService authCheckService, TextAssessmentService textAssessmentService, TextBlockService textBlockService,
            TextExerciseRepository textExerciseRepository, TextSubmissionRepository textSubmissionRepository, UserRepository userRepository,
            TextSubmissionService textSubmissionService, ExerciseRepository exerciseRepository, ResultRepository resultRepository,
            GradingCriterionRepository gradingCriterionRepository, ExampleParticipationRepository exampleParticipationRepository, SubmissionRepository submissionRepository,
            FeedbackRepository feedbackRepository, ResultService resultService, LongFeedbackTextRepository longFeedbackTextRepository,
            Optional<AthenaFeedbackApi> athenaFeedbackApi, CourseAthenaConfigRepository courseAthenaConfigRepository) {
        super(ENTITY_NAME, authCheckService, userRepository, exerciseRepository, textAssessmentService, resultRepository, exampleParticipationRepository, submissionRepository);
        this.courseAthenaConfigRepository = courseAthenaConfigRepository;

        this.textAssessmentService = textAssessmentService;
        this.textBlockService = textBlockService;
        this.textExerciseRepository = textExerciseRepository;
        this.textSubmissionRepository = textSubmissionRepository;
        this.textSubmissionService = textSubmissionService;
        this.gradingCriterionRepository = gradingCriterionRepository;
        this.feedbackRepository = feedbackRepository;
        this.resultService = resultService;
        this.longFeedbackTextRepository = longFeedbackTextRepository;
        this.athenaFeedbackApi = athenaFeedbackApi;
    }

    /**
     * PUT participations/:participationId/results/:resultId/text-assessment : Saves a given manual textAssessment
     *
     * @param participationId the participationId of the participation the result belongs to
     * @param resultId        the resultId the assessment belongs to
     * @param textAssessment  the assessments
     * @return 200 Ok if successful with the corresponding result as body, but sensitive information are filtered out
     */
    @PutMapping("participations/{participationId}/results/{resultId}/text-assessment")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ResultDTO> saveTextAssessment(@PathVariable Long participationId, @PathVariable Long resultId, @RequestBody TextAssessmentDTO textAssessment) {
        final List<Feedback> feedbacks = feedbacksFromDtos(textAssessment.feedbacks());
        final boolean hasAssessmentWithTooLongReference = feedbacks != null
                && feedbacks.stream().filter(Feedback::hasReference).anyMatch(feedback -> feedback.getReference().length() > Feedback.MAX_REFERENCE_LENGTH);
        if (hasAssessmentWithTooLongReference) {
            throw new BadRequestAlertException("The reference to the text block must not exceed " + Feedback.MAX_REFERENCE_LENGTH + " characters.", "feedbackList",
                    "feedbackReferenceTooLong");
        }
        final Set<TextBlock> textBlocks = textBlocksFromDtos(textAssessment.textBlocks());
        Result result = resultRepository.findByIdElseThrow(resultId);
        authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.TEACHING_ASSISTANT, result.getSubmission().getParticipation().getExercise(), null);
        if (!result.getSubmission().getParticipation().getId().equals(participationId)) {
            throw new BadRequestAlertException("participationId in Result of resultId " + resultId + " doesn't match the paths participationId!", "feedbackList",
                    "participationIdMismatch");
        }
        final var textSubmission = textSubmissionRepository.getTextSubmissionWithResultAndTextBlocksAndFeedbackByResultIdElseThrow(resultId);
        checkTextBlocksBelongToSubmissionElseThrow(textBlocks, textSubmission.getId());
        ResponseEntity<Result> response = super.saveAssessment(textSubmission, false, feedbacks, resultId, textAssessment.assessmentNote());

        if (response.getStatusCode().is2xxSuccessful()) {
            final var feedbacksWithIds = response.getBody().getFeedbacks();
            saveTextBlocks(textBlocks, textSubmission, feedbacksWithIds);
        }

        return ResponseEntity.status(response.getStatusCode()).headers(response.getHeaders()).body(ResultDTO.of(response.getBody()));
    }

    /**
     * PUT exercises/:exerciseId/example-submissions/:exampleSubmissionId/example-text-assessment : save manual example text assessment
     *
     * @param exerciseId          the id of the exercise the exampleParticipation belongs to
     * @param exampleSubmissionId id of the submission
     * @param textAssessment      list of text assessments (consists of feedbacks and text blocks)
     * @return result after saving example text assessment
     */
    @ResponseStatus(HttpStatus.OK)
    @FeatureUsage(UserFeature.TUTOR_TRAINING)
    @PutMapping("exercises/{exerciseId}/example-submissions/{exampleSubmissionId}/example-text-assessment")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ResultDTO> saveTextExampleAssessment(@PathVariable long exerciseId, @PathVariable long exampleSubmissionId,
            @RequestBody TextAssessmentDTO textAssessment) {
        log.debug("REST request to save text example assessment : {}", exampleSubmissionId);
        final List<Feedback> feedbacks = feedbacksFromDtos(textAssessment.feedbacks());
        final Set<TextBlock> textBlocks = textBlocksFromDtos(textAssessment.textBlocks());
        Optional<ExampleParticipation> optionalExampleParticipation = exampleParticipationRepository.findByIdWithResultsAndFeedback(exampleSubmissionId);
        if (optionalExampleParticipation.isPresent()) {
            ExampleParticipation exampleParticipation = optionalExampleParticipation.get();
            if (!exampleParticipation.getExercise().getId().equals(exerciseId)) {
                throw new BadRequestAlertException("exerciseId in ExampleSubmission of exampleSubmissionId " + exampleSubmissionId + " doesn't match the paths exerciseId!",
                        "exerciseId", "exerciseIdMismatch");
            }
            authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.EDITOR, exampleParticipation.getExercise(), null);
            checkTextBlocksBelongToSubmissionElseThrow(textBlocks, exampleParticipation.getSubmission().getId());
        }
        else {
            TextExercise textExercise = textExerciseRepository.findByIdElseThrow(exerciseId);
            authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.EDITOR, textExercise, null);
        }
        final Result result = super.saveExampleAssessment(exampleSubmissionId, feedbacks);
        final Submission submission = result.getSubmission();
        final TextSubmission textSubmission = textSubmissionService.findOneWithEagerResultFeedbackAndTextBlocks(submission.getId());
        final Set<Feedback> feedbacksWithIds = result.getFeedbacks();
        saveTextBlocks(textBlocks, textSubmission, feedbacksWithIds);
        return ResponseEntity.ok(ResultDTO.of(result));
    }

    /**
     * DELETE exercises/:exerciseId/example-submissions/:exampleSubmissionId/example-assessment/feedback : delete feedback for example submission.
     *
     * @param exerciseId          the id of the exercise the exampleParticipation belongs to
     * @param exampleSubmissionId id of the submission
     * @return 204 No Content
     */
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @FeatureUsage(UserFeature.TUTOR_TRAINING)
    @DeleteMapping("exercises/{exerciseId}/example-submissions/{exampleSubmissionId}/example-text-assessment/feedback")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> deleteTextExampleAssessment(@PathVariable long exerciseId, @PathVariable long exampleSubmissionId) {
        log.debug("REST request to delete text example assessment : {}", exampleSubmissionId);
        User user = userRepository.getUserWithAuthorities();
        final var exampleParticipation = exampleParticipationRepository.findByIdWithEagerResultAndFeedbackElseThrow(exampleSubmissionId);
        Submission submission = exampleParticipation.getSubmission();
        Exercise exercise = exampleParticipation.getExercise();
        checkAuthorization(exercise, user);
        // example assessments are training material that is written by editors
        authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.EDITOR, exercise, user);
        if (!exercise.getId().equals(exerciseId)) {
            throw new BadRequestAlertException("exerciseId in ExampleSubmission of exampleSubmissionId " + exampleSubmissionId + " doesn't match the paths exerciseId!",
                    "exerciseId", "exerciseIdMismatch");
        }

        if (!(submission instanceof TextSubmission)) {
            return ResponseEntity.badRequest().build();
        }

        // 1. Delete Text blocks
        textBlockService.deleteForSubmission((TextSubmission) submission);

        // 2. Delete feedback and example assessment
        final var latestResult = submission.getLatestResult();
        if (latestResult != null) {
            latestResult.getFeedbacks().clear();
            resultService.deleteResult(latestResult);
            submission.setResults(Set.of());
            submissionRepository.save(submission);
        }

        return ResponseEntity.noContent().build();
    }

    /**
     * POST participations/:participationId/results/:resultId/submit-text-assessment : Submits manual textAssessments for a given result
     * and notify the user if it's before the Assessment Due Date
     *
     * @param participationId the participationId of the participation whose assessment shall be saved
     * @param resultId        the resultId the assessment belongs to
     * @param textAssessment  the assessments which should be submitted
     * @return 200 Ok if successful with the corresponding result as a body, but sensitive information are filtered out
     */
    @PostMapping("participations/{participationId}/results/{resultId}/submit-text-assessment")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ResultDTO> submitTextAssessment(@PathVariable Long participationId, @PathVariable Long resultId, @RequestBody TextAssessmentDTO textAssessment) {
        final List<Feedback> feedbacks = feedbacksFromDtos(textAssessment.feedbacks());
        final boolean hasAssessmentWithTooLongReference = feedbacks.stream().filter(Feedback::hasReference)
                .anyMatch(feedback -> feedback.getReference().length() > Feedback.MAX_REFERENCE_LENGTH);
        if (hasAssessmentWithTooLongReference) {
            throw new BadRequestAlertException("The reference to the text block must not exceed " + Feedback.MAX_REFERENCE_LENGTH + " characters.", "feedbackList",
                    "feedbackReferenceTooLong");
        }
        final Set<TextBlock> textBlocks = textBlocksFromDtos(textAssessment.textBlocks());
        Result result = resultRepository.findByIdElseThrow(resultId);
        checkAuthorization(result.getSubmission().getParticipation().getExercise(), null);
        if (!(result.getSubmission().getParticipation().getExercise() instanceof final TextExercise exercise)) {
            throw new BadRequestAlertException("This exercise isn't a TextExercise!", "Exercise", "wrongExerciseType");
        }
        else if (!result.getSubmission().getParticipation().getId().equals(participationId)) {
            throw new BadRequestAlertException("participationId in Result of resultId " + resultId + " doesn't match the paths participationId!", "participationId",
                    "participationIdMismatch");
        }
        final TextSubmission textSubmission = textSubmissionRepository.getTextSubmissionWithResultAndTextBlocksAndFeedbackByResultIdElseThrow(resultId);
        checkTextBlocksBelongToSubmissionElseThrow(textBlocks, textSubmission.getId());
        ResponseEntity<Result> response = super.saveAssessment(textSubmission, true, feedbacks, resultId, textAssessment.assessmentNote());

        if (response.getStatusCode().is2xxSuccessful()) {
            final var feedbacksWithIds = response.getBody().getFeedbacks();
            saveTextBlocks(textBlocks, textSubmission, feedbacksWithIds);
            sendFeedbackToAthena(exercise, textSubmission, feedbacksWithIds);
        }

        return ResponseEntity.status(response.getStatusCode()).headers(response.getHeaders()).body(ResultDTO.of(response.getBody()));
    }

    /**
     * PUT participations/:participationId/submissions/:submissionId/text-assessment-after-complaint : Update an assessment after a complaint was accepted.
     *
     * @param participationId  the id of the participation the submission belongs to
     * @param submissionId     the id of the submission for which the assessment should be updated
     * @param assessmentUpdate the assessment update containing the new feedback items and the response to the complaint
     * @return the updated result
     */
    @ResponseStatus(HttpStatus.OK)
    @PutMapping("participations/{participationId}/submissions/{submissionId}/text-assessment-after-complaint")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<ResultDTO> updateTextAssessmentAfterComplaint(@PathVariable Long participationId, @PathVariable Long submissionId,
            @RequestBody TextAssessmentUpdateDTO assessmentUpdate) {
        log.debug("REST request to update the assessment of submission {} after complaint.", submissionId);
        User user = userRepository.getUserWithAuthorities();
        TextSubmission textSubmission = textSubmissionService.findOneWithEagerResultFeedbackAndTextBlocks(submissionId);
        StudentParticipation studentParticipation = (StudentParticipation) textSubmission.getParticipation();
        long exerciseId = studentParticipation.getExercise().getId();
        TextExercise textExercise = textExerciseRepository.findByIdElseThrow(exerciseId);
        checkAuthorization(textExercise, user);
        if (!studentParticipation.getId().equals(participationId)) {
            throw new BadRequestAlertException("participationId in Submission of submissionId " + submissionId + " doesn't match the paths participationId!", "participationId",
                    "participationIdMismatch");
        }
        final AssessmentUpdateBaseDTO assessmentUpdateEntities = assessmentUpdateFromDto(assessmentUpdate);
        final Set<TextBlock> textBlocks = textBlocksFromDtos(assessmentUpdate.textBlocks());
        checkTextBlocksBelongToSubmissionElseThrow(textBlocks, textSubmission.getId());
        Result result = textAssessmentService.updateAssessmentAfterComplaint(textSubmission.getLatestResult(), textExercise, assessmentUpdateEntities);
        saveTextBlocks(textBlocks, textSubmission, result.getFeedbacks());

        if (result.getSubmission().getParticipation() != null && result.getSubmission().getParticipation() instanceof StudentParticipation
                && !authCheckService.isAtLeastInstructorForExercise(textExercise)) {
            ((StudentParticipation) result.getSubmission().getParticipation()).setParticipant(null);
        }

        return ResponseEntity.ok(ResultDTO.of(result));
    }

    /**
     * POST participations/:participationId/submissions/:submissionId/cancel-assessment : Cancel an assessment of a given submission for the current user, i.e. delete the
     * corresponding result / release the lock. Then the submission is available for assessment again.
     *
     * @param submissionId    the id of the submission for which the current assessment should be canceled
     * @param participationId the participationId of the participation for which the assessment should get canceled
     * @param resultId        the id of the result to cancel; without it the newest correction round is released
     * @return 200 Ok response if canceling was successful, 403 Forbidden if current user is not the assessor of the submission
     */
    @PostMapping("participations/{participationId}/submissions/{submissionId}/cancel-assessment")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> cancelTextAssessment(@PathVariable Long participationId, @PathVariable Long submissionId,
            @RequestParam(value = "resultId", required = false) Long resultId) {
        Submission submission = submissionRepository.findByIdWithResultsElseThrow(submissionId);
        if (!(submission.getParticipation() instanceof StudentParticipation)) {
            throw new AccessForbiddenException();
        }
        authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.TEACHING_ASSISTANT, submission.getParticipation().getExercise(), null);
        if (!submission.getParticipation().getId().equals(participationId)) {
            throw new BadRequestAlertException("participationId in Submission of submissionId " + submissionId + " doesn't match the paths participationId!", "participationId",
                    "participationIdMismatch");
        }
        return super.cancelAssessment(submissionId, resultId);
    }

    /**
     * Delete an assessment of a given submission.
     *
     * @param participationId - the id of the participation to the submission
     * @param submissionId    - the id of the submission for which the current assessment should be deleted
     * @param resultId        - the id of the result which should get deleted
     * @return 200 Ok response if canceling was successful, 403 Forbidden if current user is not an instructor of the course or an admin
     */
    @DeleteMapping("participations/{participationId}/text-submissions/{submissionId}/results/{resultId}")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<Void> deleteTextAssessment(@PathVariable Long participationId, @PathVariable Long submissionId, @PathVariable Long resultId) {
        return super.deleteAssessment(participationId, submissionId, resultId);
    }

    /**
     * GET text-submissions/:submissionId/for-assessment : get the submission with a specific assessment, which only instructors may select.
     *
     * @param submissionId the id of the submission we want
     * @param resultId     the id of the assessment
     * @return a Participation with the data an instructor needs to look at or change the assessment
     */
    @GetMapping("text-submissions/{submissionId}/for-assessment")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<TextParticipationDTO> retrieveParticipationForSubmission(@PathVariable Long submissionId, @RequestParam Long resultId) {
        log.debug("REST request to get data for tutors text assessment submission: {}", submissionId);
        final User user = userRepository.getUserWithAuthorities();
        final var textSubmission = findSubmissionToAssessElseThrow(submissionId, user, resultId);
        final Result result = textSubmission.getManualResultsById(resultId);
        if (result == null) {
            return ResponseEntity.badRequest()
                    .headers(HeaderUtil.createFailureAlert(applicationName, true, "TextSubmission", "ResultNotFound", "No Result was found for the given ID."))
                    .body((TextParticipationDTO) null);
        }
        textSubmission.setResults(Set.of(result));
        return assessmentResponse(textSubmission, result, user);
    }

    /**
     * POST text-submissions/:submissionId/lock : open the submission for assessment and lock it for the current user. If the tutor has already started assessing the submission,
     * the
     * assessment is returned as the tutor left it. If another tutor has already started working on this submission, the system returns that draft with its assessor without
     * claiming
     * it, so that it can only be read, like for the other exercise types
     *
     * @param submissionId    the id of the submission to assess
     * @param correctionRound the correction round of the assessment
     * @return a Participation with relevant data for a tutor or instructor to assess the submission
     */
    @PostMapping("text-submissions/{submissionId}/lock")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<TextParticipationDTO> lockTextSubmission(@PathVariable Long submissionId,
            @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        log.debug("REST request to lock text submission {} for assessment", submissionId);
        final User user = userRepository.getUserWithAuthorities();
        final var textSubmission = findSubmissionToAssessElseThrow(submissionId, user, null);
        final var exercise = textSubmission.getParticipation().getExercise();
        textSubmissionService.checkCorrectionRoundIsValidElseThrow(exercise, submissionId, correctionRound);

        // A draft of another tutor is not rejected here: like for the other exercise types, the lock keeps its assessor, the editor opens read-only
        // and saving is rejected by AssessmentService.isAllowedToCreateOrOverrideResult.
        if (exercise.isTeamMode() && textSubmission.getResultForCorrectionRound(correctionRound) == null) {
            // team tutors start the assessment of a selected submission here instead of through the random selection, which checks the limit
            textSubmissionService.checkSubmissionLockLimit(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId());
        }
        // A claim or creation that races with this snapshot is checked under the submission lock.
        textSubmissionService.lockTextSubmissionToBeAssessed(textSubmission, correctionRound);
        textSubmission.removeNotNeededResults(correctionRound);
        return assessmentResponse(textSubmission, textSubmission.getResultForCorrectionRound(correctionRound), user);
    }

    private TextSubmission findSubmissionToAssessElseThrow(long submissionId, User user, @Nullable Long resultId) {
        var textSubmission = textSubmissionRepository.findByIdWithParticipationExerciseResultAssessorAssessmentNoteElseThrow(submissionId);
        // An example has no student whose work could be assessed. Going on would start a draft on it, although only editors may change its assessment.
        if (!(textSubmission.getParticipation() instanceof StudentParticipation participation)) {
            throw new EntityNotFoundException("Student participation", "of text submission " + submissionId);
        }
        final var exercise = participation.getExercise();
        checkAuthorization(exercise, user);

        // return forbidden if caller is not allowed to assess
        authCheckService.checkIsAllowedToAssessExerciseElseThrow(exercise, user, resultId);
        textSubmissionService.checkThatAssessmentIsPossibleElseThrow(exercise, participation);
        return textSubmission;
    }

    private ResponseEntity<TextParticipationDTO> assessmentResponse(TextSubmission textSubmission, Result result, User user) {
        final var participation = (StudentParticipation) textSubmission.getParticipation();
        final var exercise = participation.getExercise();
        final boolean isAtLeastInstructorForExercise = authCheckService.isAtLeastInstructorForExercise(exercise, user);

        // prepare and load in all feedbacks
        textAssessmentService.prepareSubmissionForAssessment(textSubmission, result);

        exercise.setGradingCriteria(gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exercise.getId()));
        // Remove sensitive information of submission depending on user
        textSubmissionService.hideDetails(textSubmission, user);

        // Prepare for Response: Set Submissions and Results of Participation to include requested only.
        participation.setSubmissions(Set.of(textSubmission));
        textSubmission.getResults().forEach(res -> res.setSubmission(null));

        // the assessment editor gates feedback suggestions on the course's Athena setting
        CourseAthenaConfigDTO athenaConfig = courseAthenaConfigRepository.findConfigForExercise(exercise);
        final TextParticipationDTO participationDTO = TextParticipationDTO.of(participation, isAtLeastInstructorForExercise)
                .withExercise(TextExerciseResponseDTO.ofForAssessment((TextExercise) exercise, athenaConfig));
        return ResponseEntity.ok().body(participationDTO);
    }

    /**
     * GET exercise/:exerciseId/submission/:submissionId/example-result : Retrieve the result of an example assessment
     *
     * @param exerciseId   the id of the exercise
     * @param submissionId the id of the submission which must be connected to an example submission
     * @return the example result linked to the submission
     */
    @FeatureUsage(UserFeature.TUTOR_TRAINING)
    @GetMapping("exercises/{exerciseId}/submissions/{submissionId}/example-result")
    @EnforceAtLeastTutorInExercise
    @NullableSuccessBody
    public ResponseEntity<TextExampleResultDTO> getExampleResultForTutor(@PathVariable long exerciseId, @PathVariable long submissionId) {
        return getExampleResult(exerciseId, submissionId, false);
    }

    /**
     * Returns the complete text example assessment to those who manage it. Tutors who still have to assess the example get a reduced one, see above.
     *
     * @param exerciseId   the exercise the example belongs to
     * @param submissionId the text example submission to load
     * @return the complete example result with its text, language and blocks, or an empty body without a result
     */
    @GetMapping("exercises/{exerciseId}/submissions/{submissionId}/example-result/for-editor")
    @EnforceAtLeastEditorInExercise
    @NullableSuccessBody
    public ResponseEntity<TextExampleResultDTO> getExampleResultForEditor(@PathVariable long exerciseId, @PathVariable long submissionId) {
        return getExampleResult(exerciseId, submissionId, true);
    }

    private ResponseEntity<TextExampleResultDTO> getExampleResult(long exerciseId, long submissionId, boolean complete) {
        log.debug("REST request to get example assessment for tutors text assessment: {}", submissionId);
        final TextExampleSubmissionDTO example = textSubmissionRepository.findExampleBySubmissionId(submissionId)
                .orElseThrow(() -> new EntityNotFoundException("ExampleParticipation", String.valueOf(submissionId)));
        if (example.exerciseId() != exerciseId) {
            throw new BadRequestAlertException("Exercise to submission with submissionId " + submissionId + " doesn't have the exerciseId " + exerciseId + " !", "exerciseId",
                    "exerciseIdMismatch");
        }
        if (example.textSubmissionId() == null) {
            return ResponseEntity.badRequest().body((TextExampleResultDTO) null);
        }
        if (example.latestResultId() == null) {
            return ResponseEntity.ok().body((TextExampleResultDTO) null);
        }

        Set<TextBlock> textBlocks = textBlockService.findAllBySubmissionId(submissionId);
        if (textBlocks.isEmpty()) {
            textBlocks = textBlockService.splitSubmissionIntoBlocks(new TextSubmission(submissionId).text(example.text()));
        }

        // The tutor needs the submission text and blocks to display and assess the example, in both the masked and full cases.
        final List<TextBlockDTO> blockDTOs = textBlocks.stream().map(TextBlockDTO::of).toList();
        final TextExampleResultDTO.ExampleTextSubmissionDTO submissionDTO = new TextExampleResultDTO.ExampleTextSubmissionDTO(submissionId, example.text(), example.language(),
                blockDTOs);

        final List<FeedbackItemDTO> feedbackItems = feedbackRepository.findStoredByResultIds(List.of(example.latestResultId())).stream().map(StoredFeedbackDTO::item).toList();

        if (Boolean.TRUE.equals(example.usedForTutorial()) && !complete) {
            // Restricted result: the id is null so the client knows it is restricted, and only id/reference/type of the
            // (non-general, referenced) feedbacks are exposed; the submission text/blocks are still included so the tutor can assess.
            final List<FeedbackDTO> maskedFeedbacks = feedbackItems.stream()
                    .filter(feedback -> !FeedbackType.MANUAL_UNREFERENCED.equals(feedback.type()) && StringUtils.hasText(feedback.reference()))
                    .map(feedback -> new FeedbackDTO(feedback.id(), null, null, false, feedback.reference(), null, null, feedback.type(), null, null, null, null)).toList();
            return ResponseEntity.ok().body(new TextExampleResultDTO(null, maskedFeedbacks, submissionDTO));
        }

        return ResponseEntity.ok().body(new TextExampleResultDTO(example.latestResultId(), feedbackItems.stream().map(FeedbackDTO::of).toList(), submissionDTO));
    }

    /**
     * Maps a list of {@link FeedbackDTO} to transient {@link Feedback} entities, setting only the allowed scalar fields.
     * For feedbacks that reference a grading instruction, the managed {@link GradingInstruction} is loaded by id and attached
     * (never a detached graph).
     *
     * @param feedbackDTOs the DTOs received from the client (may be {@code null})
     * @return the mapped list, or {@code null} if the input was {@code null}
     */
    private List<Feedback> feedbacksFromDtos(final List<FeedbackDTO> feedbackDTOs) {
        // Mirror the previous (non-record) TextAssessmentDTO which defaulted feedbacks to an empty list: an omitted/null
        // feedbacks field must map to an empty list, not null, so the unguarded submit path does not NPE and the
        // save/example path still clears existing feedbacks (updateAllFeedbackItems treats null as "no change").
        if (feedbackDTOs == null) {
            return new ArrayList<>();
        }
        return feedbackDTOs.stream().map(this::feedbackFromDto).collect(Collectors.toCollection(ArrayList::new));
    }

    private Feedback feedbackFromDto(final FeedbackDTO dto) {
        return dto.toAssessmentFeedback(detailTextFromDto(dto));
    }

    private String detailTextFromDto(final FeedbackDTO dto) {
        if (!dto.hasLongFeedbackText() || dto.id() == null) {
            return dto.detailText();
        }

        // The read DTO can carry only the stored preview of long feedback, but the editor loads the full long text before
        // changes. Reload the old full text only for preview-only saves; otherwise preserve the user's edited detail text.
        final boolean dtoContainsOnlyPreview = feedbackRepository.findById(dto.id()).map(feedback -> Objects.equals(dto.detailText(), feedback.getDetailText())).orElse(false);
        if (dto.detailText() == null || dtoContainsOnlyPreview) {
            return longFeedbackTextRepository.findByFeedbackId(dto.id()).map(LongFeedbackText::getText).orElse(dto.detailText());
        }
        return dto.detailText();
    }

    /**
     * Maps a set of {@link TextBlockDTO} to transient {@link TextBlock} entities, setting only the allowed scalar fields.
     *
     * @param textBlockDTOs the DTOs received from the client (may be {@code null})
     * @return the mapped set, or {@code null} if the input was {@code null}
     */
    private Set<TextBlock> textBlocksFromDtos(final Set<TextBlockDTO> textBlockDTOs) {
        if (textBlockDTOs == null) {
            return null;
        }
        return textBlockDTOs.stream().map(this::textBlockFromDto).collect(toSet());
    }

    private TextBlock textBlockFromDto(final TextBlockDTO dto) {
        final TextBlock textBlock = new TextBlock();
        textBlock.setId(dto.id());
        textBlock.setText(dto.text());
        textBlock.setStartIndex(dto.startIndex());
        textBlock.setEndIndex(dto.endIndex());
        if (dto.type() == TextBlockType.AUTOMATIC) {
            textBlock.automatic();
        }
        else if (dto.type() == TextBlockType.MANUAL) {
            textBlock.manual();
        }
        return textBlock;
    }

    /**
     * Adapts a dumb {@link TextAssessmentUpdateDTO} into the entity-shaped {@link AssessmentUpdateBaseDTO} expected by
     * {@link TextAssessmentService#updateAssessmentAfterComplaint}. The feedbacks are mapped to transient entities and a
     * transient {@link ComplaintResponse} is reconstructed from the client payload (lock id, response text and the nested
     * complaint's accepted flag). This mirrors the previous behavior where the shared assessment-update logic received the
     * client-sent complaint response and resolved it by id; the reconstructed graph is never persisted directly.
     *
     * @param assessmentUpdate the dumb DTO received from the client
     * @return an {@link AssessmentUpdateBaseDTO} carrying the mapped entities
     */
    private AssessmentUpdateBaseDTO assessmentUpdateFromDto(final TextAssessmentUpdateDTO assessmentUpdate) {
        final List<Feedback> feedbacks = feedbacksFromDtos(assessmentUpdate.feedbacks());
        final ComplaintResponseRequestDTO complaintResponseDTO = assessmentUpdate.complaintResponse();
        final ComplaintResponse complaintResponse = complaintResponseDTO != null ? complaintResponseDTO.toEntity() : null;
        return new TextAssessmentUpdateAdapter(feedbacks, complaintResponse, assessmentUpdate.assessmentNote());
    }

    /**
     * Minimal entity-shaped adapter implementing {@link AssessmentUpdateBaseDTO} so the controller can delegate to the shared
     * assessment-update logic without exposing entities at the REST boundary.
     */
    private record TextAssessmentUpdateAdapter(List<Feedback> feedbacks, ComplaintResponse complaintResponse, String assessmentNote) implements AssessmentUpdateBaseDTO {
    }

    /**
     * Checks that an assessment only contains text blocks of the submission it is saved to. A text block id is the id of a stored row, and saving the blocks assigns every row
     * they name to the assessed submission. Blocks without a stored row are new and are accepted. The blocks are saved last, so this is checked before the assessment is written.
     *
     * @param textBlocks   the text blocks received from the client (may be {@code null})
     * @param submissionId the id of the submission that is assessed
     */
    private void checkTextBlocksBelongToSubmissionElseThrow(final Set<TextBlock> textBlocks, final long submissionId) {
        if (textBlocks == null || textBlocks.isEmpty()) {
            return;
        }
        final Set<String> blockIds = textBlocks.stream().map(TextBlock::getId).filter(Objects::nonNull).collect(toSet());
        final boolean hasBlockOfOtherSubmission = textBlockService.findAllById(blockIds).stream()
                .anyMatch(block -> block.getSubmission() == null || !Objects.equals(block.getSubmission().getId(), submissionId));
        if (hasBlockOfOtherSubmission) {
            throw new BadRequestAlertException("The assessment contains a text block of another submission", "textBlock", "textBlockSubmissionMismatch");
        }
    }

    /**
     * Save TextBlocks received from Client (if present). We need to reference them to the submission first.
     *
     * @param textBlocks     received from Client
     * @param textSubmission to associate blocks with
     * @param feedbacks      the feedbacks to associate with the blocks
     */
    private void saveTextBlocks(final Set<TextBlock> textBlocks, final TextSubmission textSubmission, final Collection<Feedback> feedbacks) {
        if (textBlocks == null) {
            return;
        }

        List<Feedback> nonGeneralFeedbacks = feedbacks.stream().filter(feedback -> feedback.getReference() != null).toList();
        Map<String, Feedback> feedbackMap = nonGeneralFeedbacks.stream().collect(Collectors.toMap(Feedback::getReference, Function.identity()));
        final Set<String> existingTextBlockIds = textSubmission.getBlocks().stream().map(TextBlock::getId).collect(toSet());
        final var updatedTextBlocks = textBlocks.stream().filter(tb -> !existingTextBlockIds.contains(tb.getId())).peek(tb -> {
            tb.setSubmission(textSubmission);
            tb.setFeedback(feedbackMap.get(tb.getId()));
        }).collect(toSet());
        // Update the feedback_id for existing text blocks
        if (!existingTextBlockIds.isEmpty()) {
            final var blocksToUpdate = textSubmission.getBlocks();
            // A feedback belongs to at most one block. When it moves, the old block has to release it before the new one is saved.
            final var blocksToRelease = blocksToUpdate.stream().filter(tb -> tb.getFeedback() != null && !tb.getFeedback().equals(feedbackMap.get(tb.getId()))).toList();
            if (!blocksToRelease.isEmpty()) {
                blocksToRelease.forEach(tb -> tb.setFeedback(null));
                textBlockService.saveAll(blocksToRelease);
            }
            blocksToUpdate.forEach(tb -> tb.setFeedback(feedbackMap.get(tb.getId())));
            updatedTextBlocks.addAll(blocksToUpdate);
        }
        if (!updatedTextBlocks.isEmpty()) {
            // Reload text blocks to avoid trying to delete already removed referenced feedback.
            textBlockService.findAllBySubmissionId(textSubmission.getId());
            textBlockService.saveAll(updatedTextBlocks);
        }
    }

    /**
     * Send feedback to Athena (if enabled for both the Artemis instance and the exercise).
     */
    private void sendFeedbackToAthena(final TextExercise exercise, final TextSubmission textSubmission, final Collection<Feedback> feedbacks) {
        CourseAthenaConfigDTO athenaConfig = courseAthenaConfigRepository.findConfigForExercise(exercise);
        if (athenaFeedbackApi.isPresent() && exercise.areFeedbackSuggestionsEnabled(athenaConfig)) {
            athenaFeedbackApi.get().sendFeedback(exercise, athenaConfig, textSubmission, new ArrayList<>(feedbacks));
        }
    }
}
