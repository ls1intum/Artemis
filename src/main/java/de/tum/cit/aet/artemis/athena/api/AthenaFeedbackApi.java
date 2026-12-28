package de.tum.cit.aet.artemis.athena.api;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.athena.config.AthenaEnabled;
import de.tum.cit.aet.artemis.athena.dto.ModelingFeedbackDTO;
import de.tum.cit.aet.artemis.athena.dto.ProgrammingFeedbackDTO;
import de.tum.cit.aet.artemis.athena.dto.TextFeedbackDTO;
import de.tum.cit.aet.artemis.athena.service.AthenaFeedbackSendingService;
import de.tum.cit.aet.artemis.athena.service.AthenaFeedbackSuggestionsService;
import de.tum.cit.aet.artemis.core.exception.NetworkingException;
import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

@Conditional(AthenaEnabled.class)
@Controller
@Lazy
public class AthenaFeedbackApi extends AbstractAthenaApi {

    private final AthenaFeedbackSendingService athenaFeedbackSendingService;

    private final AthenaFeedbackSuggestionsService athenaFeedbackSuggestionsService;

    public AthenaFeedbackApi(AthenaFeedbackSendingService athenaFeedbackSendingService, AthenaFeedbackSuggestionsService athenaFeedbackSuggestionsService) {
        this.athenaFeedbackSendingService = athenaFeedbackSendingService;
        this.athenaFeedbackSuggestionsService = athenaFeedbackSuggestionsService;
    }

    public List<TextFeedbackDTO> getTextFeedbackSuggestions(TextExercise exercise, CourseAthenaConfigDTO athenaConfig, TextSubmission submission, boolean isGraded,
            @Nullable User user) throws NetworkingException {
        return athenaFeedbackSuggestionsService.getTextFeedbackSuggestions(exercise, athenaConfig, submission, isGraded, user);
    }

    public List<ProgrammingFeedbackDTO> getProgrammingFeedbackSuggestions(ProgrammingExercise exercise, CourseAthenaConfigDTO athenaConfig, ProgrammingSubmission submission,
            boolean isGraded, @Nullable User user) throws NetworkingException {
        return athenaFeedbackSuggestionsService.getProgrammingFeedbackSuggestions(exercise, athenaConfig, submission, isGraded, user);
    }

    public List<ModelingFeedbackDTO> getModelingFeedbackSuggestions(ModelingExercise exercise, CourseAthenaConfigDTO athenaConfig, ModelingSubmission submission, boolean isGraded,
            @Nullable User user) throws NetworkingException {
        return athenaFeedbackSuggestionsService.getModelingFeedbackSuggestions(exercise, athenaConfig, submission, isGraded, user);
    }

    public void checkRateLimitOrThrow(StudentParticipation participation) {
        athenaFeedbackSuggestionsService.checkRateLimitOrThrow(participation);
    }

    public void checkSubmissionHasNoAthenaResultOrThrow(Submission submission) {
        athenaFeedbackSuggestionsService.checkSubmissionHasNoAthenaResultOrThrow(submission);
    }

    public boolean submissionHasAthenaResult(Submission submission) {
        return athenaFeedbackSuggestionsService.submissionHasAthenaResult(submission);
    }

    public void sendFeedback(Exercise exercise, CourseAthenaConfigDTO athenaConfig, Submission submission, List<Feedback> feedbacks) {
        athenaFeedbackSendingService.sendFeedback(exercise, athenaConfig, submission, feedbacks);
    }
}
