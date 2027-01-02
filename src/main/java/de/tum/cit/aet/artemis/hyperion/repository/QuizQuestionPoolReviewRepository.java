package de.tum.cit.aet.artemis.hyperion.repository;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolEditSourceDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemUserDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolReviewStatusDTO;

/** Edits, reviews and attribution for {@link QuizQuestionPoolItemRepository}. */
@Lazy
@Repository
@Conditional(HyperionEnabled.class)
@NoRepositoryBean
public interface QuizQuestionPoolReviewRepository {

    @Query("""
            SELECT item.state, item.accepted, item.reviewState, item.materialChanged, item.version
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId AND item.id = :questionId
            """)
    Optional<QuizQuestionPoolReviewStatusDTO> findReviewStatus(long courseId, long questionId);

    @Query("""
            SELECT item.state, item.accepted, item.version, item.question, item.originalQuestion, item.editedAt, item.materialChanged, item.testedLines
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId AND item.id = :questionId
            """)
    Optional<QuizQuestionPoolEditSourceDTO> findEditSource(long courseId, long questionId);

    /**
     * Excluding a question clears its review. Including it again requires a fresh review in courses that require one.
     *
     * @param itemId the item
     * @param now    the time of the decision
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.reviewState = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState.EXCLUDED, item.reviewerId = NULL, item.reviewedAt = NULL,
                item.updatedAt = :now
            WHERE item.id = :itemId
            """)
    int exclude(@Param("itemId") long itemId, @Param("now") ZonedDateTime now);

    /**
     * Returns an excluded question to the pool without restoring its review.
     *
     * @param itemId the item
     * @param now    the time of the decision
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.reviewState = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState.PENDING, item.updatedAt = :now
            WHERE item.id = :itemId
            """)
    int includeAgain(@Param("itemId") long itemId, @Param("now") ZonedDateTime now);

    /**
     * Records a review of the displayed version unless the question is excluded. A later edit clears the review without conflicting with it.
     *
     * @param itemId     the item
     * @param version    the item's version as the reviewer saw it
     * @param reviewerId the reviewer
     * @param now        the time of the review
     * @return 1 when the mark was stored, 0 when the item is excluded, changed or no longer exists
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.reviewerId = :reviewerId, item.reviewedAt = :now, item.updatedAt = :now
            WHERE item.id = :itemId AND item.version = :version
                AND item.reviewState <> de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState.EXCLUDED
            """)
    int markReviewed(@Param("itemId") long itemId, @Param("version") long version, @Param("reviewerId") long reviewerId, @Param("now") ZonedDateTime now);

    /**
     * Confirms an outdated question for the current material and discards obsolete line references.
     * The original of an edited question stays outdated so reverting the edit restores the warning.
     *
     * @param itemId     the item
     * @param version    the item's version as the reviewer saw it, when it was marked as written for earlier material
     * @param reviewerId the reviewer
     * @param now        the time of the review
     * @return 1 when the mark was stored, 0 when the item is excluded, changed or no longer exists
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.reviewerId = :reviewerId, item.reviewedAt = :now, item.materialChanged = FALSE, item.testedLines = NULL,
                item.originalMaterialChanged = CASE WHEN item.editedAt IS NULL THEN FALSE ELSE item.originalMaterialChanged END, item.updatedAt = :now
            WHERE item.id = :itemId AND item.version = :version
                AND item.reviewState <> de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState.EXCLUDED
            """)
    int markReviewedForCurrentMaterial(@Param("itemId") long itemId, @Param("version") long version, @Param("reviewerId") long reviewerId, @Param("now") ZonedDateTime now);

    /**
     * Clears the review time and reviewer together.
     *
     * @param itemId the item
     * @param now    the update time
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.reviewerId = NULL, item.reviewedAt = NULL, item.updatedAt = :now
            WHERE item.id = :itemId
            """)
    int clearReview(@Param("itemId") long itemId, @Param("now") ZonedDateTime now);

    /**
     * Omits items with no known reviewer, including migrated approvals and reviews by deleted accounts.
     *
     * @param itemIds the items
     * @return one entry per item whose reviewer is known
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemUserDTO(item.id, reviewer.firstName, reviewer.lastName, reviewer.login)
            FROM QuizQuestionPoolItem item
                JOIN User reviewer ON reviewer.id = item.reviewerId
            WHERE item.id IN :itemIds
                AND item.reviewedAt IS NOT NULL
                AND reviewer.deleted = FALSE
            """)
    List<QuizQuestionPoolItemUserDTO> findReviewersByItemIds(@Param("itemIds") Collection<Long> itemIds);

    /**
     * Maps question ids to the names of known reviewers for one page.
     *
     * @param itemIds the items
     * @return the reviewer's name by item id, for every item whose reviewer is known
     */
    default Map<Long, String> findReviewerNamesPerItem(Collection<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        return findReviewersByItemIds(itemIds).stream().collect(Collectors.toMap(QuizQuestionPoolItemUserDTO::itemId, QuizQuestionPoolItemUserDTO::name, (first, second) -> first));
    }

