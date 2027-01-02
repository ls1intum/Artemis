package de.tum.cit.aet.artemis.assessment.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.StoredFeedbackDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

/**
 * Spring Data JPA repository for the Feedback entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface FeedbackRepository extends ArtemisJpaRepository<Feedback, Long> {

    List<Feedback> findByResult(Result result);

    /**
     * Selects the stored feedback of results with the grading instructions used for it. Long texts are not read.
     *
     * @param resultIds the ids of the results
     * @return the feedback, ordered by id
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.StoredFeedbackDTO(f.result.id, i.gradingCriterion.id, f.id, f.text, f.detailText, f.hasLongFeedbackText, f.reference,
                f.credits, f.positive, f.type, f.visibility, f.severity, i.id, i.credits, i.gradingScale, i.instructionDescription, i.feedback, i.usageCount)
            FROM Feedback f
                LEFT JOIN f.gradingInstruction i
            WHERE f.result.id IN :resultIds
            ORDER BY f.id
            """)
    List<StoredFeedbackDTO> findStoredByResultIds(@Param("resultIds") Collection<Long> resultIds);

    /**
     * Deletes the feedback of a result. The database deletes the long feedback texts ({@code ON DELETE CASCADE}) and keeps the text blocks without their feedback
     * ({@code ON DELETE SET NULL}).
     *
     * @param resultId the id of the result
     */
    @Modifying
    @Transactional // ok because of delete
    @Query("""
            DELETE FROM Feedback feedback
            WHERE feedback.result.id = :resultId
            """)
    void deleteByResult_Id(@Param("resultId") long resultId);

    @Query("""
            SELECT feedback
            FROM Feedback feedback
            WHERE feedback.gradingInstruction.id IN :gradingInstructionsIds
            """)
    List<Feedback> findFeedbackByGradingInstructionIds(@Param("gradingInstructionsIds") List<Long> gradingInstructionsIds);

    @Query("""
            SELECT COUNT(*) > 0
            FROM Feedback feedback
            WHERE feedback.gradingInstruction.id IN :gradingInstructionsIds
            """)
    boolean hasFeedbackFromGradingInstructionIds(@Param("gradingInstructionsIds") List<Long> gradingInstructionsIds);

    /**
     * Save the given feedback elements to the database in case they are not yet connected to a result
     *
     * @param feedbackList the feedback items that should be saved
     * @return all elements of the original list with the saved feedback items (i.e. the ones without result) having an id now.
     */
    default List<Feedback> saveFeedbacks(List<Feedback> feedbackList) {
        List<Feedback> updatedFeedbackList = new ArrayList<>();
        for (var feedback : feedbackList) {
            if (feedback.getResult() == null) {
                // only save feedback not yet connected to a result
                updatedFeedbackList.add(save(feedback));
            }
            else {
                updatedFeedbackList.add(feedback);
            }
        }
        return updatedFeedbackList;
    }

    /**
     * Given the grading criteria, collects each sub grading instructions in a list.
     * Then, find all feedback that matches with the grading instructions ids
     *
     * @param gradingCriteria The grading criteria belongs to exercise in a specific course
     * @return list including feedback entries which are associated with the grading instructions
     */
    default List<Feedback> findFeedbackByExerciseGradingCriteria(Set<GradingCriterion> gradingCriteria) {
        if (gradingCriteria == null || gradingCriteria.isEmpty()) {
            return List.of();
        }
        List<Long> gradingInstructionsIds = gradingCriteria.stream().flatMap(gradingCriterion -> gradingCriterion.getStructuredGradingInstructions().stream())
                .map(GradingInstruction::getId).toList();
        return findFeedbackByGradingInstructionIds(gradingInstructionsIds);
    }

    /**
     * Given the grading criteria, this method checks if any criteria
     * is used in some feedback.
     *
     * @param gradingCriteria The grading criteria belongs to exercise in a specific course
     * @return true if any grading criteria gets used in any feedback
     */
    default boolean hasFeedbackByExerciseGradingCriteria(Set<GradingCriterion> gradingCriteria) {
        if (gradingCriteria == null || gradingCriteria.isEmpty()) {
            return false;
        }
        List<Long> gradingInstructionsIds = gradingCriteria.stream().flatMap(gradingCriterion -> gradingCriterion.getStructuredGradingInstructions().stream())
                .map(GradingInstruction::getId).toList();
        return hasFeedbackFromGradingInstructionIds(gradingInstructionsIds);
    }
}
