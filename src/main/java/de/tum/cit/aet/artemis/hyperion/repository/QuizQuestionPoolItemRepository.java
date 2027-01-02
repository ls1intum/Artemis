package de.tum.cit.aet.artemis.hyperion.repository;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCellCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolDrawDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolEditSourceDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemCompetencyDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemRowDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemUnitCompetencyDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemUserDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPendingUnitDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPracticeDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolQuestionSectionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolReviewStatusDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionCandidateDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolStateCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolTestedLinesDTO;

/**
 * Spring Data repository for the quiz question pool.
 * <p>
 * Claims name the state and the version they expect, and every write increments the version, so a worker whose claim another
 * node released as stale and took over cannot overwrite the newer state. A model call that outlasts the stale-claim age can still
 * be repeated by the node that took the item over; the earlier worker's result is then discarded.
 */
@Lazy
@Repository
@Conditional(HyperionEnabled.class)
public interface QuizQuestionPoolItemRepository extends ArtemisJpaRepository<QuizQuestionPoolItem, Long> {

    // Pool questions draw on the original PDF. Only use it when the student download serves the same file.
    String VISIBLE_PRACTICE_ITEMS = """
            FROM QuizQuestionPoolItem item
                JOIN LectureUnit lu ON lu.id = item.lectureUnitId
                LEFT JOIN Attachment attachment ON attachment.attachmentVideoUnit.id = lu.id
                LEFT JOIN Slide restrictedSlide ON restrictedSlide.attachmentVideoUnit.id = lu.id AND restrictedSlide.superseded = FALSE
                AND (restrictedSlide.hidden IS NOT NULL
                        OR COALESCE(restrictedSlide.attachmentVersion, -1) <> COALESCE(attachment.version, -1)
                        OR COALESCE(restrictedSlide.attachmentSha256Hash, '') <> COALESCE(attachment.sha256Hash, ''))
            WHERE item.course.id = :courseId AND lu.lecture.course.id = :courseId
                AND (lu.releaseDate IS NULL OR lu.releaseDate <= CURRENT_TIMESTAMP)
                AND (attachment.releaseDate IS NULL OR attachment.releaseDate <= CURRENT_TIMESTAMP)
                AND attachment.studentVersion IS NULL
                AND restrictedSlide.id IS NULL
            """;

    /**
     * The condition under which a question belongs to the pool, whether it is in use or not, such as when an instructor excluded it or, while
     * its course uses only reviewed questions, nobody marked it as reviewed: the filter judged it and
     * accepted it, which includes a question it repaired, and it has a question. Questions the filter rejected and questions still being
     * generated or judged stay stored but are not part of the pool.
     */
    String IN_POOL = """
                AND item.state = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.FILTERED
                AND item.accepted = TRUE
                AND item.question IS NOT NULL
            """;

    String REVIEW_POLICY = """
                AND (item.reviewedAt IS NOT NULL OR NOT EXISTS (SELECT settings.courseId FROM HyperionCourseSettingsEntity settings
                    WHERE settings.courseId = item.course.id AND settings.onlyReviewedQuestions = TRUE))
            """;

    /**
     * The condition under which a pool question is used, in student practice and in quizzes: it belongs to the pool (see {@link #IN_POOL}),
     * no instructor excluded it and, while its course uses only reviewed questions ({@code onlyReviewedQuestions} of its Hyperion settings), an
     * instructor marked it as reviewed. A course without a settings row uses every question, as its default settings say. An instructor's edit
     * replaces the question that is used. A change of a unit's material deletes the unit's questions, except those an instructor edited or
     * reviewed, which stay marked as written for the earlier material until an instructor reviews, edits or deletes them.
     */
    String IN_USE = IN_POOL + """
                AND item.reviewState <> de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionReviewState.EXCLUDED
            """ + REVIEW_POLICY;

    String PRACTICE_ELIGIBLE_ITEMS = VISIBLE_PRACTICE_ITEMS + IN_USE;

    /**
     * The condition under which an item assesses at least one of the competencies {@code :competencyIds}, unless {@code :anyCompetency} lifts
     * the restriction, and belongs to one of the lecture units {@code :lectureUnitIds}, unless {@code :anyLectureUnit} lifts it. A lifted
     * restriction takes {@code null} for its list, so that no query binds an empty list.
     */
    String MATCHES_FILTERS = """
                AND (:anyCompetency = TRUE OR EXISTS (SELECT competency FROM QuizQuestionPoolItem owner JOIN owner.competencyIds competency
                    WHERE owner.id = item.id AND competency IN :competencyIds))
                AND (:anyLectureUnit = TRUE OR item.lectureUnitId IN :lectureUnitIds)
            """;

