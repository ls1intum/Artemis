package de.tum.cit.aet.artemis.exercise.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.TutorParticipation;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.assessment.service.TutorParticipationService;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.FeatureInteraction;
import de.tum.cit.aet.artemis.core.dto.StatsForDashboardDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.allowedTools.AllowedTools;
import de.tum.cit.aet.artemis.core.security.allowedTools.ToolTokenType;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastStudentInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastTutorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastStudentInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UsageInteraction;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.exam.api.ExamAccessApi;
import de.tum.cit.aet.artemis.exam.api.ExamDateApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.EntityDeletionProgressDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDeletionSummaryDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDetailsDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDetailsExerciseDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseResponseDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseTitleDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDateService.ExamAssessmentDates;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDeletionService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseVersionService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.plagiarism.api.PlagiarismCaseApi;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseInfoDTO;
import de.tum.cit.aet.artemis.programming.domain.BuildTimeWindow;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.SubmissionPolicyRepository;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.service.QuizBatchService;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorParticipationStatus;

/**
 * REST controller for managing Exercise.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.EXERCISE_MANAGEMENT)
@RestController
@RequestMapping("api/exercise/")
public class ExerciseResource {

    private static final Logger log = LoggerFactory.getLogger(ExerciseResource.class);

    private final ExerciseService exerciseService;

    private final ExerciseDeletionService exerciseDeletionService;

    private final ExerciseRepository exerciseRepository;

    private final UserRepository userRepository;

    private final ParticipationService participationService;

    private final AuthorizationCheckService authCheckService;

    private final TutorParticipationService tutorParticipationService;

    private final Optional<ExamDateApi> examDateApi;

    private final GradingCriterionRepository gradingCriterionRepository;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final QuizBatchService quizBatchService;

    private final ParticipationRepository participationRepository;

    private final ExerciseVersionService exerciseVersionService;

    private final Optional<ExamAccessApi> examAccessApi;

    private final Optional<PlagiarismCaseApi> plagiarismCaseApi;

    private final CourseAthenaConfigRepository courseAthenaConfigRepository;

    private final TeamAssignmentConfigRepository teamAssignmentConfigRepository;

    private final ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    private final SubmissionPolicyRepository submissionPolicyRepository;

    public ExerciseResource(ExerciseService exerciseService, ExerciseDeletionService exerciseDeletionService, ParticipationService participationService,
            UserRepository userRepository, Optional<ExamDateApi> examDateApi, AuthorizationCheckService authCheckService, TutorParticipationService tutorParticipationService,
            ProgrammingExerciseRepository programmingExerciseRepository, GradingCriterionRepository gradingCriterionRepository, ExerciseRepository exerciseRepository,
            QuizBatchService quizBatchService, ParticipationRepository participationRepository, ExerciseVersionService exerciseVersionService,
            Optional<ExamAccessApi> examAccessApi, Optional<PlagiarismCaseApi> plagiarismCaseApi, CourseAthenaConfigRepository courseAthenaConfigRepository,
            TeamAssignmentConfigRepository teamAssignmentConfigRepository, ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository,
            SubmissionPolicyRepository submissionPolicyRepository) {
        this.submissionPolicyRepository = submissionPolicyRepository;
        this.programmingExerciseBuildConfigRepository = programmingExerciseBuildConfigRepository;
        this.courseAthenaConfigRepository = courseAthenaConfigRepository;
        this.teamAssignmentConfigRepository = teamAssignmentConfigRepository;
        this.exerciseService = exerciseService;
        this.exerciseDeletionService = exerciseDeletionService;
        this.participationService = participationService;
        this.userRepository = userRepository;
        this.authCheckService = authCheckService;
        this.tutorParticipationService = tutorParticipationService;
        this.gradingCriterionRepository = gradingCriterionRepository;
        this.examDateApi = examDateApi;
        this.exerciseRepository = exerciseRepository;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.quizBatchService = quizBatchService;
        this.participationRepository = participationRepository;
        this.exerciseVersionService = exerciseVersionService;
        this.examAccessApi = examAccessApi;
        this.plagiarismCaseApi = plagiarismCaseApi;
    }

    /**
     * GET /courses/{courseId}/exercise-titles : the id, title and type of the course exercises visible to the user.
     * <p>
     * For callers that only have to name exercises rather than show them, such as the Iris chat context picker, which
     * previously loaded the full course exercise payload — participations, submissions, results and scores included —
     * to fill a dropdown with these three fields.
     * <p>
     * Visibility matches the course overview's release and online-course LTI-launch rules. The repository evaluates the
     * rules while projecting the three returned scalars, so neither course nor exercise entities are hydrated.
     *
     * @param courseId the id of the course
     * @return the exercises of the course the user may see, as id, title and type
     */
    @GetMapping("courses/{courseId}/exercise-titles")
    @EnforceAtLeastStudentInCourse
    public ResponseEntity<Set<ExerciseTitleDTO>> getExerciseTitlesForCourse(@PathVariable long courseId) {
        log.debug("REST request to get the exercise titles of course {}", courseId);
        return getExerciseTitles(courseId, false);
    }

    /**
     * Returns the course catalogue including exercises that are not released yet.
     *
     * @param courseId the course whose exercise titles to load
     * @return the staff exercise title catalogue
     */
    @GetMapping("courses/{courseId}/exercise-titles/for-staff")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<Set<ExerciseTitleDTO>> getExerciseTitlesForStaff(@PathVariable long courseId) {
        return getExerciseTitles(courseId, true);
    }

    private ResponseEntity<Set<ExerciseTitleDTO>> getExerciseTitles(long courseId, boolean seesUnreleased) {
        String userLogin = SecurityUtils.getCurrentUserLogin().orElseThrow();
        Set<ExerciseTitleDTO> titles = exerciseRepository.findTitlesVisibleToUser(courseId, ZonedDateTime.now(), seesUnreleased, userLogin);
        return ResponseEntity.ok(titles);
    }

    /**
     * GET /exercises/:exerciseId : get the "exerciseId" exercise.
     *
     * @param exerciseId the exerciseId of the exercise to retrieve
     * @return the ResponseEntity with status 200 (OK) and with body the exercise,
     *         or with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.EXERCISE_DETAILS)
    @GetMapping("exercises/{exerciseId}")
    @EnforceAtLeastStudentInExercise
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<ExerciseResponseDTO> getExercise(@PathVariable Long exerciseId) {
        Exercise exercise = loadExerciseForKind(exerciseId, false);
        if (!exercise.isVisibleToStudents()) {
            throw new AccessForbiddenException();
        }
        exercise.filterSensitiveInformation();
        return ResponseEntity.ok(ExerciseResponseDTO.of(exercise, teamAssignmentConfigRepository.loadFor(exercise)));
    }

    /**
     * Returns the full details of a course exercise for staff.
     *
     * @param exerciseId the course exercise to load
     * @return the course exercise with staff details
     */
    @GetMapping("exercises/{exerciseId}/for-staff")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<ExerciseResponseDTO> getExerciseForStaff(@PathVariable Long exerciseId) {
        return exerciseForStaff(loadExerciseForKind(exerciseId, false));
    }

    /**
     * Returns an exam exercise for tutor training after the last individual working period.
     *
     * @param exerciseId the exam exercise to load
     * @return the exam exercise with assessment details
     */
    @GetMapping("exercises/{exerciseId}/for-exam-assessment")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<ExerciseResponseDTO> getExerciseForExamAssessment(@PathVariable Long exerciseId) {
        Exercise exercise = loadExerciseForKind(exerciseId, true);
        ExamDateApi api = examDateApi.orElseThrow(() -> new ExamApiNotPresentException(ExamDateApi.class));
        ZonedDateTime latestEnd = api.getLatestIndividualExamEndDate(exercise.getExam());
        if (latestEnd == null || latestEnd.isAfter(ZonedDateTime.now())) {
            throw new AccessForbiddenException();
        }
        return exerciseForStaff(exercise);
    }

    /**
     * Returns an exam exercise for editing, independently of the exam working period.
     *
     * @param exerciseId the exam exercise to load
     * @return the exam exercise with management details
     */
    @GetMapping("exercises/{exerciseId}/for-exam-management")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<ExerciseResponseDTO> getExerciseForExamManagement(@PathVariable Long exerciseId) {
        return exerciseForStaff(loadExerciseForKind(exerciseId, true));
    }

    private Exercise loadExerciseForKind(Long exerciseId, boolean examExercise) {
        Exercise exercise = exerciseRepository.findByIdWithCategoriesElseThrow(exerciseId);
        if (examExercise ? !exercise.isExamExercise() : !exercise.isCourseExercise()) {
            throw new AccessForbiddenException();
        }
        return exercise;
    }

    private ResponseEntity<ExerciseResponseDTO> exerciseForStaff(Exercise exercise) {
        exercise.setGradingCriteria(gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exercise.getId()));
        return ResponseEntity.ok(ExerciseResponseDTO.of(exercise, teamAssignmentConfigRepository.loadFor(exercise)));
    }

    /**
     * GET /exercises/:exerciseId/example-solution : get the exercise with example
     * solution without sensitive fields
     * if the user is allowed to access the example solution and if the example
     * solution is published.
     *
     * @param exerciseId the exerciseId of the exercise with the example solution
     * @return the ResponseEntity with status 200 (OK) and with the body of the
     *         exercise with its example solution after filtering sensitive data, or
     *         with
     *         status 404 (Not Found) if the exercise is not found, or with status
     *         403 (Forbidden) if the current user does not have access to the
     *         example solution.
     */
    @FeatureUsage(UserFeature.EXERCISE_DETAILS)
    @GetMapping("exercises/{exerciseId}/example-solution")
    @EnforceAtLeastStudent
    public ResponseEntity<ExerciseResponseDTO> getExerciseForExampleSolution(@PathVariable Long exerciseId) {

        log.debug("REST request to get exercise with example solution: {}", exerciseId);

        User user = userRepository.getUserWithAuthorities();
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);

        if (exercise.isExamExercise()) {
            ExamAccessApi api = examAccessApi.orElseThrow(() -> new ExamApiNotPresentException(ExamAccessApi.class));
            api.checkExamExerciseForExampleSolutionAccessElseThrow(exercise);
        }
        else {
            // Course exercise
            if (!authCheckService.isAllowedToSeeCourseExercise(exercise, user)) {
                throw new AccessForbiddenException("You are not allowed to see this exercise!");
            }
            if (!exercise.isExampleSolutionPublished()) {
                throw new AccessForbiddenException("Example solution for exercise is not published yet!");
            }
        }

        exercise.filterSensitiveInformation();
        return ResponseEntity.ok(ExerciseResponseDTO.of(exercise));
    }

    /**
     * GET /exercises/:exerciseId/for-assessment-dashboard : get the "exerciseId"
     * exercise with data useful for tutors.
     *
     * @param exerciseId the exerciseId of the exercise to retrieve
     * @return the ResponseEntity with status 200 (OK) and with body the exercise,
     *         or with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.ASSESSMENT_DASHBOARD)
    @GetMapping("exercises/{exerciseId}/for-assessment-dashboard")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<ExerciseResponseDTO> getExerciseForAssessmentDashboard(@PathVariable Long exerciseId) {
        User user = userRepository.getUserWithAuthorities();
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        TeamAssignmentConfigDTO teamAssignmentConfig = null;

        if (exercise instanceof ProgrammingExercise) {
            // Programming exercises with only automatic assessment should *NOT* be
            // available on the assessment dashboard!
            if (exercise.getAssessmentType() == AssessmentType.AUTOMATIC && !exercise.getAllowComplaintsForAutomaticAssessments()) {
                throw new BadRequestAlertException("Programming exercises with only automatic assessment should NOT be available on the assessment dashboard", "Exercise",
                        "programmingExerciseWithOnlyAutomaticAssessment");
            }
            exercise = programmingExerciseRepository.findByIdWithTemplateAndSolutionParticipationCategoriesElseThrow(exerciseId);
            teamAssignmentConfig = teamAssignmentConfigRepository.loadFor(exercise);
        }
        CourseAthenaConfigDTO athenaConfig = courseAthenaConfigRepository.findConfigForExercise(exercise);

        ExamAssessmentDates examAssessmentDates = null;
        if (exercise.isExamExercise()) {
            // let the client explain why assessment is not possible yet and from when on it is, instead of running into a 403
            ExamDateApi api = examDateApi.orElseThrow(() -> new ExamApiNotPresentException(ExamDateApi.class));
            var exam = exercise.getExam();
            examAssessmentDates = ExerciseDateService.computeExamAssessmentDates(exercise, exam, api.getLatestIndividualExamEndDate(exam));
        }

        Set<ExampleParticipation> exampleParticipations = exerciseService.findExampleSubmissionsForExercise(exercise);
        // Do not provide example submissions without any assessment
        exampleParticipations.removeIf(exampleParticipation -> exampleParticipation.getSubmission().getLatestResult() == null);
        exercise.setExampleParticipations(exampleParticipations);

        Set<GradingCriterion> gradingCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exerciseId);
        exercise.setGradingCriteria(gradingCriteria);

        TutorParticipation tutorParticipation = tutorParticipationService.findByExerciseAndTutor(exercise, user);
        if (exampleParticipations.isEmpty() && tutorParticipation.getStatus().equals(TutorParticipationStatus.REVIEWED_INSTRUCTIONS)) {
            tutorParticipation.setStatus(TutorParticipationStatus.TRAINED);
        }
        exercise.setTutorParticipations(Set.of(tutorParticipation));
        return ResponseEntity.ok(ExerciseResponseDTO.of(exercise, teamAssignmentConfig, athenaConfig, examAssessmentDates));
    }

    /**
     * GET /exercises/:exerciseId/title : Returns the title of the exercise with the
     * given id
     *
     * @param exerciseId the id of the exercise
     * @return the title of the exercise wrapped in an ResponseEntity, 403 Forbidden
     *         if the exercise is not visible to the student or 404 Not Found if no
     *         exercise with that id exists
     */
    @FeatureUsage(UserFeature.EXERCISE_DETAILS)
    @UsageInteraction(FeatureInteraction.AUTOMATIC)
    @GetMapping("exercises/{exerciseId}/title")
    @EnforceAtLeastStudentInExercise
    public ResponseEntity<String> getExerciseTitle(@PathVariable Long exerciseId) {
        // students may read the title only once the exercise itself is visible to them, staff also work with unreleased and exam exercises
        if (!authCheckService.isAtLeastTeachingAssistantInExercise(exerciseId) && !exerciseRepository.findByIdElseThrow(exerciseId).isVisibleToStudents()) {
            throw new AccessForbiddenException();
        }
        final var title = exerciseRepository.getExerciseTitle(exerciseId);
        return title == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(title);
    }

    /**
     * GET /exercises/:exerciseId/deletion-summary : Get a summary for the deletion of an exercise.
     *
     * @param exerciseId the id of the exercise
     * @return the {@link ResponseEntity} with status {@code 200} and with body a summary of the deletion of the exercise
     */
    @GetMapping("exercises/{exerciseId}/deletion-summary")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<ExerciseDeletionSummaryDTO> getDeletionSummary(@PathVariable long exerciseId) {
        log.debug("REST request to get deletion summary for exercise : {}", exerciseId);
        return ResponseEntity.ok(exerciseDeletionService.getDeletionSummary(exerciseId));
    }

    /**
     * GET /exercises/:exerciseId/deletion-progress : Get the latest progress of the background deletion of an exercise, for a client that opens the page while the deletion runs.
     *
     * @param exerciseId the id of the exercise
     * @return the {@link ResponseEntity} with status {@code 200} and the progress, or {@code 204} if the exercise is not being deleted
     */
    @GetMapping("exercises/{exerciseId}/deletion-progress")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<EntityDeletionProgressDTO> getDeletionProgress(@PathVariable long exerciseId) {
        log.debug("REST request to get the deletion progress of exercise : {}", exerciseId);
        if (exerciseRepository.existsById(exerciseId)) {
            authCheckService.checkIsAtLeastRoleInExerciseElseThrow(Role.INSTRUCTOR, exerciseId);
        }
        else {
            // The exercise is gone, so the course is taken from the deletion, which remembers it for as long as the progress can be read.
            long courseId = exerciseDeletionService.findCourseIdOfDeletion(exerciseId).orElseThrow(() -> new EntityNotFoundException("Exercise", exerciseId));
            authCheckService.checkIsAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, courseId);
        }
        return exerciseDeletionService.getDeletionProgress(exerciseId).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * GET /exercises/:exerciseId/stats-for-assessment-dashboard A collection of
     * useful statistics for the tutor exercise dashboard of the exercise with the
     * given exerciseId
     *
     * @param exerciseId the exerciseId of the exercise to retrieve
     * @return the ResponseEntity with status 200 (OK) and with body the stats, or
     *         with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.ASSESSMENT_DASHBOARD)
    @GetMapping("exercises/{exerciseId}/stats-for-assessment-dashboard")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<StatsForDashboardDTO> getStatsForExerciseAssessmentDashboard(@PathVariable Long exerciseId) {
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        StatsForDashboardDTO stats = exerciseService.populateCommonStatistics(exercise, exercise.isExamExercise());
        return ResponseEntity.ok(stats);
    }

    /**
     * Reset the exercise by deleting all its participations
     * /exercises/:exerciseId/reset This can be used by all exercise types, however
     * they can also provide custom
     * implementations
     *
     * @param exerciseId exercise to delete
     * @return the ResponseEntity with status 200 (OK)
     */
    @DeleteMapping("exercises/{exerciseId}/reset")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<Void> reset(@PathVariable Long exerciseId) {
        log.debug("REST request to reset Exercise : {}", exerciseId);
        exerciseDeletionService.reset(exerciseId);
        return ResponseEntity.ok().build();
    }

    /**
     * GET /exercises/:exerciseId/details : sends exercise details including up to
     * the latest 20 results for the currently logged-in user
     * NOTE: this should only be used for course exercises, not for exam exercises
     *
     * @param exerciseId the exerciseId of the exercise to get the repos from
     * @return the ResponseEntity with status 200 (OK) and with body the exercise,
     *         or with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.EXERCISE_DETAILS)
    @GetMapping("exercises/{exerciseId}/details")
    @EnforceAtLeastStudent
    @AllowedTools(ToolTokenType.SCORPIO)
    public ResponseEntity<ExerciseDetailsDTO> getExerciseDetails(@PathVariable Long exerciseId) {
        Exercise exercise = exerciseService.findOneWithDetailsForStudents(exerciseId);
        if (exercise.isExamExercise()) {
            throw new AccessForbiddenException();
        }

        // if exercise is not yet released to the students they should not have any
        // access to it, but course staff still open it from the course overview, which lists unreleased exercises for them
        CourseRole minimum = exercise.isVisibleToStudents() ? CourseRole.STUDENT : CourseRole.TEACHING_ASSISTANT;
        var user = authCheckService.getCurrentUserWithCourseAccessElseThrow(exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId(), minimum);
        Long assignedTeamId = exerciseService.findAssignedTeamIds(List.of(exercise), user.id()).get(exerciseId);
        // the page offers the AI feedback request based on these settings
        CourseAthenaConfigDTO athenaConfig = courseAthenaConfigRepository.findConfigForExercise(exercise);

        var participations = participationService.findStudentDetails(exercise, user.id());

        if (exercise instanceof QuizExercise quizExercise) {
            quizExercise.setQuizBatches(null);
            quizExercise.setQuizBatches(quizBatchService.getQuizBatchForStudentByLogin(quizExercise, user.login()).stream().collect(Collectors.toSet()));
        }
        // TODO: we should also check that the submissions do not contain sensitive data

        // remove sensitive information for students
        exercise.filterSensitiveInformation();

        PlagiarismCaseInfoDTO plagiarismCaseInfo = plagiarismCaseApi.flatMap(api -> api.getPlagiarismCaseInfoForExerciseAndUser(exercise.getId(), user.id())).orElse(null);

        // students are told why a push is not built, which needs the build time window of the exercise
        BuildTimeWindow buildTimeWindow = exercise instanceof ProgrammingExercise ? programmingExerciseBuildConfigRepository.getBuildTimeWindowByProgrammingExerciseId(exerciseId)
                : null;
        SubmissionPolicy submissionPolicy = exercise instanceof ProgrammingExercise ? submissionPolicyRepository.findByProgrammingExerciseId(exerciseId) : null;
        return ResponseEntity.ok(new ExerciseDetailsDTO(ExerciseDetailsExerciseDTO.of(exercise, athenaConfig, assignedTeamId, buildTimeWindow, submissionPolicy, participations),
                plagiarismCaseInfo));
    }

    /**
     * PUT /exercises/:exerciseId/toggle-second-correction
     *
     * @param exerciseId the exerciseId of the exercise to toggle the second
     *                       correction
     * @return the ResponseEntity with status 200 (OK) and new state of the
     *         correction toggle state
     */
    @FeatureUsage(UserFeature.ASSESSMENT_DASHBOARD)
    @PutMapping("exercises/{exerciseId}/toggle-second-correction")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<Boolean> toggleSecondCorrectionEnabled(@PathVariable Long exerciseId) {
        log.debug("toggleSecondCorrectionEnabled for exercise with id: {}", exerciseId);
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        boolean updatedExercise = exerciseRepository.toggleSecondCorrection(exercise);
        exerciseVersionService.createExerciseVersion(exercise);
        return ResponseEntity.ok(updatedExercise);
    }

    /**
     * PUT /exercises/:exerciseId/re-evaluate : calculates the scores of all results of the exercise again, for example after a re-evaluation could not update all of them.
     * The scores of quiz and programming exercises are calculated differently, so they have their own endpoints.
     *
     * @param exerciseId the id of the text, modeling or file upload exercise
     * @return the ResponseEntity with status 200 (OK), with status 400 (Bad Request) for other exercise types, or with status 500 (Internal Server Error) and the ids of
     *         the affected participations if some scores could not be updated
     */
    @PutMapping("exercises/{exerciseId}/re-evaluate")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<Void> reEvaluateExercise(@PathVariable long exerciseId) {
        log.debug("REST request to re-evaluate exercise with id: {}", exerciseId);
        Exercise exercise = exerciseRepository.findByIdWithExerciseGroupExamAndCourse(exerciseId).orElseThrow(() -> new EntityNotFoundException("Exercise", exerciseId));
        if (exercise instanceof QuizExercise || exercise instanceof ProgrammingExercise) {
            throw new BadRequestAlertException("This exercise type has its own re-evaluation", "exercise", "reEvaluationNotSupported");
        }
        ExerciseService.throwIfReEvaluationIncomplete(exerciseService.recalculateScores(exercise));
        return ResponseEntity.ok().build();
    }

    /**
     * GET /exercises/{exerciseId}/latest-due-date
     *
     * @param exerciseId the exerciseId of the exercise to get the latest due date
     *                       from
     * @return the ResponseEntity with status 200 (OK) and the latest due date
     */
    @FeatureUsage(UserFeature.EXERCISE_DETAILS)
    @GetMapping("exercises/{exerciseId}/latest-due-date")
    @EnforceAtLeastStudent
    public ResponseEntity<ZonedDateTime> getLatestDueDate(@PathVariable Long exerciseId) {
        log.debug("getLatestDueDate for exercise with id: {}", exerciseId);
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.STUDENT, exercise, null);
        return ResponseEntity.ok(participationRepository.findLatestIndividualDueDate(exerciseId).orElse(exercise.getDueDate()));
    }
}
