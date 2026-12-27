package de.tum.cit.aet.artemis.course.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.AggregateRoot;
import de.tum.cit.aet.artemis.core.domain.DomainObject;

/**
 * The instances of one recurring course, for example the same lecture taught every winter semester.
 * <p>
 * Courses reference their series with {@link Course#getSeriesId()}. The series only groups them, so the previous instance of a
 * course is derived from the start dates instead of being stored, and deleting a course in the middle breaks nothing.
 */
@Entity
@Table(name = "course_series")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
@AggregateRoot("Groups the instances of one recurring course. Courses reference it, it owns nothing.")
public class CourseSeries extends DomainObject {

    @Column(name = "title", nullable = false)
    private String title;

    public CourseSeries() {
        // required by JPA
    }

    public CourseSeries(String title) {
        this.title = title;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }
}
