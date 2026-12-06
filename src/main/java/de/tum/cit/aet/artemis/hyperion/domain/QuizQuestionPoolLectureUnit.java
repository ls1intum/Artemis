package de.tum.cit.aet.artemis.hyperion.domain;

import java.time.ZonedDateTime;
import java.util.List;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;
import de.tum.cit.aet.artemis.course.domain.Course;

/**
 * What the quiz question pool knows about one lecture unit of a course: the fingerprint of the unit's material at the last build, the
 * number of slides the pool sizes the unit's questions by, the screening of that material, the descriptions of the figures on its slides
 * and which of its slide pages hold something to test, whether an instructor excluded the unit from generation, and when it was last built.
 * A row exists once a build has seen the unit or an instructor has excluded it.
 */
@Entity
@Table(name = "quiz_question_pool_lecture_unit")
public class QuizQuestionPoolLectureUnit extends DomainObject {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id", nullable = false)
    @Parent
    private Course course;

    @Column(name = "lecture_unit_id", nullable = false)
    private Long lectureUnitId;

    /** Fingerprint of the material the unit's questions were generated from; {@code null} until the first build. */
    @Column(name = "fingerprint")
    @Nullable
    private String fingerprint;

    /**
     * The number of slides of the material the unit's questions are planned by: the pages of its numbered material, or the paragraphs of a
     * text. Counted when a build finds the unit new or its material changed, and when the plan needs it and finds none; {@code null} before
     * that, and after the unit lost its material.
     */
    @Column(name = "slide_count")
    @Nullable
    private Integer slideCount;

    /**
     * The ranges of the material that offer nothing to test; {@code null} until a build screened the material, and again after it changed.
     * Written only through {@code QuizQuestionPoolLectureUnitRepository#updateScreening}, which leaves the rest of the record untouched.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "screening", columnDefinition = "json")
    @Nullable
    private QuizQuestionPoolScreening screening;

    /**
     * What the figure on each slide page of the material shows beyond the page's text, for a course with visual analysis on; {@code null}
     * until a build described a page, and again after the material changed. Written only through
     * {@code QuizQuestionPoolLectureUnitRepository#updateFigureDescriptions}, which leaves the rest of the record untouched.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "figure_descriptions", columnDefinition = "json")
    @Nullable
    private QuizQuestionPoolFigureDescriptions figureDescriptions;

    /**
     * The slide pages of the material that hold a line not marked as holding nothing to test, in ascending order; {@code null} for a text,
     * until a build numbered the slides, and again after the material changed. Written only through
     * {@code QuizQuestionPoolLectureUnitRepository#updateTestablePages}, which leaves the rest of the record untouched.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "testable_pages", columnDefinition = "json")
    @Nullable
    private List<Integer> testablePages;

    @Column(name = "excluded", nullable = false)
    private boolean excluded;

    @Column(name = "last_built_at")
    @Nullable
    private ZonedDateTime lastBuiltAt;

    @Column(name = "updated_at", nullable = false)
    private ZonedDateTime updatedAt = ZonedDateTime.now();

    public Course getCourse() {
        return course;
    }

    public void setCourse(Course course) {
        this.course = course;
    }

    public Long getLectureUnitId() {
        return lectureUnitId;
    }

    public void setLectureUnitId(Long lectureUnitId) {
        this.lectureUnitId = lectureUnitId;
    }

    @Nullable
    public String getFingerprint() {
        return fingerprint;
    }

    public void setFingerprint(@Nullable String fingerprint) {
        this.fingerprint = fingerprint;
    }

    @Nullable
    public Integer getSlideCount() {
        return slideCount;
    }

    public void setSlideCount(@Nullable Integer slideCount) {
        this.slideCount = slideCount;
    }

    @Nullable
    public QuizQuestionPoolScreening getScreening() {
        return screening;
    }

    @Nullable
    public QuizQuestionPoolFigureDescriptions getFigureDescriptions() {
        return figureDescriptions;
    }

    @Nullable
    public List<Integer> getTestablePages() {
        return testablePages;
    }

    public boolean isExcluded() {
        return excluded;
    }

    public void setExcluded(boolean excluded) {
        this.excluded = excluded;
    }

    @Nullable
    public ZonedDateTime getLastBuiltAt() {
        return lastBuiltAt;
    }

    public void setLastBuiltAt(@Nullable ZonedDateTime lastBuiltAt) {
        this.lastBuiltAt = lastBuiltAt;
    }

    public ZonedDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(ZonedDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
