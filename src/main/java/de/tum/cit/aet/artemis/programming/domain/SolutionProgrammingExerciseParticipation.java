package de.tum.cit.aet.artemis.programming.domain;

import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

@Entity
@DiscriminatorValue(value = "SPEP")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class SolutionProgrammingExerciseParticipation extends AbstractBaseProgrammingExerciseParticipation {

    @Override
    @JsonIgnoreProperties("solutionParticipation")
    public ProgrammingExercise getProgrammingExercise() {
        return super.getProgrammingExercise();
    }

    @Override
    public String getType() {
        return "solution";
    }

}
