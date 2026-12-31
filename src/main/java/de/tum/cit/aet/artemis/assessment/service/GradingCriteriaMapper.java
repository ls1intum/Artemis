package de.tum.cit.aet.artemis.assessment.service;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradingInstructionDTO;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

/** Reconciles rubric DTOs while retaining managed criteria and their feedback references. */
public final class GradingCriteriaMapper {

    /** Length of the columns of the title of a criterion and the grading scale of an instruction */
    private static final int MAX_LENGTH = 255;

    private GradingCriteriaMapper() {
    }

    /**
     * Builds a new rubric with owner references for creation/import, without touching managed state.
     *
     * @param requested requested criteria, absent when no rubric was submitted
     * @param exercise  owner of the new criteria
     * @return new criteria retaining every unpersisted row
     * @throws BadRequestAlertException if a title or a grading scale is too long
     */
    public static Set<GradingCriterion> create(Collection<GradingCriterionDTO> requested, Exercise exercise) {
        Set<GradingCriterion> criteria = GradingCriterionDTO.toEntities(requested);
        checkLengths(criteria);
        criteria.forEach(criterion -> criterion.setExercise(exercise));
        return criteria;
    }

    /**
     * Replaces the contents of the managed collection. Callers decide whether an absent or empty request clears it.
     *
     * @param requested criteria to retain, update or create
     * @param exercise  owner of the criteria, with its stored criteria loaded
     * @throws ConflictException        if a requested id is not among the stored criteria and instructions of the exercise
     * @throws BadRequestAlertException if a title or a grading scale is too long
     */
    public static void replace(Collection<GradingCriterionDTO> requested, Exercise exercise) {
        Set<GradingCriterion> managedCriteria = exercise.ensureGradingCriteriaSet();
        Map<Long, GradingCriterion> existingById = managedCriteria.stream().filter(criterion -> criterion.getId() != null)
                .collect(Collectors.toMap(GradingCriterion::getId, criterion -> criterion, (first, second) -> first));
        checkIdsBelongToExercise(requested, existingById);
        Set<GradingCriterion> updated = new LinkedHashSet<>();
        long position = 0;
        for (GradingCriterionDTO dto : requested) {
            GradingCriterion criterion = dto.id() != null ? existingById.get(dto.id()) : null;
            if (criterion == null) {
                criterion = dto.toEntity();
                criterion.setExercise(exercise);
            }
            else {
                dto.applyTo(criterion);
            }
            criterion.setSortOrder(position++);
            updated.add(criterion);
        }
        checkLengths(updated);
        managedCriteria.clear();
        managedCriteria.addAll(updated);
    }

    /** Without this check, saving the criteria would fail after a re-evaluation has already changed the feedback of the students. */
    private static void checkLengths(Set<GradingCriterion> criteria) {
        boolean tooLong = criteria.stream()
                .flatMap(criterion -> Stream.concat(Stream.of(criterion).map(GradingCriterion::getTitle),
                        criterion.getStructuredGradingInstructions().stream().map(GradingInstruction::getGradingScale)))
                .anyMatch(text -> text != null && text.length() > MAX_LENGTH);
        if (tooLong) {
            throw new BadRequestAlertException("The title of a grading criterion or the grading scale of an instruction is too long.", "gradingCriterion",
                    "gradingCriterionTooLong");
        }
    }

    /**
     * An id the exercise does not have belongs to a row that was deleted in the meantime or to another exercise.
     * Instruction ids are compared across all criteria, as an instruction may move between the criteria of its exercise.
     */
    private static void checkIdsBelongToExercise(Collection<GradingCriterionDTO> requested, Map<Long, GradingCriterion> existingById) {
        Set<Long> existingInstructionIds = existingById.values().stream().flatMap(criterion -> criterion.getStructuredGradingInstructions().stream()).map(GradingInstruction::getId)
                .collect(Collectors.toSet());
        boolean criteriaExist = requested.stream().map(GradingCriterionDTO::id).filter(Objects::nonNull).allMatch(existingById::containsKey);
        boolean instructionsExist = requested.stream().map(GradingCriterionDTO::structuredGradingInstructions).filter(Objects::nonNull).flatMap(List::stream)
                .map(GradingInstructionDTO::id).filter(Objects::nonNull).allMatch(existingInstructionIds::contains);
        if (!criteriaExist || !instructionsExist) {
            // Same status and message as for any other row that is gone when it is saved
            throw new ConflictException("Every grading criterion and instruction must belong to the exercise.", "gradingCriterion", "concurrencyFailure");
        }
    }
}
