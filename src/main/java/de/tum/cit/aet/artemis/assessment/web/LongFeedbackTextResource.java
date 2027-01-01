package de.tum.cit.aet.artemis.assessment.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackTextAccessDTO;
import de.tum.cit.aet.artemis.assessment.repository.LongFeedbackTextRepository;
import de.tum.cit.aet.artemis.assessment.repository.TestCaseFeedbackRepository;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exercise.dto.ParticipationVisibilityDTO;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationAuthorizationCheckService;
import de.tum.cit.aet.artemis.programming.service.ProgrammingFeedbackSynthesizerService;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.EXERCISE_FEEDBACK)
@RestController
@RequestMapping("api/assessment/")
public class LongFeedbackTextResource {

    private static final Logger log = LoggerFactory.getLogger(LongFeedbackTextResource.class);

    private final LongFeedbackTextRepository longFeedbackTextRepository;

    private final ParticipationAuthorizationCheckService participationAuthorizationCheckService;

    private final TestCaseFeedbackRepository testCaseFeedbackRepository;

    private final AuthorizationCheckService authorizationCheckService;

    private final ResultService resultService;

    private final ParticipationRepository participationRepository;

    public LongFeedbackTextResource(LongFeedbackTextRepository longFeedbackTextRepository, ParticipationAuthorizationCheckService participationAuthorizationCheckService,
            TestCaseFeedbackRepository testCaseFeedbackRepository, AuthorizationCheckService authorizationCheckService, ResultService resultService,
            ParticipationRepository participationRepository) {
        this.longFeedbackTextRepository = longFeedbackTextRepository;
        this.participationAuthorizationCheckService = participationAuthorizationCheckService;
        this.testCaseFeedbackRepository = testCaseFeedbackRepository;
        this.authorizationCheckService = authorizationCheckService;
        this.resultService = resultService;
        this.participationRepository = participationRepository;
    }

    /**
     * Gets the long feedback associated with the specified feedback.
     * <p>
     * Negative ids are synthetic ids of automatic test-case feedback (see
     * {@link ProgrammingFeedbackSynthesizerService}): they encode the id of a
     * {@code test_case_feedback} row whose full message is served from the deduplicated message table.
     *
     * @param feedbackId The feedback for which the long feedback should be fetched.
     * @return The long feedback text belonging to the feedback with id {@code feedbackId}.
     */
    @GetMapping("feedbacks/{feedbackId}/long-feedback")
    @ApiResponse(responseCode = "200", description = "The long feedback text.", content = @Content(mediaType = MediaType.TEXT_PLAIN_VALUE, schema = @Schema(type = "string")))
    @EnforceAtLeastStudent
    public ResponseEntity<String> getLongFeedback(@PathVariable Long feedbackId) {
        log.debug("REST request to get long feedback: {}", feedbackId);

        if (ProgrammingFeedbackSynthesizerService.isSyntheticId(feedbackId)) {
            return getLongFeedbackForTestCaseFeedback(feedbackId);
        }

        final FeedbackTextAccessDTO longFeedback = longFeedbackTextRepository.findTextWithAccessByFeedbackId(feedbackId)
                .orElseThrow(() -> new EntityNotFoundException("LongFeedbackText", String.valueOf(feedbackId)));
        final ParticipationVisibilityDTO participation = findParticipation(longFeedback);
        if (!checkAccessElseThrow(participation)) {
            checkFeedbackIsReleasedElseThrow(feedbackId, longFeedback, participation);
        }

        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(longFeedback.text());
    }

    private ResponseEntity<String> getLongFeedbackForTestCaseFeedback(long syntheticFeedbackId) {
        if (ProgrammingFeedbackSynthesizerService.isSyntheticScaId(syntheticFeedbackId)) {
            // code issues carry their whole message inline, so there is no long feedback to serve for them
            throw new EntityNotFoundException("TestCaseFeedback", syntheticFeedbackId);
        }
        long rowId = ProgrammingFeedbackSynthesizerService.rowIdFromSyntheticId(syntheticFeedbackId);
        FeedbackTextAccessDTO feedback = testCaseFeedbackRepository.findTextWithAccessById(rowId)
                .orElseThrow(() -> new EntityNotFoundException("TestCaseFeedback", syntheticFeedbackId));
        ParticipationVisibilityDTO participation = findParticipation(feedback);
        if (!checkAccessElseThrow(participation)) {
            checkTestCaseVisibilityElseThrow(feedback, participation, syntheticFeedbackId);
        }
        String message = feedback.text();
        if (message == null) {
            throw new EntityNotFoundException("TestCaseFeedback message", syntheticFeedbackId);
        }
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(message);
    }

