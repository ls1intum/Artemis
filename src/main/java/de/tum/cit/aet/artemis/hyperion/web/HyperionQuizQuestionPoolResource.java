package de.tum.cit.aet.artemis.hyperion.web;

import java.util.List;
import java.util.Optional;

import jakarta.validation.Valid;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.atlas.api.CourseCompetencyApi;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastEditorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggle;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.dto.HyperionCourseSettingsDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolBuildStartDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolDeletionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolEditDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitRelevanceDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPageDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPlanDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolProgressDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolRevertDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolReviewDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolReviewedDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionCandidateDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionRequestDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSetupMaterialDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolStudentPracticeDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolToggleDTO;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolService;
import io.swagger.v3.oas.annotations.Parameter;

/**
 * REST controller for a course's Hyperion quiz question pool and its settings.
 */
@Conditional(HyperionEnabled.class)
@Lazy
@FeatureToggle(Feature.SmartQuizzes)
@FeatureUsage(UserFeature.HYPERION_QUIZ_GENERATION)
@RestController
@RequestMapping("api/hyperion/")
public class HyperionQuizQuestionPoolResource {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolResource.class);

    private final CourseRepository courseRepository;

    private final UserRepository userRepository;

    private final HyperionQuizQuestionPoolService poolService;

    private final Optional<CourseCompetencyApi> courseCompetencyApi;

    public HyperionQuizQuestionPoolResource(CourseRepository courseRepository, UserRepository userRepository, HyperionQuizQuestionPoolService poolService,
            Optional<CourseCompetencyApi> courseCompetencyApi) {
        this.courseRepository = courseRepository;
        this.userRepository = userRepository;
        this.poolService = poolService;
        this.courseCompetencyApi = courseCompetencyApi;
    }

    /**
     * POST /courses/{courseId}/quiz-question-pool/build : Top the course's quiz question pool up to its target and build it in the background.
     * Requires the Atlas module and at least one competency in the course.
     *
     * @param courseId the id of the course
     * @return 202 with the number of items added when a build was started, 409 when a build of this course is already running
     */
    @EnforceAtLeastInstructorInCourse
    @PostMapping("courses/{courseId}/quiz-question-pool/build")
    public ResponseEntity<QuizQuestionPoolBuildStartDTO> startQuizQuestionPoolBuild(@PathVariable long courseId) {
        log.debug("REST request to build the Hyperion quiz question pool of course [{}]", courseId);
        requireCompetencies(courseId);
        Course course = courseRepository.findByIdElseThrow(courseId);
        QuizQuestionPoolBuildStartDTO result = poolService.startBuild(course, userRepository.getUserIdElseThrow());
        return ResponseEntity.status(result.started() ? HttpStatus.ACCEPTED : HttpStatus.CONFLICT).body(result);
    }

    /**
     * POST /courses/{courseId}/quiz-question-pool/build/cancel : Stop the running build of the course's pool after its current step. The build
     * drops the questions it has not generated yet.
     *
     * @param courseId the id of the course
     * @return 202 when a build was running and stops, 409 when no build of this course is running
     */
    @EnforceAtLeastInstructorInCourse
    @PostMapping("courses/{courseId}/quiz-question-pool/build/cancel")
    public ResponseEntity<Void> cancelQuizQuestionPoolBuild(@PathVariable long courseId) {
        log.debug("REST request to cancel the Hyperion quiz question pool build of course [{}]", courseId);
        courseRepository.findByIdElseThrow(courseId);
        poolService.cancelBuild(courseId);
        return ResponseEntity.accepted().build();
    }

    /**
     * GET /courses/{courseId}/quiz-question-pool/plan : The pool a build would plan with the course's stored settings.
     *
     * @param courseId the id of the course
     * @return the planned questions and how many of them the next build would add; both 0 without Atlas or competencies
     */
    @EnforceAtLeastEditorInCourse
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("courses/{courseId}/quiz-question-pool/plan")
    public ResponseEntity<QuizQuestionPoolPlanDTO> getQuizQuestionPoolPlan(@PathVariable long courseId) {
        log.debug("REST request for the Hyperion quiz question pool plan of course [{}]", courseId);
        Course course = courseRepository.findByIdElseThrow(courseId);
        if (courseCompetencyApi.isEmpty() || !courseCompetencyApi.get().courseHasCompetencies(courseId)) {
            return ResponseEntity.ok(new QuizQuestionPoolPlanDTO(0, 0));
        }
        return ResponseEntity.ok(poolService.getPlan(course));
    }

    /**
     * GET /courses/{courseId}/quiz-question-pool/setup-material : What the setup of Smart Quizzes finds in the course: how many competencies it
     * has, how many lecture units carry material the pool can read, and which of those no competency links, so that the setup can say why the
     * pool has nothing to generate from.
     *
     * @param courseId the id of the course
     * @return the competencies and the units with material
     */
    @EnforceAtLeastInstructorInCourse
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("courses/{courseId}/quiz-question-pool/setup-material")
    public ResponseEntity<QuizQuestionPoolSetupMaterialDTO> getQuizQuestionPoolSetupMaterial(@PathVariable long courseId) {
        log.debug("REST request for the material the setup of the Hyperion quiz question pool of course [{}] finds", courseId);
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.getSetupMaterial(courseId));
    }

    /**
     * GET /courses/{courseId}/quiz-question-pool/progress : How far the course's pool has come, how many courses wait before it in the running
     * overnight run and when the next overnight run starts.
     *
     * @param courseId the id of the course
     * @return the progress
     */
    @EnforceAtLeastEditorInCourse
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("courses/{courseId}/quiz-question-pool/progress")
    public ResponseEntity<QuizQuestionPoolProgressDTO> getQuizQuestionPoolProgress(@PathVariable long courseId) {
        log.debug("REST request for the Hyperion quiz question pool progress of course [{}]", courseId);
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.getProgress(courseId));
    }

    /**
     * GET /courses/{courseId}/quiz-question-pool/questions : One page of the questions of the course's pool, in pool order: those the filter
     * accepted, in use or not, so also the excluded ones and, while the course uses only reviewed questions, the unreviewed ones. Questions the
     * filter rejected and questions still being generated or judged are left out.
     *
     * @param courseId       the id of the course
     * @param competencyIds  restricts the page to the questions that assess at least one of these competencies when given
     * @param lectureUnitIds restricts the page to the questions of these lecture units when given
     * @param page           the zero-based page
     * @param size           the page size, at most 500
     * @return the page with its questions, the matching total and the competencies that have questions in the pool
     */
    @EnforceAtLeastEditorInCourse
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("courses/{courseId}/quiz-question-pool/questions")
    public ResponseEntity<QuizQuestionPoolPageDTO> getQuizQuestionPoolQuestions(@PathVariable long courseId, @RequestParam(required = false) List<Long> competencyIds,
            @RequestParam(required = false) List<Long> lectureUnitIds, @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "100") int size) {
        log.debug("REST request for page [{}] of the Hyperion quiz question pool of course [{}]", page, courseId);
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.getItems(courseId, orEmpty(competencyIds), orEmpty(lectureUnitIds), page, size));
    }

    /**
     * GET /courses/{courseId}/quiz-question-pool/settings : The course's Hyperion settings.
     *
     * @param courseId the id of the course
     * @return the settings, defaults when none were saved yet
     */
    @EnforceAtLeastInstructorInCourse
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("courses/{courseId}/quiz-question-pool/settings")
    public ResponseEntity<HyperionCourseSettingsDTO> getQuizQuestionPoolSettings(@PathVariable long courseId) {
        log.debug("REST request for the Hyperion settings of course [{}]", courseId);
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.getSettings(courseId));
    }

    /**
     * PUT /courses/{courseId}/quiz-question-pool/settings : Replace the course's Hyperion settings.
     *
     * @param courseId the id of the course
     * @param settings the settings to store
     * @return the stored settings
     */
    @EnforceAtLeastInstructorInCourse
    @PutMapping("courses/{courseId}/quiz-question-pool/settings")
    public ResponseEntity<HyperionCourseSettingsDTO> updateQuizQuestionPoolSettings(@PathVariable long courseId, @Valid @RequestBody HyperionCourseSettingsDTO settings) {
        log.debug("REST request to update the Hyperion settings of course [{}]", courseId);
        if (!settings.hasCompleteDifficultyMix()) {
            throw new BadRequestAlertException("The difficulty shares must add up to 100 percent", "QuizQuestionPool", "difficultyMix");
        }
        if (!settings.hasOrderedCorrectOptionRange()) {
            throw new BadRequestAlertException("The fewest correct options must not exceed the most", "QuizQuestionPool", "correctOptionRange");
        }
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.updateSettings(courseId, settings));
    }

    /**
     * Turns student practice on or off. Turned on while the pool holds no question in use, practice opens once the first pool is complete
     * instead; turned off, it also stops waiting for that. While the course gives students only reviewed questions, turning practice on opens it
     * at once, and only setup's request waits, without effect until the course uses every question again.
     *
     * @param courseId the course
     * @param access   whether students may practice using its pool, and whether setup asks, which opens practice once the first pool is complete
     *                     rather than by hand
     * @return the stored settings, with the student access and whether practice waits for the first complete pool
     */
    @EnforceAtLeastInstructorInCourse
    @PutMapping("courses/{courseId}/quiz-question-pool/student-practice")
    public ResponseEntity<HyperionCourseSettingsDTO> updateStudentPracticeAccess(@PathVariable long courseId, @Valid @RequestBody QuizQuestionPoolStudentPracticeDTO access) {
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.updateStudentPracticeAccess(courseId, access.enabled(), Boolean.TRUE.equals(access.whenPoolComplete())));
    }

    /**
     * @param courseId the course
     * @param toggle   whether its pool should be built overnight
     * @return no content after saving the course preference
     */
    @EnforceAtLeastInstructorInCourse
    @PutMapping("courses/{courseId}/quiz-question-pool/overnight-generation")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public ResponseEntity<Void> updateOvernightGeneration(@PathVariable long courseId, @Valid @RequestBody QuizQuestionPoolToggleDTO toggle) {
        courseRepository.findByIdElseThrow(courseId);
        poolService.updateOvernightGeneration(courseId, toggle.enabled());
        return ResponseEntity.noContent().build();
    }

    /**
     * DELETE /courses/{courseId}/quiz-question-pool/questions/{questionId} : Remove one question from the pool.
     *
     * @param courseId   the id of the course
     * @param questionId the id of the pool item
     * @return no content
     */
    @EnforceAtLeastInstructorInCourse
    @DeleteMapping("courses/{courseId}/quiz-question-pool/questions/{questionId}")
    public ResponseEntity<Void> deleteQuizQuestionPoolQuestion(@PathVariable long courseId, @PathVariable long questionId) {
        log.debug("REST request to delete question [{}] from the Hyperion quiz question pool of course [{}]", questionId, courseId);
        courseRepository.findByIdElseThrow(courseId);
        poolService.deleteItem(courseId, questionId);
        return ResponseEntity.noContent().build();
    }

    /**
     * DELETE /courses/{courseId}/quiz-question-pool/questions : Remove the questions of the pool, in every state, that assess at least one of
     * some competencies and belong to one of some lecture units; an omitted list restricts nothing, so without both every question goes.
     *
     * @param courseId       the id of the course
     * @param competencyIds  clears only the questions that assess at least one of these competencies when given
     * @param lectureUnitIds clears only the questions of these lecture units when given
     * @param competencyId   the single competency of the earlier form of this request, which is refused with 400 rather than ignored, since
     *                           without it the request would clear the whole pool
     * @return how many questions were removed; 404 for a lecture unit of another course, 409 while a build of the course is running
     */
    @EnforceAtLeastInstructorInCourse
    @DeleteMapping("courses/{courseId}/quiz-question-pool/questions")
    public ResponseEntity<QuizQuestionPoolDeletionDTO> deleteQuizQuestionPoolQuestions(@PathVariable long courseId, @RequestParam(required = false) List<Long> competencyIds,
            @RequestParam(required = false) List<Long> lectureUnitIds, @Parameter(hidden = true) @RequestParam(required = false) @Nullable Long competencyId) {
        log.debug("REST request to delete the Hyperion quiz question pool of course [{}] for competencies {} and lecture units {}", courseId, competencyIds, lectureUnitIds);
        if (competencyId != null) {
            throw new BadRequestAlertException("Name the competencies to clear with competencyIds", "QuizQuestionPool", "competencyIdRemoved");
        }
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.deleteItems(courseId, orEmpty(competencyIds), orEmpty(lectureUnitIds)));
    }

    /**
     * PUT /courses/{courseId}/quiz-question-pool/questions/{questionId}/review : Exclude one pool question the filter accepted from practice
     * and quizzes ({@code EXCLUDED}), or use it again ({@code PENDING}). Excluding removes the mark that the question is reviewed.
     *
     * @param courseId   the id of the course
     * @param questionId the id of the pool item
     * @param review     whether the question is excluded
     * @return the updated item
     */
    @EnforceAtLeastEditorInCourse
    @PutMapping("courses/{courseId}/quiz-question-pool/questions/{questionId}/review")
    public ResponseEntity<QuizQuestionPoolItemDTO> updateQuizQuestionPoolReview(@PathVariable long courseId, @PathVariable long questionId,
            @Valid @RequestBody QuizQuestionPoolReviewDTO review) {
        log.debug("REST request to review quiz question pool item [{}] of course [{}]", questionId, courseId);
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.updateReviewState(courseId, questionId, review.reviewState()));
    }

    /**
     * PUT /courses/{courseId}/quiz-question-pool/questions/{questionId}/reviewed : Mark one pool question the filter accepted as reviewed by the
     * current user, or remove the mark. A course that uses only reviewed questions uses a question in practice and quizzes only while it is marked.
     *
     * @param courseId   the id of the course
     * @param questionId the id of the pool item
     * @param reviewed   whether the question is marked as reviewed, with the version of the item the user reviewed
     * @return the updated item; 400 when the filter has not accepted the question or a question to mark is excluded, 409 when a question to mark
     *         changed since that version
     */
    @EnforceAtLeastEditorInCourse
    @PutMapping("courses/{courseId}/quiz-question-pool/questions/{questionId}/reviewed")
    public ResponseEntity<QuizQuestionPoolItemDTO> updateQuizQuestionPoolReviewed(@PathVariable long courseId, @PathVariable long questionId,
            @Valid @RequestBody QuizQuestionPoolReviewedDTO reviewed) {
        log.debug("REST request to mark quiz question pool item [{}] of course [{}] as reviewed: {}", questionId, courseId, reviewed.reviewed());
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.updateReviewed(courseId, questionId, reviewed.reviewed(), reviewed.version(), userRepository.getUserIdElseThrow()));
    }

    /**
     * PUT /courses/{courseId}/quiz-question-pool/questions/{questionId} : Replace one pool question the filter accepted with an edited version,
     * which practice and quizzes use from then on. The question keeps its type, its tested lines and its competencies; the first edit keeps the
     * question as generated, so that the edit can be reverted.
     *
     * @param courseId   the id of the course
     * @param questionId the id of the pool item
     * @param edit       the edited title, text, options and explanations, with the version of the item the edit was made on
     * @return the updated item; 400 when the filter has not accepted the question or the edited question fails a check, 409 when the item
     *         changed since the version the edit was made on
     */
    @EnforceAtLeastEditorInCourse
    @PutMapping("courses/{courseId}/quiz-question-pool/questions/{questionId}")
    public ResponseEntity<QuizQuestionPoolItemDTO> editQuizQuestionPoolQuestion(@PathVariable long courseId, @PathVariable long questionId,
            @Valid @RequestBody QuizQuestionPoolEditDTO edit) {
        log.debug("REST request to edit quiz question pool item [{}] of course [{}]", questionId, courseId);
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.editQuestion(courseId, questionId, edit, userRepository.getUserIdElseThrow()));
    }

    /**
     * POST /courses/{courseId}/quiz-question-pool/questions/{questionId}/revert : Revert an edited pool question to the question as generated.
     * A question whose material changed after the edit stays marked as written for the earlier material.
     *
     * @param courseId   the id of the course
     * @param questionId the id of the pool item
     * @param revert     the version of the item the instructor confirmed to revert
     * @return the updated item; 400 when the question is not edited, 409 when the item changed since that version
     */
    @EnforceAtLeastEditorInCourse
    @PostMapping("courses/{courseId}/quiz-question-pool/questions/{questionId}/revert")
    public ResponseEntity<QuizQuestionPoolItemDTO> revertQuizQuestionPoolQuestion(@PathVariable long courseId, @PathVariable long questionId,
            @Valid @RequestBody QuizQuestionPoolRevertDTO revert) {
        log.debug("REST request to revert the edit of quiz question pool item [{}] of course [{}]", questionId, courseId);
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.revertQuestion(courseId, questionId, revert.version()));
    }

    /**
     * GET /courses/{courseId}/quiz-question-pool/lecture-units : List the lecture units the pool generates from, per competency, with their
     * counts and whether an instructor excluded them.
     *
     * @param courseId the id of the course
     * @return the units
     */
    @EnforceAtLeastEditorInCourse
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("courses/{courseId}/quiz-question-pool/lecture-units")
    public ResponseEntity<List<QuizQuestionPoolLectureUnitDTO>> getQuizQuestionPoolLectureUnits(@PathVariable long courseId) {
        log.debug("REST request to get the lecture units of the Hyperion quiz question pool of course [{}]", courseId);
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.getLectureUnits(courseId));
    }

    /**
     * PUT /courses/{courseId}/quiz-question-pool/lecture-units/{lectureUnitId}/relevance : Exclude a lecture unit from generation, or include it again.
     *
     * @param courseId      the id of the course
     * @param lectureUnitId the id of the lecture unit
     * @param relevance     whether the unit is excluded
     * @return the stored decision; 409 while a build of the course is running, in either direction
     */
    @EnforceAtLeastInstructorInCourse
    @PutMapping("courses/{courseId}/quiz-question-pool/lecture-units/{lectureUnitId}/relevance")
    public ResponseEntity<QuizQuestionPoolLectureUnitRelevanceDTO> updateQuizQuestionPoolLectureUnitRelevance(@PathVariable long courseId, @PathVariable long lectureUnitId,
            @Valid @RequestBody QuizQuestionPoolLectureUnitRelevanceDTO relevance) {
        log.debug("REST request to set the relevance of lecture unit [{}] for the quiz question pool of course [{}]", lectureUnitId, courseId);
        courseRepository.findByIdElseThrow(courseId);
        poolService.updateLectureUnitRelevance(courseId, lectureUnitId, relevance.excluded());
        return ResponseEntity.ok(relevance);
    }

    /**
     * GET /courses/{courseId}/quiz-question-pool/selection-candidates : List the questions a draw may take, once per competency they count
     * for, with their lecture unit, question type and difficulty, so that the create-quiz dialog counts each matching question once.
     *
     * @param courseId the id of the course
     * @return one candidate per question a draw may take and competency it counts for
     */
    @EnforceAtLeastEditorInCourse
    @GetMapping("courses/{courseId}/quiz-question-pool/selection-candidates")
    public ResponseEntity<List<QuizQuestionPoolSelectionCandidateDTO>> getQuizQuestionPoolSelectionCandidates(@PathVariable long courseId) {
        log.debug("REST request to list the questions a draw may take from the Hyperion quiz question pool of course [{}]", courseId);
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.getSelectionCandidates(courseId));
    }

    /**
     * POST /courses/{courseId}/quiz-question-pool/select : Draw questions from the pool for a new quiz and record the draw.
     *
     * @param courseId the id of the course
     * @param request  the competencies, lecture units, count, question types and difficulties to draw
     * @return the drawn questions, fewer than requested when the pool holds fewer eligible ones, and the competencies that yielded nothing
     */
    @EnforceAtLeastEditorInCourse
    @PostMapping("courses/{courseId}/quiz-question-pool/select")
    public ResponseEntity<QuizQuestionPoolSelectionDTO> selectQuizQuestionPoolQuestions(@PathVariable long courseId,
            @Valid @RequestBody QuizQuestionPoolSelectionRequestDTO request) {
        log.debug("REST request to draw {} questions from the Hyperion quiz question pool of course [{}]", request.count(), courseId);
        courseRepository.findByIdElseThrow(courseId);
        return ResponseEntity.ok(poolService.selectQuestions(courseId, request));
    }

    /** The ids of an omitted query parameter are none. */
    private static List<Long> orEmpty(@Nullable List<Long> ids) {
        return ids == null ? List.of() : ids;
    }

    private void requireCompetencies(long courseId) {
        if (courseCompetencyApi.isEmpty()) {
            throw new BadRequestAlertException("The quiz question pool requires the Atlas module to be enabled", "QuizQuestionPool", "atlasNotEnabled");
        }
        if (!courseCompetencyApi.get().courseHasCompetencies(courseId)) {
            throw new BadRequestAlertException("This course has no competencies configured", "QuizQuestionPool", "noCompetencies");
        }
    }
}