    String ITEM_ROW = """
            SELECT item.id, item.lectureUnitId, item.language, item.questionType, item.difficulty, item.reviewState, item.testedLines, item.question, item.generatorModel,
                item.judgeModel, item.updatedAt, item.reviewedAt, item.editedAt, item.materialChanged, item.version
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
            """;

    @Query(ITEM_ROW + " AND item.id IN :ids" + IN_USE)
    List<QuizQuestionPoolItemRowDTO> findDrawnItems(long courseId, Collection<Long> ids);

    @Query(ITEM_ROW + " AND item.id = :questionId")
    Optional<QuizQuestionPoolItemRowDTO> findItemRow(long courseId, long questionId);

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

    boolean existsByCourseIdAndId(long courseId, long questionId);

    /**
     * Returns one page of the questions of a course's pool (see {@link #IN_POOL}), in use or not, in pool order: those that assess at least
     * one of the given competencies and belong to one of the given lecture units. An empty collection restricts nothing.
     *
     * @param courseId       the course
     * @param competencyIds  the competencies of which a question assesses at least one, or none for every competency
     * @param lectureUnitIds the lecture units to one of which a question belongs, or none for every lecture unit
     * @param pageable       the page to return
     * @return the page
     */
    default Page<QuizQuestionPoolItemRowDTO> findPoolPageForCourse(long courseId, Collection<Long> competencyIds, Collection<Long> lectureUnitIds, Pageable pageable) {
        return findPoolPageMatchingFilters(courseId, competencyIds.isEmpty(), nullIfEmpty(competencyIds), lectureUnitIds.isEmpty(), nullIfEmpty(lectureUnitIds), pageable);
    }

    /**
     * Returns one page of the questions of a course's pool (see {@link #IN_POOL}) that match the filters (see {@link #MATCHES_FILTERS}), in pool
     * order.
     *
     * @param courseId       the course
     * @param anyCompetency  whether every competency matches
     * @param competencyIds  the competencies of which a question assesses at least one, or {@code null} when every competency matches
     * @param anyLectureUnit whether every lecture unit matches
     * @param lectureUnitIds the lecture units to one of which a question belongs, or {@code null} when every lecture unit matches
     * @param pageable       the page to return
     * @return the page
     */
    @Query(value = ITEM_ROW + MATCHES_FILTERS + IN_POOL + """
            ORDER BY item.lectureUnitId, item.language, item.questionType, item.difficulty, item.itemIndex
            """, countQuery = """
            SELECT COUNT(item)
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
            """ + MATCHES_FILTERS + IN_POOL)
    Page<QuizQuestionPoolItemRowDTO> findPoolPageMatchingFilters(@Param("courseId") long courseId, @Param("anyCompetency") boolean anyCompetency,
            @Param("competencyIds") @Nullable Collection<Long> competencyIds, @Param("anyLectureUnit") boolean anyLectureUnit,
            @Param("lectureUnitIds") @Nullable Collection<Long> lectureUnitIds, Pageable pageable);

    /** The ids, or {@code null} for none, so that a query binds no empty list. */
    private static @Nullable Collection<Long> nullIfEmpty(Collection<Long> ids) {
        return ids.isEmpty() ? null : ids;
    }

    /**
     * Finds lightweight candidate metadata for all items of a course that are eligible for adaptive practice quizzing: items in use (see
     * {@link #IN_USE}) whose source material is fully visible to students.
     * Selects only ID, competency ID, and difficulty to avoid loading full question JSON for candidates that are not sampled. A question
     * that assesses several competencies is a candidate once, under the competency with the lowest id.
     *
     * @param courseId the course ID
     * @return the list of lightweight practice-eligible candidate DTOs
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO(item.id,
                (SELECT MIN(competency) FROM QuizQuestionPoolItem owner JOIN owner.competencyIds competency WHERE owner.id = item.id), item.difficulty)
            """ + PRACTICE_ELIGIBLE_ITEMS + """
            ORDER BY item.lectureUnitId, item.difficulty, item.itemIndex
            """)
    List<QuizQuestionPoolCandidateDTO> findAllPracticeEligibleCandidatesByCourseId(@Param("courseId") long courseId);

    /**
     * Checks readiness without loading question contents.
     *
     * @param courseId the course being practised
     * @return whether the pool contains an eligible question
     */
    @Query("SELECT EXISTS (" + PRACTICE_ELIGIBLE_ITEMS + ")")
    boolean hasPracticeEligibleQuestions(@Param("courseId") long courseId);

