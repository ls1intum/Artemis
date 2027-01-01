package de.tum.cit.aet.artemis.quiz.dto.participation;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.hibernate.Hibernate;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.question.QuizQuestionWithSolutionDTO;
import de.tum.cit.aet.artemis.quiz.dto.result.ResultAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.submission.QuizSubmissionAfterEvaluationDTO;
import de.tum.cit.aet.artemis.quiz.dto.submittedanswer.SubmittedAnswerAfterEvaluationDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;

@Schema(requiredProperties = { "quizQuestionsType" })
@SchemaProperty(name = "quizQuestionsType", schema = @Schema(type = "string", allowableValues = { "after-quiz-end" }, defaultValue = "after-quiz-end"))
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentQuizParticipationWithSolutionsDTO(@JsonUnwrapped StudentQuizParticipationBaseDTO studentQuizParticipationBaseDTO, QuizExerciseWithSolutionDTO exercise,
        Set<QuizSubmissionAfterEvaluationDTO> submissions,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED, allowableValues = StudentQuizParticipationDTO.AFTER_QUIZ_END, defaultValue = StudentQuizParticipationDTO.AFTER_QUIZ_END) String quizQuestionsType)
        implements StudentQuizParticipationDTO {

    /**
     * Only the graded submission and its new result belong in the live notification.
     *
     * @param participation the student receiving this notification
     * @param result        the committed result
     * @param exercise      the shared quiz and solutions
     * @param questions     the same solutions indexed by question ID
     * @return the personalized live participation
     */
    public static StudentQuizParticipationWithSolutionsDTO forLiveResult(StudentParticipation participation, Result result, QuizExerciseWithSolutionDTO exercise,
            Map<Long, QuizQuestionWithSolutionDTO> questions) {
        var submission = QuizSubmissionAfterEvaluationDTO.of((QuizSubmission) result.getSubmission(), List.of(ResultAfterEvaluationDTO.of(result)),
                answer -> SubmittedAnswerAfterEvaluationDTO.of(answer, questions.get(answer.getQuizQuestion().getId())));
        return of(participation, exercise, submission);
    }

    /**
     * @param participation the participation of the student
     * @param exercise      the quiz and its solutions
     * @param submission    the only submission to include
     * @return the participation with this submission
     */
    public static StudentQuizParticipationWithSolutionsDTO of(StudentParticipation participation, QuizExerciseWithSolutionDTO exercise,
            QuizSubmissionAfterEvaluationDTO submission) {
        return new StudentQuizParticipationWithSolutionsDTO(StudentQuizParticipationBaseDTO.of(participation), exercise, Set.of(submission),
                StudentQuizParticipationDTO.AFTER_QUIZ_END);
    }

    /**
     * Creates a StudentQuizParticipationWithSolutionsDTO object from a StudentParticipation object.
     *
     * @param studentParticipation the StudentParticipation object
     * @return the created StudentQuizParticipationWithSolutionsDTO object
     */
    public static StudentQuizParticipationWithSolutionsDTO of(final StudentParticipation studentParticipation) {
        Exercise participationExercise = studentParticipation.getExercise();
        Set<Submission> submissions = studentParticipation.getSubmissions();
        if (!(participationExercise instanceof QuizExercise quizExercise)) {
            // Return null if the exercise is not a QuizExercise
            return null;
        }

        if (!Hibernate.isInitialized(submissions) || submissions == null) {
            submissions = Set.of();
        }
        submissions = submissions.stream().filter(submission -> submission instanceof QuizSubmission).collect(Collectors.toSet());

        Set<QuizSubmissionAfterEvaluationDTO> submissionsAfterEvaluation = submissions.stream().map(submission -> (QuizSubmission) submission)
                .map(QuizSubmissionAfterEvaluationDTO::of).collect(Collectors.toSet());

        return new StudentQuizParticipationWithSolutionsDTO(StudentQuizParticipationBaseDTO.of(studentParticipation), QuizExerciseWithSolutionDTO.of(quizExercise),
                submissionsAfterEvaluation, StudentQuizParticipationDTO.AFTER_QUIZ_END);
    }

}
