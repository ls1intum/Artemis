package de.tum.cit.aet.artemis.atlas.domain.competency;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import de.tum.cit.aet.artemis.core.domain.Parent;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

@Entity
@Table(name = "competency_exercise")
public class CompetencyExerciseLink extends CompetencyLearningObjectLink {

    @EmbeddedId
    protected CompetencyExerciseId id = new CompetencyExerciseId();

    @ManyToOne(optional = false)
    @MapsId("exerciseId")
    @Parent
    private Exercise exercise;

    public CompetencyExerciseLink(CourseCompetency competency, Exercise exercise, double weight) {
        super(competency, weight);
        this.exercise = exercise;
    }

    public CompetencyExerciseLink() {
        // Empty constructor for Spring
    }

    public Exercise getExercise() {
        return exercise;
    }

    public void setExercise(Exercise exercise) {
        this.exercise = exercise;
    }

    public CompetencyExerciseId getId() {
        return id;
    }

    @Override
    public String toString() {
        return "CompetencyExerciseLink{" + "exercise=" + exercise + ", id=" + id + ", competency=" + competency + ", weight=" + weight + '}';
    }

    // the exercise version snapshot stores this id in a JSON column
    @JsonIgnoreProperties(ignoreUnknown = true)
    @Embeddable
    public static class CompetencyExerciseId implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        private long exerciseId;

        private long competencyId;

        public CompetencyExerciseId() {
            // Empty constructor for Spring
        }

        public CompetencyExerciseId(long exerciseId, long competencyId) {
            this.exerciseId = exerciseId;
            this.competencyId = competencyId;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof CompetencyExerciseId that)) {
                return false;
            }
            return exerciseId == that.exerciseId && competencyId == that.competencyId;
        }

        @Override
        public int hashCode() {
            return Objects.hash(exerciseId, competencyId);
        }

        @Override
        public String toString() {
            return "CompetencyExerciseId{" + "exerciseId=" + exerciseId + ", competencyId=" + competencyId + '}';
        }
    }
}