    /**
     * @param courseId the course being practised
     * @param itemIds  the items allocated to a practice session
     * @return the items still eligible to serve to the student
     */
    @Query("""
            SELECT item.id, item.question
            """ + PRACTICE_ELIGIBLE_ITEMS + """
                AND item.id IN :itemIds
            """)
    List<QuizQuestionPoolPracticeDTO> findPracticeEligibleItemsById(@Param("courseId") long courseId, @Param("itemIds") Collection<Long> itemIds);

    /**
     * @param courseId the course being practised
     * @param itemIds  the questions in a completed session
     * @return the retained pool items whose material is still visible to the student
     */
    @Query("""
            SELECT item.id, item.question
            """ + VISIBLE_PRACTICE_ITEMS + REVIEW_POLICY + """
                AND item.id IN :itemIds
            """)
    List<QuizQuestionPoolPracticeDTO> findVisiblePracticeItemsById(@Param("courseId") long courseId, @Param("itemIds") Collection<Long> itemIds);

    /**
     * Deletes every item of a course.
     *
     * @param courseId the course
     * @return the number of deleted items
     */
    @Modifying
    @Transactional // ok because of the delete
    @Query("""
            DELETE FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
            """)
    int deleteAllForCourse(@Param("courseId") long courseId);

    /**
     * Finds the items of a course, in every state, that assess at least one of the given competencies, including items that also assess others,
     * and belong to one of the given lecture units. An empty collection restricts nothing. A bulk delete cannot select them itself: it removes
     * the items' competencies before the items, after which no item assesses the competencies any more.
     *
     * @param courseId       the course
     * @param competencyIds  the competencies of which an item assesses at least one, or none for every competency
     * @param lectureUnitIds the lecture units to one of which an item belongs, or none for every lecture unit
     * @return the ids of the items
     */
    default List<Long> findIdsForCourse(long courseId, Collection<Long> competencyIds, Collection<Long> lectureUnitIds) {
        return findIdsMatchingFilters(courseId, competencyIds.isEmpty(), nullIfEmpty(competencyIds), lectureUnitIds.isEmpty(), nullIfEmpty(lectureUnitIds));
    }

    /**
     * Finds the items of a course, in every state, that match the filters (see {@link #MATCHES_FILTERS}).
     *
     * @param courseId       the course
     * @param anyCompetency  whether every competency matches
     * @param competencyIds  the competencies of which an item assesses at least one, or {@code null} when every competency matches
     * @param anyLectureUnit whether every lecture unit matches
     * @param lectureUnitIds the lecture units to one of which an item belongs, or {@code null} when every lecture unit matches
     * @return the ids of the items
     */
    @Query("""
            SELECT item.id
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
            """ + MATCHES_FILTERS)
    List<Long> findIdsMatchingFilters(@Param("courseId") long courseId, @Param("anyCompetency") boolean anyCompetency,
            @Param("competencyIds") @Nullable Collection<Long> competencyIds, @Param("anyLectureUnit") boolean anyLectureUnit,
            @Param("lectureUnitIds") @Nullable Collection<Long> lectureUnitIds);

    /**
     * Finds the items of the given lecture units that assess no competency: pending items, which assess none yet, items whose generation failed,
     * and items given up after such failures.
     *
     * @param courseId       the course
     * @param lectureUnitIds the lecture units
     * @return the ids of the items
     */
    @Query("""
            SELECT item.id
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
                AND item.lectureUnitId IN :lectureUnitIds
                AND item.competencyIds IS EMPTY
                AND (item.accepted IS NULL OR item.accepted = FALSE OR item.question IS NULL)
            """)
    List<Long> findIdsWithoutCompetenciesOfLectureUnits(@Param("courseId") long courseId, @Param("lectureUnitIds") Collection<Long> lectureUnitIds);

    /**
     * Counts the questions of a course's pool (see {@link #IN_POOL}), in use or not.
     *
     * @param courseId the course
     * @return the number of questions
     */
    @Query("""
            SELECT COUNT(item)
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
            """ + IN_POOL)
    long countPoolQuestionsForCourse(@Param("courseId") long courseId);

