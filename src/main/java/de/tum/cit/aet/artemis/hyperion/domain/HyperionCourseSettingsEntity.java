package de.tum.cit.aet.artemis.hyperion.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.Parent;

/**
 * Persistence entity that stores the Hyperion course level settings payload.
 * The payload is mapped as JSON so the structure can evolve without schema changes.
 */
@Entity
@Table(name = "hyperion_course_settings")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class HyperionCourseSettingsEntity {

    @Id
    @Column(name = "course_id", nullable = false)
    @Parent
    private Long courseId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "settings", nullable = false, columnDefinition = "json")
    private HyperionCourseSettings settings = HyperionCourseSettings.defaultSettings();

    @Column(name = "student_practice_enabled", nullable = false)
    private boolean studentPracticeEnabled;

    /**
     * Whether student practice opens on its own once the course's first pool is complete: set by the setup of Smart Quizzes, cleared when a
     * build ends with nothing left to generate or judge and opens practice, or when an instructor turns practice on or off by hand.
     */
    @Column(name = "open_student_practice_when_complete", nullable = false)
    private boolean openStudentPracticeWhenComplete;

    /**
     * Whether the course uses only the pool questions an instructor marked as reviewed, in student practice and in quizzes created from the pool.
     * A column rather than part of the JSON payload, so that the condition under which a question is in use can read it.
     */
    @Column(name = "only_reviewed_questions", nullable = false)
    private boolean onlyReviewedQuestions;

    public boolean isStudentPracticeEnabled() {
        return studentPracticeEnabled;
    }

    public boolean isOpenStudentPracticeWhenComplete() {
        return openStudentPracticeWhenComplete;
    }

    public boolean isOnlyReviewedQuestions() {
        return onlyReviewedQuestions;
    }

    public Long getCourseId() {
        return courseId;
    }

    public void setCourseId(Long courseId) {
        this.courseId = courseId;
    }

    public HyperionCourseSettings getSettings() {
        return settings;
    }

    public void setSettings(HyperionCourseSettings settings) {
        this.settings = settings == null ? HyperionCourseSettings.defaultSettings() : settings;
    }
}
