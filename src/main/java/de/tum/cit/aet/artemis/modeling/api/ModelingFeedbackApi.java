package de.tum.cit.aet.artemis.modeling.api;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.modeling.config.ModelingEnabled;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.service.ModelingExerciseFeedbackService;

/**
 * API for modeling feedback operations.
 */
@Conditional(ModelingEnabled.class)
@Controller
@Lazy
public class ModelingFeedbackApi extends AbstractModelingApi {

    private final ModelingExerciseFeedbackService modelingExerciseFeedbackService;

    public ModelingFeedbackApi(ModelingExerciseFeedbackService modelingExerciseFeedbackService) {
        this.modelingExerciseFeedbackService = modelingExerciseFeedbackService;
    }

    /**
     * Handles the request for generating non-graded feedback for a modeling exercise.
     *
     * @param participation    the student participation associated with the exercise
     * @param modelingExercise the modeling exercise object
     * @param athenaConfig     the Athena settings of the course the exercise belongs to
     * @return the updated student participation
     */
    public StudentParticipation handleNonGradedFeedbackRequest(StudentParticipation participation, ModelingExercise modelingExercise, CourseAthenaConfigDTO athenaConfig) {
        return modelingExerciseFeedbackService.handleNonGradedFeedbackRequest(participation, modelingExercise, athenaConfig);
    }

    /**
     * Triggers automatic Athena feedback for a modeling exercise submission inside a practice exam. Soft-skips instead
     * of throwing when Athena is unavailable, the submission is empty or already has an Athena result.
     *
     * @param participation    the student participation associated with the modeling exercise
     * @param modelingExercise the modeling exercise
     * @param athenaConfig     the Athena settings of the course the exam belongs to
     * @param submission       the submission that was validated as eligible for feedback
     */
    public void generateAutomaticFeedbackForPracticeExamAsync(StudentParticipation participation, ModelingExercise modelingExercise, CourseAthenaConfigDTO athenaConfig,
            Submission submission) {
        modelingExerciseFeedbackService.generateAutomaticFeedbackForPracticeExamAsync(participation, modelingExercise, athenaConfig, submission);
    }
}