    /**
     * Counts the questions of the pool (see {@link #IN_POOL}) among the given items.
     *
     * @param itemIds the items
     * @return the number of questions among them
     */
    @Query("""
            SELECT COUNT(item)
            FROM QuizQuestionPoolItem item
            WHERE item.id IN :itemIds
            """ + IN_POOL)
    long countPoolQuestionsAmong(@Param("itemIds") Collection<Long> itemIds);

    /**
     * Deletes the given items.
     *
     * @param itemIds the items
     * @return the number of deleted items
     */
    @Modifying
    @Transactional // ok because of the delete
    @Query("""
            DELETE FROM QuizQuestionPoolItem item
            WHERE item.id IN :itemIds
            """)
    int deleteAllByIdIn(@Param("itemIds") Collection<Long> itemIds);

    /**
     * Deletes every item of a course that is in one state.
     *
     * @param courseId the course
     * @param state    the state
     * @return the number of deleted items
     */
    @Modifying
    @Transactional // ok because of the delete
    @Query("""
            DELETE FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId AND item.state = :state
            """)
    int deleteAllByCourseIdAndState(@Param("courseId") long courseId, @Param("state") QuizQuestionPoolItemState state);

    /**
     * Lists the competencies that the questions of a course's pool (see {@link #IN_POOL}) assess.
     *
     * @param courseId the course
     * @return the competency ids in ascending order
     */
    @Query("""
            SELECT DISTINCT competency
            FROM QuizQuestionPoolItem item
                JOIN item.competencyIds competency
            WHERE item.course.id = :courseId
            """ + IN_POOL + """
            ORDER BY competency
            """)
    List<Long> findPoolCompetencyIdsForCourse(@Param("courseId") long courseId);

    /**
     * Lists the competencies each of the given items assesses, one row per item and competency.
     *
     * @param itemIds the items
     * @return the pairs of item and competency; items without competencies are absent
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemCompetencyDTO(item.id, competency)
            FROM QuizQuestionPoolItem item
                JOIN item.competencyIds competency
            WHERE item.id IN :itemIds
            """)
    List<QuizQuestionPoolItemCompetencyDTO> findCompetencyIdsByItemIds(@Param("itemIds") Collection<Long> itemIds);

    /**
     * Lists the competencies the items of a course assess, with their lecture units, one row per item and competency.
     *
     * @param courseId the course
     * @return the triples of item, lecture unit and competency; items without competencies, such as pending ones, are absent
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemUnitCompetencyDTO(item.id, item.lectureUnitId, competency)
            FROM QuizQuestionPoolItem item
                JOIN item.competencyIds competency
            WHERE item.course.id = :courseId
            """)
    List<QuizQuestionPoolItemUnitCompetencyDTO> findCompetenciesOfItemsByCourseId(@Param("courseId") long courseId);

    /**
     * Lists the items of the given lecture units that hold a generated question but assess no competency, as after the only competency they
     * assessed was deleted, edited questions included, since no competency can draw them. Pending items, which assess no competency yet, hold no
     * question.
     *
     * @param courseId       the course
     * @param lectureUnitIds the lecture units
     * @return the ids of the items
     */
    @Query("""
            SELECT item.id
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
                AND item.lectureUnitId IN :lectureUnitIds
                AND item.question IS NOT NULL
                AND item.competencyIds IS EMPTY
            """)
    List<Long> findIdsOfQuestionsWithoutCompetencies(@Param("courseId") long courseId, @Param("lectureUnitIds") Collection<Long> lectureUnitIds);

    /**
     * Returns the competencies each of the given items assesses.
     *
     * @param itemIds the items
     * @return the competency ids of every item that assesses at least one, in ascending order
     */
    default Map<Long, Set<Long>> findCompetencyIdsPerItem(Collection<Long> itemIds) {
        if (itemIds.isEmpty()) {
            return Map.of();
        }
        return findCompetencyIdsByItemIds(itemIds).stream().collect(Collectors.groupingBy(QuizQuestionPoolItemCompetencyDTO::itemId,
                Collectors.mapping(QuizQuestionPoolItemCompetencyDTO::competencyId, Collectors.toCollection(TreeSet::new))));
    }

