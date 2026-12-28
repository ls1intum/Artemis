package de.tum.cit.aet.artemis.programming.domain;

import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

@Entity
@DiscriminatorValue(value = "SPEP")
public class SolutionProgrammingExerciseParticipation extends AbstractBaseProgrammingExerciseParticipation {

    @Override
    public ProgrammingExercise getProgrammingExercise() {
        return super.getProgrammingExercise();
    }

    @Override
    public String getType() {
        return "solution";
    }

}
