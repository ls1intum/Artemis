package de.tum.cit.aet.artemis.exam.service;

import static de.tum.cit.aet.artemis.core.util.RoundingUtil.roundScoreSpecifiedByCourseSettings;
import static java.time.ZonedDateTime.now;

import java.security.Principal;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.boot.actuate.audit.AuditEventRepository;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Bonus;
import de.tum.cit.aet.artemis.assessment.domain.BonusStrategy;
import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.assessment.domain.GradeStep;
import de.tum.cit.aet.artemis.assessment.domain.GradingScale;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.BonusExampleDTO;
import de.tum.cit.aet.artemis.assessment.dto.BonusResultDTO;
import de.tum.cit.aet.artemis.assessment.dto.BonusSourceResultDTO;
import de.tum.cit.aet.artemis.assessment.dto.ExerciseCourseScoreDTO;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintResponseRepository;
import de.tum.cit.aet.artemis.assessment.repository.FinishedResultRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingScaleRepository;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.BonusService;
import de.tum.cit.aet.artemis.assessment.service.CourseScoreCalculationService;
import de.tum.cit.aet.artemis.assessment.service.TutorLeaderboardService;
import de.tum.cit.aet.artemis.calendar.dto.CalendarEventDTO;
import de.tum.cit.aet.artemis.calendar.dto.ExamCalendarEventDTO;
import de.tum.cit.aet.artemis.calendar.util.CalendarEventType;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.dto.DueDateStat;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.StatsForDashboardDTO;
import de.tum.cit.aet.artemis.core.dto.TutorLeaderboardDTO;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.SearchTermPageableSearchDTO;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.core.util.PageUtil;
import de.tum.cit.aet.artemis.core.util.TimeLogUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ActiveExamDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamChecklistDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamConductionCountsDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamCountsDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamForImportListDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamIdAndWorkingTimeDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWithGradeDTO;
import de.tum.cit.aet.artemis.exam.dto.TestExamSolutionGroupDTO;
import de.tum.cit.aet.artemis.exam.dto.conduction.ExamExerciseRowDTO;
import de.tum.cit.aet.artemis.exam.dto.detail.StudentExamDetailRowDTO;
import de.tum.cit.aet.artemis.exam.dto.detail.StudentExamForDetailDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRepository;
import de.tum.cit.aet.artemis.exam.repository.StudentExamRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.CorrectionRoundResultDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExamGradeScoreDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExamParticipationRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExamSubmissionScoreDTO;
import de.tum.cit.aet.artemis.exercise.dto.PracticeExamSubmissionDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseDeletionService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ExamSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ExerciseSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.plagiarism.api.PlagiarismCaseApi;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismCaseScoreDTO;
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismMapping;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.SolutionProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.TemplateProgrammingExerciseParticipationRepository;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionRowDTO;
import de.tum.cit.aet.artemis.quiz.repository.QuizQuestionRepository;
import de.tum.cit.aet.artemis.quiz.repository.SubmittedAnswerRepository;
import de.tum.cit.aet.artemis.quiz.service.QuizResultService;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

