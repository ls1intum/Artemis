package de.tum.cit.aet.artemis.exam.service;

import static de.tum.cit.aet.artemis.core.util.RoundingUtil.roundScoreSpecifiedByCourseSettings;
import static java.time.ZonedDateTime.now;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Principal;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.boot.actuate.audit.AuditEventRepository;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.admin.service.export.CourseExamExportService;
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
import de.tum.cit.aet.artemis.assessment.repository.ComplaintRepository;
import de.tum.cit.aet.artemis.assessment.repository.ComplaintResponseRepository;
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
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ActiveExamDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamChecklistDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamConductionCountsDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamScoresDTO;
import de.tum.cit.aet.artemis.exam.dto.StudentExamWithGradeDTO;
import de.tum.cit.aet.artemis.exam.dto.TestExamSolutionGroupDTO;
import de.tum.cit.aet.artemis.exam.dto.detail.StudentExamForDetailDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRepository;
import de.tum.cit.aet.artemis.exam.repository.StudentExamRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.CorrectionRoundResultDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExamGradeScoreDTO;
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
import de.tum.cit.aet.artemis.plagiarism.api.dtos.PlagiarismMapping;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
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
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmittedAnswerCount;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.repository.QuizExerciseRepository;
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

    private final QuizExerciseRepository quizExerciseRepository;

    private final ExamLiveEventsService examLiveEventsService;

    private final ExamRepository examRepository;

    private final StudentExamRepository studentExamRepository;

    private final ComplaintRepository complaintRepository;

    private final ComplaintResponseRepository complaintResponseRepository;

    private final ResultRepository resultRepository;

    private final SubmissionRepository submissionRepository;

    private final TutorLeaderboardService tutorLeaderboardService;

    private final CourseExamExportService courseExamExportService;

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

    @Value("${artemis.course-archives-path}")
    private Path examArchivesDirPath;

    private final QuizQuestionRepository quizQuestionRepository;

    private final TemplateProgrammingExerciseParticipationRepository templateProgrammingExerciseParticipationRepository;

    private final SolutionProgrammingExerciseParticipationRepository solutionProgrammingExerciseParticipationRepository;

    private final Optional<SearchableEntityWeaviateService> searchableItemWeaviateService;

    public ExamService(ExamRepository examRepository, StudentExamRepository studentExamRepository, TutorLeaderboardService tutorLeaderboardService,
            StudentParticipationRepository studentParticipationRepository, ComplaintRepository complaintRepository, ComplaintResponseRepository complaintResponseRepository,
            UserRepository userRepository, ProgrammingExerciseRepository programmingExerciseRepository, QuizExerciseRepository quizExerciseRepository,
            ExamLiveEventsService examLiveEventsService, ResultRepository resultRepository, SubmissionRepository submissionRepository,
            CourseExamExportService courseExamExportService, GradingScaleRepository gradingScaleRepository, Optional<PlagiarismCaseApi> plagiarismCaseApi,
            AuthorizationCheckService authorizationCheckService, BonusService bonusService, ExerciseDeletionService exerciseDeletionService,
            SubmittedAnswerRepository submittedAnswerRepository, AuditEventRepository auditEventRepository, CourseScoreCalculationService courseScoreCalculationService,
            QuizResultService quizResultService, ExerciseRepository exerciseRepository, QuizQuestionRepository quizQuestionRepository,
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
        this.quizExerciseRepository = quizExerciseRepository;
        this.examLiveEventsService = examLiveEventsService;
        this.resultRepository = resultRepository;
        this.submissionRepository = submissionRepository;
        this.tutorLeaderboardService = tutorLeaderboardService;
        this.courseExamExportService = courseExamExportService;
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
        return (studentExam.getExam().isStarted() && Boolean.FALSE.equals(studentExam.isEnded()) && participation instanceof ProgrammingExerciseStudentParticipation)
                || studentExam.areResultsPublishedYet();
    }

    /**
     * Helper method which attaches the result to its participation's latest submission.
     * For direct automatic feedback during the exam conduction for {@link ProgrammingExercise}, we need to attach the results.
     * We also attach the result if the results are already published for the exam or this is a genuine test run.
     * If no suitable Result is found for StudentParticipation, an empty Result set is assigned to prevent LazyInitializationException on future reads.
     * See {@link StudentExam#areResultsPublishedYet}
     *
     * @param studentExam   the given studentExam
     * @param participation the given participation of the student
     * @param audience      the fixed projection selected by the read operation
     */
    private static void setResultIfNecessary(StudentExam studentExam, StudentParticipation participation, ExamReadAudience audience) {
        // Only set the result during the exam for programming exercises (for direct automatic feedback) or after publishing the results
        boolean isStudentAllowedToSeeResult = shouldStudentSeeResult(studentExam, participation);
        Optional<Submission> latestSubmission = participation.findLatestSubmission();

        if (latestSubmission.isPresent()) {
            var lastSubmission = latestSubmission.get();
            if (isStudentAllowedToSeeResult || studentExam.isTestRun() || audience == ExamReadAudience.INSTRUCTOR) {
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

    private static Set<Exercise> getAllExercisesForExam(Exam exam) {
        return getAllExercisesForExamByType(exam, Exercise.class);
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
            return findWithExerciseGroupsAndExercisesAndDetailsByIdElseThrow(examId);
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
                group.exercises().add(new TestExamSolutionGroupDTO.ExerciseReference(row.exerciseId(), row.exerciseTitle(), row.exerciseType()));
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
        QuizExercise quiz = quizExerciseRepository.findWithQuestionsByIdAndExerciseGroup_Exam_Id(exerciseId, examId)
                .orElseThrow(() -> new AccessForbiddenException("This quiz does not belong to the requested exam"));
        return quiz.getQuizQuestions().stream().map(QuizQuestionWithSolutionDTO::of).toList();
    }

    /**
     * Loads an {@link Exam} with its exercise groups, exercises, and exercise-specific details.
     * <p>
     * For quiz exercises, this also loads and attaches their {@link QuizQuestion}s.
     * For programming exercises, this loads and attaches template/solution participations along with
     * the latest {@link Result} for each participation's latest submission.
     *
     * @param examId the id of the exam
     * @return the fully populated exam
     * @throws EntityNotFoundException if the exam does not exist
     */
    private Exam findWithExerciseGroupsAndExercisesAndDetailsByIdElseThrow(long examId) {
        Exam exam = examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(examId);

        Set<QuizExercise> quizExercises = getAllExercisesForExamByType(exam, QuizExercise.class);
        Set<ProgrammingExercise> programmingExercises = getAllExercisesForExamByType(exam, ProgrammingExercise.class);

        populateQuizQuestions(quizExercises);
        populateProgrammingExerciseParticipationsAndResults(programmingExercises);

        return exam;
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

        Set<Long> quizExerciseIds = quizExercises.stream().map(DomainObject::getId).collect(Collectors.toSet());

        Set<QuizQuestion> quizQuestions = quizQuestionRepository.findAllByExerciseIds(quizExerciseIds);

        Map<Long, List<QuizQuestion>> questionsByExerciseId = quizQuestions.stream().filter(q -> q.getExercise() != null && q.getExercise().getId() != null)
                .collect(Collectors.groupingBy(q -> q.getExercise().getId()));

        quizExercises.forEach(qe -> qe.setQuizQuestions(questionsByExerciseId.getOrDefault(qe.getId(), List.of())));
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

        Map<Long, Result> latestTemplateResults = loadLatestResultsBySubmissionIdForParticipations(templateParticipations);
        Map<Long, Result> latestSolutionResults = loadLatestResultsBySubmissionIdForParticipations(solutionParticipations);

        attachResultsToSubmissions(programmingExercises, latestTemplateResults, latestSolutionResults);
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
     * Attaches the latest results to submissions of both template and solution participations.
     */
    private void attachResultsToSubmissions(Set<ProgrammingExercise> programmingExercises, Map<Long, Result> latestTemplateResults, Map<Long, Result> latestSolutionResults) {
        programmingExercises.forEach(ex -> {
            if (ex.getSolutionParticipation() != null && ex.getSolutionParticipation().getSubmissions() != null) {
                ex.getSolutionParticipation().getSubmissions().forEach(sub -> {
                    Result result = latestSolutionResults.get(sub.getId());
                    if (result != null) {
                        sub.setResults(Set.of(result));
                    }
                });
            }
            if (ex.getTemplateParticipation() != null && ex.getTemplateParticipation().getSubmissions() != null) {
                ex.getTemplateParticipation().getSubmissions().forEach(sub -> {
                    Result result = latestTemplateResults.get(sub.getId());
                    if (result != null) {
                        sub.setResults(Set.of(result));
                    }
                });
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

        return resultRepository.findLatestResultsByParticipationIds(participationIds).stream()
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
        return calculateExamScores(examId, false);
    }

    private ExamScoresDTO calculateExamScores(Long examId, boolean latestSubmittedPracticeAttemptsOnly) {
        Exam exam = examRepository.findWithExerciseGroupsAndExercisesByIdOrElseThrow(examId);
        var examGrades = studentParticipationRepository.findGradesByExamId(examId);
        List<QuizSubmittedAnswerCount> submittedAnswerCounts = studentParticipationRepository.findSubmittedAnswerCountForQuizzesInExam(examId);

        Map<Long, Long> exerciseIdToNumberParticipants = examGrades.stream().collect(Collectors.groupingBy(ExamGradeScoreDTO::exerciseId, Collectors.counting()));
        PlagiarismMapping plagiarismMapping = plagiarismCaseApi.map(api -> api.getPlagiarismMappingForExam(exam.getId())).orElse(PlagiarismMapping.empty());
        var exerciseGroups = exam.getExerciseGroups().stream().map(group -> buildExerciseGroupScoreInformation(group, exerciseIdToNumberParticipants))
                .collect(Collectors.toCollection(ArrayList::new));

        // Adding registered student information to DTO
        Set<StudentExam> studentExams = studentExamRepository.findAllWithoutTestRunsWithExercisesByExamId(examId);
        if (latestSubmittedPracticeAttemptsOnly && !exam.getExamMode().isReal()) {
            studentExams = new HashSet<>(latestSubmittedPracticeAttempts(studentExams).values());
        }
        Optional<GradingScale> gradingScale = gradingScaleRepository.findByExamIdWithBonusFrom(examId);
        List<Long> studentIds = studentExams.stream().map(studentExam -> studentExam.getUser().getId()).toList();
        ExamBonusCalculator examBonusCalculator = createExamBonusCalculator(gradingScale, studentIds);

        Map<Long, List<StudentParticipation>> participationsByStudentId = new HashMap<>();

        List<StudentExam> regularStudentExams = studentExams.stream().filter(se -> !se.isTestRun() && se.getExamMode().isReal()).toList();

        if (!regularStudentExams.isEmpty()) {
            var regularStudentIds = regularStudentExams.stream().map(se -> se.getUser().getId()).toList();
            var allExercises = regularStudentExams.stream().flatMap(se -> se.getExercises().stream()).filter(Objects::nonNull).collect(Collectors.toSet());
            List<StudentParticipation> regularParticipations = studentParticipationRepository
                    .findByStudentIdsAndIndividualExercisesWithEagerLatestSubmissionResultIgnoreTestRuns(regularStudentIds, allExercises);
            regularParticipations.forEach(participation -> participation.getStudent()
                    .ifPresent(student -> participationsByStudentId.computeIfAbsent(student.getId(), _ -> new ArrayList<>()).add(participation)));
        }

        var studentResults = new ArrayList<ExamScoresDTO.StudentResultDTO>();
        var gradesByUser = examGrades.stream().collect(Collectors.groupingBy(ExamGradeScoreDTO::userId, Collectors.toSet()));

        // Resolve the participations of every student exam first. A practice exam loads its participations individually,
        // and they have to be part of the preload below as much as the regular ones.
        Map<Long, List<StudentParticipation>> participationsByStudentExamId = new LinkedHashMap<>();
        for (StudentExam studentExam : studentExams) {
            List<StudentParticipation> participations;
            if (studentExam.isTestRun() || !studentExam.getExamMode().isReal()) {
                participations = studentParticipationRepository.findByStudentExamWithEagerLatestSubmissionResult(studentExam, false);
            }
            else {
                participations = participationsByStudentId.getOrDefault(studentExam.getUser().getId(), List.of());
            }
            participationsByStudentExamId.put(studentExam.getId(), participations);
        }

        // The first correction round is reported next to the final score, and the participations above carry only the
        // newest result per submission, which is what the final score is built from. Read the manual results of those
        // submissions once here so the statistic can name the earlier round without widening that fetch.
        Map<Long, List<CorrectionRoundResultDTO>> manualResultsBySubmissionId = loadManualResultsForFirstCorrection(exam, participationsByStudentExamId.values());
        var gradingContext = new ExamGradingContext(exam, gradingScale, true, submittedAnswerCounts, plagiarismMapping, examBonusCalculator, manualResultsBySubmissionId);
        for (StudentExam studentExam : studentExams) {
            var studentGrades = new HashSet<>(gradesByUser.getOrDefault(studentExam.getUser().getId(), Set.of()));
            List<StudentParticipation> participations = participationsByStudentExamId.getOrDefault(studentExam.getId(), List.of());
            var inputs = selectExamResultInputs(studentExam, studentGrades, participations);
            var studentResult = calculateStudentResultWithGrade(studentExam, inputs, participations, gradingContext);
            studentResults.add(studentResult);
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
        // load again from the database because the exam object of the student exam might not have all the properties we need
        var exam = examRepository.findByIdElseThrow(studentExam.getExam().getId());
        var gradingScale = gradingScaleRepository.findByExamIdWithBonusFrom(exam.getId());
        Long studentId = studentExam.getUser().getId();
        List<PlagiarismCase> plagiarismCasesForStudent = plagiarismCaseApi.map(api -> api.findByExamIdAndStudentId(exam.getId(), studentId)).orElse(List.of());
        var plagiarismMapping = PlagiarismMapping.createFromPlagiarismCases(plagiarismCasesForStudent);
        ExamBonusCalculator examBonusCalculator = createExamBonusCalculator(gradingScale, List.of(studentId));
        var participations = studentParticipationRepository.findByStudentExamWithEagerLatestSubmissionResult(studentExam, false);
        var inputs = selectExamResultInputs(studentExam, studentExamGrades, participations);
        var gradingContext = new ExamGradingContext(exam, gradingScale, false, null, plagiarismMapping, examBonusCalculator, Map.of());
        var studentResult = calculateStudentResultWithGrade(studentExam, inputs, participations, gradingContext);
        var maxPoints = calculateMaxPointsSum(inputs.exercises(), exam.getCourse());
        var maxBonusPoints = calculateMaxBonusPointsSum(inputs.exercises(), exam.getCourse());
        var gradingType = gradingScale.map(GradingScale::getGradeType).orElse(null);
        var achievedPointsPerExercise = calculatePointsStudentAchievedInExercises(inputs.grades(), exam.getCourse(), plagiarismMapping);
        return new StudentExamWithGradeDTO(maxPoints, maxBonusPoints, gradingType, StudentExamForDetailDTO.of(studentExam), studentResult, achievedPointsPerExercise,
                inputs.pendingExerciseIds());
    }

    /** Selects exactly the automatically assessed exercises and participations of a practice-exam attempt for every score audience. */
    private ExamResultInputs selectExamResultInputs(StudentExam studentExam, Set<ExamGradeScoreDTO> grades, List<StudentParticipation> participations) {
        var exercises = studentExam.getExercises().stream().filter(Objects::nonNull).toList();
        if (studentExam.getExamMode().isReal()) {
            return new ExamResultInputs(exercises, grades, List.of());
        }
        exercises = exercises.stream()
                .filter(exercise -> exercise instanceof QuizExercise || exercise instanceof ProgrammingExercise && exercise.getAssessmentType() == AssessmentType.AUTOMATIC)
                .toList();
        var participationIds = participations.stream().map(StudentParticipation::getId).collect(Collectors.toSet());
        var exerciseIds = exercises.stream().map(Exercise::getId).collect(Collectors.toSet());
        var programmingExercises = exercises.stream().filter(ProgrammingExercise.class::isInstance).toList();
        var programmingExerciseIds = programmingExercises.stream().map(Exercise::getId).collect(Collectors.toSet());
        var attemptGrades = grades.stream().filter(
                grade -> participationIds.contains(grade.participationId()) && exerciseIds.contains(grade.exerciseId()) && !programmingExerciseIds.contains(grade.exerciseId()))
                .collect(Collectors.toSet());
        var pendingExerciseIds = new ArrayList<Long>();
        for (var exercise : programmingExercises) {
            var participation = exercise.findParticipation(participations);
            var latest = participation != null ? participation.findLatestSubmission().orElse(null) : null;
            if (!(latest instanceof ProgrammingSubmission submission)) {
                continue;
            }
            // The grade projection can precede build completion. Use one loaded result snapshot for both the score
            // and readiness, rather than clearing pending with a newer result while retaining the older projection.
            var completedResult = submission.getLatestCompletedResult();
            if (submission.getSubmissionDate() != null && completedResult != null && Boolean.TRUE.equals(completedResult.isRated()) && completedResult.getScore() != null) {
                attemptGrades.add(new ExamGradeScoreDTO(participation.getId(), studentExam.getUser().getId(), exercise.getId(), completedResult.getScore(), exercise.getMaxPoints(),
                        exercise.getIncludedInOverallScore()));
            }
            if (Boolean.TRUE.equals(submission.isSubmitted()) && submission.getSubmissionDate() != null && !submission.isBuildFailed() && completedResult == null) {
                pendingExerciseIds.add(exercise.getId());
            }
        }
        return new ExamResultInputs(exercises, attemptGrades, pendingExerciseIds);
    }

    private record ExamResultInputs(List<Exercise> exercises, Set<ExamGradeScoreDTO> grades, List<Long> pendingExerciseIds) {
    }

    @Nullable
    private ExamBonusCalculator createExamBonusCalculator(Optional<GradingScale> gradingScale, Collection<Long> studentIds) {
        if (gradingScale.isEmpty() || gradingScale.get().getBonusFrom().isEmpty()) {
            return null;
        }

        GradingScale bonusToGradingScale = gradingScale.get();
        var bonus = bonusToGradingScale.getBonusFrom().stream().findAny().orElseThrow();
        GradingScale sourceGradingScale = bonus.getSourceGradingScale();
        Map<Long, BonusSourceScore> scoresMap = calculateBonusSourceStudentPoints(sourceGradingScale, studentIds);
        String bonusFromTitle = bonus.getSourceGradingScale().getTitle();
        BonusStrategy bonusStrategy = bonus.getBonusToGradingScale().getBonusStrategy();

        double tempSourceReachablePoints = sourceGradingScale.getMaxPoints();
        if (sourceGradingScale.getExam() == null && sourceGradingScale.getCourse() != null) {
            var courseId = sourceGradingScale.getCourse().getId();
            // fetch course with exercises to calculate reachable points
            var exercises = exerciseRepository.findCourseExerciseScoreInformationByCourseId(courseId);
            tempSourceReachablePoints = courseScoreCalculationService.calculateReachablePoints(sourceGradingScale, exercises);
        }
        final double sourceReachablePoints = tempSourceReachablePoints;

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
    private Map<Long, BonusSourceScore> calculateBonusSourceStudentPoints(GradingScale sourceGradingScale, Collection<Long> studentIds) {
        try {
            if (sourceGradingScale.getCourse() != null) {
                var scores = courseScoreCalculationService.calculateCourseScoresForExamBonusSource(sourceGradingScale.getCourse(), sourceGradingScale, studentIds);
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
        if (studentIds.size() == 1) {  // Optimize single student case by filtering in the database.
            Long studentId = studentIds.iterator().next();
            User targetUser = userRepository.findByIdWithAuthoritiesElseThrow(studentId);
            StudentExam studentExam;
            if (!sourceExam.getExamMode().isReal()) {
                var latest = latestSubmittedPracticeAttempts(studentExamRepository.findStudentExamsForPracticeExamsByUserIdAndExamId(studentId, examId)).get(studentId);
                if (latest == null) {
                    return Map.of();
                }
                studentExam = studentExamRepository.findWithExercisesById(latest.getId()).orElseThrow();
            }
            else {
                studentExam = studentExamRepository.findWithExercisesByUserIdAndExamId(targetUser.getId(), examId, IS_TEST_RUN)
                        .orElseThrow(() -> new EntityNotFoundException("No student exam found for examId " + examId + " and userId " + studentId));
            }

            StudentExamWithGradeDTO studentExamWithGradeDTO = getStudentExamGradesForSummary(targetUser, studentExam,
                    authorizationCheckService.isAtLeastInstructorInCourse(sourceExam.getCourse(), targetUser));
            var studentResult = studentExamWithGradeDTO.studentResult();
            return Map.of(studentId, new BonusSourceScore(new BonusSourceResultDTO(studentResult.overallPointsAchieved(), studentResult.mostSeverePlagiarismVerdict(), null, null,
                    Boolean.TRUE.equals(studentResult.submitted())), studentResult.maxPoints()));
        }
        var scores = calculateExamScores(examId, true);
        var studentIdSet = new HashSet<>(studentIds);
        return scores.studentResults().stream().filter(studentResult -> studentIdSet.contains(studentResult.userId()))
                .collect(
                        Collectors
                                .toMap(ExamScoresDTO.StudentResultDTO::userId,
                                        studentResult -> new BonusSourceScore(new BonusSourceResultDTO(studentResult.overallPointsAchieved(),
                                                studentResult.mostSeverePlagiarismVerdict(), null, null, Boolean.TRUE.equals(studentResult.submitted())),
                                                studentResult.maxPoints())));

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
     * Return student exam result, aggregate points, assessment result for a student exam and grade calculations
     * if the exam is assessed.
     * <p>
     * See {@link StudentExamWithGradeDTO} for more explanation.
     *
     * @param targetUser                       the user who submitted the studentExam
     * @param studentExam                      the student exam to be evaluated
     * @param accessingUserIsAtLeastInstructor is passed to decide the access (e.g. for test runs access will be needed regardless of submission or published dates)
     * @return the student exam result with points and grade
     */
    public StudentExamWithGradeDTO getStudentExamGradesForSummary(User targetUser, StudentExam studentExam, boolean accessingUserIsAtLeastInstructor) {
        ExamReadAudience audience = authorizationCheckService.isAtLeastInstructorInCourse(studentExam.getExam().getCourse(), targetUser) ? ExamReadAudience.INSTRUCTOR
                : ExamReadAudience.STUDENT;
        return getStudentExamGradesForSummary(studentExam, accessingUserIsAtLeastInstructor, audience);
    }

    /**
     * Returns the authenticated owner's grades with the fixed student projection and publication policy.
     *
     * @param studentExam the persisted attempt whose ownership and path have been checked
     * @return the owner's result, points and grade
     */
    public StudentExamWithGradeDTO getStudentExamGradesForOwnerSummary(StudentExam studentExam) {
        return getStudentExamGradesForSummary(studentExam, false, ExamReadAudience.STUDENT);
    }

    private StudentExamWithGradeDTO getStudentExamGradesForSummary(StudentExam studentExam, boolean accessingUserIsAtLeastInstructor, ExamReadAudience audience) {
        loadQuizExercisesForStudentExam(studentExam);
        boolean accessToSummaryAlwaysAllowed = studentExam.isTestRun() || accessingUserIsAtLeastInstructor;
        // check that the studentExam has been submitted, otherwise /student-exams/conduction should be used
        if (!Boolean.TRUE.equals(studentExam.isSubmitted()) && !accessToSummaryAlwaysAllowed) {
            throw new AccessForbiddenException(NOT_ALLOWED_TO_ACCESS_THE_GRADE_SUMMARY + "which was NOT submitted!");
        }
        if (!studentExam.areResultsPublishedYet() && !accessToSummaryAlwaysAllowed) {
            throw new AccessForbiddenException(NOT_ALLOWED_TO_ACCESS_THE_GRADE_SUMMARY + "before the release date of results");
        }

        // fetch participations, submissions and results and connect them to the studentExam
        fetchParticipationsSubmissionsAndResultsForExam(studentExam, audience);

        List<StudentParticipation> participations = studentExam.getExercises().stream().filter(Objects::nonNull).flatMap(exercise -> exercise.getStudentParticipations().stream())
                .toList();
        // fetch all submitted answers for quizzes
        submittedAnswerRepository.loadQuizSubmissionsSubmittedAnswers(participations);
        Set<ExamGradeScoreDTO> examGrades;
        if (studentExam.isTestRun()) {
            examGrades = studentParticipationRepository.findGradesByExamIdAndStudentIdForTestRun(studentExam.getExam().getId(), studentExam.getUser().getId());
        }
        else {
            examGrades = studentParticipationRepository.findGradesByExamIdAndStudentId(studentExam.getExam().getId(), studentExam.getUser().getId());
        }

        return calculateStudentResultWithGradeAndPoints(studentExam, examGrades);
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
        Set<Long> quizExerciseIds = studentExam.getExercises().stream().filter(QuizExercise.class::isInstance).map(DomainObject::getId).collect(Collectors.toSet());
        if (quizExerciseIds.isEmpty()) {
            return;
        }
        // One query for every quiz of the student exam instead of one per quiz: each of those was its own transaction
        // round trip, and an exam can contain several quizzes.
        Map<Long, QuizExercise> quizExercisesById = quizExerciseRepository.findWithEagerQuestionsByIdIn(quizExerciseIds).stream()
                .collect(Collectors.toMap(DomainObject::getId, Function.identity()));
        for (int i = 0; i < studentExam.getExercises().size(); i++) {
            var exercise = studentExam.getExercises().get(i);
            if (exercise instanceof QuizExercise) {
                // reload and replace the quiz exercise
                var quizExercise = quizExercisesById.get(exercise.getId());
                if (quizExercise == null) {
                    throw new EntityNotFoundException("QuizExercise", exercise.getId());
                }
                // filter quiz solutions unless they may be revealed: see StudentExam#shouldRevealQuizSolutions
                if (!studentExam.shouldRevealQuizSolutions()) {
                    quizExercise.filterForStudentsDuringQuiz();
                }
                studentExam.getExercises().set(i, quizExercise);
            }
        }
    }

    /**
     * For all exercises from the student exam, fetch participation, submissions & result for the current user.
     *
     * @param studentExam the student exam in question
     * @param audience    the fixed projection selected by the read operation
     */
    public void fetchParticipationsSubmissionsAndResultsForExam(StudentExam studentExam, ExamReadAudience audience) {

        // 1st: fetch participations, with latest submissions and results (a distinction for test runs, real exams and practice exams is done within the following method)
        var participations = studentParticipationRepository.findByStudentExamWithEagerLatestSubmissionResult(studentExam, false);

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

    /**
     * Finds the participation in participations that belongs to the given exercise and filters all unnecessary and sensitive information.
     * This ensures all relevant associations are available.
     * Handles setting the participation results using {@link #setResultIfNecessary(StudentExam, StudentParticipation, ExamReadAudience)}.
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
            exercise.setExampleSolutionPublicationDate(exercise.getExerciseGroup().getExam().getExampleSolutionPublicationDate());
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

            // we might need this information for programming exercises with submission policy
            participation.setSubmissionCount(participation.getSubmissions().size());

            // only loaded the latest submission
            Optional<Submission> optionalLatestSubmission = participation.getSubmissions().stream().findFirst();
            if (optionalLatestSubmission.isPresent()) {
                Submission latestSubmission = optionalLatestSubmission.get();
                latestSubmission.setParticipation(null);
                setResultIfNecessary(studentExam, participation, audience);

                if (exercise instanceof QuizExercise && latestSubmission instanceof QuizSubmission quizSubmission) {
                    // filter quiz solutions when the publishing result date is not set (or when set before the publish result date)
                    quizSubmission.filterForExam(studentExam.shouldRevealQuizSolutions(), audience == ExamReadAudience.INSTRUCTOR);
                }
            }
            // add participation into an array
            exercise.setStudentParticipations(Set.of(participation));
        }
        else {
            // To prevent LazyInitializationException.
            exercise.setStudentParticipations(Set.of());
        }
    }

    /** Exam-wide grading inputs shared by each student's score calculation. */
    private record ExamGradingContext(Exam exam, Optional<GradingScale> gradingScale, boolean calculateFirstCorrectionPoints,
            @Nullable List<QuizSubmittedAnswerCount> quizSubmittedAnswerCounts, PlagiarismMapping plagiarismMapping, @Nullable ExamBonusCalculator examBonusCalculator,
            Map<Long, List<CorrectionRoundResultDTO>> manualResultsBySubmissionId) {
    }

    private record ExamPointTotals(double achievedPoints, double firstCorrectionPoints, Map<Long, ExamScoresDTO.ExerciseResultDTO> exerciseResults) {
    }

    private record ExamGradeOutcome(double score, String grade, String firstCorrectionGrade, boolean passed, @Nullable BonusResultDTO bonus) {
    }

    /** Aggregates exercise points and calculates the grade for the submitted exam attempt. */
    private ExamScoresDTO.StudentResultDTO calculateStudentResultWithGrade(StudentExam studentExam, ExamResultInputs inputs, List<StudentParticipation> participations,
            ExamGradingContext context) {
        User user = studentExam.getUser();
        Double attemptMaxPoints = !studentExam.getExamMode().isReal() ? calculateMaxPointsSum(inputs.exercises(), context.exam().getCourse()) : null;
        Map<Long, ExamScoresDTO.ExerciseResultDTO> exerciseResults = !studentExam.getExamMode().isReal()
                ? buildPracticeAttemptExerciseMetadata(studentExam, participations, context.quizSubmittedAnswerCounts())
                : new HashMap<>();
        if (!Boolean.TRUE.equals(studentExam.isSubmitted())) {
            String grade = context.gradingScale().map(GradingScale::getNoParticipationGradeOrDefault).orElse(GradingScale.DEFAULT_NO_PARTICIPATION_GRADE);
            return unscoredStudentResult(studentExam, exerciseResults, attemptMaxPoints, grade, null);
        }
        if (context.plagiarismMapping().studentHasVerdict(user.getId(), PlagiarismVerdict.PLAGIARISM)) {
            String grade = context.gradingScale().map(GradingScale::getPlagiarismGradeOrDefault).orElse(GradingScale.DEFAULT_PLAGIARISM_GRADE);
            return unscoredStudentResult(studentExam, exerciseResults, attemptMaxPoints, grade, PlagiarismVerdict.PLAGIARISM);
        }
        var plagiarismCases = context.plagiarismMapping().getPlagiarismCasesForStudent(user.getId());
        var points = calculateExamPointTotals(inputs, participations, plagiarismCases, exerciseResults, context, studentExam.isTestRun());
        var grade = calculateExamGrade(studentExam, inputs, points, context);
        PlagiarismVerdict verdict = null;
        if (!plagiarismCases.isEmpty()) {
            verdict = PlagiarismVerdict.findMostSevereVerdict(plagiarismCases.values().stream().map(PlagiarismCase::getVerdict).toList());
        }
        boolean resultsReady = inputs.pendingExerciseIds().isEmpty();
        return new ExamScoresDTO.StudentResultDTO(user.getId(), user.getName(), user.getEmail(), user.getLogin(), user.getRegistrationNumber(), studentExam.isSubmitted(),
                resultsReady ? points.achievedPoints() : null, resultsReady ? grade.score() : null, grade.grade(), grade.firstCorrectionGrade(), grade.passed(),
                points.firstCorrectionPoints(), grade.bonus(), points.exerciseResults(), verdict, attemptMaxPoints);
    }

    private ExamScoresDTO.StudentResultDTO unscoredStudentResult(StudentExam studentExam, Map<Long, ExamScoresDTO.ExerciseResultDTO> exerciseResults,
            @Nullable Double attemptMaxPoints, String grade, @Nullable PlagiarismVerdict verdict) {
        User user = studentExam.getUser();
        return new ExamScoresDTO.StudentResultDTO(user.getId(), user.getName(), user.getEmail(), user.getLogin(), user.getRegistrationNumber(), studentExam.isSubmitted(), 0.0, 0.0,
                grade, grade, false, 0.0, null, !studentExam.getExamMode().isReal() ? exerciseResults : null, verdict, attemptMaxPoints);
    }

    private ExamPointTotals calculateExamPointTotals(ExamResultInputs inputs, List<StudentParticipation> participations, Map<Long, PlagiarismCase> plagiarismCases,
            Map<Long, ExamScoresDTO.ExerciseResultDTO> exerciseResults, ExamGradingContext context, boolean testRun) {
        double achievedPoints = 0.0;
        double firstCorrectionPoints = 0.0;
        for (ExamGradeScoreDTO grade : inputs.grades()) {
            var exerciseId = grade.exerciseId();
            Exercise exercise = inputs.exercises().stream().filter(candidate -> candidate.getId().equals(exerciseId)).findFirst().orElse(null);
            if (exercise == null) {
                continue;
            }
            var participation = exercise.findParticipation(participations);
            PlagiarismCase plagiarismCase = plagiarismCases.get(exerciseId);
            double deduction = plagiarismCase != null ? plagiarismCase.getVerdictPointDeduction() : 0.0;
            if (grade.score() == null) {
                grade = new ExamGradeScoreDTO(grade.participationId(), grade.userId(), grade.exerciseId(), 0.0, grade.maxPoints(), grade.includedInOverallScore());
            }
            double points = calculateAchievedPoints(grade.maxPoints(), grade.score(), context.exam().getCourse(), deduction);
            if (!grade.includedInOverallScore().equals(IncludedInOverallScore.NOT_INCLUDED)) {
                achievedPoints += points;
            }
            if (context.calculateFirstCorrectionPoints()) {
                firstCorrectionPoints += calculateFirstCorrectionPoints(participation, context.exam(), grade, deduction, context.manualResultsBySubmissionId());
            }
            exerciseResults.put(exercise.getExerciseGroup().getId(), buildExerciseResult(exercise, participation, grade, testRun, points, context.quizSubmittedAnswerCounts()));
        }
        return new ExamPointTotals(roundScoreSpecifiedByCourseSettings(achievedPoints, context.exam().getCourse()), firstCorrectionPoints, exerciseResults);
    }

    private ExamScoresDTO.ExerciseResultDTO buildExerciseResult(Exercise exercise, @Nullable StudentParticipation participation, ExamGradeScoreDTO grade, boolean testRun,
            double achievedPoints, @Nullable List<QuizSubmittedAnswerCount> quizSubmittedAnswerCounts) {
        boolean nonEmpty = participation != null && hasNonEmptySubmission(participation.getSubmissions(), exercise);
        if (exercise instanceof QuizExercise && quizSubmittedAnswerCounts != null && participation != null) {
            nonEmpty = hasNonEmptySubmissionInQuiz(participation, quizSubmittedAnswerCounts);
        }
        return new ExamScoresDTO.ExerciseResultDTO(exercise.getId(), exercise.getTitle(), exercise.getMaxPoints(), exerciseResultScore(participation, grade.score(), testRun),
                achievedPoints, nonEmpty);
    }

    private double exerciseResultScore(@Nullable StudentParticipation participation, double gradeScore, boolean testRun) {
        Submission submission = participation != null ? participation.findLatestSubmission().orElse(null) : null;
        Result result = submission != null ? submission.getLatestCompletedResult() : null;
        if (testRun) {
            return gradeScore;
        }
        // Instructor quiz grades can exist before the completion timestamp is set.
        return result != null && result.getScore() != null ? result.getScore() : 0.0;
    }

    private ExamGradeOutcome calculateExamGrade(StudentExam studentExam, ExamResultInputs inputs, ExamPointTotals points, ExamGradingContext context) {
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
    private BonusResultDTO calculateStudentExamBonus(StudentExam studentExam, double achievedPoints, double maxPoints, ExamGradingContext context) {
        if (context.examBonusCalculator() == null) {
            return null;
        }
        GradingScale scale = context.gradingScale().orElseThrow();
        // Apply the bonus on the configured grading scale, then convert back to the attempt's denominator.
        double factor = !studentExam.getExamMode().isReal() ? scale.getMaxPoints() / maxPoints : 1.0;
        BonusResultDTO bonus = context.examBonusCalculator().calculateStudentGradesWithBonus(studentExam.getUser().getId(), achievedPoints * factor);
        if (!studentExam.getExamMode().isReal() && factor > 0 && bonus.finalPoints() != null) {
            return new BonusResultDTO(bonus.bonusStrategy(), bonus.bonusFromTitle(), bonus.studentPointsOfBonusSource(), bonus.bonusGrade(), bonus.finalPoints() / factor,
                    bonus.finalGrade(), bonus.mostSeverePlagiarismVerdict(), bonus.achievedPresentationScore(), bonus.presentationScoreThreshold());
        }
        return bonus;
    }

    /** Keeps practice assignment/submission metadata available even when an exercise has no eligible automatic score. */
    private Map<Long, ExamScoresDTO.ExerciseResultDTO> buildPracticeAttemptExerciseMetadata(StudentExam studentExam, List<StudentParticipation> participations,
            List<QuizSubmittedAnswerCount> quizSubmittedAnswerCounts) {
        Map<Long, ExamScoresDTO.ExerciseResultDTO> metadata = new HashMap<>();
        for (Exercise exercise : studentExam.getExercises()) {
            if (exercise == null) {
                continue;
            }
            var participation = exercise.findParticipation(participations);
            boolean nonEmpty = participation != null && !participation.getSubmissions().isEmpty() && hasNonEmptySubmission(participation.getSubmissions(), exercise);
            if (exercise instanceof QuizExercise && quizSubmittedAnswerCounts != null && participation != null) {
                nonEmpty = hasNonEmptySubmissionInQuiz(participation, quizSubmittedAnswerCounts);
            }
            metadata.put(exercise.getExerciseGroup().getId(),
                    new ExamScoresDTO.ExerciseResultDTO(exercise.getId(), exercise.getTitle(), exercise.getMaxPoints(), null, null, nonEmpty));
        }
        return metadata;
    }

    private boolean hasNonEmptySubmissionInQuiz(StudentParticipation studentParticipation, List<QuizSubmittedAnswerCount> quizSubmittedAnswerCounts) {
        // If an entry is NOT available, it means the quiz submission is empty, i.e.
        // If the participation is not contained in the list, it is empty, i.e. hasNonEmptySubmission is true when the participation is contained

        for (var quizSubmittedAnswerCount : quizSubmittedAnswerCounts) {
            if (quizSubmittedAnswerCount.participationId() == studentParticipation.getId()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads the manual results of the latest submission of every given participation, grouped by submission.
     * <p>
     * Only needed while an exam has two correction rounds, because that is the only case in which the exam scores report
     * a first correction round at all. Returns an empty map otherwise so no query is issued.
     *
     * @param exam                  the exam whose scores are being computed
     * @param participationsPerUser the participations already loaded for the students of that exam
     * @return the manual results per submission id
     */
    private Map<Long, List<CorrectionRoundResultDTO>> loadManualResultsForFirstCorrection(Exam exam, Collection<List<StudentParticipation>> participationsPerUser) {
        if (exam.getNumberOfCorrectionRoundsInExam() != 2) {
            return Map.of();
        }
        Set<Long> latestSubmissionIds = participationsPerUser.stream().flatMap(Collection::stream)
                .map(participation -> participation.getSubmissions().stream().max(Comparator.comparing(DomainObject::getId)).orElse(null)).filter(Objects::nonNull)
                .map(DomainObject::getId).filter(Objects::nonNull).collect(Collectors.toSet());
        if (latestSubmissionIds.isEmpty()) {
            return Map.of();
        }
        return resultRepository.findCorrectionRoundResultsBySubmissionIds(latestSubmissionIds).stream().collect(Collectors.groupingBy(CorrectionRoundResultDTO::submissionId));
    }

    private double calculateFirstCorrectionPoints(StudentParticipation participation, Exam exam, ExamGradeScoreDTO examGrade, double plagiarismPointDeductionPercentage,
            Map<Long, List<CorrectionRoundResultDTO>> manualResultsBySubmissionId) {
        if (exam.getNumberOfCorrectionRoundsInExam() != 2) {
            return 0.0;
        }
        if (examGrade.includedInOverallScore() == IncludedInOverallScore.NOT_INCLUDED) {
            return 0.0;
        }
        if (participation == null) {
            return 0.0;
        }

        Optional<Submission> latestSubmission = participation.getSubmissions().stream().max(Comparator.comparing(DomainObject::getId));
        if (latestSubmission.isEmpty()) {
            return 0.0;
        }

        // Read from the manual results loaded for this purpose. The participations themselves carry only the newest
        // result per submission, which is what the exam score is computed from, so an earlier round is not among them.
        List<CorrectionRoundResultDTO> manualResults = manualResultsBySubmissionId.getOrDefault(latestSubmission.get().getId(), List.of());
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
    private double calculateMaxPointsSum(List<Exercise> exercises, Course course) {
        if (exercises != null) {
            var exercisesIncluded = exercises.stream().filter(exercise -> exercise.getIncludedInOverallScore() == IncludedInOverallScore.INCLUDED_COMPLETELY);
            return roundScoreSpecifiedByCourseSettings(exercisesIncluded.map(Exercise::getMaxPoints).reduce(0.0, Double::sum), course);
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
    private double calculateMaxBonusPointsSum(List<Exercise> exercises, Course course) {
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
    private double calculateMaxBonusPoints(Exercise exercise) {
        return switch (exercise.getIncludedInOverallScore()) {
            case INCLUDED_COMPLETELY -> exercise.getBonusPoints();
            case INCLUDED_AS_BONUS -> exercise.getMaxPoints();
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
            PlagiarismCase plagiarismCase = plagiarismMapping.getPlagiarismCase(grade.userId(), grade.exerciseId());
            double plagiarismPointDeductionPercentage = plagiarismCase != null ? plagiarismCase.getVerdictPointDeduction() : 0.0;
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
                // NOTE: due to performance concerns, this is handled differently, search for quizSubmittedAnswerCounts to find out more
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
        for (ExerciseGroup exerciseGroup : exam.getExerciseGroups()) {
            if (exerciseGroup.getExercises().isEmpty()) {
                throw new BadRequestAlertException("All exercise groups must have at least one exercise", "Exam", "artemisApp.exam.validation.atLeastOneExercisePerExerciseGroup");
            }
        }

        // Check that numberOfExercisesInExam is set
        if (exam.getNumberOfExercisesInExam() == null) {
            throw new BadRequestAlertException("The number of exercises in the exam is not set.", "Exam", "artemisApp.exam.validation.numberOfExercisesInExamNotSet");
        }

        // Check that there are enough exercise groups
        if (exam.getExerciseGroups().size() < exam.getNumberOfExercisesInExam()) {
            throw new BadRequestAlertException("The number of exercise groups is too small", "Exam", "artemisApp.exam.validation.tooFewExerciseGroups");
        }

        // Check that there are not too much mandatory exercise groups
        if (numberOfOptionalExercises < 0) {
            throw new BadRequestAlertException("The number of mandatory exercise groups is too large", "Exam", "artemisApp.exam.validation.tooManyMandatoryExerciseGroups");
        }

        // Ensure that all exercises in an exercise group have the same meaning for the exam score calculation
        for (ExerciseGroup exerciseGroup : exam.getExerciseGroups()) {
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
        for (ExerciseGroup exerciseGroup : exam.getExerciseGroups()) {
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
        Set<ExerciseGroup> mandatoryExerciseGroups = exam.getExerciseGroups().stream().filter(ExerciseGroup::getIsMandatory).collect(Collectors.toSet());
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
        for (ExerciseGroup exerciseGroup : exam.getExerciseGroups()) {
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
     * Gets all statistics for the instructor checklist regarding an exam
     *
     * @param exam         the exam for which to get statistics for
     * @param isInstructor flag indicating if the requesting user is instructor
     * @return a examStatisticsDTO filled with all statistics regarding the exam
     */
    public ExamChecklistDTO getStatsForChecklist(Exam exam, boolean isInstructor) {
        log.debug("getStatsForChecklist invoked for exam {}", exam.getId());
        int numberOfCorrectionRoundsInExam = exam.getNumberOfCorrectionRoundsInExam();
        long start = System.nanoTime();

        List<Long> numberOfComplaintsOpenByExercise = new ArrayList<>();
        List<Long> numberOfComplaintResponsesByExercise = new ArrayList<>();
        List<DueDateStat[]> numberOfAssessmentsFinishedOfCorrectionRoundsByExercise = new ArrayList<>();
        List<Long> numberOfInitializedParticipationsByExercise = new ArrayList<>();
        List<Long> numberOfParticipationsForAssessmentGeneratedByExercise = new ArrayList<>();

        // loop over all exercises and retrieve all needed counts for the properties at once
        var exercises = getAllExercisesForExam(exam);
        exercises.forEach(exercise -> {
            // number of complaints open
            numberOfComplaintsOpenByExercise.add(complaintRepository.countByResultParticipationExerciseIdAndComplaintTypeIgnoreTestRuns(exercise.getId(), ComplaintType.COMPLAINT));

            if (log.isDebugEnabled()) {
                log.debug("StatsTimeLog: number of complaints open done in {} for exercise {}", TimeLogUtil.formatDurationFrom(start), exercise.getId());
            }
            // number of complaints finished
            numberOfComplaintResponsesByExercise
                    .add(complaintResponseRepository.countComplaintResponseByExerciseIdAndComplaintTypeAndSubmittedTimeIsNotNull(exercise.getId(), ComplaintType.COMPLAINT));

            if (log.isDebugEnabled()) {
                log.debug("StatsTimeLog: number of complaints finished done in {} for exercise {}", TimeLogUtil.formatDurationFrom(start), exercise.getId());
            }
            // number of assessments done
            if (numberOfCorrectionRoundsInExam > 0) {
                numberOfAssessmentsFinishedOfCorrectionRoundsByExercise
                        .add(resultRepository.countNumberOfFinishedAssessmentsForExamExerciseForCorrectionRounds(exercise, numberOfCorrectionRoundsInExam));

                if (log.isDebugEnabled()) {
                    log.debug("StatsTimeLog: number of assessments done in {} for exercise {}", TimeLogUtil.formatDurationFrom(start), exercise.getId());
                }
            }

            if (isInstructor) {
                // get number of successfully initialized participations for current exercise and exam
                numberOfInitializedParticipationsByExercise
                        .add(studentParticipationRepository.countInitializedParticipationsByExerciseIdAndExamIdIgnoreTestRuns(exercise.getId(), exam.getId()));
                if (log.isDebugEnabled()) {
                    log.debug("StatsTimeLog: number of generated participations in {} for exercise {}", TimeLogUtil.formatDurationFrom(start), exercise.getId());
                }
            }
            if (!(exercise instanceof QuizExercise || AssessmentType.AUTOMATIC == exercise.getAssessmentType())) {
                numberOfParticipationsForAssessmentGeneratedByExercise.add(submissionRepository.countByExerciseIdSubmittedBeforeDueDateIgnoreTestRuns(exercise.getId()));
            }
        });

        long totalNumberOfComplaints = 0;
        long totalNumberOfComplaintsDone = 0;
        Long[] totalNumberOfAssessmentsFinished = new Long[numberOfCorrectionRoundsInExam];
        long totalNumberOfInitializedParticipations = 0;
        long totalNumberOfParticipationsForAssessment = 0;

        if (isInstructor) {
            // sum up all counts for the different properties
            for (Long numberOfInitialized : numberOfInitializedParticipationsByExercise) {
                totalNumberOfInitializedParticipations += numberOfInitialized != null ? numberOfInitialized : 0;
            }
        }
        // sum up all counts for the different properties
        for (Long numberOfParticipationsForAssessment : numberOfParticipationsForAssessmentGeneratedByExercise) {
            totalNumberOfParticipationsForAssessment += numberOfParticipationsForAssessment != null ? numberOfParticipationsForAssessment : 0;
        }

        for (DueDateStat[] dateStats : numberOfAssessmentsFinishedOfCorrectionRoundsByExercise) {
            for (int i = 0; i < numberOfCorrectionRoundsInExam; i++) {
                if (totalNumberOfAssessmentsFinished[i] == null) {
                    totalNumberOfAssessmentsFinished[i] = 0L;
                }
                totalNumberOfAssessmentsFinished[i] += dateStats[i].inTime();
            }
        }
        for (Long numberOfComplaints : numberOfComplaintsOpenByExercise) {
            totalNumberOfComplaints += numberOfComplaints;
        }
        for (Long numberOfComplaintResponse : numberOfComplaintResponsesByExercise) {
            totalNumberOfComplaintsDone += numberOfComplaintResponse;
        }

        boolean existsUnassessedQuizzes = submissionRepository.existsUnassessedQuizzesByExamId(exam.getId());
        boolean existsUnsubmittedExercises = submissionRepository.existsUnsubmittedExercisesByExamId(exam.getId());

        if (isInstructor) {
            // set number of student exams that have been generated
            long numberOfGeneratedStudentExams = examRepository.countGeneratedStudentExamsByExamWithoutTestRuns(exam.getId());

            if (log.isDebugEnabled()) {
                log.debug("StatsTimeLog: number of generated student exams done in {}", TimeLogUtil.formatDurationFrom(start));
            }

            // set number of test runs
            long numberOfTestRuns = studentExamRepository.countTestRunsByExamId(exam.getId());
            if (log.isDebugEnabled()) {
                log.debug("StatsTimeLog: number of test runs done in {}", TimeLogUtil.formatDurationFrom(start));
            }

            // check if all exercises have been prepared for all students;
            // exercises are only considered prepared if ALL participations are properly initialized
            boolean exercisesPrepared = numberOfGeneratedStudentExams != 0
                    && (exam.getNumberOfExercisesInExam() * numberOfGeneratedStudentExams) == totalNumberOfInitializedParticipations;

            // set started and submitted exam properties
            long numberOfStudentExamsStarted = studentExamRepository.countStudentExamsStartedByExamIdIgnoreTestRuns(exam.getId());
            if (log.isDebugEnabled()) {
                log.debug("StatsTimeLog: number of student exams started done in {}", TimeLogUtil.formatDurationFrom(start));
            }
            long numberOfStudentExamsSubmitted = studentExamRepository.countStudentExamsSubmittedByExamIdIgnoreTestRuns(exam.getId());
            if (log.isDebugEnabled()) {
                log.debug("StatsTimeLog: number of student exams submitted done in {}", TimeLogUtil.formatDurationFrom(start));
            }

            return new ExamChecklistDTO(numberOfGeneratedStudentExams, numberOfTestRuns, Arrays.asList(totalNumberOfAssessmentsFinished), totalNumberOfParticipationsForAssessment,
                    numberOfStudentExamsSubmitted, numberOfStudentExamsStarted, totalNumberOfComplaints, totalNumberOfComplaintsDone, exercisesPrepared, existsUnassessedQuizzes,
                    existsUnsubmittedExercises);

        }

        // For non-instructors, consider what limited information they should receive and adjust accordingly
        return new ExamChecklistDTO(Arrays.asList(totalNumberOfAssessmentsFinished), totalNumberOfParticipationsForAssessment, totalNumberOfComplaints, totalNumberOfComplaintsDone,
                existsUnassessedQuizzes, existsUnsubmittedExercises);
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
        // Evaluate all quizzes for that exercise
        quizExercises.stream().map(Exercise::getId).forEach(quizResultService::evaluateQuiz);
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
     * Sets exam transient properties for different exercise types
     *
     * @param exam - the exam for which we set the properties
     */
    public void setExamProperties(Exam exam) {
        exam.getExerciseGroups().forEach(exerciseGroup -> {
            exerciseGroup.getExercises().forEach(exercise -> {
                // Set transient property for quiz exam exercise if test runs exist
                if (exercise instanceof QuizExercise) {
                    studentParticipationRepository.checkTestRunsExist(exercise);
                }
            });
            // set transient number of participations for each exercise
            studentParticipationRepository.addNumberOfExamExerciseParticipations(exerciseGroup);
        });
        // set transient number of registered users
        examRepository.setNumberOfExamUsersForExams(List.of(exam));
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

        final long numberOfAssessmentLocks = submissionRepository.countLockedSubmissionsByUserIdAndExerciseIds(userRepository.getUserWithAuthorities().getId(), exerciseIds);
        stats.setNumberOfAssessmentLocks(numberOfAssessmentLocks);

        final long totalNumberOfAssessmentLocks = submissionRepository.countLockedSubmissionsByExerciseIds(exerciseIds);
        stats.setTotalNumberOfAssessmentLocks(totalNumberOfAssessmentLocks);

        List<TutorLeaderboardDTO> leaderboardEntries = tutorLeaderboardService.getExamLeaderboard(course, exerciseIds);
        stats.setTutorLeaderboardEntries(leaderboardEntries);
        return stats;
    }

    /**
     * Archives the exam by creating a zip file with student submissions for
     * exercises of the exam.
     *
     * @param exam the exam to archive
     */
    @Async("longRunningJobExecutor")
    public void archiveExam(Exam exam) {
        long start = System.nanoTime();
        SecurityUtils.setAuthorizationObject();

        // Archiving an exam is only possible after the exam is over
        if (ZonedDateTime.now().isBefore(exam.getEndDate())) {
            return;
        }

        // This contains possible errors encountered during the archive process
        List<String> exportErrors = Collections.synchronizedList(new ArrayList<>());

        try {
            // Create exam archives directory if it doesn't exist
            Files.createDirectories(examArchivesDirPath);
            log.info("Created the exam archives directory at {} because it didn't exist.", examArchivesDirPath);

            // Export the exam to the archives directory.
            var archivedExamPath = courseExamExportService.exportExam(exam, examArchivesDirPath, exportErrors);

            // Attach the path to the archive to the exam and save it in the database
            if (archivedExamPath.isPresent()) {
                exam.setExamArchivePath(archivedExamPath.get().getFileName().toString());
                examRepository.saveAndFlush(exam);
            }
        }
        catch (IOException e) {
            var error = "Failed to create exam archives directory " + examArchivesDirPath + ": " + e.getMessage();
            exportErrors.add(error);
            log.info(error);
        }

        log.info("archive exam took {}", TimeLogUtil.formatDurationFrom(start));
    }

    /**
     * Search for all exams fitting a {@link SearchTermPageableSearchDTO search query}. The result is paged,
     * meaning that there is only a predefined portion of the result returned to the user, so that the server doesn't
     * have to send hundreds/thousands of exams if there are that many in Artemis.
     *
     * @param search        The search query defining the search term and the size of the returned page
     * @param user          The user for whom to fetch all available exercises
     * @param withExercises If only exams with exercises should be searched
     * @return A wrapper object containing a list of all found exercises and the total number of pages
     */
    public SearchResultPageDTO<Exam> getAllOnPageWithSize(final SearchTermPageableSearchDTO<String> search, final User user, final boolean withExercises) {
        final var pageable = PageUtil.createDefaultPageRequest(search, PageUtil.ColumnMapping.EXAM);
        final var searchTerm = search.getSearchTerm();
        final Page<Exam> examPage;
        if (authorizationCheckService.isCurrentUserAdminAccessEnabled()) {
            if (withExercises) {
                examPage = examRepository.queryNonEmptyBySearchTermInAllCourses(searchTerm, pageable);
            }
            else {
                examPage = examRepository.queryBySearchTermInAllCourses(searchTerm, pageable);
            }
        }
        else {
            if (withExercises) {
                examPage = examRepository.queryNonEmptyBySearchTermInCoursesWhereInstructor(searchTerm, user.getId(), pageable);
            }
            else {
                examPage = examRepository.queryBySearchTermInCoursesWhereInstructor(searchTerm, user.getId(), pageable);
            }
        }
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
        // Track original working times so we can include them in the notification sent after saving
        var originalWorkingTimes = new HashMap<Long, Integer>();
        for (var studentExam : studentExams) {
            int originalStudentWorkingTime = studentExam.getWorkingTime();
            originalWorkingTimes.put(studentExam.getId(), originalStudentWorkingTime);
            studentExam.setWorkingTime(ExamDateService.projectWorkingTimeAfterDurationChange(originalStudentWorkingTime, originalRegularWorkingTime, workingTimeChange));
        }
        // Important: persist all student exams BEFORE sending WebSocket notifications.
        // The client uses a REST fallback (GET /student-exams/live-events) to recover missed events.
        // If we send WebSocket messages before saving, a client that immediately calls the REST
        // endpoint on receiving the message might not find the event in the database yet.
        studentExamRepository.saveAll(studentExams);

        // Notify students about the working time changes via WebSocket live events
        if (now.isAfter(exam.getVisibleDate())) {
            for (var studentExam : studentExams) {
                int originalStudentWorkingTime = originalWorkingTimes.get(studentExam.getId());
                examLiveEventsService.createAndSendWorkingTimeUpdateEvent(studentExam, studentExam.getWorkingTime(), originalStudentWorkingTime, true);
            }
        }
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
