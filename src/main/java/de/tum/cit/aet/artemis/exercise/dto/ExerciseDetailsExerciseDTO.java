package de.tum.cit.aet.artemis.exercise.dto;

import java.util.List;
import java.util.Set;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import de.tum.cit.aet.artemis.course.dto.CourseAthenaConfigDTO;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.programming.domain.BuildTimeWindow;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;
import de.tum.cit.aet.artemis.programming.dto.SubmissionPolicyDTO;
import de.tum.cit.aet.artemis.programming.dto.UpdateProgrammingExerciseBuildConfigDTO;
import de.tum.cit.aet.artemis.quiz.domain.QuizBatch;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.dto.QuizBatchWithPasswordDTO;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The exercise of the student exercise details page: the exercise as the other exercise pages read it, plus what the
 * details route adds for the requesting user.
 * <p>
 * {@code exercise} is unwrapped, so the wire carries its components at the top level, exactly where the entity put
 * them.
 *
 * @param exercise                      the exercise, already filtered for the requesting user
 * @param studentAssignedTeamId         the team the requesting user belongs to, for team exercises
 * @param studentAssignedTeamIdComputed whether the team of the requesting user was looked up, so that the page can tell "no team" from "not a team exercise"
 * @param submissionPolicy              the submission policy, for programming exercises
 * @param buildConfig                   for programming exercises with a build time window, the part of the build configuration that students read: only that window
 * @param quizBatches                   the batch of the requesting user, for quiz exercises
 * @param studentParticipations         the participations of the requesting user with their submissions and visible results
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseDetailsExerciseDTO(@JsonUnwrapped ExerciseResponseDTO exercise, @Nullable Long studentAssignedTeamId,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean studentAssignedTeamIdComputed, @Nullable SubmissionPolicyDTO submissionPolicy,
        @Nullable UpdateProgrammingExerciseBuildConfigDTO buildConfig, @Nullable List<QuizBatchWithPasswordDTO> quizBatches,
        @Nullable List<DetailedParticipationDTO> studentParticipations) {

    /**
     * Maps a filtered exercise with the requesting student’s participation details.
     *
     * @param exercise              the exercise to map
     * @param athenaConfig          the Athena settings of the course the exercise belongs to
     * @param studentAssignedTeamId the team of the requesting student in a team exercise, null without a team
     * @param buildTimeWindow       the build time window of a programming exercise, null if there is none or the exercise is of another type
     * @param submissionPolicy      the submission policy of a programming exercise, null if there is none or the exercise is of another type
     * @param studentParticipations the current student’s attempts and visible results
     * @return the exercise as the details page reads it
     */
    public static ExerciseDetailsExerciseDTO of(Exercise exercise, CourseAthenaConfigDTO athenaConfig, @Nullable Long studentAssignedTeamId,
            @Nullable BuildTimeWindow buildTimeWindow, @Nullable SubmissionPolicy submissionPolicy, List<DetailedParticipationDTO> studentParticipations) {
        List<QuizBatchWithPasswordDTO> quizBatches = null;
        if (exercise instanceof QuizExercise quizExercise) {
            Set<QuizBatch> batches = quizExercise.getQuizBatches();
            quizBatches = batches != null && Hibernate.isInitialized(batches) ? batches.stream().map(QuizBatchWithPasswordDTO::of).toList() : null;
        }
        return new ExerciseDetailsExerciseDTO(ExerciseResponseDTO.of(exercise, null, athenaConfig, null), studentAssignedTeamId, exercise.isTeamMode(),
                SubmissionPolicyDTO.of(submissionPolicy), UpdateProgrammingExerciseBuildConfigDTO.ofBuildTimeWindow(buildTimeWindow), quizBatches, studentParticipations);
    }
}
