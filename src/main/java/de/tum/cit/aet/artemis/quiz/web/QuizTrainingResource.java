package de.tum.cit.aet.artemis.quiz.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastStudentInCourse;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.TimeUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.SubmittedAnswer;
import de.tum.cit.aet.artemis.quiz.dto.LeaderboardSettingDTO;
import de.tum.cit.aet.artemis.quiz.dto.LeaderboardWithCurrentUserEntryDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionTrainingDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerFromLiveClientDTO;
import de.tum.cit.aet.artemis.quiz.repository.QuizQuestionRepository;
import de.tum.cit.aet.artemis.quiz.service.QuizQuestionProgressService;
import de.tum.cit.aet.artemis.quiz.service.QuizSubmissionService;
import de.tum.cit.aet.artemis.quiz.service.QuizTrainingLeaderboardService;
import de.tum.cit.aet.artemis.quiz.service.QuizTrainingService;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.QUIZ_TRAINING)
@RestController
@RequestMapping("api/quiz/")
public class QuizTrainingResource {

    private static final Logger log = LoggerFactory.getLogger(QuizTrainingResource.class);

    private final QuizTrainingLeaderboardService quizTrainingLeaderboardService;

    private final UserRepository userRepository;

    private final CourseRepository courseRepository;

    private final AuthorizationCheckService authCheckService;

    private final QuizQuestionProgressService quizQuestionProgressService;

    private final QuizTrainingService quizTrainingService;

    private final QuizQuestionRepository quizQuestionRepository;

    private final QuizSubmissionService quizSubmissionService;

    public QuizTrainingResource(QuizTrainingLeaderboardService quizTrainingLeaderboardService, UserRepository userRepository, CourseRepository courseRepository,
            AuthorizationCheckService authCheckService, QuizQuestionProgressService quizQuestionProgressService, QuizTrainingService quizTrainingService,
            QuizQuestionRepository quizQuestionRepository, QuizSubmissionService quizSubmissionService) {
        this.quizTrainingLeaderboardService = quizTrainingLeaderboardService;
        this.userRepository = userRepository;
        this.courseRepository = courseRepository;
        this.authCheckService = authCheckService;
        this.quizQuestionProgressService = quizQuestionProgressService;
        this.quizTrainingService = quizTrainingService;
        this.quizQuestionRepository = quizQuestionRepository;
        this.quizSubmissionService = quizSubmissionService;
    }

    /**
     * Retrieves the quiz questions for the training session for the given course. The questions are selected based on the spaced repetition algorithm.
     *
     * @param courseId     the id of the course whose quiz questions should be retrieved
     * @param pageable     pagination information
     * @param isNewSession whether a new training session is being started
     * @param questionIds  optional set of question IDs to filter the questions
     * @return a list of quiz questions for the training session depending on the pagination information
     */
    @ApiResponse(responseCode = "200", headers = { @Header(name = "X-Has-Next", schema = @Schema(type = "boolean")) })
    @UsageInteraction(FeatureInteraction.VIEW)
    @PostMapping("courses/{courseId}/training-questions")
    @EnforceAtLeastStudentInCourse
    public ResponseEntity<List<QuizQuestionTrainingDTO>> getQuizQuestionsForPractice(@PathVariable long courseId, @ParameterObject Pageable pageable,
            @RequestParam boolean isNewSession, @RequestBody Set<Long> questionIds) {
        log.info("REST request to get quiz questions for course with id : {}", courseId);
        User user = userRepository.getUserWithAuthorities();

        Slice<QuizQuestionTrainingDTO> quizQuestionsSlice = quizQuestionProgressService.getQuestionsForSession(courseId, user.getId(), pageable, questionIds, isNewSession);
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Has-Next", Boolean.toString(quizQuestionsSlice.hasNext()));
        return new ResponseEntity<>(quizQuestionsSlice.getContent(), headers, HttpStatus.OK);
    }

    /**
     * POST /courses/:courseId/training/:quizQuestionId/submit: Submit a new quizQuestion for training mode.
     *
     * @param courseId           the id of the course containing the quiz question
     * @param quizQuestionId     the id of the quiz question which is being answered
     * @param isRated            whether the submitted answer should be rated (i.e. affect the user's progress) or not
     * @param submittedAnswerDTO the submitted answer payload by the user for the quiz question (rich entity-shaped JSON)
     * @return the ResponseEntity with status 200 (OK) and the result of the evaluated submitted answer as its body
     */
    @PostMapping("courses/{courseId}/training-questions/{trainingQuestionId}/submit")
    @EnforceAtLeastStudent
    public ResponseEntity<SubmittedAnswerAfterEvaluationDTO> submitForTraining(@PathVariable long courseId, @PathVariable("trainingQuestionId") long quizQuestionId,
            @RequestParam boolean isRated,
            @Valid @RequestBody @io.swagger.v3.oas.annotations.parameters.RequestBody(content = @Content(schema = @Schema(implementation = SubmittedAnswerFromLiveClientDTO.class))) SubmittedAnswerFromLiveClientDTO submittedAnswerDTO) {
        log.debug("REST request to submit QuizQuestion for training, course {} question {}", courseId, quizQuestionId);

        User user = userRepository.getUserWithAuthorities();
        Course course = courseRepository.findByIdElseThrow(courseId);
        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, user);
        ZonedDateTime answeredAt = TimeUtil.now();

