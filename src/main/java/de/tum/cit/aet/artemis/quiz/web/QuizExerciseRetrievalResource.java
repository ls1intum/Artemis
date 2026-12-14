package de.tum.cit.aet.artemis.quiz.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.SearchTermPageableSearchDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastTutorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exam.api.ExamDateApi;
import de.tum.cit.aet.artemis.exam.api.ExamRepositoryApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.quiz.domain.QuizBatch;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseDetailsDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseForCourseDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseForSearchDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseForStudentResponseDTO;
import de.tum.cit.aet.artemis.quiz.repository.QuizBatchRepository;
import de.tum.cit.aet.artemis.quiz.repository.QuizExerciseRepository;
import de.tum.cit.aet.artemis.quiz.service.QuizBatchService;
import de.tum.cit.aet.artemis.quiz.service.QuizExerciseService;

/**
 * REST controller to retrieve information about quiz exercises.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.QUIZ_AUTHORING)
@RestController
@RequestMapping("api/quiz/")
public class QuizExerciseRetrievalResource {

    private static final Logger log = LoggerFactory.getLogger(QuizExerciseRetrievalResource.class);

    private final AuthorizationCheckService authCheckService;

    private final QuizBatchService quizBatchService;

    private final QuizExerciseRepository quizExerciseRepository;

    private final QuizExerciseService quizExerciseService;

    private final UserRepository userRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final ChannelRepository channelRepository;

    private final QuizBatchRepository quizBatchRepository;

    private final Optional<ExamRepositoryApi> examRepositoryApi;

    private final Optional<ExamDateApi> examDateApi;

    public QuizExerciseRetrievalResource(QuizExerciseRepository quizExerciseRepository, QuizExerciseService quizExerciseService, UserRepository userRepository,
            AuthorizationCheckService authCheckService, StudentParticipationRepository studentParticipationRepository, QuizBatchService quizBatchService,
            ChannelRepository channelRepository, QuizBatchRepository quizBatchRepository, Optional<ExamRepositoryApi> examRepositoryApi, Optional<ExamDateApi> examDateApi) {
        this.quizExerciseRepository = quizExerciseRepository;
        this.quizExerciseService = quizExerciseService;
        this.userRepository = userRepository;
        this.authCheckService = authCheckService;
        this.studentParticipationRepository = studentParticipationRepository;
        this.quizBatchService = quizBatchService;
        this.channelRepository = channelRepository;
        this.quizBatchRepository = quizBatchRepository;
        this.examRepositoryApi = examRepositoryApi;
        this.examDateApi = examDateApi;
    }

    /**
     * GET /courses/:courseId/quiz-exercises : get all the exercises.
     *
     * @param courseId id of the course of which all exercises should be fetched
     * @return the ResponseEntity with status 200 (OK) and the list of quiz exercises in body
     */
    @GetMapping("courses/{courseId}/quiz-exercises")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<List<QuizExerciseForCourseDTO>> getQuizExercisesForCourse(@PathVariable long courseId) {
        log.debug("REST request to get all quiz exercises for the course with id : {}", courseId);
        var user = userRepository.getUserWithAuthorities();
        var quizExercises = quizExerciseRepository.findByCourseIdWithCategories(courseId);
        Set<Long> idsWithDragAndDrop = findIdsWithDragAndDropQuestions(quizExercises);
        var quizExerciseDTOs = new ArrayList<QuizExerciseForCourseDTO>();
        for (QuizExercise quizExercise : quizExercises) {
            setQuizBatches(user, quizExercise);
            boolean isEditable = quizExerciseService.isEditable(quizExercise);
            quizExerciseDTOs.add(QuizExerciseForCourseDTO.of(quizExercise, isEditable, idsWithDragAndDrop.contains(quizExercise.getId())));
        }

        return ResponseEntity.ok(quizExerciseDTOs);
    }

    /**
     * GET /:examId/quiz-exercises : get all the quiz exercises of an exam.
     *
     * @param examId id of the exam of which all exercises should be fetched
     * @return the ResponseEntity with status 200 (OK) and the list of quiz exercises in body
     */
    @GetMapping("exams/{examId}/quiz-exercises")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<List<QuizExerciseForCourseDTO>> getQuizExercisesForExam(@PathVariable long examId) {
        log.debug("REST request to get all quiz exercises for the exam with id : {}", examId);
        ExamRepositoryApi examRepoApi = examRepositoryApi.orElseThrow(() -> new ExamApiNotPresentException(ExamRepositoryApi.class));
        Exam exam = examRepoApi.findByIdElseThrow(examId);
        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.EDITOR, exam.getCourse(), null);

        List<QuizExercise> quizExercises = quizExerciseRepository.findByExamId(examId);
        if (quizExercises.isEmpty()) {
            return ResponseEntity.ok(List.of());
        }

        // All quiz exercises share the same exam, so compute editability and end date once
        boolean isEditable = exam.getStartDate() == null || ZonedDateTime.now().isBefore(exam.getStartDate());
        ExamDateApi api = examDateApi.orElseThrow(() -> new ExamApiNotPresentException(ExamDateApi.class));
        ZonedDateTime latestEnd = api.getLatestIndividualExamEndDate(exam);
        boolean examEnded = latestEnd != null && ZonedDateTime.now().isAfter(latestEnd);

        Set<Long> idsWithDragAndDrop = findIdsWithDragAndDropQuestions(quizExercises);
        List<QuizExerciseForCourseDTO> quizExerciseDTOs = new ArrayList<>();
        for (QuizExercise quizExercise : quizExercises) {
            quizExercise.setQuizBatches(null);
            quizExerciseDTOs.add(QuizExerciseForCourseDTO.of(quizExercise, isEditable, examEnded, idsWithDragAndDrop.contains(quizExercise.getId())));
        }
        return ResponseEntity.ok(quizExerciseDTOs);
    }

    /**
     * Resolves which of the given quizzes contain at least one drag-and-drop question, in a single query — the
     * question graph itself is not part of these list responses. Drives the client's AI-variant-generation button
     * visibility (drag-and-drop quizzes are not supported).
     *
     * @param quizExercises the quizzes of the response
     * @return the ids of those quizzes that have at least one drag-and-drop question
     */
    private Set<Long> findIdsWithDragAndDropQuestions(List<QuizExercise> quizExercises) {
        Set<Long> exerciseIds = quizExercises.stream().map(QuizExercise::getId).collect(Collectors.toSet());
        return exerciseIds.isEmpty() ? Set.of() : quizExerciseRepository.findIdsWithDragAndDropQuestions(exerciseIds);
    }

    /**
     * GET /quiz-exercises/:quizExerciseId : get the quizExercise.
     *
     * @param quizExerciseId the id of the quizExercise to retrieve
     * @return the ResponseEntity with status 200 (OK) and with body the quizExercise, or with status 404 (Not Found)
     */
    @GetMapping("quiz-exercises/{quizExerciseId}")
    @EnforceAtLeastTutorInExercise(resourceIdFieldName = "quizExerciseId")
    public ResponseEntity<QuizExerciseDetailsDTO> getQuizExercise(@PathVariable long quizExerciseId) {
        return loadQuizExerciseDetails(quizExerciseId, false);
    }

    /**
     * Retrieves management details of an exam quiz exercise.
     *
     * @param quizExerciseId the id of the exam exercise to retrieve
     * @return the full management details of the exam exercise
     */
    @GetMapping("quiz-exercises/{quizExerciseId}/for-exam")
    @EnforceAtLeastEditorInExercise(resourceIdFieldName = "quizExerciseId")
    public ResponseEntity<QuizExerciseDetailsDTO> getQuizExerciseForExam(@PathVariable long quizExerciseId) {
        return loadQuizExerciseDetails(quizExerciseId, true);
    }

    private ResponseEntity<QuizExerciseDetailsDTO> loadQuizExerciseDetails(long quizExerciseId, boolean forExam) {
        log.info("REST request to get quiz exercise : {}", quizExerciseId);
        var user = userRepository.getUserWithAuthorities();
        var quizExercise = quizExerciseRepository.findByIdWithQuestionsAndCompetenciesAndBatchesAndGradingCriteriaElseThrow(quizExerciseId);
        if (forExam ? !quizExercise.isExamExercise() : !quizExercise.isCourseExercise()) {
            throw new AccessForbiddenException("The exercise does not belong to the requested course or exam context");
        }
        if (quizExercise.isExamExercise()) {
            studentParticipationRepository.checkTestRunsExist(quizExercise);
        }
        if (quizExercise.isCourseExercise()) {
            String channelName = channelRepository.findChannelNameByExerciseId(quizExercise.getId());
            if (channelName != null) {
                quizExercise.setChannelName(channelName);
            }
        }
        setQuizBatches(user, quizExercise);
        boolean isEditable = quizExerciseService.isEditable(quizExercise);
        boolean effectiveQuizEnded = computeEffectiveQuizEnded(quizExercise);
        // practice exams have no common end and are evaluated when each attempt is handed in, so only real exams can be evaluated for all students at once
        boolean canBeEvaluated = effectiveQuizEnded && !quizExercise.isPracticeExamExercise();
        QuizExerciseDetailsDTO quizExerciseDTO = QuizExerciseDetailsDTO.of(quizExercise, isEditable, effectiveQuizEnded, canBeEvaluated);
        return ResponseEntity.ok(quizExerciseDTO);
    }

    /**
     * GET /quiz-exercises/:quizExerciseId/for-student : get the quizExercise with a particular batch. (information filtered for students)
     *
     * @param quizExerciseId the id of the quizExercise to retrieve
     * @return the ResponseEntity with status 200 (OK) and with body the quizExercise, or with status 404 (Not Found)
     */
    @FeatureUsage(UserFeature.QUIZ_LIVE)
    @GetMapping("quiz-exercises/{quizExerciseId}/for-student")
    @EnforceAtLeastStudent
    public ResponseEntity<QuizExerciseForStudentResponseDTO> getQuizExerciseForStudent(@PathVariable long quizExerciseId) {
        log.info("REST request to get quiz exercise : {}", quizExerciseId);
        QuizExercise quizExercise = quizExerciseRepository.findByIdWithQuestionsElseThrow(quizExerciseId);
        User user = userRepository.getUserWithAuthorities();
        if (!authCheckService.isAllowedToSeeCourseExercise(quizExercise, user)) {
            throw new AccessForbiddenException();
        }
        quizExercise.setQuizBatches(null);
        var batch = quizBatchService.getQuizBatchForStudentByLogin(quizExercise, user.getLogin());
        log.info("Found batch {} for user {}", batch.orElse(null), user.getLogin());
        quizExercise.setQuizBatches(batch.stream().collect(Collectors.toSet()));
        QuizExerciseForStudentResponseDTO dto = quizExerciseService.createQuizExerciseDTOForStudent(quizExercise, batch);
        return ResponseEntity.ok(dto);
    }

    /**
     * Search for all quiz exercises by id, title and course title. The result is pageable since there
     * might be hundreds of exercises in the DB.
     *
     * @param page           the zero-based page number
     * @param pageSize       the maximum number of exercises on one page
     * @param sortingOrder   the sort direction
     * @param sortedColumn   the exercise field used for sorting
     * @param searchTerm     the title or id fragment to find
     * @param isCourseFilter whether to include course exercises
     * @param isExamFilter   whether to include exam exercises
     * @return the matching page
     */
    @GetMapping("quiz-exercises")
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<SearchResultPageDTO<QuizExerciseForSearchDTO>> getAllExercisesOnPage(@RequestParam int page, @RequestParam int pageSize,
            @RequestParam SortingOrder sortingOrder, @RequestParam String sortedColumn, @RequestParam(defaultValue = "") String searchTerm,
            @RequestParam(defaultValue = "true") boolean isCourseFilter, @RequestParam(defaultValue = "true") boolean isExamFilter) {
        SearchTermPageableSearchDTO<String> search = new SearchTermPageableSearchDTO<>();
        search.setPage(page);
        search.setPageSize(pageSize);
        search.setSortingOrder(sortingOrder);
        search.setSortedColumn(sortedColumn);
        search.setSearchTerm(searchTerm);
        User user = userRepository.getUserWithAuthorities();
        return ResponseEntity.ok(quizExerciseService.getAllOnPageWithSize(search, isCourseFilter, isExamFilter, user));
    }

    private boolean computeEffectiveQuizEnded(QuizExercise quizExercise) {
        if (quizExercise.isExamExercise()) {
            ExamDateApi api = examDateApi.orElseThrow(() -> new ExamApiNotPresentException(ExamDateApi.class));
            ZonedDateTime latestEnd = api.getLatestIndividualExamEndDate(quizExercise.getExerciseGroup().getExam());
            return latestEnd != null && ZonedDateTime.now().isAfter(latestEnd);
        }
        return quizExercise.isQuizEnded();
    }

    private void setQuizBatches(User user, QuizExercise quizExercise) {
        if (quizExercise.getQuizMode() != null) {
            Set<QuizBatch> batches = switch (quizExercise.getQuizMode()) {
                case SYNCHRONIZED -> quizBatchRepository.findAllByQuizExercise(quizExercise);
                case BATCHED -> quizBatchRepository.findAllByQuizExerciseAndCreator(quizExercise, user.getId());
                case INDIVIDUAL -> Set.of();
            };
            quizExercise.setQuizBatches(batches);
        }
    }
}