    /**
     * Finds the items in use (see {@link #IN_USE}) that assess at least one of the given competencies, which a quiz may draw from, least often
     * drawn first.
     *
     * @param courseId      the course
     * @param competencyIds the competencies to draw from
     * @return the items ordered by selection count, then id
     */
    @Query("""
            SELECT item.id, item.lectureUnitId, item.questionType, item.difficulty, item.selectionCount, item.lastSelectedAt
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
                AND EXISTS (SELECT competency FROM QuizQuestionPoolItem owner JOIN owner.competencyIds competency
                    WHERE owner.id = item.id AND competency IN :competencyIds)
            """ + IN_USE + """
            ORDER BY item.selectionCount, item.id
            """)
    List<QuizQuestionPoolDrawDTO> findAllForSelection(@Param("courseId") long courseId, @Param("competencyIds") Collection<Long> competencyIds);

    /**
     * Counts the items of a course per cell, together with the highest index any item of the cell uses. Cells without items are absent from
     * the result.
     *
     * @param courseId the course
     * @return one entry per cell that holds at least one item
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCellCountDTO(item.lectureUnitId, item.language, item.questionType, item.difficulty,
                COUNT(item), MAX(item.itemIndex))
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
            GROUP BY item.lectureUnitId, item.language, item.questionType, item.difficulty
            """)
    List<QuizQuestionPoolCellCountDTO> countByCellForCourse(@Param("courseId") long courseId);

    /**
     * Finds the items of a course in a state, ordered by cell and index, so the first result names the cell whose generated items the filter
     * checks next.
     *
     * @param courseId the course
     * @param state    the state to look for
     * @param pageable limits the result
     * @return the items, oldest cell first
     */
    @Query("""
            SELECT item
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId AND item.state = :state
            ORDER BY item.lectureUnitId, item.language, item.questionType, item.difficulty, item.itemIndex
            """)
    List<QuizQuestionPoolItem> findAllByCourseIdAndState(@Param("courseId") long courseId, @Param("state") QuizQuestionPoolItemState state, Pageable pageable);

    /**
     * Finds the items of one lecture unit, language and question type that are in a state, over all difficulties.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param language      the language
     * @param questionType  the question type
     * @param state         the state to look for
     * @return the items ordered by difficulty, then index
     */
    @Query("""
            SELECT item
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId AND item.lectureUnitId = :lectureUnitId AND item.language = :language AND item.questionType = :questionType
                AND item.state = :state
            ORDER BY item.difficulty, item.itemIndex
            """)
    List<QuizQuestionPoolItem> findAllOfUnitWithState(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId,
            @Param("language") QuizQuestionGenerationLanguage language, @Param("questionType") QuizQuestionGenerationType questionType,
            @Param("state") QuizQuestionPoolItemState state);

    /**
     * Lists the lecture units, languages and question types of a course that have pending items, each with the lecture of its unit, the
     * lecture's start date and the unit's place in the lecture, so that a build can work through the course in its order. Deleting a lecture
     * unit deletes its items, so every listed unit exists.
     *
     * @param courseId the course
     * @return one entry per lecture unit, language and question type with pending items, in no particular order
     */
    @Query("""
            SELECT DISTINCT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPendingUnitDTO(item.lectureUnitId, item.language, item.questionType, lecture.id,
                lecture.startDate, lectureUnit.lectureUnitOrder)
            FROM QuizQuestionPoolItem item
                JOIN LectureUnit lectureUnit ON lectureUnit.id = item.lectureUnitId
                JOIN lectureUnit.lecture lecture
            WHERE item.course.id = :courseId AND item.state = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.PENDING
            """)
    List<QuizQuestionPoolPendingUnitDTO> findPendingUnits(@Param("courseId") long courseId);