    /**
     * The synthetic ids encode typed row ids and are enumerable, so unlike the surrogate ids of manual
     * feedback they cannot act as capability tokens: without this check a student could fetch the messages
     * of hidden (visibility NEVER) or not-yet-visible (AFTER_DUE_DATE before the due date) test cases of
     * their own submission, which every other read path filters out (see FeedbackItemDTO#filterForStudents).
     * The 'not yet visible' half has to use the very predicate those read paths use
     * ({@code ResultService#shouldHideAfterDueDateFeedback}) rather than a due-date check of its own:
     * an exam hides such feedback until the results are published, and a course exercise hides automatic
     * feedback until the last individual due date has passed, both of which outlast this participation's
     * own due date.
     */
    private void checkTestCaseVisibilityElseThrow(FeedbackTextAccessDTO feedback, ParticipationVisibilityDTO participation, long syntheticFeedbackId) {
        // the result of an exam exercise is served together with the published results, also when the build finished after the working time
        if (isExamResultNotPublished(participation) || isHiddenByVisibility(feedback, participation)) {
            // 404 (not 403) so that the existence of hidden test feedback is not revealed either
            throw new EntityNotFoundException("TestCaseFeedback message", syntheticFeedbackId);
        }
    }

    /**
     * Whether the participation belongs to an exam exercise whose results the student may not see yet.
     */
    private boolean isExamResultNotPublished(ParticipationVisibilityDTO participation) {
        return participation.isExamExercise()
                && (!participation.participation().studentParticipation() || participationAuthorizationCheckService.shouldHideExamExerciseResults(participation));
    }

    private @Nullable ParticipationVisibilityDTO findParticipation(FeedbackTextAccessDTO feedback) {
        return feedback.participationId() == null ? null
                : participationRepository.findVisibilityById(feedback.participationId())
                        .orElseThrow(() -> new EntityNotFoundException("Participation", feedback.participationId()));
    }

    /**
     * @return whether the user teaches the course and may therefore read every feedback, no matter whether it is released
     */
    private boolean checkAccessElseThrow(@Nullable ParticipationVisibilityDTO participation) {
        boolean teachesExercise = participation != null && authorizationCheckService.isAtLeastTeachingAssistantInCourse(participation.courseId(), null);
        participationAuthorizationCheckService.checkCanAccessParticipationElseThrow(participation, teachesExercise);
        return teachesExercise;
    }

    /**
     * The long text of a feedback is served under the rules that decide whether the result is visible to its student: the result of an exam exercise is visible together with the
     * published results, an automatic result (including the automatic feedback of an AI assistant) is visible at once, and the result of a manual assessment is visible once the
     * assessment is completed and, for a course exercise, the assessment due date has passed. The decision is based on the assessment type of the result, not on the type of the
     * single feedback: feedback that was accepted from an automatic suggestion belongs to a manual assessment and is released with it. Like every read path of a full result, a
     * feedback that is hidden or only visible after the due date is not served before that. Staff members are not restricted.
     */
    private void checkFeedbackIsReleasedElseThrow(long feedbackId, FeedbackTextAccessDTO feedback, ParticipationVisibilityDTO participation) {
        if (isExamResultNotPublished(participation) || isHiddenByVisibility(feedback, participation)) {
            throw new EntityNotFoundException("LongFeedbackText", feedbackId);
        }
        AssessmentType assessmentType = feedback.assessmentType();
        boolean automaticResult = assessmentType == null || assessmentType == AssessmentType.AUTOMATIC || assessmentType == AssessmentType.AUTOMATIC_ATHENA;
        if (automaticResult) {
            return;
        }
        boolean assessmentReleased = feedback.completionDate() != null
                && (participation.isExamExercise() || ExerciseDateService.isAfterAssessmentDueDate(participation.assessmentDueDate()));
        if (!assessmentReleased) {
            throw new EntityNotFoundException("LongFeedbackText", feedbackId);
        }
    }

    private boolean isHiddenByVisibility(FeedbackTextAccessDTO feedback, ParticipationVisibilityDTO participation) {
        return feedback.isInvisible() || (feedback.isAfterDueDate() && resultService.shouldHideAfterDueDateFeedback(participation, feedback.assessmentType()));
    }
}
