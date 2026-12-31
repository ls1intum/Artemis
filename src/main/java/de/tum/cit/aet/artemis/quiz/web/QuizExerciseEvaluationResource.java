package de.tum.cit.aet.artemis.quiz.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.quiz.repository.QuizExerciseRepository;
import de.tum.cit.aet.artemis.quiz.service.QuizExerciseService;
import de.tum.cit.aet.artemis.quiz.service.QuizResultService;

/**
 * REST controller for evaluating quiz exercises.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.QUIZ_EVALUATION)
@RestController
@RequestMapping("api/quiz/")
public class QuizExerciseEvaluationResource {

    private static final Logger log = LoggerFactory.getLogger(QuizExerciseEvaluationResource.class);

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final QuizResultService quizResultService;

    private final QuizExerciseService quizExerciseService;

    private final QuizExerciseRepository quizExerciseRepository;

    public QuizExerciseEvaluationResource(QuizExerciseService quizExerciseService, QuizExerciseRepository quizExerciseRepository, QuizResultService quizResultService) {
        this.quizExerciseService = quizExerciseService;
        this.quizExerciseRepository = quizExerciseRepository;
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
        if (!quizExerciseService.hasQuizEnded(quizExercise)) {
            return ResponseEntity.badRequest().headers(HeaderUtil.createFailureAlert(applicationName, true, "quizExercise", "quizNotEndedYet", "Quiz hasn't ended yet.")).build();
        }

        quizResultService.evaluateQuiz(quizExerciseId);
        log.debug("Evaluation of quiz exercise {} finished", quizExerciseId);
        return ResponseEntity.ok().build();
    }
}