    /**
     * Finds where the questions of one lecture unit, language and question type lie: the lines each question tests and the section of the
     * unit it was generated on. Every item that holds a question counts, from its generation on: generated, judged, accepted or rejected, in use
     * or excluded, edited, and also one whose verdict was unusable; an item that waits for generation, is being generated or failed it does not.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param language      the language
     * @param questionType  the question type
     * @return one entry per question
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolQuestionSectionDTO(item.testedLines, item.sectionFirstPage, item.sectionLastPage)
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId AND item.lectureUnitId = :lectureUnitId AND item.language = :language AND item.questionType = :questionType
                AND item.question IS NOT NULL
                AND item.state IN (de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.GENERATED,
                    de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.FILTERING, de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.FILTERED,
                    de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.FAILED_FILTER)
            """)
    List<QuizQuestionPoolQuestionSectionDTO> findQuestionSections(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId,
            @Param("language") QuizQuestionGenerationLanguage language, @Param("questionType") QuizQuestionGenerationType questionType);

    /**
     * Moves one item from an expected state into a claimed state.
     *
     * @param itemId  the item
     * @param from    the state the item must be in
     * @param to      the claimed state to move it to
     * @param now     the claim time
     * @param version the item's version as the caller read it; the claim fails when another write changed the item since
     * @return 1 when this caller won the claim, 0 when the item was no longer in {@code from} or had changed
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.state = :to, item.claimedAt = :now, item.updatedAt = :now, item.version = item.version + 1
            WHERE item.id = :itemId AND item.state = :from AND item.version = :version
            """)
    int claim(@Param("itemId") long itemId, @Param("from") QuizQuestionPoolItemState from, @Param("to") QuizQuestionPoolItemState to, @Param("now") ZonedDateTime now,
            @Param("version") long version);

    /**
     * Returns items whose claim is older than {@code before} to the stable state the claim was taken from.
     *
     * @param courseId the course
     * @param from     the claimed state to release
     * @param to       the stable state to return to
     * @param before   claims taken before this time count as stale
     * @param now      the update time
     * @return the number of released items
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.state = :to, item.claimedAt = NULL, item.updatedAt = :now, item.version = item.version + 1
            WHERE item.course.id = :courseId AND item.state = :from AND item.claimedAt < :before
            """)
    int releaseStaleClaims(@Param("courseId") long courseId, @Param("from") QuizQuestionPoolItemState from, @Param("to") QuizQuestionPoolItemState to,
            @Param("before") ZonedDateTime before, @Param("now") ZonedDateTime now);

    /**
     * Returns items that failed with a transient failure to the stable state before the failed stage, with a fresh attempt budget.
     *
     * @param courseId the course
     * @param from     the failure state to revive
     * @param to       the stable state to return to
     * @param failure  the failure category that counts as transient
     * @param now      the update time
     * @return the number of revived items
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.state = :to, item.generationAttempts = 0, item.filterAttempts = 0, item.failure = NULL, item.updatedAt = :now, item.version = item.version + 1
            WHERE item.course.id = :courseId AND item.state = :from AND item.failure = :failure
            """)
    int reviveTransientFailures(@Param("courseId") long courseId, @Param("from") QuizQuestionPoolItemState from, @Param("to") QuizQuestionPoolItemState to,
            @Param("failure") String failure, @Param("now") ZonedDateTime now);

    /**
     * The condition under which an item ended a build without a usable question: its generation or its filtering failed for good, other
     * than through a failed call ({@code :callFailed}) or an unusable verdict ({@code :filterUnusable}), which every build retries anyway, or
     * the filter rejected its last question.
     */
    String FAILED_FOR_GOOD = """
                AND ((item.state = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.FAILED_GENERATION AND item.failure <> :callFailed)
                    OR (item.state = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.FAILED_FILTER AND item.failure <> :filterUnusable)
                    OR (item.state = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.FILTERED AND item.accepted = FALSE))
            """;

