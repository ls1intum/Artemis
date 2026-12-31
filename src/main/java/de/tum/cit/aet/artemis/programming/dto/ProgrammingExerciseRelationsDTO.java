package de.tum.cit.aet.artemis.programming.dto;

import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO;

/**
 * The collections and participations of a programming exercise that a response shows next to the {@link ProgrammingExerciseDetailsDTO}. Everything that is not loaded is null and
 * missing in the response, while an empty collection was loaded.
 *
 * @param categories            the categories as JSON-encoded strings
 * @param gradingCriteria       the grading criteria in the order of the instructor
 * @param competencyLinks       the linked competencies
 * @param auxiliaryRepositories the auxiliary repositories, oldest first
 * @param templateParticipation the template participation
 * @param solutionParticipation the solution participation
 * @param studentParticipations the student participations
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ProgrammingExerciseRelationsDTO(@Nullable Set<String> categories, @Nullable List<GradingCriterionDTO> gradingCriteria,
        @Nullable Set<CompetencyLinkDTO> competencyLinks, @Nullable List<AuxiliaryRepositoryDTO> auxiliaryRepositories,
        @Nullable TemplateSolutionParticipationDTO templateParticipation, @Nullable TemplateSolutionParticipationDTO solutionParticipation,
        @Nullable List<ProgrammingExerciseStudentParticipationDTO> studentParticipations) {

    /** For the exercise nested in a participation, which shows none of them. */
    public static final ProgrammingExerciseRelationsDTO NONE = new ProgrammingExerciseRelationsDTO(null, null, null, null, null, null, null);

    /**
     * Leaves out what another instance must not get: the ids of the rows, because it creates its own, and all work of students. The student participations are not loaded for
     * an export today, so leaving them out only protects a later caller with more data.
     *
     * @return a copy for the exercise details file of an export
     */
    public ProgrammingExerciseRelationsDTO forExport() {
        return new ProgrammingExerciseRelationsDTO(categories, gradingCriteria == null ? null : gradingCriteria.stream().map(GradingCriterionDTO::withoutIds).toList(),
                competencyLinks, auxiliaryRepositories == null ? null : auxiliaryRepositories.stream().map(AuxiliaryRepositoryDTO::withoutId).toList(),
                templateParticipation == null ? null : templateParticipation.forExport(), solutionParticipation == null ? null : solutionParticipation.forExport(), null);
    }
}
