package de.tum.cit.aet.artemis.quiz.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.exam.api.ExamDateApi;
import de.tum.cit.aet.artemis.exam.config.ExamApiNotPresentException;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseVersionService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseReEvaluateDTO;
import de.tum.cit.aet.artemis.quiz.repository.QuizExerciseRepository;
import de.tum.cit.aet.artemis.quiz.service.QuizExerciseService;
import de.tum.cit.aet.artemis.quiz.service.QuizResultService;

/**
 * REST controller for evaluating and re-evaluating quiz exercises.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.QUIZ_EVALUATION)
@RestController
@RequestMapping("api/quiz/")
public class QuizExerciseEvaluationResource {

    private static final Logger log = LoggerFactory.getLogger(QuizExerciseEvaluationResource.class);

    private static final String ENTITY_NAME = "quizExercise";

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final QuizResultService quizResultService;

    private final QuizExerciseService quizExerciseService;

    private final ExerciseService exerciseService;

    private final ExerciseVersionService exerciseVersionService;

    private final Optional<ExamDateApi> examDateApi;

    private final QuizExerciseRepository quizExerciseRepository;

    private final UserRepository userRepository;

    public QuizExerciseEvaluationResource(QuizExerciseService quizExerciseService, QuizExerciseRepository quizExerciseRepository, UserRepository userRepository,
            ExerciseService exerciseService, Optional<ExamDateApi> examDateApi, QuizResultService quizResultService, ExerciseVersionService exerciseVersionService) {
        this.quizExerciseService = quizExerciseService;
        this.quizExerciseRepository = quizExerciseRepository;
        this.userRepository = userRepository;
        this.exerciseService = exerciseService;
        this.exerciseVersionService = exerciseVersionService;
        this.examDateApi = examDateApi;
        this.quizResultService = quizResultService;
    }

    /**
     * POST /quiz-exercises/{exerciseId}/evaluate : Evaluate the quiz exercise
     *
     * @param quizExerciseId the id of the quiz exercise
     * @return ResponseEntity void
     */
    @PostMapping("quiz-exercises/{quizExerciseId}/evaluate")
    @EnforceAtLeastInstructorInExercise(resourceIdFieldName = "quizExerciseId")
    public ResponseEntity<Void> evaluateQuizExercise(@PathVariable Long quizExerciseId) {
        log.debug("REST request to evaluate quiz exercise {}", quizExerciseId);
        var quizExercise = quizExerciseRepository.findByIdElseThrow(quizExerciseId);
        if (quizExercise.isPracticeExamExercise()) {
            // a practice exam has no common end: each attempt is evaluated when it is handed in, so evaluating all of them would also score attempts that are still open or
            // abandoned
            return ResponseEntity.badRequest().headers(HeaderUtil.createFailureAlert(applicationName, true, "quizExercise", "quizOfPracticeExam",
                    "Quizzes of practice exams are evaluated when the attempt is handed in.")).build();
        }
        if (!hasQuizEnded(quizExercise)) {
            return ResponseEntity.badRequest().headers(HeaderUtil.createFailureAlert(applicationName, true, "quizExercise", "quizNotEndedYet", "Quiz hasn't ended yet.")).build();
        }

        quizResultService.evaluateQuiz(quizExerciseId);
        log.debug("Evaluation of quiz exercise {} finished", quizExerciseId);
        return ResponseEntity.ok().build();
    }

    /**
     * PUT /quiz-exercises/:quizExerciseId/re-evaluate : Re-evaluates an existing quizExercise.
     * <p>
     * 1. reset disallowed changes and determine whether results must be recalculated
     * 2. save changed quizExercise
     * 3. if flag is set: change results if an answer or a question is set invalid, then notify statistics subscribers.
     *
     * @param quizExerciseId the quiz id for the quiz that should be re-evaluated
     * @param quizExercise   the quizExercise to re-evaluate
     * @param files          the files for drag and drop questions to upload (optional). The original file name must equal the file path of the image in {@code quizExercise}
     * @return the ResponseEntity with status 200 (OK) , or with status 400 (Bad Request) if the quizExercise is not valid, or with
     *         status 500 (Internal Server Error) if the quizExercise couldn't be re-evaluated
     */
    @PutMapping(value = "quiz-exercises/{quizExerciseId}/re-evaluate", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @EnforceAtLeastInstructorInExercise(resourceIdFieldName = "quizExerciseId")
    public ResponseEntity<Void> reEvaluateQuizExercise(@PathVariable Long quizExerciseId, @RequestPart("exercise") @Valid QuizExerciseReEvaluateDTO quizExercise,
            @RequestPart(value = "files", required = false) List<MultipartFile> files) throws IOException {
        log.info("REST request to re-evaluate quiz exercise : {}", quizExerciseId);
        QuizExercise originalQuizExercise = quizExerciseRepository.findByIdWithQuestionsAndBatchesElseThrow(quizExerciseId);

        if (!hasQuizEnded(originalQuizExercise)) {
            if (originalQuizExercise.isExamExercise()) {
                throw new BadRequestAlertException("The exam of the quiz exercise has not ended yet. Re-evaluation is only allowed after an exam has ended.", ENTITY_NAME,
                        "examOfQuizExerciseNotEnded");
            }
            throw new BadRequestAlertException("The quiz exercise has not ended yet. Re-evaluation is only allowed after a quiz has ended.", ENTITY_NAME, "quizExerciseNotEnded");
        }

        var user = userRepository.getUserWithAuthorities();

        List<MultipartFile> nullsafeFiles = files == null ? new ArrayList<>() : files;

        originalQuizExercise = quizExerciseService.reEvaluate(quizExercise, originalQuizExercise, nullsafeFiles);
        exerciseService.logUpdate(originalQuizExercise, originalQuizExercise.getCourseViaExerciseGroupOrCourseMember(), user);

        originalQuizExercise.validateScoreSettings();
        if (quizExercise.categories() != null && originalQuizExercise.isCourseExercise()) {
            exerciseVersionService.createExerciseVersion(originalQuizExercise, user);
        }
        return ResponseEntity.ok().build();
    }

    /**
     * Checks whether the quiz is over. An exam quiz never has a due date of its own: it is over once all students of a real exam have finished their exam, including individual
     * working time extensions.
     *
     * @param quizExercise the quiz exercise to check
     * @return true if the quiz (or, for an exam quiz, the exam of all students) has ended
     */
    private boolean hasQuizEnded(QuizExercise quizExercise) {
        if (!quizExercise.isExamExercise()) {
            return quizExercise.isQuizEnded();
        }
        ExamDateApi api = examDateApi.orElseThrow(() -> new ExamApiNotPresentException(ExamDateApi.class));
        ZonedDateTime latestIndividualExamEndDate = api.getLatestIndividualExamEndDate(quizExercise.getExerciseGroup().getExam());
        return latestIndividualExamEndDate != null && !latestIndividualExamEndDate.isAfter(ZonedDateTime.now());
    }
}