    /**
     * Gives the items of a course that ended fewer than {@code maxFailedBuilds} builds without a usable question (see {@link #FAILED_FOR_GOOD})
     * a fresh start at generation: their question, its verdict and their attempts are cleared. An item whose filtering failed for good with a
     * question is checked again instead, see {@link #reviveFailedForGoodToJudge}.
     *
     * @param courseId        the course
     * @param callFailed      the failure of a failed generation call, which is not a failure for good
     * @param filterUnusable  the failure of an unusable verdict, which is not a failure for good
     * @param maxFailedBuilds the builds without a usable question after which an item is given up
     * @param now             the update time
     * @return the number of revived items
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.state = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.PENDING, item.generationAttempts = 0, item.filterAttempts = 0,
                item.failure = NULL, item.question = NULL, item.decision = NULL, item.accepted = NULL, item.generatorModel = NULL, item.judgeModel = NULL,
                item.testedLines = NULL, item.sectionFirstPage = NULL, item.sectionLastPage = NULL, item.updatedAt = :now, item.version = item.version + 1
            WHERE item.course.id = :courseId AND item.failedBuilds < :maxFailedBuilds AND NOT (item.state = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.FAILED_FILTER
                AND item.question IS NOT NULL)
            """
            + FAILED_FOR_GOOD)
    int reviveFailedForGoodToGenerate(@Param("courseId") long courseId, @Param("callFailed") String callFailed, @Param("filterUnusable") String filterUnusable,
            @Param("maxFailedBuilds") int maxFailedBuilds, @Param("now") ZonedDateTime now);

    /**
     * Gives the items of a course whose filtering failed for good with a question, in fewer than {@code maxFailedBuilds} builds, fresh
     * attempts at the filter.
     *
     * @param courseId        the course
     * @param filterUnusable  the failure of an unusable verdict, which is not a failure for good
     * @param maxFailedBuilds the builds without a usable question after which an item is given up
     * @param now             the update time
     * @return the number of revived items
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.state = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.GENERATED, item.filterAttempts = 0, item.failure = NULL,
                item.updatedAt = :now, item.version = item.version + 1
            WHERE item.course.id = :courseId AND item.failedBuilds < :maxFailedBuilds
                AND item.state = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.FAILED_FILTER AND item.failure <> :filterUnusable
                AND item.question IS NOT NULL
            """)
    int reviveFailedForGoodToJudge(@Param("courseId") long courseId, @Param("filterUnusable") String filterUnusable, @Param("maxFailedBuilds") int maxFailedBuilds,
            @Param("now") ZonedDateTime now);

    /**
     * Returns whether a course holds items whose last attempt failed on a model call or an unusable verdict, which the next build revives (see
     * {@link #reviveTransientFailures}), so the pool is not complete while they wait.
     *
     * @param courseId       the course
     * @param callFailed     the failure of a failed generation call
     * @param filterUnusable the failure of an unusable verdict
     * @return whether such an item exists
     */
    @Query("""
            SELECT COUNT(item) > 0
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
                AND ((item.state = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.FAILED_GENERATION AND item.failure = :callFailed)
                    OR (item.state = de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState.FAILED_FILTER AND item.failure = :filterUnusable))
            """)
    boolean hasTransientFailures(@Param("courseId") long courseId, @Param("callFailed") String callFailed, @Param("filterUnusable") String filterUnusable);

    /**
     * Finds the items of a course that ended the build that just ran without a usable question, see {@link #FAILED_FOR_GOOD}.
     *
     * @param courseId       the course
     * @param callFailed     the failure of a failed generation call, which is not a failure for good
     * @param filterUnusable the failure of an unusable verdict, which is not a failure for good
     * @return the items
     */
    @Query("""
            SELECT item
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
            """ + FAILED_FOR_GOOD)
    List<QuizQuestionPoolItem> findFailedForGood(@Param("courseId") long courseId, @Param("callFailed") String callFailed, @Param("filterUnusable") String filterUnusable);

    /**
     * Counts the items of a course per state and, for judged items, per filter outcome.
     *
     * @param courseId the course
     * @return one row per state and outcome that occurs
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolStateCountDTO(item.state, item.accepted, COUNT(item))
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
            GROUP BY item.state, item.accepted
            """)
    List<QuizQuestionPoolStateCountDTO> countByStateForCourse(@Param("courseId") long courseId);

    /**
     * Records that an instructor excluded one item. Excluding clears the mark that the item is reviewed, so that using it again needs a new review.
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
     * Records that an instructor uses an excluded item again. The item stays unreviewed, as excluding it left it.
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
     * Marks one item as reviewed by an instructor, unless it is excluded or another write changed it since the instructor saw it, such as an edit.
     * Like an exclusion, the mark does not change the version, so an edit opened before it can still be saved, and saving it clears the mark.
     *
     * @param itemId     the item
     * @param version    the item's version as the instructor saw it
     * @param reviewerId the instructor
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
     * Marks one item that was written for earlier material of its lecture unit as reviewed by an instructor, under the conditions of
     * {@link #markReviewed}: the review confirms the question for the current material, so the item loses that mark and the tested lines, which
     * name lines of the earlier material. While the question is not edited, the review confirms its original as well; the original of an edited
     * question stays marked, so that reverting the edit marks it again. Like {@link #markReviewed}, it does not change the version.
     *
     * @param itemId     the item
     * @param version    the item's version as the instructor saw it, when it was marked as written for earlier material
     * @param reviewerId the instructor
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
     * Removes the mark that one item is reviewed, together with its reviewer.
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
     * Lists the names of the instructors who marked the given items as reviewed. An item that is not reviewed, whose review was carried over
     * from an approval without a reviewer, or whose reviewer's account was deleted is absent.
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
     * Returns the display names of the instructors who marked the given items as reviewed, see {@link #findReviewersByItemIds}.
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
     * Lists the names of the editors and instructors who saved the last edit of the given items. An item that is not edited or whose editor's account
     * was deleted is absent.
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
     * Returns the display names of the editors and instructors who saved the last edit of the given items, see {@link #findEditorsByItemIds}.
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
     * Records a draw into a quiz on the given items: increments their selection count and sets their last selection and update time. Every
     * other column, including the exclusion, keeps its stored value.
     *
     * @param itemIds the drawn items
     * @param now     the time of the draw
     * @return the number of updated rows
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE QuizQuestionPoolItem item
            SET item.selectionCount = item.selectionCount + 1, item.lastSelectedAt = :now, item.updatedAt = :now
            WHERE item.id IN :itemIds
            """)
    int recordSelection(@Param("itemIds") Collection<Long> itemIds, @Param("now") ZonedDateTime now);

    /**
     * Deletes every item of a lecture unit, edited questions included, as when an instructor excluded it.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @return the number of deleted items
     */
    @Modifying
    @Transactional // ok because of the delete
    @Query("""
            DELETE FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId AND item.lectureUnitId = :lectureUnitId
            """)
    int deleteAllByLectureUnit(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId);

