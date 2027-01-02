package de.tum.cit.aet.artemis.hyperion.domain;

import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterDecisionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;

/**
 * One intended question of a course's quiz question pool.
 * <p>
 * The pool is a grid of cells, one per combination of lecture unit, language, question type and difficulty, and each cell holds a fixed
 * number of items, each with an {@code itemIndex} unique within its cell. An item is created in state {@link QuizQuestionPoolItemState#PENDING}
 * and carries its generated question, with the lines it tests and the section of the unit it was generated on, once generated and the filter's
 * decision once judged. The generator names the competencies a question assesses among
 * those linked to its lecture unit, so a question belongs to one or several competencies.
 * A judged question is used in practice and quizzes when the filter accepted it, unless an instructor excluded it ({@code reviewState}); a
 * course that uses only reviewed questions also requires an instructor to have marked it as reviewed ({@code reviewedAt}). Excluding or editing a
 * question clears that mark.
 * An instructor can edit a question the filter accepted: {@code question} then holds the edited version, {@code originalQuestion} the question
 * as generated and accepted, {@code editedAt} the time of the last edit and {@code editorId} who saved it; reverting restores the original.
 * When the lecture unit's material changes after generation, the unit's items are deleted and generated anew, except edited and reviewed
 * questions, which are kept with {@code materialChanged} set and their review mark cleared. Drawing a question into a quiz increments {@code selectionCount} and sets
 * {@code lastSelectedAt}.
 */
@Entity
@Table(name = "quiz_question_pool_item")
public class QuizQuestionPoolItem extends DomainObject {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id", nullable = false)
    @Parent
    private Course course;

    /**
     * The competencies the question assesses, chosen by the generator among those linked to the lecture unit; empty until the question is
     * generated. Read them through {@code QuizQuestionPoolItemRepository#findCompetencyIdsByItemIds}, since the collection is loaded lazily.
     */
    @ElementCollection
    @CollectionTable(name = "quiz_question_pool_item_competency", joinColumns = @JoinColumn(name = "item_id"))
    @Column(name = "competency_id", nullable = false)
    private Set<Long> competencyIds = new HashSet<>();

    @Column(name = "lecture_unit_id", nullable = false)
    private Long lectureUnitId;

    @Enumerated(EnumType.STRING)
    @Column(name = "language", nullable = false)
    private QuizQuestionGenerationLanguage language;

    @Enumerated(EnumType.STRING)
    @Column(name = "question_type", nullable = false)
    private QuizQuestionGenerationType questionType;

    @Enumerated(EnumType.STRING)
    @Column(name = "difficulty", nullable = false)
    private QuizQuestionDifficulty difficulty;

