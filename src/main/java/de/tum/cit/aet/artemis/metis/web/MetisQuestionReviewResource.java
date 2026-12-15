package de.tum.cit.aet.artemis.metis.web;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.metis.config.MetisEnabled;
import de.tum.cit.aet.artemis.metis.domain.MetisCheckStatus;
import de.tum.cit.aet.artemis.metis.dto.MetisQuestionApprovalRequestDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisQuestionDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisQuestionTextRequestDTO;
import de.tum.cit.aet.artemis.metis.dto.MetisReviewPageDTO;
import de.tum.cit.aet.artemis.metis.service.MetisDashboardService;
import de.tum.cit.aet.artemis.metis.service.MetisQuestionReviewService;

/**
 * REST resource for the review of the generated questions of an exercise: reading the main questions page by page, approving one of them or all, changing the
 * text of a main question and replacing one with a newly generated question.
 * <p>
 * Every path names the exercise, which the role check needs, and the service reads the question through it, so a question of another exercise is not found.
 * Follow-up questions are never reviewed.
 */
@Conditional(MetisEnabled.class)
@Lazy
@FeatureUsage(UserFeature.METIS_CHECK_MANAGEMENT)
@RestController
@RequestMapping("api/metis/")
public class MetisQuestionReviewResource {

    private static final Logger log = LoggerFactory.getLogger(MetisQuestionReviewResource.class);

    private final MetisQuestionReviewService questionReviewService;

    private final MetisDashboardService dashboardService;

    public MetisQuestionReviewResource(MetisQuestionReviewService questionReviewService, MetisDashboardService dashboardService) {
        this.questionReviewService = questionReviewService;
        this.dashboardService = dashboardService;
    }

    /**
     * GET exercises/{exerciseId}/review : one page of the review of an exercise, the students with their main questions and without any answer.
     *
     * @param exerciseId         the exercise
     * @param tutorialGroupTitle the tutorial group whose students are listed; left out for every student
     * @param statuses           the states of the checks that are listed; left out for every state
     * @param page               the page, from 0; a page past the last one is answered with the last one
     * @param size               how many students a page has, from 1 to 100
     * @return 200 with the page, its students ordered by login, and the counts and tutorial groups of the whole exercise; 400 if a parameter is out of range
     */
    @GetMapping("exercises/{exerciseId}/review")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<MetisReviewPageDTO> getReviewPage(@PathVariable long exerciseId, @RequestParam(required = false) String tutorialGroupTitle,
            @RequestParam(required = false) List<MetisCheckStatus> statuses, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        log.debug("REST request to get page {} of the Metis review of exercise {}", page, exerciseId);
        return ResponseEntity.ok(dashboardService.getReviewPage(exerciseId, tutorialGroupTitle, statuses, page, size));
    }

    /**
     * POST exercises/{exerciseId}/questions/{questionId}/approve : approves a main question as the editor saw it, and releases its check once all its main
     * questions are approved. Approving an approved question changes nothing.
     *
     * @param exerciseId the exercise
     * @param questionId the main question
     * @param seen       the text and the regeneration count of the question as the editor saw it
     * @return 200 with the approved question; 400 for a follow-up question; 404 if the question does not belong to the exercise; 409 if another editor
     *         generated the question again or changed its text since
     */
    @PostMapping("exercises/{exerciseId}/questions/{questionId}/approve")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<MetisQuestionDTO> approveQuestion(@PathVariable long exerciseId, @PathVariable long questionId,
            @Valid @RequestBody MetisQuestionApprovalRequestDTO seen) {
        log.debug("REST request to approve the Metis question {} of exercise {}", questionId, exerciseId);
        return ResponseEntity.ok(questionReviewService.approveQuestion(exerciseId, questionId, seen));
    }

    /**
     * POST exercises/{exerciseId}/questions/approve-all : approves every main question of an exercise that is not approved yet, and releases every check whose
     * main questions are all approved then.
     *
     * @param exerciseId the exercise
     * @return 200 without a body
     */
    @PostMapping("exercises/{exerciseId}/questions/approve-all")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<Void> approveAllQuestions(@PathVariable long exerciseId) {
        log.debug("REST request to approve all Metis questions of exercise {}", exerciseId);
        questionReviewService.approveAllQuestions(exerciseId);
        return ResponseEntity.ok().build();
    }

    /**
     * PUT exercises/{exerciseId}/questions/{questionId}/text : changes the text of a main question that its student cannot have seen yet; its approval is kept.
     *
     * @param exerciseId the exercise
     * @param questionId the main question
     * @param text       the new text of the question
     * @return 200 with the changed question; 400 if the text is blank or longer than 2000 characters, or for a follow-up question; 404 if the question does
     *         not belong to the exercise; 409 if the question has been shown, or the student has started the check or it is neither ready nor in review
     */
    @PutMapping("exercises/{exerciseId}/questions/{questionId}/text")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<MetisQuestionDTO> updateQuestionText(@PathVariable long exerciseId, @PathVariable long questionId, @Valid @RequestBody MetisQuestionTextRequestDTO text) {
        log.debug("REST request to change the text of the Metis question {} of exercise {}", questionId, exerciseId);
        return ResponseEntity.ok(questionReviewService.updateQuestionText(exerciseId, questionId, text.questionText()));
    }

    /**
     * POST exercises/{exerciseId}/questions/{questionId}/regenerate : replaces a main question with a newly generated question about the same focus file. The
     * request waits for the language model; the new question is not approved.
     *
     * @param exerciseId the exercise
     * @param questionId the main question
     * @return 200 with the new question; 400 for a follow-up question; 404 if the question does not belong to the exercise; 409 if the question has been shown,
     *         has been regenerated too often or changed meanwhile, the student has started the check, does not consent to AI processing or the repository
     *         cannot be read; 500 if the language model is unavailable or its answer is unusable
     */
    @PostMapping("exercises/{exerciseId}/questions/{questionId}/regenerate")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<MetisQuestionDTO> regenerateQuestion(@PathVariable long exerciseId, @PathVariable long questionId) {
        log.debug("REST request to regenerate the Metis question {} of exercise {}", questionId, exerciseId);
        return ResponseEntity.ok(questionReviewService.regenerateQuestion(exerciseId, questionId));
    }
}
