package de.tum.cit.aet.artemis.programming.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

@Entity
@Table(name = "programming_exercise_build_statistics")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class ProgrammingExerciseBuildStatistics extends DomainObject {

    @Column(name = "build_duration_seconds")
    private long buildDurationSeconds = 0;

    @Column(name = "build_count_when_updated")
    private long buildCountWhenUpdated = 0;

    /**
     * The exercise whose builds these numbers describe. The exercise has no association back, so read the row through
     * {@code ProgrammingExerciseBuildStatisticsRepository}. The database removes it together with the exercise.
     */
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "exercise_id", nullable = false, unique = true)
    @JsonIgnore
    @Parent
    private ProgrammingExercise exercise;

    public ProgrammingExerciseBuildStatistics() {
    }

    public ProgrammingExerciseBuildStatistics(ProgrammingExercise exercise, long buildDurationSeconds, long buildCountWhenUpdated) {
        this.buildDurationSeconds = buildDurationSeconds;
        this.buildCountWhenUpdated = buildCountWhenUpdated;
        this.exercise = exercise;
    }

    public long getBuildDurationSeconds() {
        return buildDurationSeconds;
    }

    public void setBuildDurationSeconds(long buildDurationSeconds) {
        this.buildDurationSeconds = buildDurationSeconds;
    }

    public long getBuildCountWhenUpdated() {
        return buildCountWhenUpdated;
    }

    public void setBuildCountWhenUpdated(long buildCountWhenUpdated) {
        this.buildCountWhenUpdated = buildCountWhenUpdated;
    }

    public ProgrammingExercise getExercise() {
        return exercise;
    }

    public void setExercise(ProgrammingExercise exercise) {
        this.exercise = exercise;
    }
}
