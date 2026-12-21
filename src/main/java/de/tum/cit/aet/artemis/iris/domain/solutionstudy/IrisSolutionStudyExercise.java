package de.tum.cit.aet.artemis.iris.domain.solutionstudy;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

/**
 * An exercise of the Iris solution study: tutors start it for each student, who is then assigned to a group. It exists while the study runs and goes with the
 * exercise.
 */
@Entity
@Table(name = "iris_solution_study_exercise")
public class IrisSolutionStudyExercise extends DomainObject {

    @Column(name = "exercise_id", nullable = false, unique = true)
    @Parent
    private long exerciseId;

    public long getExerciseId() {
        return exerciseId;
    }

    public void setExerciseId(long exerciseId) {
        this.exerciseId = exerciseId;
    }
}
