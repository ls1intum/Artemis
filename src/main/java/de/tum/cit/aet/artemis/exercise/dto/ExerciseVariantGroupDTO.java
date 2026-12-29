package de.tum.cit.aet.artemis.exercise.dto;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseVariantGroup;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO returned for an {@link ExerciseVariantGroup}. The {@code exerciseIds} expose the group's current members so the
 * client can render them without serializing the full {@link de.tum.cit.aet.artemis.exercise.domain.Exercise} graph.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExerciseVariantGroupDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String title,
        @Nullable Double maxPoints, @Nullable ZonedDateTime releaseDate, @Nullable ZonedDateTime startDate, @Nullable ZonedDateTime dueDate,
        @Nullable ZonedDateTime assessmentDueDate, @Nullable ZonedDateTime exampleSolutionPublicationDate,
        @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED, description = "Left out if the group has no exercises") @NonNull Set<Long> exerciseIds) {

    public ExerciseVariantGroupDTO(ExerciseVariantGroup group) {
        this(group.getId(), group.getTitle(), group.getMaxPoints(), group.getReleaseDate(), group.getStartDate(), group.getDueDate(), group.getAssessmentDueDate(),
                group.getExampleSolutionPublicationDate(), group.getExercises().stream().map(DomainObject::getId).collect(Collectors.toSet()));
    }

    /** The left join supplies a null exercise ID for an empty group. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record MemberRowDTO(Long id, String title, Double maxPoints, ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate, ZonedDateTime assessmentDueDate,
            ZonedDateTime exampleSolutionPublicationDate, @Nullable Long exerciseId) {
    }

    /**
     * @param rows the group and exercise IDs in query order
     * @return one entry per group, including groups without members
     */
    public static List<ExerciseVariantGroupDTO> fromRows(List<MemberRowDTO> rows) {
        var groups = new LinkedHashMap<Long, ExerciseVariantGroupDTO>();
        for (var row : rows) {
            var group = groups.computeIfAbsent(row.id(), id -> new ExerciseVariantGroupDTO(id, row.title(), row.maxPoints(), row.releaseDate(), row.startDate(), row.dueDate(),
                    row.assessmentDueDate(), row.exampleSolutionPublicationDate(), new HashSet<>()));
            if (row.exerciseId() != null) {
                group.exerciseIds().add(row.exerciseId());
            }
        }
        return List.copyOf(groups.values());
    }
}