        // Resolve the question with the same criteria as the training question listing: it must belong to the
        // course from the path and to a quiz exercise whose due date has passed. The listing evaluates the due date
        // against ZonedDateTime.now(), so this lookup uses that clock too (not TimeUtil.now() as for answeredAt above),
        // otherwise a question that is listed could be refused here, or the other way round.
        QuizQuestion quizQuestion = quizQuestionRepository.findByIdAndCourseIdWithDueDateBeforeElseThrow(quizQuestionId, courseId, ZonedDateTime.now());
        SubmittedAnswer submittedAnswer = quizSubmissionService.convertSubmittedAnswerForTraining(submittedAnswerDTO, quizQuestion);

        SubmittedAnswerAfterEvaluationDTO result = quizTrainingService.submitForTraining(quizQuestion, user.getId(), courseId, submittedAnswer, isRated, answeredAt);

        return ResponseEntity.ok(result);
    }

    /**
     * Retrieves the leaderboard for quiz training in a specific course.
     *
     * <p>
     * This endpoint returns a list of leaderboard entries for the given course,
     * showing the ranking of users based on their quiz training performance.
     * </p>
     *
     * @param courseId the id of the course for which the leaderboard is requested
     * @return the ResponseEntity containing a list of LeaderboardEntryDTO objects representing the leaderboard
     */
    @GetMapping("courses/{courseId}/training/leaderboard")
    @EnforceAtLeastStudentInCourse
    public ResponseEntity<LeaderboardWithCurrentUserEntryDTO> getQuizTrainingLeaderboard(@PathVariable long courseId) {
        log.info("REST request to get leaderboard for course with id : {}", courseId);
        User user = userRepository.getUserWithAuthorities();
        LeaderboardWithCurrentUserEntryDTO leaderboard = quizTrainingLeaderboardService.getLeaderboard(user, courseId);
        return ResponseEntity.ok(leaderboard);
    }

    /**
     * Updates the leaderboard visibility settings for the current user.
     *
     * <p>
     * This endpoint allows a user to update their preference for being shown in the leaderboard.
     * If the `showInLeaderboard` property is provided in the request body, the user's setting is updated accordingly.
     * </p>
     *
     * @param leaderboardSettingDTO the DTO containing the leaderboard visibility setting
     * @return a ResponseEntity with HTTP status 200 (OK)
     */
    @PutMapping("leaderboard-settings")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> updateLeaderboardSettings(@Valid @RequestBody LeaderboardSettingDTO leaderboardSettingDTO) {
        log.debug("Rest request to set leaderboard settings: {}", leaderboardSettingDTO);

        User user = userRepository.getUserWithAuthorities();
        Boolean shownInLeaderboard = leaderboardSettingDTO.showInLeaderboard();
        if (shownInLeaderboard != null) {
            quizTrainingLeaderboardService.updateShowInLeaderboard(user.getId(), shownInLeaderboard);
        }
        return ResponseEntity.ok().build();
    }

    /**
     * Initializes or updates the leaderboard entry for the current user in the specified course.
     *
     * <p>
     * This endpoint creates a new leaderboard entry for the user in the given course. If the user has entries already, it updates their visibility.
     * The visibility is determined by the `shownInLeaderboard` property in the request body; if not provided, it defaults to false.
     * </p>
     *
     * @param courseId            the ID of the course for which the leaderboard entry is initialized or updated
     * @param leaderboardEntryDTO the DTO containing the leaderboard entry settings
     * @return a ResponseEntity with HTTP status 200 (OK)
     */
    @PostMapping("courses/{courseId}/leaderboard-entry")
    @EnforceAtLeastStudentInCourse
    public ResponseEntity<Void> initializeLeaderboardEntry(@PathVariable long courseId, @Valid @RequestBody LeaderboardSettingDTO leaderboardEntryDTO) {
        log.debug("REST request to initialize or update leaderboard entry: {}", leaderboardEntryDTO);

        User user = userRepository.getUserWithAuthorities();
        boolean shownInLeaderboard = leaderboardEntryDTO.showInLeaderboard() != null ? leaderboardEntryDTO.showInLeaderboard() : false;
        quizTrainingLeaderboardService.initializeOrUpdateLeaderboardEntry(user.getId(), courseId, shownInLeaderboard);
        return ResponseEntity.ok().build();
    }

    /**
     * Retrieves the leaderboard visibility settings for the current user.
     *
     * <p>
     * This endpoint returns the user's preference regarding their visibility in the quiz training leaderboard.
     * It fetches the current setting from the repository and returns it wrapped in a LeaderboardSettingDTO.
     * If no setting is found, the user has not yet set an initial preference in the quiz training mode after reading the instructions.
     * Therefore, we return null to indicate that the setting is not explicitly set.
     * </p>
     *
     * @return a ResponseEntity containing a LeaderboardSettingDTO with the user's leaderboard visibility preference
     */
    @GetMapping("leaderboard-settings")
    @EnforceAtLeastStudent
    public ResponseEntity<LeaderboardSettingDTO> getLeaderboardSettings() {
        log.debug("REST request to get leaderboard settings");
        User user = userRepository.getUserWithAuthorities();
        LeaderboardSettingDTO leaderboardSettingDTO = quizTrainingService.getLeaderboardSettings(user.getId());
        return ResponseEntity.ok().body(leaderboardSettingDTO);
    }
}