    @Column(name = "item_index", nullable = false)
    private int itemIndex;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false)
    private QuizQuestionPoolItemState state = QuizQuestionPoolItemState.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "review_state", nullable = false)
    private QuizQuestionReviewState reviewState = QuizQuestionReviewState.PENDING;

    /**
     * The account of the instructor who marked the question as reviewed; {@code null} while it is not marked, for a review carried over from the
     * earlier approval, which recorded no reviewer, and after that account was deleted, which detaches it. A plain id, with a foreign key to the
     * account in the database, rather than an association, so that the question is not loaded with its reviewer.
     */
    @Column(name = "reviewer_id")
    @Nullable
    private Long reviewerId;

    /**
     * When an instructor marked the question as reviewed; {@code null} while it is not marked. A question is reviewed exactly when this is set,
     * whether or not its reviewer is still known. Excluding the question, saving an edit of it, reverting an edit and a change of its unit's
     * material clear the mark.
     */
    @Column(name = "reviewed_at")
    @Nullable
    private ZonedDateTime reviewedAt;

    /** How often the question was drawn into a quiz; draws prefer the lowest count. */
    @Column(name = "selection_count", nullable = false)
    private int selectionCount;

    @Column(name = "last_selected_at")
    @Nullable
    private ZonedDateTime lastSelectedAt;

    @Column(name = "generation_attempts", nullable = false)
    private int generationAttempts;

    @Column(name = "filter_attempts", nullable = false)
    private int filterAttempts;

    /**
     * The builds the item ended without a usable question: failed for good or rejected by the filter. The next build gives it fresh attempts
     * once; after its second such build it is given up.
     */
    @Column(name = "failed_builds", nullable = false)
    private int failedBuilds;

    /** Why the last generation or filter attempt produced nothing usable; {@code null} while no attempt failed. */
    @Column(name = "failure")
    @Nullable
    private String failure;

    @Column(name = "generator_model")
    @Nullable
    private String generatorModel;

    @Column(name = "judge_model")
    @Nullable
    private String judgeModel;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "question", columnDefinition = "json")
    @Nullable
    private GeneratedQuizQuestionDTO question;

    /**
     * The question as generated and as the filter accepted or repaired it, kept when an instructor first edits the question so that the edit can be
     * reverted; {@code null} while the question is not edited.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "original_question", columnDefinition = "json")
    @Nullable
    private GeneratedQuizQuestionDTO originalQuestion;

    /** When an instructor last edited the question; {@code null} while the question is as generated. */
    @Column(name = "edited_at")
    @Nullable
    private ZonedDateTime editedAt;

    /**
     * The account of the editor or instructor who saved the last edit; {@code null} while the question is not edited, for an edit saved before
     * editors were recorded, and after that account was deleted, which detaches it. A plain id, with a foreign key to the account in the
     * database, rather than an association, so that the question is not loaded with its editor.
     */
    @Column(name = "editor_id")
    @Nullable
    private Long editorId;

    /**
     * Whether the material of the lecture unit changed after an instructor edited or reviewed the question. A change of material deletes the
     * unit's other questions, but keeps an edited or reviewed one, which may no longer match the material since it was written for the earlier
     * material. Saving an edit or marking the question as reviewed again confirms it for the current material and clears this; reverting an
     * edit restores it from {@link #originalMaterialChanged}.
     */
    @Column(name = "material_changed", nullable = false)
    private boolean materialChanged;

    /**
     * Whether the original of the question, as generated and accepted, was written for an earlier version of its lecture unit's material. A
     * change of material sets it with {@link #materialChanged}. An edit, or a review of an edited question, confirms only the edited question
     * for the current material and leaves it, so that reverting the edit marks the restored original again; a review of a question that is not
     * edited confirms the original itself and clears it.
     */
    @Column(name = "original_material_changed", nullable = false)
    private boolean originalMaterialChanged;

    /** The IDs of the material lines the question tests, as the generator named them, such as {@code p4.2}; {@code null} until generated. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tested_lines", columnDefinition = "json")
    @Nullable
    private List<String> testedLines;

    /**
     * The first page (or paragraph of a text) of the section of its lecture unit the question was generated on; {@code null} until generated
     * and for questions generated before the pool recorded sections. A build counts a question for the section that holds most of its tested
     * lines, and for the section that holds the middle of this one when it tests no line of the material.
     */
    @Column(name = "section_first_page")
    @Nullable
    private Integer sectionFirstPage;

    /** The last page (or paragraph of a text) of the section the question was generated on; see {@link #sectionFirstPage}. */
    @Column(name = "section_last_page")
    @Nullable
    private Integer sectionLastPage;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "decision", columnDefinition = "json")
    @Nullable
    private QuizQuestionFilterDecisionDTO decision;

    /** The decision's outcome, duplicated from {@link #decision} so it can be counted in queries; {@code null} until judged. */
    @Column(name = "accepted")
    @Nullable
    private Boolean accepted;

    @Column(name = "claimed_at")
    @Nullable
    private ZonedDateTime claimedAt;

    @Column(name = "updated_at", nullable = false)
    private ZonedDateTime updatedAt = ZonedDateTime.now();

    /**
     * Incremented by every write, including the conditional claim and release updates, so that a worker whose claim another node released
     * and took over cannot overwrite the newer state.
     */
    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public Course getCourse() {
        return course;
    }

    public void setCourse(Course course) {
        this.course = course;
    }

    public void setCompetencyIds(Set<Long> competencyIds) {
        this.competencyIds = new HashSet<>(competencyIds);
    }

    @Nullable
    public List<String> getTestedLines() {
        return testedLines;
    }

    public void setTestedLines(@Nullable List<String> testedLines) {
        this.testedLines = testedLines;
    }

    @Nullable
    public Integer getSectionFirstPage() {
        return sectionFirstPage;
    }

    public void setSectionFirstPage(@Nullable Integer sectionFirstPage) {
        this.sectionFirstPage = sectionFirstPage;
    }

    @Nullable
    public Integer getSectionLastPage() {
        return sectionLastPage;
    }

    public void setSectionLastPage(@Nullable Integer sectionLastPage) {
        this.sectionLastPage = sectionLastPage;
    }

    public Long getLectureUnitId() {
        return lectureUnitId;
    }

    public void setLectureUnitId(Long lectureUnitId) {
        this.lectureUnitId = lectureUnitId;
    }

    public QuizQuestionGenerationLanguage getLanguage() {
        return language;
    }

    public void setLanguage(QuizQuestionGenerationLanguage language) {
        this.language = language;
    }

    public QuizQuestionGenerationType getQuestionType() {
        return questionType;
    }

    public void setQuestionType(QuizQuestionGenerationType questionType) {
        this.questionType = questionType;
    }

    public QuizQuestionDifficulty getDifficulty() {
        return difficulty;
    }

    public void setDifficulty(QuizQuestionDifficulty difficulty) {
        this.difficulty = difficulty;
    }

    public int getItemIndex() {
        return itemIndex;
    }

    public void setItemIndex(int itemIndex) {
        this.itemIndex = itemIndex;
    }

    public QuizQuestionPoolItemState getState() {
        return state;
    }

    public void setState(QuizQuestionPoolItemState state) {
        this.state = state;
    }

    public QuizQuestionReviewState getReviewState() {
        return reviewState;
    }

    public void setReviewState(QuizQuestionReviewState reviewState) {
        this.reviewState = reviewState;
    }

    @Nullable
    public Long getReviewerId() {
        return reviewerId;
    }

    public void setReviewerId(@Nullable Long reviewerId) {
        this.reviewerId = reviewerId;
    }

    @Nullable
    public ZonedDateTime getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(@Nullable ZonedDateTime reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public int getSelectionCount() {
        return selectionCount;
    }

    public void setSelectionCount(int selectionCount) {
        this.selectionCount = selectionCount;
    }

    @Nullable
    public ZonedDateTime getLastSelectedAt() {
        return lastSelectedAt;
    }

    public void setLastSelectedAt(@Nullable ZonedDateTime lastSelectedAt) {
        this.lastSelectedAt = lastSelectedAt;
    }

    public int getGenerationAttempts() {
        return generationAttempts;
    }

    public void setGenerationAttempts(int generationAttempts) {
        this.generationAttempts = generationAttempts;
    }

    public int getFilterAttempts() {
        return filterAttempts;
    }

    public void setFilterAttempts(int filterAttempts) {
        this.filterAttempts = filterAttempts;
    }

    public int getFailedBuilds() {
        return failedBuilds;
    }

    public void setFailedBuilds(int failedBuilds) {
        this.failedBuilds = failedBuilds;
    }

    @Nullable
    public String getFailure() {
        return failure;
    }

    public void setFailure(@Nullable String failure) {
        this.failure = failure;
    }

    @Nullable
    public String getGeneratorModel() {
        return generatorModel;
    }

    public void setGeneratorModel(@Nullable String generatorModel) {
        this.generatorModel = generatorModel;
    }

    @Nullable
    public String getJudgeModel() {
        return judgeModel;
    }

    public void setJudgeModel(@Nullable String judgeModel) {
        this.judgeModel = judgeModel;
    }

    @Nullable
    public GeneratedQuizQuestionDTO getQuestion() {
        return question;
    }

    public void setQuestion(@Nullable GeneratedQuizQuestionDTO question) {
        this.question = question;
    }

    @Nullable
    public GeneratedQuizQuestionDTO getOriginalQuestion() {
        return originalQuestion;
    }

    @Nullable
    public ZonedDateTime getEditedAt() {
        return editedAt;
    }

    @Nullable
    public Long getEditorId() {
        return editorId;
    }

    public boolean isMaterialChanged() {
        return materialChanged;
    }

    @Nullable
    public QuizQuestionFilterDecisionDTO getDecision() {
        return decision;
    }

    public void setDecision(@Nullable QuizQuestionFilterDecisionDTO decision) {
        this.decision = decision;
    }

    @Nullable
    public Boolean getAccepted() {
        return accepted;
    }

    public void setAccepted(@Nullable Boolean accepted) {
        this.accepted = accepted;
    }

    @Nullable
    public ZonedDateTime getClaimedAt() {
        return claimedAt;
    }

    public void setClaimedAt(@Nullable ZonedDateTime claimedAt) {
        this.claimedAt = claimedAt;
    }

    public ZonedDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(ZonedDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    /**
     * Equal when both are the same row, as {@link DomainObject} defines it. An item stays the same item while its question, its review and its version change, so its fields take
     * no part.
     */
    @Override
    public boolean equals(Object obj) {
        return super.equals(obj);
    }

    /**
     * The hash code of the row's id, consistent with {@link #equals(Object)}.
     */
    @Override
    public int hashCode() {
        return super.hashCode();
    }
}