    /**
     * Returns the last editor of each edited item unless their account was deleted.
     *
     * @param itemIds the items
     * @return one entry per item whose editor is known
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemUserDTO(item.id, editor.firstName, editor.lastName, editor.login)
            FROM QuizQuestionPoolItem item
                JOIN User editor ON editor.id = item.editorId
            WHERE item.id IN :itemIds
                AND item.editedAt IS NOT NULL
                AND editor.deleted = FALSE
            """)
    List<QuizQuestionPoolItemUserDTO> findEditorsByItemIds(@Param("itemIds") Collection<Long> itemIds);

    /**
     * Maps question ids to the names of known editors for one page.
     *
     * @param itemIds the items
     * @return the editor's name by item id, for every item whose editor is known
     */
    default Map<Long, String> findEditorNamesPerItem(Collection<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        return findEditorsByItemIds(itemIds).stream().collect(Collectors.toMap(QuizQuestionPoolItemUserDTO::itemId, QuizQuestionPoolItemUserDTO::name, (first, second) -> first));
    }

    /**
     * Keeps edited, reviewed and already outdated questions when the material changes.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @return the number of deleted items
     */
    @Modifying
    @Transactional // ok because of the delete
    @Query("""
            DELETE FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId AND item.lectureUnitId = :lectureUnitId AND item.editedAt IS NULL AND item.reviewedAt IS NULL AND item.materialChanged = FALSE
            """)
    int deleteUneditedUnreviewedByLectureUnit(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId);

    /**
     * After {@link #deleteUneditedUnreviewedByLectureUnit}, flag retained questions and their originals as outdated.
     * Clear reviews of the previous material and increment the version to reject stale edits, reverts and reviews.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param now           the update time
     * @return the number of questions kept
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.materialChanged = TRUE, item.originalMaterialChanged = TRUE, item.reviewerId = NULL, item.reviewedAt = NULL, item.updatedAt = :now,
                item.version = item.version + 1
            WHERE item.course.id = :courseId AND item.lectureUnitId = :lectureUnitId
            """)
    int markMaterialChangedOfRemainingItems(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId, @Param("now") ZonedDateTime now);

    /**
     * Saves an edit against the current material and clears the previous review. The first edit saves the generated original for reversion.
     * Returns zero if the question changed or was removed since the editor opened it.
     *
     * @param itemId           the item
     * @param version          the item's version as the caller read it
     * @param question         the edited question
     * @param originalQuestion the question as generated and accepted: the stored question on the first edit, the stored original on later ones
     * @param testedLines      the lines the question tests, {@code null} when they belong to earlier material
     * @param editorId         the editor or instructor who saved the edit
     * @param now              the time of the edit
     * @return 1 when the edit was stored, 0 when the item had changed or no longer exists
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.question = :question, item.originalQuestion = :originalQuestion, item.testedLines = :testedLines, item.editedAt = :now, item.editorId = :editorId,
                item.materialChanged = FALSE, item.reviewerId = NULL, item.reviewedAt = NULL, item.updatedAt = :now, item.version = item.version + 1
            WHERE item.id = :itemId AND item.version = :version
            """)
    int updateEditedQuestion(@Param("itemId") long itemId, @Param("version") long version, @Param("question") GeneratedQuizQuestionDTO question,
            @Param("originalQuestion") GeneratedQuizQuestionDTO originalQuestion, @Param("testedLines") @Nullable List<String> testedLines, @Param("editorId") long editorId,
            @Param("now") ZonedDateTime now);

    /**
     * Restores the original question and its material status, clearing the editor and the review of the edited version.
     * Returns zero if the question changed or was removed since the editor opened it.
     *
     * @param itemId           the item
     * @param version          the item's version as the caller read it
     * @param originalQuestion the stored original question
     * @param now              the update time
     * @return 1 when the original was restored, 0 when the item had changed or no longer exists
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.question = :originalQuestion, item.originalQuestion = NULL, item.editedAt = NULL, item.editorId = NULL,
                item.materialChanged = item.originalMaterialChanged, item.reviewerId = NULL, item.reviewedAt = NULL, item.updatedAt = :now,
                item.version = item.version + 1
            WHERE item.id = :itemId AND item.version = :version
            """)
    int revertEditedQuestion(@Param("itemId") long itemId, @Param("version") long version, @Param("originalQuestion") GeneratedQuizQuestionDTO originalQuestion,
            @Param("now") ZonedDateTime now);
}
