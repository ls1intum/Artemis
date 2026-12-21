package de.tum.cit.aet.artemis.iris.domain.solutionstudy;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

/**
 * A student of a study exercise and the group they were assigned to when a tutor started the exercise for them. Only a student with a group gets the study's
 * Iris; the row goes with the study, the exercise and the user.
 */
@Entity
@Table(name = "iris_solution_study_participant")
public class IrisSolutionStudyParticipant extends DomainObject {

    @Column(name = "study_exercise_id", nullable = false)
    @Parent
    private long studyExerciseId;

    @Column(name = "user_id", nullable = false)
    private long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "solution_group", nullable = false, length = 16)
    private IrisSolutionGroup group;

    @Column(name = "assigned_at", nullable = false)
    private Instant assignedAt;

    public IrisSolutionStudyParticipant() {
    }

    public IrisSolutionStudyParticipant(long studyExerciseId, long userId, IrisSolutionGroup group, Instant assignedAt) {
        this.studyExerciseId = studyExerciseId;
        this.userId = userId;
        this.group = group;
        this.assignedAt = assignedAt;
    }

    public long getStudyExerciseId() {
        return studyExerciseId;
    }

    public long getUserId() {
        return userId;
    }

    public IrisSolutionGroup getGroup() {
        return group;
    }

    public Instant getAssignedAt() {
        return assignedAt;
    }
}
