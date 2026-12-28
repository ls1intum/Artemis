package de.tum.cit.aet.artemis.lecture.dto;

import java.time.ZonedDateTime;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.lecture.domain.ExerciseUnit;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseUnitDTO(Long id, String name, ZonedDateTime releaseDate, boolean completed, boolean visibleToStudents, Set<CompetencyLinkDTO> competencyLinks,
        ExerciseReferenceDTO exercise, @JsonProperty("type") @Schema(allowableValues = "exercise") String type) implements LectureUnitDTO {

    public ExerciseUnitDTO {
        type = "exercise";
    }

    public static ExerciseUnitDTO of(ExerciseUnit exerciseUnit) {
        return new ExerciseUnitDTO(exerciseUnit.getId(), exerciseUnit.getName(), exerciseUnit.getReleaseDate(), exerciseUnit.isCompleted(), exerciseUnit.isVisibleToStudents(),
                exerciseUnit.getCompetencyLinks().stream().map(CompetencyLinkDTO::of).collect(Collectors.toSet()), ExerciseReferenceDTO.of(exerciseUnit.getExercise()),
                exerciseUnit.getType());
    }

    /** The exercise supplies the unit name and release date. Completion and links are transient on exercise units. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ListRowDTO(Long id, @Nullable Long exerciseId, @Nullable String title, @Nullable ZonedDateTime releaseDate, @Nullable ExerciseType exerciseType,
            @Nullable Long exerciseGroupId) {

        /** Convert the entity class from JPQL TYPE to the exercise type used by the client. */
        public ListRowDTO(Long id, Long exerciseId, String title, ZonedDateTime releaseDate, Class<? extends Exercise> exerciseClass, Long exerciseGroupId) {
            this(id, exerciseId, title, releaseDate, exerciseClass == null ? null : ExerciseType.getExerciseTypeFromClass(exerciseClass), exerciseGroupId);
        }

        /**
         * @param now the time at which to check student visibility
         * @return the unit as returned to lecture editors
         */
        public ExerciseUnitDTO toUnit(ZonedDateTime now) {
            var reference = exerciseId == null ? null : new ExerciseReferenceDTO(exerciseId, title, releaseDate, exerciseType);
            boolean visible = exerciseGroupId == null && (releaseDate == null || releaseDate.isBefore(now));
            return new ExerciseUnitDTO(id, title, releaseDate, false, visible, Set.of(), reference, "exercise");
        }
    }

    @Schema(name = "ExerciseUnitExerciseReferenceDTO")
    @JsonIgnoreProperties(ignoreUnknown = true)
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExerciseReferenceDTO(Long id, String title, ZonedDateTime releaseDate, ExerciseType type) {

        public static ExerciseReferenceDTO of(Exercise exercise) {
            if (exercise == null) {
                return null;
            }
            return new ExerciseReferenceDTO(exercise.getId(), exercise.getTitle(), exercise.getReleaseDate(), exercise.getExerciseType());
        }
    }
}
