package de.tum.cit.aet.artemis.programming.dto;

import java.util.List;
import java.util.Set;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;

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
     * Maps what is loaded of the collections and participations of an exercise. Nothing is loaded for it.
     *
     * @param exercise the exercise
     * @return the loaded collections and participations, null for each one that is not loaded
     */
    public static ProgrammingExerciseRelationsDTO of(ProgrammingExercise exercise) {
        // A list, not a set: the export projection nulls the criterion and instruction ids, and GradingCriterionDTO is
        // a record with value equality, so a set would merge two stored criteria that only differ by id and silently
        // drop a rubric row.
        List<GradingCriterionDTO> gradingCriteria = GradingCriterionDTO.ofAllIfInitialized(exercise.getGradingCriteria());

        List<AuxiliaryRepositoryDTO> auxiliaryRepositories = null;
        if (exercise.getAuxiliaryRepositories() != null && Hibernate.isInitialized(exercise.getAuxiliaryRepositories())) {
            auxiliaryRepositories = exercise.getAuxiliaryRepositories().stream().map(AuxiliaryRepositoryDTO::of).toList();
        }

        List<ProgrammingExerciseStudentParticipationDTO> studentParticipations = null;
        if (exercise.getStudentParticipations() != null && Hibernate.isInitialized(exercise.getStudentParticipations())) {
            // The nested exercise is left null on purpose: it is this very exercise (cycle break).
            studentParticipations = exercise.getStudentParticipations().stream().filter(ProgrammingExerciseStudentParticipation.class::isInstance)
                    .map(ProgrammingExerciseStudentParticipation.class::cast).map(ProgrammingExerciseStudentParticipationDTO::of).toList();
        }

        return new ProgrammingExerciseRelationsDTO(copyCategories(exercise), gradingCriteria, CompetencyLinkDTO.ofAllIfInitialized(exercise.getCompetencyLinks()),
                auxiliaryRepositories, TemplateSolutionParticipationDTO.ofTemplate(exercise.getLoadedTemplateParticipation()),
                TemplateSolutionParticipationDTO.ofSolution(exercise.getLoadedSolutionParticipation()), studentParticipations);
    }

    /**
     * Copies the exercise categories into a detached set. {@code categories} is a LAZY {@code @ElementCollection}:
     * the live Hibernate collection must never be stored in a record, because a {@code toString()} after the session
     * closed would throw.
     *
     * @param exercise the exercise being mapped
     * @return a copy of the categories, or {@code null} when they are not loaded
     */
    static Set<String> copyCategories(ProgrammingExercise exercise) {
        if (exercise.getCategories() == null || !Hibernate.isInitialized(exercise.getCategories())) {
            return null;
        }
        return Set.copyOf(exercise.getCategories());
    }

    /**
     * @param newAuxiliaryRepositories the auxiliary repositories to report
     * @return a copy with these auxiliary repositories
     */
    public ProgrammingExerciseRelationsDTO withAuxiliaryRepositories(List<AuxiliaryRepositoryDTO> newAuxiliaryRepositories) {
        return new ProgrammingExerciseRelationsDTO(categories, gradingCriteria, competencyLinks, newAuxiliaryRepositories, templateParticipation, solutionParticipation,
                studentParticipations);
    }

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