/**
 * Service Implementation for managing exams.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamService {

    private static final int EXAM_ACTIVE_DAYS = 7;

    private static final Logger log = LoggerFactory.getLogger(ExamService.class);

    private static final boolean IS_TEST_RUN = false;

    private static final String NOT_ALLOWED_TO_ACCESS_THE_GRADE_SUMMARY = "You are not allowed to access the grade summary of a student exam ";

    private final QuizResultService quizResultService;

    private final UserRepository userRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final ExamLiveEventsService examLiveEventsService;

    private final ExamRepository examRepository;

    private final StudentExamRepository studentExamRepository;

    private final ComplaintRepository complaintRepository;

    private final ComplaintResponseRepository complaintResponseRepository;

    private final ResultRepository resultRepository;

    private final FinishedResultRepository finishedResultRepository;

    private final SubmissionRepository submissionRepository;

    private final TutorLeaderboardService tutorLeaderboardService;

    private final GradingScaleRepository gradingScaleRepository;

    private final Optional<PlagiarismCaseApi> plagiarismCaseApi;

    private final AuthorizationCheckService authorizationCheckService;

    private final BonusService bonusService;

    private final ExerciseDeletionService exerciseDeletionService;

    private final SubmittedAnswerRepository submittedAnswerRepository;

    private final AuditEventRepository auditEventRepository;

    private final CourseScoreCalculationService courseScoreCalculationService;

    private final JsonMapper defaultObjectMapper;

    private final ExerciseRepository exerciseRepository;

    private final QuizQuestionRepository quizQuestionRepository;

    private final TemplateProgrammingExerciseParticipationRepository templateProgrammingExerciseParticipationRepository;

    private final SolutionProgrammingExerciseParticipationRepository solutionProgrammingExerciseParticipationRepository;

    private final Optional<SearchableEntityWeaviateService> searchableItemWeaviateService;

    public ExamService(ExamRepository examRepository, StudentExamRepository studentExamRepository, TutorLeaderboardService tutorLeaderboardService,
            StudentParticipationRepository studentParticipationRepository, ComplaintRepository complaintRepository, ComplaintResponseRepository complaintResponseRepository,
            UserRepository userRepository, ProgrammingExerciseRepository programmingExerciseRepository, ExamLiveEventsService examLiveEventsService,
            ResultRepository resultRepository, FinishedResultRepository finishedResultRepository, SubmissionRepository submissionRepository,
            GradingScaleRepository gradingScaleRepository, Optional<PlagiarismCaseApi> plagiarismCaseApi, AuthorizationCheckService authorizationCheckService,
            BonusService bonusService, ExerciseDeletionService exerciseDeletionService, SubmittedAnswerRepository submittedAnswerRepository,
            AuditEventRepository auditEventRepository, CourseScoreCalculationService courseScoreCalculationService, QuizResultService quizResultService,
            ExerciseRepository exerciseRepository, QuizQuestionRepository quizQuestionRepository,
            TemplateProgrammingExerciseParticipationRepository templateProgrammingExerciseParticipationRepository,
            SolutionProgrammingExerciseParticipationRepository solutionProgrammingExerciseParticipationRepository,
            Optional<SearchableEntityWeaviateService> searchableItemWeaviateService) {
        this.examRepository = examRepository;
        this.studentExamRepository = studentExamRepository;
        this.userRepository = userRepository;
        this.studentParticipationRepository = studentParticipationRepository;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.complaintRepository = complaintRepository;
        this.complaintResponseRepository = complaintResponseRepository;
        this.examLiveEventsService = examLiveEventsService;
        this.resultRepository = resultRepository;
        this.finishedResultRepository = finishedResultRepository;
        this.submissionRepository = submissionRepository;
        this.tutorLeaderboardService = tutorLeaderboardService;
        this.gradingScaleRepository = gradingScaleRepository;
        this.plagiarismCaseApi = plagiarismCaseApi;
        this.authorizationCheckService = authorizationCheckService;
        this.bonusService = bonusService;
        this.exerciseDeletionService = exerciseDeletionService;
        this.submittedAnswerRepository = submittedAnswerRepository;
        this.auditEventRepository = auditEventRepository;
        this.courseScoreCalculationService = courseScoreCalculationService;
        this.defaultObjectMapper = JsonObjectMapper.get();
        this.quizResultService = quizResultService;
        this.exerciseRepository = exerciseRepository;
        this.quizQuestionRepository = quizQuestionRepository;
        this.templateProgrammingExerciseParticipationRepository = templateProgrammingExerciseParticipationRepository;
        this.solutionProgrammingExerciseParticipationRepository = solutionProgrammingExerciseParticipationRepository;
        this.searchableItemWeaviateService = searchableItemWeaviateService;
    }

    private static boolean isSecondCorrectionEnabled(Exam exam) {
        return exam.getExerciseGroups().stream().flatMap(exerciseGroup -> exerciseGroup.getExercises().stream()).anyMatch(Exercise::getSecondCorrectionEnabled);
    }

    /**
     * Determines whether the student should see the result of the exam.
     * This is the case if the exam is started and not ended yet or if the results are already published.
     *
     * @param studentExam   The student exam
     * @param participation The participation of the student
     * @return true if the student should see the result, false otherwise
     */
    public static boolean shouldStudentSeeResult(StudentExam studentExam, StudentParticipation participation) {
        return shouldStudentSeeResult(studentExam.getExam().getStartDate(), studentExam.isEnded(), studentExam.areResultsPublishedYet(),
                participation instanceof ProgrammingExerciseStudentParticipation);
    }

    /**
     * Shared result visibility for loaded exams and projections.
     *
     * @param examStartDate       the start of the exam containing the exercise
     * @param ended               whether the individual attempt has ended, or null when its end is unknown
     * @param published           whether results have been published for this attempt
     * @param programmingExercise whether the student participates in a programming exercise
     * @return whether the student may see the result
     */
    public static boolean shouldStudentSeeResult(@Nullable ZonedDateTime examStartDate, @Nullable Boolean ended, boolean published, boolean programmingExercise) {
        return published || (Exam.isStarted(examStartDate) && Boolean.FALSE.equals(ended) && programmingExercise);
    }

    /**
     * Helper method which attaches the result to its participation's latest submission.
     * For direct automatic feedback during the exam conduction for {@link ProgrammingExercise}, we need to attach the results.
     * We also attach the result if the results are already published for the exam or this is a genuine test run.
     * If no suitable Result is found for StudentParticipation, an empty Result set is assigned to prevent LazyInitializationException on future reads.
     * See {@link StudentExam#areResultsPublishedYet}
     *
     * @param participation the given participation of the student
     * @param resultVisible whether the reader may see the result
     */
    private static void setResultIfNecessary(StudentParticipation participation, boolean resultVisible) {
        Optional<Submission> latestSubmission = participation.findLatestSubmission();

        if (latestSubmission.isPresent()) {
            var lastSubmission = latestSubmission.get();
            if (resultVisible) {
                Result latestResult = lastSubmission.getLatestCompletedResult();
                if (latestResult != null) {
                    latestResult.setSubmission(lastSubmission);
                    latestResult.filterSensitiveInformation();
                    lastSubmission.setResults(Set.of(latestResult));
                }
            }
            else {
                lastSubmission.setResults(Set.of());
            }
        }
    }

    private static <T extends Exercise> Set<T> getAllExercisesForExamByType(Exam exam, Class<T> exerciseType) {
        return exam.getExerciseGroups().stream().flatMap(exerciseGroup -> exerciseGroup.getExercises().stream())
                // this also filters potential null values
                .filter(exerciseType::isInstance).map(exerciseType::cast).collect(Collectors.toSet());
    }

    /**
     * Get one exam by id with exercise groups and exercises.
     * Also fetches the template and solution participation for programming exercises and questions for quiz exercises.
     *
     * @param examId      the id of the entity
     * @param withDetails determines whether additional parameters such as template and solution participation for programming exercises
     *                        and questions for the quiz should be loaded
     * @return the exam with exercise groups
     */
    @NonNull
    public Exam findByIdWithExerciseGroupsAndExercisesElseThrow(Long examId, boolean withDetails) {
        log.debug("Request to get exam {} with exercise groups (with details: {})", examId, withDetails);
        if (!withDetails) {
            return examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(examId);
        }
        else {
            return examRepository.findWithExerciseDetails(examId, this::populateExerciseDetails);
        }
    }

    /**
     * Builds the ordered solution index from one scalar read for an already authorized exam.
     *
     * @param examId the authorized exam id
     * @return the groups and their exercise references
     */
    public List<TestExamSolutionGroupDTO> getTestExamSolutionGroups(long examId) {
        Map<Long, TestExamSolutionGroupDTO> groups = new LinkedHashMap<>();
        for (var row : examRepository.findTestExamSolutionGroupRows(examId)) {
            var group = groups.computeIfAbsent(row.groupId(), id -> new TestExamSolutionGroupDTO(id, row.groupTitle(), new ArrayList<>()));
            if (row.exerciseId() != null && row.exerciseType() != null) {
                group.exercises().add(new TestExamSolutionGroupDTO.TestExamSolutionExerciseDTO(row.exerciseId(), row.exerciseTitle(), row.exerciseType()));
            }
        }
        return List.copyOf(groups.values());
    }

    /**
     * Loads the questions and correct answers for a quiz belonging to an already authorized exam.
     *
     * @param examId     the authorized exam id
     * @param exerciseId the quiz exercise id
     * @return the questions with their solutions, in quiz order
     */
    public List<QuizQuestionWithSolutionDTO> getQuizQuestionsWithSolutions(long examId, long exerciseId) {
        var questions = quizQuestionRepository.findSolutionsByExamIdAndExerciseId(examId, exerciseId);
        // An empty quiz is valid. Only an empty result needs a separate membership check.
        if (questions.isEmpty() && !quizQuestionRepository.existsQuizInExam(examId, exerciseId)) {
            throw new AccessForbiddenException("This quiz does not belong to the requested exam");
        }
        return questions.stream().map(QuizQuestionWithSolutionRowDTO::toQuestion).toList();
    }

    private void populateExerciseDetails(Exam exam) {
        populateQuizQuestions(getAllExercisesForExamByType(exam, QuizExercise.class));
        populateProgrammingExerciseParticipationsAndResults(getAllExercisesForExamByType(exam, ProgrammingExercise.class));
    }

    /**
     * Loads all {@link QuizQuestion}s for the provided quiz exercises and attaches them
     * to their respective {@link QuizExercise}.
     *
     * @param quizExercises the quiz exercises to enrich
     */
    private void populateQuizQuestions(Set<QuizExercise> quizExercises) {
        if (quizExercises == null || quizExercises.isEmpty()) {
            return;
        }

        var questionsByExerciseId = findQuizQuestions(quizExercises.stream().map(DomainObject::getId).collect(Collectors.toSet()));
        quizExercises.forEach(qe -> qe.setQuizQuestions(questionsByExerciseId.getOrDefault(qe.getId(), List.of())));
    }

    /**
     * @param quizExerciseIds the ids of the quiz exercises
     * @return their questions in the order of the quiz, by the id of the exercise
     */
    Map<Long, List<QuizQuestion>> findQuizQuestions(Set<Long> quizExerciseIds) {
        return quizExerciseIds.isEmpty() ? Map.of()
                : quizQuestionRepository.findStudentQuestionsByExercise_IdInOrderBySortOrderAscIdAsc(quizExerciseIds).stream()
                        .filter(q -> q.getExercise() != null && q.getExercise().getId() != null).collect(Collectors.groupingBy(q -> q.getExercise().getId()));
    }

    /**
     * For each {@link ProgrammingExercise}:
     * <ul>
     * <li>Loads and attaches template and solution participations (with their latest submission).</li>
     * <li>Loads the latest {@link Result} for each participation's latest submission and attaches it to the submission.</li>
     * </ul>
     *
     * @param programmingExercises the programming exercises to enrich
     */
    private void populateProgrammingExerciseParticipationsAndResults(Set<ProgrammingExercise> programmingExercises) {
        if (programmingExercises == null || programmingExercises.isEmpty()) {
            return;
        }

        Set<Long> programmingExerciseIds = programmingExercises.stream().map(DomainObject::getId).collect(Collectors.toSet());

        Set<TemplateProgrammingExerciseParticipation> templateParticipations = templateProgrammingExerciseParticipationRepository
                .findAllWithLatestSubmissionByExerciseIds(programmingExerciseIds);

        Set<SolutionProgrammingExerciseParticipation> solutionParticipations = solutionProgrammingExerciseParticipationRepository
                .findAllWithLatestSubmissionByExerciseIds(programmingExerciseIds);

        attachParticipationsToExercises(programmingExercises, templateParticipations, solutionParticipations);

        Set<Participation> participations = new HashSet<>(templateParticipations);
        participations.addAll(solutionParticipations);
        var results = loadLatestResultsBySubmissionIdForParticipations(participations);
        for (var participation : participations) {
            for (var submission : participation.getSubmissions()) {
                var result = results.get(submission.getId());
                if (result != null) {
                    submission.setResults(Set.of(result));
                }
            }
        }
    }

    /**
     * Attaches template and solution participations to their corresponding programming exercises.
     */
    private void attachParticipationsToExercises(Set<ProgrammingExercise> programmingExercises, Set<TemplateProgrammingExerciseParticipation> templateParticipations,
            Set<SolutionProgrammingExerciseParticipation> solutionParticipations) {
        Map<Long, TemplateProgrammingExerciseParticipation> templateByExerciseId = templateParticipations.stream()
                .filter(templateProgrammingExerciseParticipation -> templateProgrammingExerciseParticipation.getProgrammingExercise() != null
                        && templateProgrammingExerciseParticipation.getProgrammingExercise().getId() != null)
                .collect(Collectors.toMap(templateProgrammingExerciseParticipation -> templateProgrammingExerciseParticipation.getProgrammingExercise().getId(),
                        Function.identity(), (a, _) -> a));

        Map<Long, SolutionProgrammingExerciseParticipation> solutionByExerciseId = solutionParticipations.stream()
                .filter(solutionProgrammingExerciseParticipation -> solutionProgrammingExerciseParticipation.getProgrammingExercise() != null
                        && solutionProgrammingExerciseParticipation.getProgrammingExercise().getId() != null)
                .collect(Collectors.toMap(solutionProgrammingExerciseParticipation -> solutionProgrammingExerciseParticipation.getProgrammingExercise().getId(),
                        Function.identity(), (a, _) -> a));

        programmingExercises.forEach(exercise -> {
            if (templateByExerciseId.containsKey(exercise.getId())) {
                exercise.setTemplateParticipation(templateByExerciseId.get(exercise.getId()));
            }
            if (solutionByExerciseId.containsKey(exercise.getId())) {
                exercise.setSolutionParticipation(solutionByExerciseId.get(exercise.getId()));
            }
        });
    }

    /**
     * Loads the latest {@link Result}s for the given set of participations and returns a map keyed by
     * the corresponding submission id.
     *
     * @param participations the participations whose latest results should be loaded
     * @return map of submission id -&gt; latest result
     */
    private Map<Long, Result> loadLatestResultsBySubmissionIdForParticipations(Set<? extends Participation> participations) {
        if (participations == null || participations.isEmpty()) {
            return Map.of();
        }

        Set<Long> participationIds = participations.stream().map(DomainObject::getId).collect(Collectors.toSet());

        return finishedResultRepository.findLatestResultsByParticipationIds(participationIds).stream()
                .filter(result -> result.getSubmission() != null && result.getSubmission().getId() != null)
                .collect(Collectors.toMap(result -> result.getSubmission().getId(), Function.identity(), (r1, _) -> r1));
    }

    /**
     * Puts students, result, exerciseGroups, bonus and related plagiarism verdicts together for ExamScoresDTO
     * Also calculates the scores of the related bonus source course or exam if present.
     *
     * @param examId the id of the exam
     * @return return ExamScoresDTO with students, scores, exerciseGroups, bonus and related plagiarism verdicts for the exam
     */
    public ExamScoresDTO calculateExamScores(Long examId) {
        Exam exam = examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(examId);
        var examGrades = studentParticipationRepository.findGradesByExamId(examId);
        Set<Long> answeredQuizzes = studentParticipationRepository.findParticipationIdsWithQuizAnswersInExam(examId);

        Map<Long, Long> exerciseIdToNumberParticipants = examGrades.stream().collect(Collectors.groupingBy(ExamGradeScoreDTO::exerciseId, Collectors.counting()));
        PlagiarismMapping plagiarismMapping = plagiarismCaseApi.map(api -> api.getPlagiarismMappingForExam(exam.getId())).orElse(PlagiarismMapping.empty());
        var exerciseGroups = exam.getExerciseGroups().stream().map(group -> buildExerciseGroupScoreInformation(group, exerciseIdToNumberParticipants))
                .collect(Collectors.toCollection(ArrayList::new));

        // Adding registered student information to DTO
        var studentExams = scoreAttempts(exam);
        Optional<GradingScale> gradingScale = gradingScaleRepository.findByExamIdWithBonusFrom(examId);
        List<Long> studentIds = studentExams.stream().map(studentExam -> studentExam.userId()).toList();
        ExamBonusCalculator examBonusCalculator = createExamBonusCalculator(gradingScale, studentIds);

        var realExamSubmissions = loadRealExamSubmissions(studentExams, answeredQuizzes);
        var practiceIds = studentExams.stream().filter(attempt -> !attempt.mode().isReal()).map(ScoreAttempt::id).toList();
        Map<Long, List<PracticeExamSubmissionDTO>> practiceSubmissions = practiceIds.isEmpty() ? Map.of()
                : studentParticipationRepository.findPracticeExamSubmissionScores(practiceIds).stream().collect(Collectors.groupingBy(PracticeExamSubmissionDTO::attemptId));
        var gradesByUser = examGrades.stream().collect(Collectors.groupingBy(ExamGradeScoreDTO::userId, Collectors.toSet()));
        Map<Long, ExamResultInputs> inputsByAttempt = new HashMap<>();
        Map<Long, Map<Long, ScoredSubmission>> submissionsByAttempt = new HashMap<>();
        for (ScoreAttempt studentExam : studentExams) {
            long userId = studentExam.userId();
            var rows = practiceSubmissions.getOrDefault(studentExam.id(), List.of());
            inputsByAttempt.put(studentExam.id(), selectExamResultInputs(studentExam, gradesByUser.getOrDefault(userId, Set.of()), rows));
            submissionsByAttempt.put(studentExam.id(),
                    studentExam.mode().isReal() ? realExamSubmissions.getOrDefault(userId, Map.of()) : indexPracticeSubmissions(studentExam, rows, answeredQuizzes));
        }

        var manualResults = loadManualResultsForFirstCorrection(exam, submissionsByAttempt.values());
        var gradingContext = new ExamGradingContext(exam, gradingScale, true, plagiarismMapping, examBonusCalculator, manualResults);
        var studentResults = new ArrayList<ExamScoresDTO.StudentResultDTO>();
        for (ScoreAttempt studentExam : studentExams) {
            studentResults.add(calculateStudentResultWithGrade(studentExam, inputsByAttempt.get(studentExam.id()), submissionsByAttempt.get(studentExam.id()), gradingContext));
        }

        // Updating exam information in DTO
        int numberOfStudentResults = studentResults.size();
        var averagePointsAchieved = 0.0;
        if (numberOfStudentResults != 0) {
            var completedPoints = studentResults.stream().map(ExamScoresDTO.StudentResultDTO::overallPointsAchieved).filter(Objects::nonNull).toList();
            averagePointsAchieved = completedPoints.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        }

        // the second correction has started if it is enabled in the exam and at least one exercise was started
        var hasSecondCorrectionAndStarted = exam.getNumberOfCorrectionRoundsInExam() > 1 && isSecondCorrectionEnabled(exam);
        return new ExamScoresDTO(exam.getId(), exam.getTitle(), exam.getExamMaxPoints(), averagePointsAchieved, hasSecondCorrectionAndStarted, exerciseGroups, studentResults);
    }

    /** Only the submission id, display score and submission status are needed once the answer has been inspected. */
    private record ScoredSubmission(@Nullable Long submissionId, double score, boolean nonEmpty) {
    }

    /** The values of an exercise that the grading uses. */
    record ScoredExercise(Long id, ExerciseType type, AssessmentType assessmentType, String title, Double maxPoints, Double bonusPoints,
            IncludedInOverallScore includedInOverallScore, @Nullable Long exerciseGroupId) {

        private static @Nullable ScoredExercise of(@Nullable Exercise exercise) {
            if (exercise == null) {
                return null;
            }
            var group = exercise.getExerciseGroup();
            return new ScoredExercise(exercise.getId(), exercise.getExerciseType(), exercise.getAssessmentType(), exercise.getTitle(), exercise.getMaxPoints(),
                    exercise.getBonusPoints(), exercise.getIncludedInOverallScore(), group == null ? null : group.getId());
        }

        private static ScoredExercise of(ExamExerciseRowDTO exercise) {
            return new ScoredExercise(exercise.id(), exercise.type(), exercise.assessmentType(), exercise.title(), exercise.maxPoints(), exercise.bonusPoints(),
                    exercise.includedInOverallScore(), exercise.exerciseGroup().id());
        }
    }

    /** Both the detail and roster views use the same grading logic and the same display name rule. */
    record ScoreAttempt(Long id, ExamMode mode, Boolean submitted, boolean testRun, Long userId, String name, String email, String login, String registrationNumber,
            List<@Nullable ScoredExercise> exercises) {

        static ScoreAttempt of(StudentExamDetailRowDTO attempt, List<ExamExerciseRowDTO> exercises) {
            var user = attempt.user();
            return new ScoreAttempt(attempt.id(), attempt.attemptMode(), attempt.submitted(), attempt.testRun(), user.id(), user.name(), user.email(), user.login(),
                    user.visibleRegistrationNumber(), exercises.stream().map(ScoredExercise::of).toList());
        }

        private static ScoreAttempt of(StudentExam attempt) {
            var user = attempt.getUser();
            return new ScoreAttempt(attempt.getId(), attempt.getExamMode(), attempt.isSubmitted(), attempt.isTestRun(), user.getId(), user.getName(), user.getEmail(),
                    user.getLogin(), user.getRegistrationNumber(), attempt.getExercises().stream().map(ScoredExercise::of).toList());
        }
    }

    private Collection<ScoreAttempt> scoreAttempts(Exam exam) {
        var exercises = exam.getExerciseGroups().stream().flatMap(group -> group.getExercises().stream()).collect(Collectors.toMap(Exercise::getId, ScoredExercise::of));
        Map<Long, ScoreAttempt> attempts = new LinkedHashMap<>();
        for (var row : studentExamRepository.findScoreAssignments(exam.getId())) {
            var attempt = attempts.computeIfAbsent(row.attemptId(), id -> new ScoreAttempt(id, row.examMode(), row.submitted(), false, row.userId(),
                    User.displayName(row.firstName(), row.lastName(), row.login()), row.email(), row.login(), row.registrationNumber(), new ArrayList<>()));
            if (row.exerciseId() != null) {
                attempt.exercises().add(exercises.get(row.exerciseId()));
            }
        }
        return attempts.values();
    }

    /** Index real exam submissions by student and exercise, without loading a user per participation. */
    private Map<Long, Map<Long, ScoredSubmission>> loadRealExamSubmissions(Collection<ScoreAttempt> studentExams, Set<Long> answeredQuizzes) {
        var realExams = studentExams.stream().filter(attempt -> attempt.mode().isReal()).toList();
        var exercises = realExams.stream().flatMap(attempt -> attempt.exercises().stream()).filter(Objects::nonNull)
                .collect(Collectors.toMap(ScoredExercise::id, Function.identity(), (first, _) -> first));
        if (exercises.isEmpty()) {
            return Map.of();
        }

        var userIds = realExams.stream().map(attempt -> attempt.userId()).toList();
        Map<Long, Map<Long, ScoredSubmission>> submissions = new HashMap<>();
        for (var row : studentParticipationRepository.findLatestExamSubmissionScores(userIds, exercises.keySet())) {
            boolean nonEmpty = hasNonEmptyAnswer(row, exercises.get(row.exerciseId()), answeredQuizzes);
            submissions.computeIfAbsent(row.studentId(), _ -> new HashMap<>()).putIfAbsent(row.exerciseId(),
                    new ScoredSubmission(row.submissionId(), Objects.requireNonNullElse(row.score(), 0.0), nonEmpty));
        }
        return submissions;
    }

    private boolean hasNonEmptyAnswer(ExamSubmissionScoreDTO row, ScoredExercise exercise, Set<Long> answeredQuizzes) {
        return switch (exercise.type()) {
            case PROGRAMMING -> row.type() == SubmissionType.MANUAL;
            case FILE_UPLOAD -> row.hasFile();
            case TEXT -> row.hasText();
            case MODELING -> row.hasExplanation() || !ModelingSubmission.isEmpty(row.model(), null, defaultObjectMapper);
            case QUIZ -> answeredQuizzes.contains(row.participationId());
        };
    }

    private Map<Long, ScoredSubmission> indexPracticeSubmissions(ScoreAttempt attempt, List<PracticeExamSubmissionDTO> rows, Set<Long> answeredQuizzes) {
        Map<Long, ScoredSubmission> submissions = new HashMap<>();
        var exercises = attempt.exercises().stream().filter(Objects::nonNull).collect(Collectors.toMap(ScoredExercise::id, Function.identity(), (first, _) -> first));
        for (var row : rows) {
            var exercise = exercises.get(row.exerciseId());
            if (exercise != null && row.submissionId() != null) {
                var metadata = new ExamSubmissionScoreDTO(attempt.userId(), row.exerciseId(), row.participationId(), row.submissionId(), row.score(), row.type(), row.hasText(),
                        row.hasFile(), row.model(), row.hasExplanation());
                submissions.putIfAbsent(row.exerciseId(),
                        new ScoredSubmission(row.submissionId(), Objects.requireNonNullElse(row.score(), 0.0), hasNonEmptyAnswer(metadata, exercise, answeredQuizzes)));
            }
        }
        return submissions;
    }

    /** Single-attempt summaries include test runs with multiple submissions. */
    private Map<Long, ScoredSubmission> indexSubmissions(List<StudentParticipation> participations) {
        Map<Long, ScoredSubmission> submissions = new HashMap<>();
        for (var participation : participations) {
            var exercise = participation.getExercise();
            var latest = participation.findLatestSubmission().orElse(null);
            var result = latest == null ? null : latest.getLatestCompletedResult();
            double score = result != null && result.getScore() != null ? result.getScore() : 0.0;
            boolean nonEmpty = !participation.getSubmissions().isEmpty() && hasNonEmptySubmission(participation.getSubmissions(), exercise);
            Long submissionId = participation.getSubmissions().stream().map(Submission::getId).filter(Objects::nonNull).max(Long::compareTo).orElse(null);
            submissions.putIfAbsent(exercise.getId(), new ScoredSubmission(submissionId, score, nonEmpty));
        }
        return submissions;
    }

    private ExamScoresDTO.ExerciseGroupDTO buildExerciseGroupScoreInformation(ExerciseGroup group, Map<Long, Long> exerciseIdToNumberParticipants) {
        double maxPoints = group.getExercises().stream().mapToDouble(Exercise::getMaxPoints).max().orElse(0);
        long participants = 0;
        var exercises = new ArrayList<ExamScoresDTO.ExerciseGroupDTO.ExerciseInfoDTO>();
        for (Exercise exercise : group.getExercises()) {
            long exerciseParticipants = exerciseIdToNumberParticipants.getOrDefault(exercise.getId(), 0L);
            participants += exerciseParticipants;
            exercises.add(new ExamScoresDTO.ExerciseGroupDTO.ExerciseInfoDTO(exercise.getId(), exercise.getTitle(), exercise.getMaxPoints(), exerciseParticipants,
                    exercise.getClass().getSimpleName()));
        }
        return new ExamScoresDTO.ExerciseGroupDTO(group.getId(), group.getTitle(), maxPoints, participants, exercises);
    }

    /**
     * Calculates max points, max bonus points and achieved points per exercise if the given studentExam is assessed.
     * Includes the corresponding grade and grade type as well if a GradingScale is set for the relevant exam.
     *
     * @param studentExam       a StudentExam instance that will have its points and grades calculated if it is assessed
     * @param studentExamGrades grade scores for the given studentExam with eagerly loaded latest submission and result
     * @return Student Exam results with exam grade calculated if applicable
     */
    @NonNull
    public StudentExamWithGradeDTO calculateStudentResultWithGradeAndPoints(StudentExam studentExam, Set<ExamGradeScoreDTO> studentExamGrades) {
        return calculateStudentResultWithGradeAndPoints(studentExam, studentExamGrades, true);
    }

    record SubmissionSnapshot(List<PracticeExamSubmissionDTO> practiceRows, Map<Long, ScoredSubmission> scores) {
    }

    SubmissionSnapshot submissionSnapshot(long studentExamId, ExamMode examMode, List<StudentParticipation> participations) {
        var rows = examMode.isReal() ? List.<PracticeExamSubmissionDTO>of()
                : participations.stream().map(participation -> practiceSubmission(studentExamId, participation)).toList();
        return new SubmissionSnapshot(rows, indexSubmissions(participations));
    }

    private StudentExamWithGradeDTO calculateStudentResultWithGradeAndPoints(StudentExam studentExam, Set<ExamGradeScoreDTO> studentExamGrades, boolean includeStudentExam) {
        var participations = studentParticipationRepository.findByStudentExamWithEagerLatestSubmissionResult(studentExam);
        var studentExamDetails = includeStudentExam ? StudentExamForDetailDTO.of(studentExam) : null;
        var submissions = submissionSnapshot(studentExam.getId(), studentExam.getExamMode(), participations);
        return calculateStudentResultWithGradeAndPoints(studentExam.getExam().getId(), ScoreAttempt.of(studentExam), studentExamGrades, submissions, studentExamDetails);
    }

    StudentExamWithGradeDTO calculateStudentResultWithGradeAndPoints(long examId, ScoreAttempt attempt, Set<ExamGradeScoreDTO> studentExamGrades, SubmissionSnapshot snapshot,
            @Nullable StudentExamForDetailDTO studentExamDetails) {
        // load again from the database because the exam object of the student exam might not have all the properties we need
        var exam = examRepository.findByIdElseThrow(examId);
        var gradingScale = gradingScaleRepository.findByExamIdWithBonusFrom(exam.getId());
        Long studentId = attempt.userId();
        var plagiarismMapping = plagiarismCaseApi.map(api -> api.getPlagiarismMappingForExamStudents(exam.getId(), Set.of(studentId))).orElse(PlagiarismMapping.empty());
        ExamBonusCalculator examBonusCalculator = createExamBonusCalculator(gradingScale, List.of(studentId));
        var inputs = selectExamResultInputs(attempt, studentExamGrades, snapshot.practiceRows());
        var gradingContext = new ExamGradingContext(exam, gradingScale, false, plagiarismMapping, examBonusCalculator, Map.of());
        var studentResult = calculateStudentResultWithGrade(attempt, inputs, snapshot.scores(), gradingContext);
        var maxPoints = calculateMaxPointsSum(inputs.exercises(), exam.getCourse());
        var maxBonusPoints = calculateMaxBonusPointsSum(inputs.exercises(), exam.getCourse());
        var gradingType = gradingScale.map(GradingScale::getGradeType).orElse(null);
        var achievedPointsPerExercise = calculatePointsStudentAchievedInExercises(inputs.grades(), exam.getCourse(), plagiarismMapping);
        return new StudentExamWithGradeDTO(maxPoints, maxBonusPoints, gradingType, studentExamDetails, studentResult, achievedPointsPerExercise, inputs.pendingExerciseIds());
    }

    /** Use the same grading rules for detailed attempts and projected roster rows. */
    static PracticeExamSubmissionDTO practiceSubmission(long studentExamId, StudentParticipation participation) {
        var submission = participation.findLatestSubmission().orElse(null);
        var result = submission == null ? null : submission.getLatestCompletedResult();
        return new PracticeExamSubmissionDTO(studentExamId, participation.getId(), participation.getExercise().getId(), submission == null ? null : submission.getId(),
                submission == null ? null : submission.getType(), submission instanceof TextSubmission text && text.getText() != null && !text.getText().isBlank(),
                submission instanceof FileUploadSubmission file && file.getFilePath() != null && !file.getFilePath().isEmpty(),
                submission instanceof ModelingSubmission model ? model.getModel() : null,
                submission instanceof ModelingSubmission model && model.getExplanationText() != null && !model.getExplanationText().isBlank(),
                submission != null && submission.getSubmissionDate() != null, submission != null && Boolean.TRUE.equals(submission.isSubmitted()),
                submission instanceof ProgrammingSubmission programming && programming.isBuildFailed(), result != null, result != null && Boolean.TRUE.equals(result.isRated()),
                result == null ? null : result.getScore());
    }

    /** Selects exactly the automatically assessed exercises and participations of a practice-exam attempt for every score audience. */
    private ExamResultInputs selectExamResultInputs(ScoreAttempt studentExam, Set<ExamGradeScoreDTO> grades, List<PracticeExamSubmissionDTO> participations) {
        var exercises = studentExam.exercises().stream().filter(Objects::nonNull).toList();
        if (studentExam.mode().isReal()) {
            return new ExamResultInputs(exercises, grades, List.of());
        }
        exercises = exercises.stream()
                .filter(exercise -> exercise.type() == ExerciseType.QUIZ || exercise.type() == ExerciseType.PROGRAMMING && exercise.assessmentType() == AssessmentType.AUTOMATIC)
                .toList();
        var participationIds = participations.stream().map(PracticeExamSubmissionDTO::participationId).collect(Collectors.toSet());
        var exerciseIds = exercises.stream().map(ScoredExercise::id).collect(Collectors.toSet());
        var programmingExercises = exercises.stream().filter(exercise -> exercise.type() == ExerciseType.PROGRAMMING).toList();
        var programmingExerciseIds = programmingExercises.stream().map(ScoredExercise::id).collect(Collectors.toSet());
        var attemptGrades = grades.stream().filter(
                grade -> participationIds.contains(grade.participationId()) && exerciseIds.contains(grade.exerciseId()) && !programmingExerciseIds.contains(grade.exerciseId()))
                .collect(Collectors.toSet());
        var pendingExerciseIds = new ArrayList<Long>();
        var rowsByExercise = participations.stream().collect(Collectors.toMap(PracticeExamSubmissionDTO::exerciseId, Function.identity(), (first, _) -> first));
        for (var exercise : programmingExercises) {
            var submission = rowsByExercise.get(exercise.id());
            if (submission == null || !submission.dated()) {
                continue;
            }
            // Read score and readiness from one snapshot even if a build completes just after the grade projection.
            if (submission.completed() && submission.rated() && submission.score() != null) {
                attemptGrades.add(new ExamGradeScoreDTO(submission.participationId(), studentExam.userId(), exercise.id(), submission.score(), exercise.maxPoints(),
                        exercise.includedInOverallScore()));
            }
            if (submission.submitted() && !submission.buildFailed() && !submission.completed()) {
                pendingExerciseIds.add(exercise.id());
            }
        }
        return new ExamResultInputs(exercises, attemptGrades, pendingExerciseIds);
    }

    private record ExamResultInputs(List<ScoredExercise> exercises, Set<ExamGradeScoreDTO> grades, List<Long> pendingExerciseIds) {
    }

    @Nullable
    private ExamBonusCalculator createExamBonusCalculator(Optional<GradingScale> gradingScale, Collection<Long> studentIds) {
        if (gradingScale.isEmpty() || gradingScale.get().getBonusFrom().isEmpty()) {
            return null;
        }

        GradingScale bonusToGradingScale = gradingScale.get();
        var bonus = bonusToGradingScale.getBonusFrom().stream().findAny().orElseThrow();
        GradingScale sourceGradingScale = bonus.getSourceGradingScale();
        var courseExercises = sourceGradingScale.getCourse() == null ? Set.<ExerciseCourseScoreDTO>of()
                : exerciseRepository.findCourseExerciseScoreInformationByCourseId(sourceGradingScale.getCourse().getId());
        Map<Long, BonusSourceScore> scoresMap = calculateBonusSourceStudentPoints(sourceGradingScale, studentIds, courseExercises);
        String bonusFromTitle = bonus.getSourceGradingScale().getTitle();
        BonusStrategy bonusStrategy = bonus.getBonusToGradingScale().getBonusStrategy();

        double sourceReachablePoints = sourceGradingScale.getExam() == null && sourceGradingScale.getCourse() != null
                ? courseScoreCalculationService.calculateReachablePoints(sourceGradingScale, courseExercises)
                : sourceGradingScale.getMaxPoints();

        return (studentId, bonusToAchievedPoints) -> calculateStudentBonus(bonus, scoresMap != null ? scoresMap.get(studentId) : null, sourceReachablePoints, bonusToAchievedPoints,
                bonusFromTitle, bonusStrategy);
    }

    private BonusResultDTO calculateStudentBonus(Bonus bonus, @Nullable BonusSourceScore sourceScore, double sourceReachablePoints, Double bonusToAchievedPoints,
            String bonusFromTitle, BonusStrategy bonusStrategy) {
        BonusSourceResultDTO result = sourceScore != null ? sourceScore.result() : null;
        Double sourceAchievedPoints = 0.0;
        PlagiarismVerdict verdict = null;
        Integer presentationScoreThreshold = null;
        Double achievedPresentationScore = null;
        if (result != null) {
            sourceAchievedPoints = result.achievedPoints();
            verdict = result.mostSeverePlagiarismVerdict();
            achievedPresentationScore = result.achievedPresentationScore();
            presentationScoreThreshold = result.presentationScoreThreshold();
        }
        if (sourceAchievedPoints == null) {
            return new BonusResultDTO(bonusStrategy, bonusFromTitle, null, null, null, null, verdict, achievedPresentationScore, presentationScoreThreshold);
        }
        double studentSourceReachablePoints = sourceScore != null && sourceScore.maxPoints() != null && sourceScore.maxPoints() > 0 ? sourceScore.maxPoints()
                : sourceReachablePoints;
        BonusExampleDTO bonusExample = bonusService.calculateGradeWithBonus(bonus, bonusToAchievedPoints, sourceAchievedPoints, studentSourceReachablePoints);
        String bonusGrade = null;
        if (result == null || !result.hasParticipated()) {
            bonusGrade = bonus.getSourceGradingScale().getNoParticipationGradeOrDefault();
        }
        else if (verdict == PlagiarismVerdict.PLAGIARISM) {
            bonusGrade = bonus.getSourceGradingScale().getPlagiarismGradeOrDefault();
        }
        else if (bonusExample.bonusGrade() != null) {
            bonusGrade = bonusExample.bonusGrade().toString();
        }
        return new BonusResultDTO(bonusStrategy, bonusFromTitle, bonusExample.studentPointsOfBonusSource(), bonusGrade, bonusExample.finalPoints(), bonusExample.finalGrade(),
                verdict, achievedPresentationScore, presentationScoreThreshold);
    }

    @Nullable
    private Map<Long, BonusSourceScore> calculateBonusSourceStudentPoints(GradingScale sourceGradingScale, Collection<Long> studentIds,
            Set<ExerciseCourseScoreDTO> courseExercises) {
        try {
            if (sourceGradingScale.getCourse() != null) {
                var scores = courseScoreCalculationService.calculateCourseScoresForExamBonusSource(sourceGradingScale.getCourse(), sourceGradingScale, studentIds, courseExercises);
                return scores == null ? null : scores.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, entry -> new BonusSourceScore(entry.getValue(), null)));
            }
            else {
                return calculateExamScoresAsBonusSource(sourceGradingScale.getExam(), studentIds);
            }
        }
        catch (AccessForbiddenException e) {
            // TODO: this is not a good implementation, we should check before if the user has access
            // The current user does not have access to the bonus exam or course, so they should see the grade without bonus.
            return null;
        }
    }

    private Map<Long, BonusSourceScore> calculateExamScoresAsBonusSource(Exam sourceExam, Collection<Long> studentIds) {
        Long examId = sourceExam.getId();
        if (studentIds.isEmpty()) {
            return Map.of();
        }
        Collection<StudentExam> attempts;
        if (studentIds.size() == 1) {
            Long studentId = studentIds.iterator().next();
            User targetUser = userRepository.findByIdWithAuthoritiesElseThrow(studentId);
            StudentExam studentExam;
            if (!sourceExam.getExamMode().isReal()) {
                var latest = latestSubmittedPracticeAttempts(studentExamRepository.findSubmittedAttemptsForBonus(studentId, examId)).get(studentId);
                if (latest == null) {
                    return Map.of();
                }
                studentExam = studentExamRepository.findWithExercisesById(latest.getId()).orElseThrow();
            }
            else {
                studentExam = studentExamRepository.findWithExercisesByUserIdAndExamId(targetUser.getId(), examId, IS_TEST_RUN)
                        .orElseThrow(() -> new EntityNotFoundException("No student exam found for examId " + examId + " and userId " + studentId));
            }

            checkGradePublication(studentExam, authorizationCheckService.isAtLeastInstructorInCourse(sourceExam.getCourse(), targetUser));
            attempts = List.of(studentExam);
        }
        else {
            var selected = studentExamRepository.findAttemptsForScores(examId, false, Set.copyOf(studentIds));
            attempts = sourceExam.getExamMode().isReal() ? selected : latestSubmittedPracticeAttempts(selected).values();
        }
        if (attempts.isEmpty()) {
            return Map.of();
        }

        // A bonus uses raw points before any bonus earned by the source itself. Skip correction rounds, grade steps,
        // per-exercise display scores and answer content. Practice programming builds still need their readiness snapshot.
        var ids = attempts.stream().map(attempt -> attempt.getUser().getId()).collect(Collectors.toSet());
        var grades = studentParticipationRepository.findGradesByExamIdAndStudentIds(examId, ids).stream()
                .collect(Collectors.groupingBy(ExamGradeScoreDTO::userId, Collectors.toSet()));
        var cases = plagiarismCaseApi.map(api -> api.getPlagiarismMappingForExamStudents(examId, ids)).orElse(PlagiarismMapping.empty());
        var context = new ExamGradingContext(sourceExam, Optional.empty(), false, cases, null, Map.of());
        Map<Long, List<PracticeExamSubmissionDTO>> practice = sourceExam.getExamMode().isReal() ? Map.of()
                : studentParticipationRepository
                        .findPracticeExamSubmissionScores(attempts.stream().map(StudentExam::getId).toList(), false, StudentParticipationRepository.NON_BLANK).stream()
                        .collect(Collectors.groupingBy(PracticeExamSubmissionDTO::attemptId));
        Map<Long, BonusSourceScore> scores = new HashMap<>();
        for (var attempt : attempts) {
            long id = attempt.getUser().getId();
            var inputs = selectExamResultInputs(ScoreAttempt.of(attempt), grades.getOrDefault(id, Set.of()), practice.getOrDefault(attempt.getId(), List.of()));
            boolean submitted = Boolean.TRUE.equals(attempt.isSubmitted());
            var studentCases = cases.getPlagiarismCasesForStudent(id);
            var verdict = submitted ? PlagiarismVerdict.findMostSevereVerdict(studentCases.values().stream().map(PlagiarismCaseScoreDTO::verdict).toList()) : null;
            Double points = 0.0;
            if (submitted && verdict != PlagiarismVerdict.PLAGIARISM) {
                points = inputs.pendingExerciseIds().isEmpty() ? calculateExamPointTotals(inputs, Map.of(), studentCases, null, context, false).achievedPoints() : null;
            }
            Double maximum = attempt.getExamMode().isReal() ? null : calculateMaxPointsSum(inputs.exercises(), sourceExam.getCourse());
            scores.put(id, new BonusSourceScore(new BonusSourceResultDTO(points, verdict, null, null, submitted), maximum));
        }
        return scores;
    }

    /** The optional attempt maximum keeps raw source points in their own units while applying the configured percentage-based grading key. */
    private record BonusSourceScore(BonusSourceResultDTO result, Double maxPoints) {
    }

    /** Selects the newest created submitted attempt, using its id to break creation-time ties; unfinished attempts and test runs never replace an earned bonus. */
    private Map<Long, StudentExam> latestSubmittedPracticeAttempts(Collection<StudentExam> attempts) {
        Comparator<StudentExam> recency = Comparator.comparing(StudentExam::getCreatedDate, Comparator.nullsFirst(Comparator.naturalOrder())).thenComparing(StudentExam::getId);
        return attempts.stream().filter(attempt -> Boolean.TRUE.equals(attempt.isSubmitted()) && !attempt.isTestRun())
                .collect(Collectors.toMap(attempt -> attempt.getUser().getId(), Function.identity(), (first, second) -> recency.compare(first, second) >= 0 ? first : second));
    }

    /**
     * Returns the authenticated owner's grades with the fixed student projection and publication policy.
     *
     * @param studentExam        the persisted attempt whose ownership and path have been checked
     * @param includeStudentExam whether to load and project the full attempt
     * @return the owner's result, points and grade
     */
    public StudentExamWithGradeDTO getStudentExamGradesForOwnerSummary(StudentExam studentExam, boolean includeStudentExam) {
        if (includeStudentExam) {
            return getStudentExamGradesForSummary(studentExam, false, ExamReadAudience.STUDENT);
        }
        checkGradePublication(studentExam, false);
        return loadGrades(studentExam, false);
    }

    /**
     * Returns the grades of a student exam for a fixed audience, independently of the course roles of the student.
     *
     * @param studentExam                      the persisted attempt whose access the caller has checked
     * @param accessingUserIsAtLeastInstructor whether the result is returned regardless of submission and publication dates
     * @param audience                         the fixed projection selected by the read operation
     * @return the student exam result with points and grade
     */
    public StudentExamWithGradeDTO getStudentExamGradesForSummary(StudentExam studentExam, boolean accessingUserIsAtLeastInstructor, ExamReadAudience audience) {
        checkGradePublication(studentExam, accessingUserIsAtLeastInstructor);
        return loadDetailedGrades(studentExam, audience, studentExam.shouldRevealQuizSolutions());
    }

    /**
     * Returns the grades of a student exam for a document that only instructors may read. The quiz questions of the student exam keep their solutions, also before the results
     * are published, so the student exam must not be sent to a student.
     *
     * @param studentExam the persisted attempt whose access the caller has checked
     * @return the student exam result with points and grade
     */
    public StudentExamWithGradeDTO getStudentExamGradesForInstructorDocument(StudentExam studentExam) {
        return loadDetailedGrades(studentExam, ExamReadAudience.INSTRUCTOR, true);
    }

    void checkGradePublication(StudentExam studentExam, boolean accessingUserIsAtLeastInstructor) {
        boolean accessToSummaryAlwaysAllowed = studentExam.isTestRun() || accessingUserIsAtLeastInstructor;
        // check that the studentExam has been submitted, otherwise /student-exams/conduction should be used
        if (!Boolean.TRUE.equals(studentExam.isSubmitted()) && !accessToSummaryAlwaysAllowed) {
            throw new AccessForbiddenException(NOT_ALLOWED_TO_ACCESS_THE_GRADE_SUMMARY + "which was NOT submitted!");
        }
        if (!studentExam.areResultsPublishedYet() && !accessToSummaryAlwaysAllowed) {
            throw new AccessForbiddenException(NOT_ALLOWED_TO_ACCESS_THE_GRADE_SUMMARY + "before the release date of results");
        }

    }

    private StudentExamWithGradeDTO loadDetailedGrades(StudentExam studentExam, ExamReadAudience audience, boolean revealQuizSolutions) {
        loadQuizExercisesForStudentExam(studentExam, revealQuizSolutions);
        // This also loads submitted answers before filtering quiz solutions for the audience.
        fetchParticipationsSubmissionsAndResultsForExam(studentExam, audience);
        return loadGrades(studentExam, true);
    }

    private StudentExamWithGradeDTO loadGrades(StudentExam studentExam, boolean includeStudentExam) {
        Set<ExamGradeScoreDTO> examGrades;
        if (studentExam.isTestRun()) {
            examGrades = studentParticipationRepository.findGradesByExamIdAndStudentIdForTestRun(studentExam.getExam().getId(), studentExam.getUser().getId());
        }
        else {
            examGrades = studentParticipationRepository.findGradesByExamIdAndStudentId(studentExam.getExam().getId(), studentExam.getUser().getId());
        }

        return calculateStudentResultWithGradeAndPoints(studentExam, examGrades, includeStudentExam);
    }

    /**
     * retrieves/calculates all the necessary grade information for the given student exam used in the data export
     *
     * @param studentExam the student exam for which the grade should be calculated
     * @return the student exam result with points and grade
     */
    public StudentExamWithGradeDTO getStudentExamGradeForDataExport(StudentExam studentExam) {
        loadQuizExercisesForStudentExam(studentExam);

        // fetch participations, submissions and results and connect them to the studentExam
        fetchParticipationsSubmissionsAndResultsForExam(studentExam,
                authorizationCheckService.isAtLeastInstructorInCourse(studentExam.getExam().getCourse(), studentExam.getUser()) ? ExamReadAudience.INSTRUCTOR
                        : ExamReadAudience.STUDENT);

        List<StudentParticipation> participations = studentExam.getExercises().stream().filter(Objects::nonNull).flatMap(exercise -> exercise.getStudentParticipations().stream())
                .toList();
        // fetch all submitted answers for quizzes
        submittedAnswerRepository.loadQuizSubmissionsSubmittedAnswers(participations);

        Set<ExamGradeScoreDTO> examGrades = studentExam.isTestRun()
                ? studentParticipationRepository.findGradesByExamIdAndStudentIdForTestRun(studentExam.getExam().getId(), studentExam.getUser().getId())
                : studentParticipationRepository.findGradesByExamIdAndStudentId(studentExam.getExam().getId(), studentExam.getUser().getId());
        return calculateStudentResultWithGradeAndPoints(studentExam, examGrades);
    }

    /**
     * Loads the quiz questions as is not possible to load them in a generic way with the entity graph used.
     * See {@link StudentParticipationRepository#findByStudentExamWithEagerLatestSubmissionResult}
     *
     * @param studentExam the studentExam for which to load exercises
     */
    public void loadQuizExercisesForStudentExam(StudentExam studentExam) {
        // filter quiz solutions unless they may be revealed: see StudentExam#shouldRevealQuizSolutions
        loadQuizExercisesForStudentExam(studentExam, studentExam.shouldRevealQuizSolutions());
    }

    private void loadQuizExercisesForStudentExam(StudentExam studentExam, boolean revealQuizSolutions) {
        // The authorized attempt already carries the exercise and its group. Only the ordered questions are missing.
        var quizzes = studentExam.getExercises().stream().filter(QuizExercise.class::isInstance).map(QuizExercise.class::cast).collect(Collectors.toSet());
        populateQuizQuestions(quizzes);
        if (!revealQuizSolutions) {
            quizzes.forEach(QuizExercise::filterForStudentsDuringQuiz);
        }
    }

    /**
     * For all exercises from the student exam, fetch participation, submissions & result for the current user.
     *
     * @param studentExam the student exam in question
     * @param audience    the fixed projection selected by the read operation
     */
    public void fetchParticipationsSubmissionsAndResultsForExam(StudentExam studentExam, ExamReadAudience audience) {

        List<StudentParticipation> participations;
        if (studentExam.isTestRun()) {
            // Test runs can have several submissions per exercise.
            participations = studentParticipationRepository.findByStudentExamWithEagerLatestSubmissionResult(studentExam);
        }
        else {
            var assignments = studentExam.getExercises().stream().filter(Objects::nonNull).collect(Collectors.toMap(Exercise::getId, Function.identity()));
            var rows = studentExam.getExamMode().isReal() ? studentParticipationRepository.findForRealExamConduction(studentExam.getUser().getId(), assignments.keySet())
                    : studentParticipationRepository.findForPracticeExamConduction(studentExam.getId());
            var submissionIds = rows.stream().map(ExamParticipationRowDTO::submissionId).filter(Objects::nonNull).collect(Collectors.toSet());
            Map<Long, Submission> submissions = submissionIds.isEmpty() ? Map.of()
                    : submissionRepository.findExamSubmissionsByIdIn(submissionIds).stream().collect(Collectors.toMap(Submission::getId, Function.identity()));
            participations = rows.stream().filter(row -> assignments.containsKey(row.exerciseId())).map(row -> participationForDisplay(row, studentExam.getUser(),
                    assignments.get(row.exerciseId()), row.submissionId() == null ? null : submissions.get(row.submissionId()))).toList();
        }

        // 2nd: fetch all submitted answers for quizzes
        submittedAnswerRepository.loadQuizSubmissionsSubmittedAnswers(participations);

        // 3rd: connect & filter the exercises and student participations including the latest submission and results where necessary, connect all relevant associations
        for (Exercise exercise : studentExam.getExercises()) {
            // exercises can be null if multiple student exams exist for the same student/exam combination
            if (exercise != null) {
                filterParticipationForExercise(studentExam, exercise, participations, audience);
            }
        }
    }

    /** Assemble a detached view for the shared summary and conduction filters. These objects are never saved. */
    private StudentParticipation participationForDisplay(ExamParticipationRowDTO row, User student, Exercise exercise, @Nullable Submission submission) {
        StudentParticipation participation;
        if (row.programming()) {
            var programming = new ProgrammingExerciseStudentParticipation();
            programming.setRepositoryUri(row.repositoryUri());
            programming.setBranch(row.branch());
            programming.setBuildPlanId(row.buildPlanId());
            participation = programming;
        }
        else {
            participation = new StudentParticipation();
        }
        participation.setId(row.id());
        participation.setInitializationState(row.initializationState());
        participation.setInitializationDate(row.initializationDate());
        participation.setIndividualDueDate(row.individualDueDate());
        participation.setAttempt(row.attempt());
        participation.setExercise(exercise);
        participation.setParticipant(student);
        if (submission != null) {
            participation.setSubmissions(Set.of(submission));
        }
        return participation;
    }

    /**
     * Finds the participation in participations that belongs to the given exercise and filters all unnecessary and sensitive information.
     * This ensures all relevant associations are available.
     * Handles setting the participation results using {@link #setResultIfNecessary(StudentParticipation, boolean)}.
     * Filters sensitive information using {@link Exercise#filterSensitiveInformation()} and {@link QuizSubmission#filterForExam(boolean, boolean)} for quiz exercises.
     *
     * @param studentExam    the given student exam
     * @param exercise       the exercise for which the user participation should be filtered
     * @param participations the set of participations with eagerly loaded latest submission and result, wherein to search for the relevant participation
     * @param audience       the fixed projection selected by the read operation
     */
    public void filterParticipationForExercise(StudentExam studentExam, Exercise exercise, List<StudentParticipation> participations, ExamReadAudience audience) {
        // remove the unnecessary inner course attribute
        exercise.setCourse(null);

        if (!(exercise instanceof QuizExercise)) {
            // Note: quiz exercises are filtered below
            exercise.filterSensitiveInformation();
        }

        if (audience == ExamReadAudience.STUDENT) {
            // If the exerciseGroup (and the exam) will be filtered out, move example solution publication date to the exercise to preserve this information.
            // Practice exam attempts that were loaded together share the group, so its exam may already be removed.
            exercise.setExampleSolutionPublicationDate(studentExam.getExam().getExampleSolutionPublicationDate());
            exercise.getExerciseGroup().setExercises(null);
            exercise.getExerciseGroup().setExam(null);
        }

        if (exercise instanceof ProgrammingExercise programmingExercise) {
            programmingExercise.setTestRepositoryUri(null);
        }

        // get user's participation for the exercise
        StudentParticipation participation = participations != null ? exercise.findParticipation(participations) : null;

        // add relevant submission (relevancy depends on InitializationState) with its result to participation
        if (participation != null) {
            // Only set the result during the exam for programming exercises (for direct automatic feedback) or after publishing the results
            boolean resultVisible = audience == ExamReadAudience.INSTRUCTOR || studentExam.isTestRun() || shouldStudentSeeResult(studentExam, participation);
            filterParticipation(participation, resultVisible, studentExam.shouldRevealQuizSolutions(), audience);
            // add participation into an array
            exercise.setStudentParticipations(Set.of(participation));
        }
        else {
            // To prevent LazyInitializationException.
            exercise.setStudentParticipations(Set.of());
        }
    }

    /**
     * Removes what the reader must not see from the latest submission of a participation.
     *
     * @param participation       the participation, of which only the latest submission is loaded
     * @param resultVisible       whether the reader may see the result
     * @param revealQuizSolutions whether the reader may see which answers of a quiz are correct
     * @param audience            the fixed projection selected by the read operation
     */
    static void filterParticipation(StudentParticipation participation, boolean resultVisible, boolean revealQuizSolutions, ExamReadAudience audience) {
        participation.getSubmissions().stream().findFirst().ifPresent(latestSubmission -> {
            latestSubmission.setParticipation(null);
            setResultIfNecessary(participation, resultVisible);
            if (latestSubmission instanceof QuizSubmission quizSubmission) {
                // filter quiz solutions when the publishing result date is not set (or when set before the publish result date)
                quizSubmission.filterForExam(revealQuizSolutions, audience == ExamReadAudience.INSTRUCTOR);
            }
        });
    }

    /** Exam-wide grading inputs shared by each student's score calculation. */
    private record ExamGradingContext(Exam exam, Optional<GradingScale> gradingScale, boolean calculateFirstCorrectionPoints, PlagiarismMapping plagiarismMapping,
            @Nullable ExamBonusCalculator examBonusCalculator, Map<Long, List<CorrectionRoundResultDTO>> manualResultsBySubmissionId) {
    }

    private record ExamPointTotals(double achievedPoints, double firstCorrectionPoints, Map<Long, ExamScoresDTO.ExerciseResultDTO> exerciseResults) {
    }

    private record ExamGradeOutcome(double score, String grade, String firstCorrectionGrade, boolean passed, @Nullable BonusResultDTO bonus) {
    }

    /** Aggregates exercise points and calculates the grade for the submitted exam attempt. */
    private ExamScoresDTO.StudentResultDTO calculateStudentResultWithGrade(ScoreAttempt studentExam, ExamResultInputs inputs, Map<Long, ScoredSubmission> submissions,
            ExamGradingContext context) {
        Double attemptMaxPoints = !studentExam.mode().isReal() ? calculateMaxPointsSum(inputs.exercises(), context.exam().getCourse()) : null;
        Map<Long, ExamScoresDTO.ExerciseResultDTO> exerciseResults = !studentExam.mode().isReal() ? buildPracticeAttemptExerciseMetadata(studentExam, submissions)
                : new HashMap<>();
        if (!Boolean.TRUE.equals(studentExam.submitted())) {
            String grade = context.gradingScale().map(GradingScale::getNoParticipationGradeOrDefault).orElse(GradingScale.DEFAULT_NO_PARTICIPATION_GRADE);
            return unscoredStudentResult(studentExam, exerciseResults, attemptMaxPoints, grade, null);
        }
        if (context.plagiarismMapping().studentHasVerdict(studentExam.userId(), PlagiarismVerdict.PLAGIARISM)) {
            String grade = context.gradingScale().map(GradingScale::getPlagiarismGradeOrDefault).orElse(GradingScale.DEFAULT_PLAGIARISM_GRADE);
            return unscoredStudentResult(studentExam, exerciseResults, attemptMaxPoints, grade, PlagiarismVerdict.PLAGIARISM);
        }
        var plagiarismCases = context.plagiarismMapping().getPlagiarismCasesForStudent(studentExam.userId());
        var points = calculateExamPointTotals(inputs, submissions, plagiarismCases, exerciseResults, context, studentExam.testRun());
        var grade = calculateExamGrade(studentExam, inputs, points, context);
        PlagiarismVerdict verdict = null;
        if (!plagiarismCases.isEmpty()) {
            verdict = PlagiarismVerdict.findMostSevereVerdict(plagiarismCases.values().stream().map(PlagiarismCaseScoreDTO::verdict).toList());
        }
        boolean resultsReady = inputs.pendingExerciseIds().isEmpty();
        return new ExamScoresDTO.StudentResultDTO(studentExam.userId(), studentExam.name(), studentExam.email(), studentExam.login(), studentExam.registrationNumber(),
                studentExam.submitted(), resultsReady ? points.achievedPoints() : null, resultsReady ? grade.score() : null, grade.grade(), grade.firstCorrectionGrade(),
                grade.passed(), points.firstCorrectionPoints(), grade.bonus(), points.exerciseResults(), verdict, attemptMaxPoints);
    }

    private ExamScoresDTO.StudentResultDTO unscoredStudentResult(ScoreAttempt studentExam, Map<Long, ExamScoresDTO.ExerciseResultDTO> exerciseResults,
            @Nullable Double attemptMaxPoints, String grade, @Nullable PlagiarismVerdict verdict) {
        return new ExamScoresDTO.StudentResultDTO(studentExam.userId(), studentExam.name(), studentExam.email(), studentExam.login(), studentExam.registrationNumber(),
                studentExam.submitted(), 0.0, 0.0, grade, grade, false, 0.0, null, !studentExam.mode().isReal() ? exerciseResults : null, verdict, attemptMaxPoints);
    }

    private ExamPointTotals calculateExamPointTotals(ExamResultInputs inputs, Map<Long, ScoredSubmission> submissions, Map<Long, PlagiarismCaseScoreDTO> plagiarismCases,
            @Nullable Map<Long, ExamScoresDTO.ExerciseResultDTO> exerciseResults, ExamGradingContext context, boolean testRun) {
        double achievedPoints = 0.0;
        double firstCorrectionPoints = 0.0;
        var exercises = inputs.exercises().stream().collect(Collectors.toMap(ScoredExercise::id, Function.identity(), (first, _) -> first));
        for (ExamGradeScoreDTO grade : inputs.grades()) {
            var exerciseId = grade.exerciseId();
            ScoredExercise exercise = exercises.get(exerciseId);
            if (exercise == null) {
                continue;
            }
            var submission = submissions.get(exerciseId);
            PlagiarismCaseScoreDTO plagiarismCase = plagiarismCases.get(exerciseId);
            double deduction = plagiarismCase != null ? plagiarismCase.pointDeduction() : 0.0;
            if (grade.score() == null) {
                grade = new ExamGradeScoreDTO(grade.participationId(), grade.userId(), grade.exerciseId(), 0.0, grade.maxPoints(), grade.includedInOverallScore());
            }
            double points = calculateAchievedPoints(grade.maxPoints(), grade.score(), context.exam().getCourse(), deduction);
            if (!grade.includedInOverallScore().equals(IncludedInOverallScore.NOT_INCLUDED)) {
                achievedPoints += points;
            }
            if (context.calculateFirstCorrectionPoints()) {
                firstCorrectionPoints += calculateFirstCorrectionPoints(submission, context.exam(), grade, deduction, context.manualResultsBySubmissionId());
            }
            if (exerciseResults == null) {
                continue;
            }
            double displayScore = testRun ? grade.score() : submission == null ? 0.0 : submission.score();
            exerciseResults.put(exercise.exerciseGroupId(),
                    new ExamScoresDTO.ExerciseResultDTO(exerciseId, exercise.title(), exercise.maxPoints(), displayScore, points, submission != null && submission.nonEmpty()));
        }
        return new ExamPointTotals(roundScoreSpecifiedByCourseSettings(achievedPoints, context.exam().getCourse()), firstCorrectionPoints,
                exerciseResults == null ? Map.of() : exerciseResults);
    }

    private ExamGradeOutcome calculateExamGrade(ScoreAttempt studentExam, ExamResultInputs inputs, ExamPointTotals points, ExamGradingContext context) {
        double maxPoints = !context.exam().getExamMode().isReal() ? calculateMaxPointsSum(inputs.exercises(), context.exam().getCourse()) : context.exam().getExamMaxPoints();
        boolean canCalculateGrade = maxPoints > 0 && inputs.pendingExerciseIds().isEmpty();
        if (!canCalculateGrade) {
            return new ExamGradeOutcome(0.0, "", "", false, null);
        }
        double score = (points.achievedPoints() / maxPoints) * 100.0;
        if (context.gradingScale().isEmpty()) {
            return new ExamGradeOutcome(score, "", "", false, null);
        }
        GradingScale scale = context.gradingScale().get();
        GradeStep grade = gradingScaleRepository.matchPercentageToGradeStep(score, scale);
        double firstCorrectionScore = (points.firstCorrectionPoints() / maxPoints) * 100.0;
        GradeStep firstCorrectionGrade = gradingScaleRepository.matchPercentageToGradeStep(firstCorrectionScore, scale);
        return new ExamGradeOutcome(score, grade.getGradeName(), firstCorrectionGrade.getGradeName(), grade.getIsPassingGrade(),
                calculateStudentExamBonus(studentExam, points.achievedPoints(), maxPoints, context));
    }

    @Nullable
    private BonusResultDTO calculateStudentExamBonus(ScoreAttempt studentExam, double achievedPoints, double maxPoints, ExamGradingContext context) {
        if (context.examBonusCalculator() == null) {
            return null;
        }
        GradingScale scale = context.gradingScale().orElseThrow();
        // Apply the bonus on the configured grading scale, then convert back to the attempt's denominator.
        double factor = !studentExam.mode().isReal() ? scale.getMaxPoints() / maxPoints : 1.0;
        BonusResultDTO bonus = context.examBonusCalculator().calculateStudentGradesWithBonus(studentExam.userId(), achievedPoints * factor);
        if (!studentExam.mode().isReal() && factor > 0 && bonus.finalPoints() != null) {
            return new BonusResultDTO(bonus.bonusStrategy(), bonus.bonusFromTitle(), bonus.studentPointsOfBonusSource(), bonus.bonusGrade(), bonus.finalPoints() / factor,
                    bonus.finalGrade(), bonus.mostSeverePlagiarismVerdict(), bonus.achievedPresentationScore(), bonus.presentationScoreThreshold());
        }
        return bonus;
    }

    /** Keeps practice assignment/submission metadata available even when an exercise has no eligible automatic score. */
    private Map<Long, ExamScoresDTO.ExerciseResultDTO> buildPracticeAttemptExerciseMetadata(ScoreAttempt studentExam, Map<Long, ScoredSubmission> submissions) {
        Map<Long, ExamScoresDTO.ExerciseResultDTO> metadata = new HashMap<>();
        for (ScoredExercise exercise : studentExam.exercises()) {
            if (exercise != null) {
                var submission = submissions.get(exercise.id());
                metadata.put(exercise.exerciseGroupId(),
                        new ExamScoresDTO.ExerciseResultDTO(exercise.id(), exercise.title(), exercise.maxPoints(), null, null, submission != null && submission.nonEmpty()));
            }
        }
        return metadata;
    }

    /** Only the newest result was selected for each submission. Read the earlier manual rounds once for two-round exams. */
    private Map<Long, List<CorrectionRoundResultDTO>> loadManualResultsForFirstCorrection(Exam exam, Collection<Map<Long, ScoredSubmission>> submissions) {
        if (exam.getNumberOfCorrectionRoundsInExam() != 2) {
            return Map.of();
        }
        Set<Long> latestSubmissionIds = submissions.stream().flatMap(byExercise -> byExercise.values().stream()).map(ScoredSubmission::submissionId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (latestSubmissionIds.isEmpty()) {
            return Map.of();
        }
        return resultRepository.findCorrectionRoundResultsBySubmissionIds(latestSubmissionIds).stream().collect(Collectors.groupingBy(CorrectionRoundResultDTO::submissionId));
    }

    private double calculateFirstCorrectionPoints(@Nullable ScoredSubmission submission, Exam exam, ExamGradeScoreDTO examGrade, double plagiarismPointDeductionPercentage,
            Map<Long, List<CorrectionRoundResultDTO>> manualResultsBySubmissionId) {
        if (exam.getNumberOfCorrectionRoundsInExam() != 2 || examGrade.includedInOverallScore() == IncludedInOverallScore.NOT_INCLUDED || submission == null
                || submission.submissionId() == null) {
            return 0.0;
        }
        List<CorrectionRoundResultDTO> manualResults = manualResultsBySubmissionId.getOrDefault(submission.submissionId(), List.of());
        if (manualResults.size() <= 1) {
            return 0.0;
        }

        // The first round is the one the result says it belongs to. A result that predates the column has none, so fall
        // back to the earliest, which is the order the rounds are assessed in.
        Double firstRoundScoreOrNull = manualResults.stream().filter(result -> Integer.valueOf(0).equals(result.correctionRound())).findFirst()
                .or(() -> manualResults.stream().min(Comparator.comparingLong(CorrectionRoundResultDTO::resultId))).map(CorrectionRoundResultDTO::score).orElse(null);
        double firstRoundScore = firstRoundScoreOrNull != null ? firstRoundScoreOrNull : 0.0;

        return calculateAchievedPoints(examGrade.maxPoints(), firstRoundScore, exam.getCourse(), plagiarismPointDeductionPercentage);
    }

    /**
     * First rounds max points for each exercise according to their {@link IncludedInOverallScore} value and sums them up.
     *
     * @param exercises exercises to sum their max points, intended use case is passing all exercises in a {@link StudentExam}
     * @param course    supplies the rounding accuracy of scores
     * @return sum of rounded max points if exercises are given, else 0.0
     */
    private double calculateMaxPointsSum(List<ScoredExercise> exercises, Course course) {
        if (exercises != null) {
            var exercisesIncluded = exercises.stream().filter(exercise -> exercise.includedInOverallScore() == IncludedInOverallScore.INCLUDED_COMPLETELY);
            return roundScoreSpecifiedByCourseSettings(exercisesIncluded.map(ScoredExercise::maxPoints).reduce(0.0, Double::sum), course);
        }
        return 0.0;
    }

    /**
     * First rounds max bonus points for each exercise according to their {@link IncludedInOverallScore} value and sums them up.
     *
     * @param exercises exercises to sum their bonus points, intended use case is passing all exercises in a {@link StudentExam}
     * @param course    supplies the rounding accuracy of scores
     * @return sum of rounded max bonus points if exercises are given, else 0.0
     */
    private double calculateMaxBonusPointsSum(List<ScoredExercise> exercises, Course course) {
        if (exercises != null) {
            return roundScoreSpecifiedByCourseSettings(exercises.stream().map(this::calculateMaxBonusPoints).reduce(0.0, Double::sum), course);
        }
        return 0.0;
    }

    /**
     * Gets max bonus points for the given exercise.
     * - If the exercise is included completely, returns max bonus points
     * - If the exercise is included as a bonus, returns max points
     * - If the exercise is not included, returns 0.0
     *
     * @param exercise the exercise that the points will be read from
     * @return max bonus points for the exercise retrieved according to the conditions above
     */
    private double calculateMaxBonusPoints(ScoredExercise exercise) {
        return switch (exercise.includedInOverallScore()) {
            case INCLUDED_COMPLETELY -> exercise.bonusPoints();
            case INCLUDED_AS_BONUS -> exercise.maxPoints();
            case NOT_INCLUDED -> 0.0;
        };
    }

    /**
     * Calculates and rounds the points achieved by a student for a given exercise with the given result.
     * <p>
     * Note: It is important that we round on the individual exercise level first and then sum up.
     * This is necessary so that the student arrives at the same overall result when doing their own recalculation.
     * Let's assume that the student achieved 1.05 points in each of 5 exercises.
     * In the client, these are now displayed rounded as 1.1 points.
     * If the student adds up the displayed points, they get a total of 5.5 points.
     * In order to get the same total result as the student, we have to round before summing.
     *
     * @param maxPoints the maximum points of the exercise
     * @param score     the score of the result of the student for the given exercise
     * @param course    course to specify number of decimal places to round
     * @return the rounded points according to the student's achieved score and max points of the exercise
     */
    private double calculateAchievedPoints(double maxPoints, double score, Course course, double plagiarismPointDeductionPercentage) {
        double achievedPoints = roundScoreSpecifiedByCourseSettings(maxPoints * score / 100.0, course);
        if (plagiarismPointDeductionPercentage > 0.0) {
            achievedPoints = roundScoreSpecifiedByCourseSettings(achievedPoints * (100.0 - plagiarismPointDeductionPercentage) / 100.0, course);
        }
        return achievedPoints;
    }

    private Map<Long, Double> calculatePointsStudentAchievedInExercises(Set<ExamGradeScoreDTO> studentExamGrades, Course course, PlagiarismMapping plagiarismMapping) {
        return studentExamGrades.stream().collect(Collectors.toMap(ExamGradeScoreDTO::exerciseId, grade -> {
            PlagiarismCaseScoreDTO plagiarismCase = plagiarismMapping.getPlagiarismCase(grade.userId(), grade.exerciseId());
            double plagiarismPointDeductionPercentage = plagiarismCase != null ? plagiarismCase.pointDeduction() : 0.0;
            if (grade.score() == null) {
                grade = new ExamGradeScoreDTO(grade.participationId(), grade.userId(), grade.exerciseId(), 0.0, grade.maxPoints(), grade.includedInOverallScore());
            }
            return calculateAchievedPoints(grade.maxPoints(), grade.score(), course, plagiarismPointDeductionPercentage);
        }));
    }

    /**
     * Checks whether one of the submissions is not empty
     *
     * @param submissions Submissions to check
     * @param exercise    Exercise of the submissions
     * @return true if at least one submission is not empty else false
     */
    private boolean hasNonEmptySubmission(Set<Submission> submissions, Exercise exercise) {
        switch (exercise) {
            case ProgrammingExercise ignored -> {
                return submissions.stream().anyMatch(submission -> submission.getType() == SubmissionType.MANUAL);
            }
            case FileUploadExercise ignored -> {
                FileUploadSubmission textSubmission = (FileUploadSubmission) submissions.iterator().next();
                return textSubmission.getFilePath() != null && !textSubmission.getFilePath().isEmpty();
            }
            case TextExercise ignored -> {
                TextSubmission textSubmission = (TextSubmission) submissions.iterator().next();
                return textSubmission.getText() != null && !textSubmission.getText().isBlank();
            }
            case ModelingExercise ignored -> {
                ModelingSubmission modelingSubmission = (ModelingSubmission) submissions.iterator().next();
                try {
                    return !modelingSubmission.isEmpty(this.defaultObjectMapper);
                }
                catch (Exception e) {
                    // Then the student most likely submitted something which breaks the model, if parsing fails
                    return true;
                }
            }
            case QuizExercise ignored -> {
                // Single-attempt summaries do not fetch submitted answer counts.
                return true;
            }
            case null, default -> throw new IllegalArgumentException("The exercise type of the exercise with id " + exercise.getId() + " is not supported");
        }
    }

    /**
     * Validates exercise settings.
     *
     * @param exam exam which is validated
     * @throws BadRequestAlertException an exception if the exam is not configured correctly
     */
    public void validateForStudentExamGeneration(Exam exam) throws BadRequestAlertException {
        List<ExerciseGroup> exerciseGroups = exam.getExerciseGroups();
        long numberOfExercises = exam.getNumberOfExercisesInExam() != null ? exam.getNumberOfExercisesInExam() : 0;
        long numberOfOptionalExercises = numberOfExercises - exerciseGroups.stream().filter(ExerciseGroup::getIsMandatory).count();

        // Ensure that all exercise groups have at least one exercise
        for (ExerciseGroup exerciseGroup : exerciseGroups) {
            if (exerciseGroup.getExercises().isEmpty()) {
                throw new BadRequestAlertException("All exercise groups must have at least one exercise", "Exam", "artemisApp.exam.validation.atLeastOneExercisePerExerciseGroup");
            }
        }

        // Check that numberOfExercisesInExam is set
        if (exam.getNumberOfExercisesInExam() == null) {
            throw new BadRequestAlertException("The number of exercises in the exam is not set.", "Exam", "artemisApp.exam.validation.numberOfExercisesInExamNotSet");
        }

        // Check that there are enough exercise groups
        if (exerciseGroups.size() < exam.getNumberOfExercisesInExam()) {
            throw new BadRequestAlertException("The number of exercise groups is too small", "Exam", "artemisApp.exam.validation.tooFewExerciseGroups");
        }

        // Check that there are not too much mandatory exercise groups
        if (numberOfOptionalExercises < 0) {
            throw new BadRequestAlertException("The number of mandatory exercise groups is too large", "Exam", "artemisApp.exam.validation.tooManyMandatoryExerciseGroups");
        }

        // Ensure that all exercises in an exercise group have the same meaning for the exam score calculation
        for (ExerciseGroup exerciseGroup : exerciseGroups) {
            Set<IncludedInOverallScore> meaningsForScoreCalculation = exerciseGroup.getExercises().stream().map(Exercise::getIncludedInOverallScore).collect(Collectors.toSet());
            if (meaningsForScoreCalculation.size() > 1) {
                throw new BadRequestAlertException("All exercises in an exercise group must have the same meaning for the exam score", "Exam",
                        "artemisApp.exam.validation.allExercisesInExerciseGroupOfSameIncludedType");
            }
        }

        // Check that the exam max points is set
        if (exam.getExamMaxPoints() == 0) {
            throw new BadRequestAlertException("The exam max points can not be 0.", "Exam", "artemisApp.exam.validation.maxPointsNotSet");
        }

        // Ensure that all exercises in an exercise group have the same amount of max points and max bonus points
        for (ExerciseGroup exerciseGroup : exerciseGroups) {
            Set<Double> allMaxPoints = exerciseGroup.getExercises().stream().map(Exercise::getMaxPoints).collect(Collectors.toSet());
            Set<Double> allBonusPoints = exerciseGroup.getExercises().stream().map(Exercise::getBonusPoints).collect(Collectors.toSet());

            if (allMaxPoints.size() > 1 || allBonusPoints.size() > 1) {
                throw new BadRequestAlertException("All exercises in an exercise group need to give the same amount of points", "Exam",
                        "artemisApp.exam.validation.allExercisesInExerciseGroupGiveSameNumberOfPoints");
            }
        }

        // Ensure that the sum of all max points of mandatory exercise groups is not bigger than the max points set in the exam
        // At this point we are already sure that each exercise group has at least one exercise, all exercises in the group have the same no of points
        // and all are of the same calculation type, therefore we can just use any as representation for the group here
        Double pointsReachableByMandatoryExercises = 0.0;
        Set<ExerciseGroup> mandatoryExerciseGroups = exerciseGroups.stream().filter(ExerciseGroup::getIsMandatory).collect(Collectors.toSet());
        for (ExerciseGroup exerciseGroup : mandatoryExerciseGroups) {
            Exercise groupRepresentativeExercise = exerciseGroup.getExercises().stream().findAny().orElseThrow();
            if (groupRepresentativeExercise.getIncludedInOverallScore().equals(IncludedInOverallScore.INCLUDED_COMPLETELY)) {
                pointsReachableByMandatoryExercises += groupRepresentativeExercise.getMaxPoints();
            }
        }
        if (pointsReachableByMandatoryExercises > exam.getExamMaxPoints()) {
            throw new BadRequestAlertException("Check that you set the exam max points correctly! The max points a student can earn in the mandatory exercise groups is too big",
                    "Exam", "artemisApp.exam.validation.tooManyMaxPoints");
        }

        // Ensure that the sum of all max points of all exercise groups is at least as big as the max points set in the exam
        Double pointsReachable = 0.0;
        for (ExerciseGroup exerciseGroup : exerciseGroups) {
            Exercise groupRepresentativeExercise = exerciseGroup.getExercises().stream().findAny().orElseThrow();
            if (groupRepresentativeExercise.getIncludedInOverallScore().equals(IncludedInOverallScore.INCLUDED_COMPLETELY)) {
                pointsReachable += groupRepresentativeExercise.getMaxPoints();
            }
        }
        if (pointsReachable < exam.getExamMaxPoints()) {
            throw new BadRequestAlertException("Check that you set the exam max points correctly! The max points a student can earn in the exercise groups is too low", "Exam",
                    "artemisApp.exam.validation.tooFewMaxPoints");
        }
    }

    /**
     * Retrieves only the conduction counts from a single database snapshot.
     *
     * @param examId the exam whose attempts should be counted
     * @return generated, started and submitted counts, excluding test runs
     */
    public ExamConductionCountsDTO getConductionCounts(long examId) {
        return studentExamRepository.countConductionByExamId(examId);
    }

    /**
     * Collects checklist counts across all exercises without loading the exam registrations.
     *
     * @param examId       the exam to summarize
     * @param isInstructor whether to include preparation and conduction counts
     * @return the checklist for the requested audience
     */
    public ExamChecklistDTO getStatsForChecklist(long examId, boolean isInstructor) {
        var settings = examRepository.findChecklistSettings(examId).orElseThrow(() -> new EntityNotFoundException("Exam", examId));
        Set<Long> exerciseIds = examRepository.findExerciseIdsByExamId(examId);
        long complaints = 0;
        long responses = 0;
        long forAssessment = 0;
        List<Long> finished = Collections.nCopies(settings.correctionRounds(), 0L);
        if (!exerciseIds.isEmpty()) {
            complaints = complaintRepository.countByExerciseIdsAndComplaintTypeIgnoreTestRuns(exerciseIds, ComplaintType.COMPLAINT);
            responses = complaintResponseRepository.countComplaintResponsesForExerciseIdsAndComplaintType(exerciseIds, ComplaintType.COMPLAINT);
            forAssessment = submissionRepository.countSubmittedForManualAssessment(exerciseIds);
            if (settings.correctionRounds() > 0) {
                finished = Arrays.stream(resultRepository.countNumberOfFinishedAssessmentsForExamForCorrectionRounds(exerciseIds, settings.correctionRounds()))
                        .map(DueDateStat::inTime).toList();
            }
        }

        boolean unassessedQuizzes = submissionRepository.existsUnassessedQuizzesByExamId(examId);
        boolean unsubmittedExercises = submissionRepository.existsUnsubmittedExercisesByExamId(examId);
        if (!isInstructor) {
            return new ExamChecklistDTO(finished, forAssessment, complaints, responses, unassessedQuizzes, unsubmittedExercises);
        }

        var conduction = getConductionCounts(examId);
        long generated = conduction.numberOfGeneratedStudentExams();
        boolean prepared = generated > 0 && settings.numberOfExercises() != null
                && settings.numberOfExercises() * generated == studentParticipationRepository.countInitializedParticipationsForExamIgnoreTestRuns(examId);
        return new ExamChecklistDTO(generated, studentExamRepository.countTestRunsByExamId(examId), finished, forAssessment, conduction.numberOfExamsSubmitted(),
                conduction.numberOfExamsStarted(), complaints, responses, prepared, unassessedQuizzes, unsubmittedExercises);
    }

    /**
     * Evaluates all the quiz exercises of an exam (which must be loaded from database with exercise groups and exercises)
     *
     * @param exam the exam for which the quiz exercises should be evaluated (including exercise groups and exercises)
     * @return number of evaluated exercises
     */
    public Integer evaluateQuizExercises(Exam exam) {

        // Collect all quiz exercises for the given exam
        var quizExercises = getAllExercisesForExamByType(exam, QuizExercise.class);

        long start = System.nanoTime();
        log.debug("Evaluating {} quiz exercises in exam {}", quizExercises.size(), exam.getId());
        // Each quiz commits independently. Give every exercise one attempt, then report partial failure
        // to the instructor so a retry can pick up the remaining ungraded submissions.
        RuntimeException failure = null;
        for (var quiz : quizExercises) {
            try {
                quizResultService.evaluateQuiz(quiz.getId());
            }
            catch (RuntimeException ex) {
                if (failure == null) {
                    failure = ex;
                }
                else if (failure != ex) {
                    failure.addSuppressed(ex);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
        if (log.isDebugEnabled()) {
            log.debug("Evaluated {} quiz exercises in exam {} in {}", quizExercises.size(), exam.getId(), TimeLogUtil.formatDurationFrom(start));
        }
        return quizExercises.size();
    }

    private <T extends Exercise> Set<T> getAllExercisesForExamByType(Long examId, Class<T> exerciseType) {
        var exam = examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(examId);
        return getAllExercisesForExamByType(exam, exerciseType);
    }

    /**
     * Counts the registered students of an exam and the participations of its exercises.
     *
     * @param exam the exam with its exercise groups and exercises
     * @return the counts, with an entry for each exercise
     */
    public ExamCountsDTO countUsersAndParticipations(Exam exam) {
        var exercises = exam.getExerciseGroups().stream().flatMap(group -> group.getExercises().stream()).collect(Collectors.toMap(Exercise::getId, Function.identity()));
        Map<Long, Long> participations = new HashMap<>();
        Set<Long> quizExercisesWithTestRun = new HashSet<>();
        exercises.keySet().forEach(exerciseId -> participations.put(exerciseId, 0L));
        if (!exercises.isEmpty()) {
            for (var row : studentParticipationRepository.countExamParticipations(exercises.keySet())) {
                if (!row.testRun()) {
                    participations.put(row.exerciseId(), row.count());
                }
                else if (exercises.get(row.exerciseId()) instanceof QuizExercise) {
                    quizExercisesWithTestRun.add(row.exerciseId());
                }
            }
        }
        return new ExamCountsDTO(examRepository.countExamUsersByExam(List.of(exam)).get(exam.getId()), participations, quizExercisesWithTestRun);
    }

    /**
     * Gets a collection of useful statistics for the tutor exam-assessment-dashboard, including: - number of submissions to the course - number of
     * assessments - number of assessments assessed by the tutor - number of complaints
     *
     * @param course - the course of the exam
     * @param examId - the id of the exam to retrieve stats from
     * @return data about an exam including all exercises, plus some data for the tutor as tutor status for assessment
     */
    public StatsForDashboardDTO getStatsForExamAssessmentDashboard(Course course, Long examId) {
        StatsForDashboardDTO stats = new StatsForDashboardDTO();
        Set<Long> exerciseIds = examRepository.findExerciseIdsByExamId(examId);

        final long numberOfSubmissions = submissionRepository.countByExerciseIdsSubmittedSubmissionsIgnoreTestRuns(exerciseIds)
                + programmingExerciseRepository.countSubmissionsByExerciseIdsSubmitted(exerciseIds);
        stats.setNumberOfSubmissions(new DueDateStat(numberOfSubmissions, 0));

        int numberOfCorrectionRoundsInExam = examRepository.findNumberOfCorrectionRoundsByExamId(examId);

        DueDateStat[] numberOfAssessmentsOfCorrectionRounds = resultRepository.countNumberOfFinishedAssessmentsForExamForCorrectionRounds(exerciseIds,
                numberOfCorrectionRoundsInExam);
        stats.setNumberOfAssessmentsOfCorrectionRounds(numberOfAssessmentsOfCorrectionRounds);

        final long numberOfComplaints = complaintRepository.countByExerciseIdsAndComplaintType(exerciseIds, ComplaintType.COMPLAINT);
        stats.setNumberOfComplaints(numberOfComplaints);

        final long numberOfComplaintResponses = complaintResponseRepository.countComplaintResponsesForExerciseIdsAndComplaintType(exerciseIds, ComplaintType.COMPLAINT);
        stats.setNumberOfOpenComplaints(numberOfComplaints - numberOfComplaintResponses);

        final long numberOfAssessmentLocks = submissionRepository.countLockedSubmissionsByUserIdAndExerciseIds(userRepository.getUserIdElseThrow(), exerciseIds);
        stats.setNumberOfAssessmentLocks(numberOfAssessmentLocks);

        final long totalNumberOfAssessmentLocks = submissionRepository.countLockedSubmissionsByExerciseIds(exerciseIds);
        stats.setTotalNumberOfAssessmentLocks(totalNumberOfAssessmentLocks);

        List<TutorLeaderboardDTO> leaderboardEntries = tutorLeaderboardService.getExamLeaderboard(course, exerciseIds);
        stats.setTutorLeaderboardEntries(leaderboardEntries);
        return stats;
    }

    /**
     * Search for all exams fitting a {@link SearchTermPageableSearchDTO search query}. The result is paged,
     * meaning that there is only a predefined portion of the result returned to the user, so that the server doesn't
     * have to send hundreds/thousands of exams if there are that many in Artemis.
     *
     * @param search        The search query defining the search term and the size of the returned page
     * @param user          The user searching for exams to import
     * @param withExercises Whether to require at least one exercise group
     * @return Matching exams and the total number of pages
     */
    public SearchResultPageDTO<ExamForImportListDTO> getAllOnPageWithSize(final SearchTermPageableSearchDTO<String> search, final User user, final boolean withExercises) {
        final var pageable = PageUtil.createDefaultPageRequest(search, PageUtil.ColumnMapping.EXAM);
        final var searchTerm = search.getSearchTerm();
        var examPage = authorizationCheckService.isCurrentUserAdminAccessEnabled() ? examRepository.findAllForImport(searchTerm, withExercises, pageable)
                : examRepository.findForImportByInstructor(searchTerm, withExercises, user.getId(), pageable);
        return new SearchResultPageDTO<>(examPage.getContent(), examPage.getTotalPages());
    }

    /**
     * Fetches all active exams that should be visible to the given user based on role-dependent
     * visibility windows.
     *
     * <p>
     * Visibility policy:
     * <ul>
     * <li><b>Instructors</b>: exams visible from now − {@code EXAM_ACTIVE_DAYS} days to now + {@code EXAM_ACTIVE_DAYS} days.</li>
     * <li><b>Editors and tutors</b>: exams visible only from now to now + {@code EXAM_ACTIVE_DAYS} days.</li>
     * </ul>
     *
     * <p>
     * The method precomputes all required timestamps in Java and delegates to a JPQL
     * query that applies the correct lower bound via a {@code CASE} expression. This preserves
     * efficient database-side paging and ensures consistency across different database systems
     * (MySQL, PostgreSQL).
     * </p>
     *
     * @param user     the authenticated user whose visibility window should be applied
     * @param pageable paging specification
     * @return a page of exams visible to the user
     */
    public Page<ActiveExamDTO> getAllActiveExams(final Pageable pageable, final User user) {
        // active exam means that exam has visible date in the past 7 days or next 7 days.
        var now = ZonedDateTime.now();
        var fromDate = now.minusDays(EXAM_ACTIVE_DAYS);
        var toDate = now.plusDays(EXAM_ACTIVE_DAYS);
        return examRepository.findAllActiveExamsInCoursesWhereAtLeastTutor(user.getId(), pageable, fromDate, now, toDate);
    }

    /**
     * Cleans up an exam by cleaning up all exercises from that course. This deletes all student
     * repositories and build plans. Note that an exam has to be archived first before being cleaned up.
     *
     * @param examId    The id of the exam to clean up
     * @param principal the user that wants to cleanup the exam
     */
    public void cleanupExam(Long examId, Principal principal) {
        final var auditEvent = new AuditEvent(principal.getName(), Constants.CLEANUP_EXAM, "exam=" + examId);
        auditEventRepository.add(auditEvent);

        var programmingExercises = getAllExercisesForExamByType(examId, ProgrammingExercise.class);
        programmingExercises.forEach(exercise -> exerciseDeletionService.cleanup(exercise.getId()));
        log.info("The exam {} has been cleaned up!", examId);
    }

    /**
     * Updates the working times for student exams based on a given change in working time and reschedules exercises accordingly.
     * This method considers any existing time extensions for individual students and adjusts their working times relative to the original regular working time and the specified
     * change.
     * After updating the working times, it saves the changes and, if the exam is already visible, notifies both the students and relevant instances about the update.
     *
     * @param exam                       The exam entity for which the student exams and exercises need to be updated and rescheduled. The student exams must be already loaded.
     * @param originalRegularWorkingTime The regular working time before the change: the duration for real exams, or the configured working time for practice exams.
     * @param workingTimeChange          The change to the regular working time, in seconds; positive extends and negative reduces it.
     */
    public void updateStudentExamsAndRescheduleExercises(Exam exam, int originalRegularWorkingTime, int workingTimeChange) {
        if (workingTimeChange == 0) {
            return;
        }

        var now = now();

        var studentExams = exam.getStudentExams();
        for (var studentExam : studentExams) {
            studentExam.setWorkingTime(ExamDateService.projectWorkingTimeAfterDurationChange(studentExam.getWorkingTime(), originalRegularWorkingTime, workingTimeChange));
        }
        // Students see the working time before and after the change. Both are read from the database, because an individual working time could have changed
        // after the student exams were loaded and is rescaled as well.
        boolean notifyStudents = now.isAfter(exam.getVisibleDate());
        Map<Long, Integer> originalWorkingTimes = notifyStudents ? findStoredWorkingTimes(exam.getId()) : Map.of();
        // Important: persist all student exams BEFORE sending WebSocket notifications.
        // The client uses a REST fallback (GET /student-exams/live-events) to recover missed events.
        // If we send WebSocket messages before saving, a client that immediately calls the REST
        // endpoint on receiving the message might not find the event in the database yet.
        // The database rescales the current values and writes only the working time, so a hand-in after the student exams were loaded is kept.
        // A practice attempt that is created after the exam was stored already has the new working time, so only the loaded student exams are rescaled.
        studentExamRepository.rescaleWorkingTimes(studentExams.stream().map(StudentExam::getId).toList(), originalRegularWorkingTime,
                originalRegularWorkingTime + workingTimeChange, SecurityUtils.getCurrentUserLogin().orElse(Constants.SYSTEM_ACCOUNT), Instant.now());

        // Notify students about the working time changes via WebSocket live events
        if (notifyStudents) {
            Map<Long, Integer> newWorkingTimes = findStoredWorkingTimes(exam.getId());
            for (var studentExam : studentExams) {
                // A student exam that was deleted in the meantime has no stored working time
                if (originalWorkingTimes.containsKey(studentExam.getId()) && newWorkingTimes.containsKey(studentExam.getId())) {
                    studentExam.setWorkingTime(newWorkingTimes.get(studentExam.getId()));
                    examLiveEventsService.createAndSendWorkingTimeUpdateEvent(studentExam, studentExam.getWorkingTime(), originalWorkingTimes.get(studentExam.getId()), true);
                }
            }
        }
    }

    private Map<Long, Integer> findStoredWorkingTimes(long examId) {
        return studentExamRepository.findIdsAndWorkingTimesByExamId(examId).stream()
                .collect(Collectors.toMap(StudentExamIdAndWorkingTimeDTO::studentExamId, StudentExamIdAndWorkingTimeDTO::workingTime));
    }

    /**
     * Notifies all student exams of the given exam about a changed exam schedule (start/end date) while the working
     * time stays the same. Sends each student their current (unchanged) working time together with the exam's new
     * start and end dates, so a conducting student can refresh the pre-start countdown and the start-based content
     * visibility. This complements {@link #updateStudentExamsAndRescheduleExercises}, which only runs when the working
     * time itself changes. The exam's student exams must be loaded, and the exam must already carry the new dates.
     *
     * @param exam the exam with its student exams loaded
     */
    public void sendScheduleUpdateToStudentExams(Exam exam) {
        for (var studentExam : exam.getStudentExams()) {
            int workingTime = studentExam.getWorkingTime();
            examLiveEventsService.createAndSendWorkingTimeUpdateEvent(studentExam, workingTime, workingTime, true);
        }
    }

    /**
     * Syncs exam exercises with Weaviate if visible date, start date, or end date has changed.
     *
     * @param examWithExercises         the exam with exercises loaded
     * @param visibleOrStartDateChanged whether the visible or start date has changed
     * @param endDateChanged            whether the end date has changed
     */
    public void syncExamExercisesMetadata(Exam examWithExercises, boolean visibleOrStartDateChanged, boolean endDateChanged) {
        if (visibleOrStartDateChanged || endDateChanged) {
            searchableItemWeaviateService.ifPresent(service -> examRepository.findWithExerciseGroupsAndExercisesById(examWithExercises.getId()).ifPresent(reloadedExam -> {
                service.upsertExamAsync(ExamSearchableEntityDTO.fromExam(reloadedExam));
                service.updateExercisesAsync(reloadedExam.getExerciseGroups().stream().flatMap(group -> group.getExercises().stream())
                        .map(exercise -> ExerciseSearchableEntityDTO.fromExerciseWithExam(exercise, reloadedExam)).toList(), reloadedExam.getId());
            }));
        }
    }

    /**
     * Syncs exam and its exercises with Weaviate.
     *
     * @param exam the exam whose metadata and exercises should be synced
     */
    public void syncExamExercisesMetadata(Exam exam) {
        searchableItemWeaviateService.ifPresent(service -> examRepository.findWithExerciseGroupsAndExercisesById(exam.getId()).ifPresent(reloadedExam -> {
            service.upsertExamAsync(ExamSearchableEntityDTO.fromExam(reloadedExam));
            service.updateExercisesAsync(reloadedExam.getExerciseGroups().stream().flatMap(group -> group.getExercises().stream())
                    .map(exercise -> ExerciseSearchableEntityDTO.fromExerciseWithExam(exercise, reloadedExam)).toList(), reloadedExam.getId());
        }));
    }

    /**
     * A specialized BiFunction<Long, Double, BonusResultDTO> functional interface to provide a simple interface
     * for passing the data dependencies needed for a Bonus calculation (like source course/exam results).
     */
    @FunctionalInterface
    private interface ExamBonusCalculator {

        BonusResultDTO calculateStudentGradesWithBonus(Long studentId, Double bonusToAchievedPoints);
    }

    /**
     * Retrieves an {@link ExamCalendarEventDTO} for each {@link Exam} associated to the given courseId.
     * Each DTO encapsulates the title, visibleDate, startDate, endDate, publishResultsDate, studentReviewStart, studentReviewEnd
     * and examiner of the respective Exam.
     * <p>
     * The method then derives a set of {@link CalendarEventDTO}s from the DTOs. Whether events are included in the result depends
     * on the visibleDate of the exam represented by the given DTO and whether the logged-in user is a student of the {@link Course})
     *
     *
     * @param courseId      the ID of the course
     * @param userIsStudent indicates whether the logged-in user is a student of the course
     * @param language      the language that will be used add context information to titles (e.g. the title of an event representing the student review start will be prefixed with
     *                          "Review Start: ")
     * @return the set of results
     */
    public Set<CalendarEventDTO> getCalendarEventDTOsFromExams(long courseId, boolean userIsStudent, Language language) {
        Set<ExamCalendarEventDTO> dtos = examRepository.getExamCalendarEventDTOsForCourseId(courseId);
        return dtos.stream().flatMap(dto -> deriveCalendarEventDTOs(dto, userIsStudent, language).stream()).collect(Collectors.toSet());
    }

    /**
     * Derives the following events for an {@link Exam} represented by the given DTO:
     * <ul>
     * <li>One event representing the actual working time (starts on start date and ends on end date of the exam, both are always not null)</li>
     * <li>One event representing the point in them when results are published if not null</li>
     * <li>Two events representing the start and end of the student review period (only available as a pair and if result publish date is not null)</li>
     * </ul>
     *
     * The events are only derived given that either the exam is visible to students or the logged-in user is a course
     * staff member (either tutor, editor ot student of the {@link Course} associated to the exam).
     *
     * @param dto           the DTO for which to derive the events
     * @param userIsStudent indicates whether the logged-in user is student of the course associated to the exam
     * @param language      the language that will be used add context information to titles (e.g. the title of an event representing the student review start will be prefixed with
     *                          "Review Start: ")
     * @return the derived events
     */
    private Set<CalendarEventDTO> deriveCalendarEventDTOs(ExamCalendarEventDTO dto, boolean userIsStudent, Language language) {
        Set<CalendarEventDTO> events = new HashSet<>();
        boolean userIsCourseStaff = !userIsStudent;
        if (userIsCourseStaff || dto.visibleDate().isBefore(now())) {
            events.add(new CalendarEventDTO("examStartAndEndEvent-" + dto.originEntityId(), CalendarEventType.EXAM, dto.title(), dto.startDate(), dto.endDate(), null,
                    dto.examiner()));
            if (dto.publishResultsDate() != null) {
                String publishResultsDateTitlePrefix = switch (language) {
                    case ENGLISH -> "Results Release: ";
                    case GERMAN -> "Veröffentlichung Ergebnisse: ";
                };
                events.add(new CalendarEventDTO("examPublishResultsEvent-" + dto.originEntityId(), CalendarEventType.EXAM, publishResultsDateTitlePrefix + dto.title(),
                        dto.publishResultsDate(), null, null, null));
                if (dto.studentReviewStart() != null) {
                    String studentReviewStartDateTitlePrefix = switch (language) {
                        case ENGLISH -> "Review Start: ";
                        case GERMAN -> "Einsicht Start: ";
                    };
                    events.add(new CalendarEventDTO("examReviewStartEvent-" + dto.originEntityId(), CalendarEventType.EXAM, studentReviewStartDateTitlePrefix + dto.title(),
                            dto.studentReviewStart(), null, null, null));
                    String studentReviewEndDateTitlePrefix = switch (language) {
                        case ENGLISH -> "Review End: ";
                        case GERMAN -> "Einsicht Ende: ";
                    };
                    events.add(new CalendarEventDTO("examReviewEndEvent-" + dto.originEntityId(), CalendarEventType.EXAM, studentReviewEndDateTitlePrefix + dto.title(),
                            dto.studentReviewEnd(), null, null, null));
                }
            }
        }
        return events;
    }

    /**
     * Get one exam by an exercise id.
     *
     * @param exerciseId the id of the exercise
     * @return the exam
     */
    public Optional<Exam> findByExerciseId(final Long exerciseId) {
        return examRepository.findByExerciseId(exerciseId);
    }
}
