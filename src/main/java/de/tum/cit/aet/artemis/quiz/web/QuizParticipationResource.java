package de.tum.cit.aet.artemis.quiz.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.InternalServerErrorException;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastStudentInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationAuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.service.ParticipationService;
import de.tum.cit.aet.artemis.quiz.domain.QuizBatch;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.participation.StudentQuizParticipationDTO;
import de.tum.cit.aet.artemis.quiz.dto.participation.StudentQuizParticipationWithQuestionsDTO;
import de.tum.cit.aet.artemis.quiz.dto.participation.StudentQuizParticipationWithSolutionsDTO;
import de.tum.cit.aet.artemis.quiz.dto.participation.StudentQuizParticipationWithoutQuestionsDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.result.ResultAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.result.ResultOfSubmissionDTO;
import de.tum.cit.aet.artemis.quiz.dto.submission.QuizSubmissionAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.repository.QuizExerciseRepository;
import de.tum.cit.aet.artemis.quiz.repository.QuizSubmissionRepository;
import de.tum.cit.aet.artemis.quiz.service.QuizBatchService;

/**
 * REST controller for managing quiz participations.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.QUIZ_LIVE)
@RestController
@RequestMapping("api/quiz/")
public class QuizParticipationResource {

    private static final Logger log = LoggerFactory.getLogger(QuizParticipationResource.class);

    private final QuizExerciseRepository quizExerciseRepository;

    private final ParticipationService participationService;

    private final UserRepository userRepository;

    private final QuizSubmissionRepository quizSubmissionRepository;

    private final QuizBatchService quizBatchService;

    private final StudentParticipationRepository studentParticipationRepository;

    private final ParticipationAuthorizationCheckService participationAuthCheckService;

    public QuizParticipationResource(QuizExerciseRepository quizExerciseRepository, ParticipationService participationService, UserRepository userRepository,
            QuizSubmissionRepository quizSubmissionRepository, QuizBatchService quizBatchService, StudentParticipationRepository studentParticipationRepository,
            ParticipationAuthorizationCheckService participationAuthCheckService) {
        this.quizExerciseRepository = quizExerciseRepository;
        this.participationService = participationService;
        this.userRepository = userRepository;
        this.quizSubmissionRepository = quizSubmissionRepository;
        this.quizBatchService = quizBatchService;
        this.studentParticipationRepository = studentParticipationRepository;
        this.participationAuthCheckService = participationAuthCheckService;
    }

    /**
     * POST /quiz-exercises/{exerciseId}/start-participation : start the quiz exercise participation
     * TODO: This endpoint is also called when viewing the result of a quiz exercise.
     * TODO: This does not make any sense, as the participation is already started.
     *
     * @param exerciseId the id of the quiz exercise
     * @return The created participation
     */
    @PostMapping("quiz-exercises/{exerciseId}/start-participation")
    @EnforceAtLeastStudentInExercise
    public ResponseEntity<StudentQuizParticipationDTO> startParticipation(@PathVariable Long exerciseId) {
        log.debug("REST request to start quiz exercise participation : {}", exerciseId);
        User user = userRepository.getUserWithAuthorities();

        // With multiple batches, the regular lookup must honor the student's previous assignment.
        var waitingQuiz = quizExerciseRepository.findSynchronizedCourseQuizWithBatch(exerciseId).filter(quiz -> quiz.getQuizBatches().size() <= 1)
                .filter(QuizParticipationResource::isWaitingForStart);
        if (waitingQuiz.isPresent()) {
            QuizExercise quiz = waitingQuiz.get();
            checkQuizStartAllowed(quiz);
            var batch = quizBatchService.getOrCreateSynchronizedQuizBatch(quiz);
            quiz.setQuizBatches(Set.of(batch));
            var participation = participationService.tryStartWaitingQuiz(quiz, user).orElseGet(() -> startWithSubmission(quiz, user));
            // A scheduled start can pass during initialization. Only the waiting room can use this question-free snapshot.
            if (isWaitingForStart(quiz)) {
                return ResponseEntity.ok(StudentQuizParticipationWithoutQuestionsDTO.of(participation));
            }
        }

        // Decide whether to show solutions from the same quiz that supplies the questions.
        QuizExercise exercise = quizExerciseRepository.findByIdWithQuestionsElseThrow(exerciseId);
        checkQuizStartAllowed(exercise);
        var quizBatch = quizBatchService.getQuizBatchTimingForStudent(exercise, user.getLogin());
        exercise.setQuizBatches(quizBatch.stream().collect(Collectors.toSet()));
        StudentParticipation participation = startWithSubmission(exercise, user);

        StudentQuizParticipationDTO responseDTO;
        if (exercise.isQuizEnded()) {
            responseDTO = StudentQuizParticipationWithSolutionsDTO.of(participation);
        }
        else if (quizBatch.isPresent() && quizBatch.get().isStarted()) {
            responseDTO = StudentQuizParticipationWithQuestionsDTO.of(participation);
        }
        else {
            responseDTO = StudentQuizParticipationWithoutQuestionsDTO.of(participation);
        }

        if (responseDTO == null) {
            throw new InternalServerErrorException("Error starting quiz participation");
        }
        return new ResponseEntity<>(responseDTO, HttpStatus.OK);
    }

    private static boolean isWaitingForStart(QuizExercise quiz) {
        return !quiz.isQuizEnded() && quiz.getQuizBatches().stream().noneMatch(QuizBatch::isStarted);
    }

    private static void checkQuizStartAllowed(QuizExercise exercise) {
        if (exercise.isExamExercise()) {
            throw new BadRequestAlertException("The participation in a quiz of an exam is started through the exam", "quizExercise", "examQuizNotStartable");
        }

        if (exercise.getReleaseDate() != null && exercise.getReleaseDate().isAfter(ZonedDateTime.now())) {
            throw new AccessForbiddenException("Students cannot start an exercise before the release date");
        }
    }

    private StudentParticipation startWithSubmission(QuizExercise exercise, User user) {
        StudentParticipation participation = participationService.startExercise(exercise, user, true);

        var entry = quizSubmissionRepository.findQuizEntry(participation.getId()).getFirst();
        QuizSubmission submission = entry.submission();
        Result result = entry.result() == null ? new Result() : entry.result();
        submission.setResults(Set.of(result));
        participation.setSubmissions(Set.of(submission));
        participation.setExercise(exercise);
        return participation;
    }

    /**
     * GET /quiz-exercises/{exerciseId}/participations/{participationId}/result : get the result of a quiz participation.
     * When submissionId is provided, loads that specific submission; otherwise loads the most recent one.
     *
     * @param exerciseId      the id of the quiz exercise
     * @param participationId the id of the participation to retrieve the result for
     * @param submissionId    optional id of a specific submission to view
     * @return the ResponseEntity with status 200 (OK) and the participation with result
     */
    @GetMapping("quiz-exercises/{exerciseId}/participations/{participationId}/result")
    @EnforceAtLeastStudentInExercise
    public ResponseEntity<StudentQuizParticipationDTO> getParticipationResult(@PathVariable Long exerciseId, @PathVariable Long participationId,
            @RequestParam(required = false) Long submissionId) {
        log.debug("REST request to get quiz participation result : exerciseId={}, participationId={}, submissionId={}", exerciseId, participationId, submissionId);
        QuizExercise exercise = quizExerciseRepository.findByIdWithQuestionsElseThrow(exerciseId);

        if (!exercise.isQuizEnded()) {
            throw new AccessForbiddenException("Quiz results are only available after the quiz has ended");
        }

        StudentParticipation participation = studentParticipationRepository.findByIdWithResultsElseThrow(participationId);
        participationAuthCheckService.checkCanAccessParticipationElseThrow(participation);

        if (!exercise.getId().equals(participation.getExercise().getId())) {
            throw new BadRequestAlertException("The participation does not belong to the specified exercise", "participation", "exerciseMismatch");
        }

        // Practice participations use unrated results (rated = false); graded participations use rated results.
        // The original code only searched for rated=true results, so practice attempts never returned a valid
        // result, leaving the quiz question view without any correctness indicators.
        boolean isPractice = participation.isTestRun();

        QuizExerciseWithSolutionDTO exerciseDTO = QuizExerciseWithSolutionDTO.of(exercise);
        QuizSubmissionAfterEvaluationDTO submissionDTO;
        if (submissionId != null) {
            QuizSubmission submission = quizSubmissionRepository.findWithEagerResultAndFeedbackById(submissionId)
                    .orElseThrow(() -> new BadRequestAlertException("No quiz submission found with id " + submissionId, "quizSubmission", "notFound"));
            if (!participationId.equals(submission.getParticipation().getId())) {
                throw new BadRequestAlertException("The submission does not belong to the specified participation", "quizSubmission", "participationMismatch");
            }
            Result result;
            if (isPractice) {
                // Practice results are unrated — do not filter by isRated().
                result = submission.getResults().stream().max(Comparator.comparing(Result::getCompletionDate)).orElse(new Result());
            }
            else {
                result = submission.getResults().stream().filter(Result::isRated).max(Comparator.comparing(Result::getCompletionDate)).orElse(new Result());
            }
            submissionDTO = QuizSubmissionAfterEvaluationDTO.of(submission, List.of(ResultAfterEvaluationDTO.of(result)), SubmittedAnswerAfterEvaluationDTO::of);
        }
        else {
            // Practice results are unrated; find the most recent result regardless of the rated flag.
            var latest = quizSubmissionRepository.findLatestEvaluation(participationId, isPractice);
            // Without a result, the oldest submission, like in every other request of the student
            long shownSubmissionId = latest.map(ResultOfSubmissionDTO::submissionId)
                    .orElseGet(() -> quizSubmissionRepository.findOldestIdByParticipationId(participationId).orElseThrow());
            var result = latest.map(ResultOfSubmissionDTO::result).orElseGet(() -> ResultAfterEvaluationDTO.of(new Result()));
            submissionDTO = quizSubmissionRepository.findEvaluatedById(shownSubmissionId).orElseThrow().toSubmission(result,
                    loadEvaluatedAnswers(shownSubmissionId, exercise, exerciseDTO));
        }
        return ResponseEntity.ok(StudentQuizParticipationWithSolutionsDTO.of(participation, exerciseDTO, submissionDTO));
    }

    private Set<SubmittedAnswerAfterEvaluationDTO> loadEvaluatedAnswers(long submissionId, QuizExercise exercise, QuizExerciseWithSolutionDTO exerciseDTO) {
        Map<Long, QuizQuestion> questions = exercise.getQuizQuestions().stream().collect(Collectors.toMap(QuizQuestion::getId, Function.identity()));
        Map<Long, QuizQuestionWithSolutionDTO> solutions = exerciseDTO.quizQuestions().stream()
                .collect(Collectors.toMap(question -> question.quizQuestionBaseDTO().id(), Function.identity()));
        return quizSubmissionRepository.findSubmittedAnswersBySubmissionId(submissionId).stream()
                .map(answer -> SubmittedAnswerAfterEvaluationDTO.of(answer, questions.get(answer.questionId()), solutions.get(answer.questionId()))).collect(Collectors.toSet());
    }

}
