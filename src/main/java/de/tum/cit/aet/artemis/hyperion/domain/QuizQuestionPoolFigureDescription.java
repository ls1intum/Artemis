package de.tum.cit.aet.artemis.hyperion.domain;

import java.util.List;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;
import de.tum.cit.aet.artemis.course.domain.Course;

/**
 * What the figure on one slide page of a lecture unit's material shows beyond the page's text, as the quiz question pool's generator model
 * described it for a course with visual analysis on. A build stores a row as soon as it described the page, so a build that stops resumes at
 * the next page. The row belongs to the version of the material its fingerprint names: builds read only the rows of the material they read,
 * and a change of the unit's material deletes the rows of the earlier material.
 */
@Entity
@Table(name = "quiz_question_pool_figure_description")
public class QuizQuestionPoolFigureDescription extends DomainObject {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id", nullable = false)
    @Parent
    private Course course;

    @Column(name = "lecture_unit_id", nullable = false)
    private Long lectureUnitId;

    /** Fingerprint of the material whose page was described. */
    @Column(name = "fingerprint", nullable = false)
    private String fingerprint;

    @Column(name = "page_number", nullable = false)
    private int pageNumber;

    /** What the figure shows beyond the page's text, one fact per sentence; empty when it shows nothing more. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "sentences", columnDefinition = "json", nullable = false)
    private List<String> sentences = List.of();

    public QuizQuestionPoolFigureDescription() {
        // for JPA
    }

    public QuizQuestionPoolFigureDescription(Course course, long lectureUnitId, String fingerprint, int pageNumber, List<String> sentences) {
        this.course = course;
        this.lectureUnitId = lectureUnitId;
        this.fingerprint = fingerprint;
        this.pageNumber = pageNumber;
        this.sentences = sentences;
    }

    public int getPageNumber() {
        return pageNumber;
    }

    public List<String> getSentences() {
        return sentences;
    }

    /**
     * Equal when both are the same row, as {@link DomainObject} defines it. The page and its sentences are the description's content, not its identity, so they take no part.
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
