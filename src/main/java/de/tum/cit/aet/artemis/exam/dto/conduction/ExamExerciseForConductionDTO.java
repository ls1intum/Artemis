package de.tum.cit.aet.artemis.exam.dto.conduction;

import java.util.List;
import java.util.Map;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizQuestion;

/**
 * Polymorphic projection of an {@link Exercise} in the conduction payload. The common fields live in
 * {@link ExamExerciseBaseForConductionDTO}; the per-type fields (only one of which is non-null) are unwrapped so the
 * wire stays flat and byte-compatible with the entity payload the (unchanged) client model deserializes.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamExerciseForConductionDTO(@JsonUnwrapped ExamExerciseBaseForConductionDTO base, @Nullable @JsonUnwrapped QuizExerciseForConductionDTO quizExercise,
        @Nullable @JsonUnwrapped ProgrammingExerciseForConductionDTO programmingExercise, @Nullable @JsonUnwrapped ModelingExerciseForConductionDTO modelingExercise,
        @Nullable @JsonUnwrapped FileUploadExerciseForConductionDTO fileUploadExercise) {

    /**
     * Converts an Exercise into an ExamExerciseForConductionDTO, dispatching on the concrete exercise type for the
     * per-type fields.
     *
     * @param exercise              the exercise to convert (never null; callers filter null elements before mapping)
     * @param includeQuizSolutions  whether a quiz exercise's questions should carry their full solutions ({@code true}
     *                                  only once the student exam's results are published, decided by the summary caller)
     * @param submissionPolicies    the submission policies of programming exercises by exercise id, empty when the response does not report them
     * @param allowFeedbackRequests whether the course allows automatic feedback requests, or null if the response does not report it
     * @return the converted DTO
     */
    public static ExamExerciseForConductionDTO of(Exercise exercise, boolean includeQuizSolutions, Map<Long, SubmissionPolicy> submissionPolicies,
            @Nullable Boolean allowFeedbackRequests) {
        var participations = exercise.getStudentParticipations();
        List<StudentParticipationForConductionDTO> studentParticipations = participations == null || !Hibernate.isInitialized(participations) ? null
                : participations.stream().map(StudentParticipationForConductionDTO::of).toList();
        var quizQuestions = exercise instanceof QuizExercise quiz ? quiz.quizQuestionsIfLoaded() : null;
        return of(ExamExerciseRowDTO.of(exercise), studentParticipations, quizQuestions, includeQuizSolutions, submissionPolicies.get(exercise.getId()), allowFeedbackRequests);
    }

    /**
     * Builds the response from the values of the exercise.
     *
     * @param exercise              the values of the exercise
     * @param studentParticipations the participations of the student, or null if they are not loaded
     * @param quizQuestions         the questions of a quiz, or null if they are not loaded
     * @param includeQuizSolutions  whether the questions should carry their full solutions
     * @param submissionPolicy      the submission policy of a programming exercise, or null if it has none or the response does not report it
     * @param allowFeedbackRequests whether the course allows automatic feedback requests, or null if the response does not report it
     * @return the response
     */
    public static ExamExerciseForConductionDTO of(ExamExerciseRowDTO exercise, @Nullable List<StudentParticipationForConductionDTO> studentParticipations,
            @Nullable List<QuizQuestion> quizQuestions, boolean includeQuizSolutions, @Nullable SubmissionPolicy submissionPolicy, @Nullable Boolean allowFeedbackRequests) {
        // text exercises carry no additional conduction fields beyond the common base
        return new ExamExerciseForConductionDTO(ExamExerciseBaseForConductionDTO.of(exercise, studentParticipations, allowFeedbackRequests),
                exercise.type() == ExerciseType.QUIZ ? QuizExerciseForConductionDTO.of(exercise, quizQuestions, includeQuizSolutions) : null,
                exercise.type() == ExerciseType.PROGRAMMING ? ProgrammingExerciseForConductionDTO.of(exercise, submissionPolicy) : null,
                exercise.type() == ExerciseType.MODELING ? new ModelingExerciseForConductionDTO(exercise.diagramType()) : null,
                exercise.type() == ExerciseType.FILE_UPLOAD ? new FileUploadExerciseForConductionDTO(exercise.filePattern()) : null);
    }
}