    /**
     * Deletes the items of a lecture unit that no instructor edited or reviewed, as when its material changed: an edited or reviewed question,
     * also one whose review {@link #markMaterialChangedOfRemainingItems} removed, is the instructor's work and stays until an instructor deletes it.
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
     * Records on the questions a lecture unit keeps after the others were deleted (see {@link #deleteUneditedUnreviewedByLectureUnit}) that the
     * unit's material changed: the edited and the reviewed questions, and a question whose edit was reverted or whose review mark was removed in
     * between, which was written for the earlier material as well. Their originals are marked as well, since they were written for the earlier
     * material, whether a question is edited or not. Their review marks are removed, since they vouch for the question against the earlier
     * material: marking a question as reviewed again confirms it for the current one. The mark keeps the question from later deletions until an
     * instructor reviews, edits or deletes it. The version is incremented, so that an edit, revert or review mark that read the item before the
     * change fails, and the instructor sees that the question was written for the earlier material.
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
     * Stores the edit of a question and who saved it, unless another write changed the item since the caller read it. The edit is written against
     * the current material, so it clears the mark that the question was written for earlier material. An edit is no review, so it also clears
     * the mark that the question is reviewed: the edited question needs a review of its own.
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
     * Restores the question as generated and accepted in place of an instructor's edit, unless another write changed the item since the caller
     * read it, and forgets the edit with its editor. The restored question is marked as written for earlier material exactly when its original
     * is ({@code originalMaterialChanged}), also when an edit or a review had confirmed the edited question for the current material. It also
     * loses the mark that it is reviewed: saving the edit cleared every earlier mark, so a mark left was given to the edited question.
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

    /**
     * Lists the items a draw may take, the items in use (see {@link #IN_USE}), with their lecture unit, question type and difficulty: once per
     * competency an item assesses, so that a count over several competencies can take each item once.
     *
     * @param courseId the course
     * @return one candidate per item and competency it assesses
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionCandidateDTO(item.id, competency, item.lectureUnitId, item.questionType, item.difficulty)
            FROM QuizQuestionPoolItem item
                JOIN item.competencyIds competency
            WHERE item.course.id = :courseId
            """ + IN_USE)
    List<QuizQuestionPoolSelectionCandidateDTO> findSelectionCandidates(@Param("courseId") long courseId);

    /**
     * Counts the items of a course per lecture unit.
     *
     * @param courseId the course
     * @return one count per lecture unit that holds items
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitCountDTO(item.lectureUnitId, COUNT(item))
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId
            GROUP BY item.lectureUnitId
            """)
    List<QuizQuestionPoolLectureUnitCountDTO> countByLectureUnitForCourse(@Param("courseId") long courseId);

    /**
     * Finds the material lines that the questions in use (see {@link #IN_USE}) of a course's pool test. Questions generated before the pool
     * recorded tested lines are left out, and so are questions marked as written for earlier material of their unit, since their lines belong
     * to that material.
     *
     * @param courseId the course
     * @return the tested lines of every such question, with its lecture unit
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolTestedLinesDTO(item.lectureUnitId, item.testedLines)
            FROM QuizQuestionPoolItem item
            WHERE item.course.id = :courseId AND item.testedLines IS NOT NULL AND item.materialChanged = FALSE
            """ + IN_USE)
    List<QuizQuestionPoolTestedLinesDTO> findTestedLinesOfItemsForUseByCourseId(@Param("courseId") long courseId);
}
