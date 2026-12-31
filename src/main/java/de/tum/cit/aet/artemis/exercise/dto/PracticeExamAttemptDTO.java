package de.tum.cit.aet.artemis.exercise.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.InitializationState;

/**
 * One previous participation of a student in an exercise of a practice exam.
 *
 * @param exerciseId            the exercise
 * @param participationId       the previous participation
 * @param attempt               the attempt number it occupies
 * @param practiceStudentExamId the student exam that created it, null for older participations, test runs and standalone starts
 * @param initializationState   how far its setup got
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PracticeExamAttemptDTO(long exerciseId, long participationId, int attempt, @Nullable Long practiceStudentExamId, @Nullable InitializationState initializationState) {

    /**
     * @return whether the setup of the participation had completed
     */
    public boolean isAtLeastInitialized() {
        return initializationState != null && InitializationState.statesThatCompleted(InitializationState.INITIALIZED).contains(initializationState);
    }
}
