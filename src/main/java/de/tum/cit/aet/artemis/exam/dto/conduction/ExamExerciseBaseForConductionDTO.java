package de.tum.cit.aet.artemis.exam.dto.conduction;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;

/**
 * Common exercise fields shared by every exam exercise subtype in the conduction payload. The {@code type} discriminator
 * mirrors the {@code @JsonTypeInfo} property on {@link Exercise}, so the (unchanged) client model and the byte-compat
 * oracle tests deserialize each exercise into the correct concrete subtype.
 * <p>
 * The exercise has already been masked (solutions, grading criteria/instructions, build config stripped) before this
 * factory runs, so it is a faithful copy of the masked entity and re-adds no sensitive fields.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamExerciseBaseForConductionDTO(String type, long id, String title, String shortName, Double maxPoints, Double bonusPoints, DifficultyLevel difficulty,
        ExerciseMode mode, boolean teamMode, ExerciseType exerciseType, IncludedInOverallScore includedInOverallScore, String problemStatement, Boolean presentationScoreEnabled,
        boolean secondCorrectionEnabled, boolean allowComplaintsForAutomaticAssessments, @Nullable Boolean allowFeedbackRequests, boolean visibleToStudents,
        ExerciseGroupForConductionDTO exerciseGroup, List<StudentParticipationForConductionDTO> studentParticipations) {

    /**
     * Extracts the common exercise fields of an exam exercise.
     *
     * @param exercise              the values of the exercise
     * @param studentParticipations the participations of the student, or null if they are not loaded
     * @param allowFeedbackRequests whether the course allows automatic feedback requests, or null if the response does not report it
     * @return the common exercise fields
     */
    public static ExamExerciseBaseForConductionDTO of(ExamExerciseRowDTO exercise, @Nullable List<StudentParticipationForConductionDTO> studentParticipations,
            @Nullable Boolean allowFeedbackRequests) {
        return new ExamExerciseBaseForConductionDTO(exercise.type().getValue(), exercise.id(), exercise.title(), exercise.shortName(), exercise.maxPoints(), exercise.bonusPoints(),
                exercise.difficulty(), exercise.mode(), exercise.mode() == ExerciseMode.TEAM, exercise.type(), exercise.includedInOverallScore(), exercise.problemStatement(),
                exercise.presentationScoreEnabled(), exercise.secondCorrectionEnabled(), exercise.allowComplaintsForAutomaticAssessments(), allowFeedbackRequests,
                exercise.visibleToStudents(), exercise.exerciseGroup(), studentParticipations);
    }
}
