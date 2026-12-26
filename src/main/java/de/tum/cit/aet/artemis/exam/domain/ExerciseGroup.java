package de.tum.cit.aet.artemis.exam.domain;

import java.util.HashSet;
import java.util.Set;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

@Entity
@Table(name = "exercise_group")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class ExerciseGroup extends DomainObject {

    @JsonIgnore
    @Column(name = "exercise_group_order")
    private Integer sortOrder;

    @Column(name = "title")
    private String title;

    /**
     * Mandatory exercise groups need to be included in the exam
     */
    @Column(name = "is_mandatory", nullable = false)
    private Boolean isMandatory = true;

    @ManyToOne
    @JoinColumn(name = "exam_id", nullable = false)
    @Parent
    private Exam exam;

    @OneToMany(mappedBy = "exerciseGroup", fetch = FetchType.LAZY)
    @JsonIgnoreProperties(value = "exerciseGroup", allowSetters = true)
    private Set<Exercise> exercises = new HashSet<>();

    void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    // The parent adds transient children to a set before their database IDs are assigned.
    @Override
    public int hashCode() {
        return ExerciseGroup.class.hashCode();
    }

    /** Keep DomainObject's ID-based equality paired with a hash that stays stable during persistence. */
    @Override
    public boolean equals(Object obj) {
        return super.equals(obj);
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title != null ? title.strip() : null;
    }

    public Boolean getIsMandatory() {
        return isMandatory;
    }

    public void setIsMandatory(Boolean isMandatory) {
        this.isMandatory = isMandatory;
    }

    public Exam getExam() {
        return exam;
    }

    public void setExam(Exam exam) {
        this.exam = exam;
    }

    public Set<Exercise> getExercises() {
        return exercises;
    }

    public void setExercises(Set<Exercise> exercises) {
        this.exercises = exercises;
    }

    /**
     * Adds the exercise to this group and points the exercise back at it.
     * <p>
     * {@code Exercise#exerciseGroup} owns the association, so updating only this collection would leave the exercise
     * with no owner and the database rejects such a row.
     *
     * @param exercise the exercise that belongs to this group
     */
    public void addExercise(Exercise exercise) {
        this.exercises.add(exercise);
        exercise.setExerciseGroup(this);
    }

    @Override
    public String toString() {
        return "ExerciseGroup{" + "title='" + title + "'" + ", isMandatory=" + isMandatory + "}";
    }
}
