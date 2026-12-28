package de.tum.cit.aet.artemis.assessment.domain;

import java.util.HashSet;
import java.util.Set;

import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.SecondaryTable;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;

/**
 * An example of a text or modeling exercise on which tutors train before they assess the submissions of students.
 * <p>
 * It belongs to the exercise like every other participation and holds exactly one submission. No student or team takes part
 * in it, so queries that count or list the work of students have to select {@code StudentParticipation}.
 */
@Entity
@DiscriminatorValue("EP")
@SecondaryTable(name = "example_participation_details")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class ExampleParticipation extends Participation {

    /** The discriminator the client reads to tell participation kinds apart. */
    public static final String TYPE = "example";

    /** Optional. Tutors see it in the list of examples they train with. */
    @Column(name = "title", table = "example_participation_details")
    private String title;

    @Column(name = "used_for_tutorial", table = "example_participation_details")
    private Boolean usedForTutorial;

    @Column(name = "assessment_explanation", table = "example_participation_details")
    private String assessmentExplanation;

    @ManyToMany(mappedBy = "trainedExampleParticipations")
    @JsonIgnoreProperties({ "trainedExampleParticipations", "assessedExercise" })
    private Set<TutorParticipation> tutorParticipations = new HashSet<>();

    @Nullable
    public String getTitle() {
        return title;
    }

    public void setTitle(@Nullable String title) {
        this.title = title;
    }

    public boolean isUsedForTutorial() {
        return Boolean.TRUE.equals(usedForTutorial);
    }

    public void setUsedForTutorial(Boolean usedForTutorial) {
        this.usedForTutorial = usedForTutorial;
    }

    @Override
    public Exercise getExercise() {
        return exercise;
    }

    @Override
    public void setExercise(Exercise exercise) {
        this.exercise = exercise;
    }

    /**
     * @return the only submission of this example, or null if it was not saved yet
     */
    @JsonIgnore
    @Nullable
    public Submission getSubmission() {
        return getSubmissions().stream().findFirst().orElse(null);
    }

    /**
     * Makes the given submission the only one of this example.
     *
     * @param submission the submission this example shows
     */
    public void setSubmission(@Nullable Submission submission) {
        setSubmissions(new HashSet<>());
        if (submission != null) {
            addSubmission(submission);
        }
    }

    public Set<TutorParticipation> getTutorParticipations() {
        return tutorParticipations;
    }

    public void addTutorParticipations(TutorParticipation tutorParticipation) {
        this.tutorParticipations.add(tutorParticipation);
        tutorParticipation.getTrainedExampleParticipations().add(this);
    }

    public void setTutorParticipations(Set<TutorParticipation> tutorParticipations) {
        this.tutorParticipations = tutorParticipations;
    }

    public String getAssessmentExplanation() {
        return assessmentExplanation;
    }

    public ExampleParticipation assessmentExplanation(String assessmentExplanation) {
        this.assessmentExplanation = assessmentExplanation;
        return this;
    }

    public void setAssessmentExplanation(String assessmentExplanation) {
        this.assessmentExplanation = assessmentExplanation;
    }

    @Override
    public void filterSensitiveInformation() {
        // an example names no student or team
    }

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public String toString() {
        return "ExampleParticipation{" + "id=" + getId() + ", usedForTutorial='" + isUsedForTutorial() + "'" + "}";
    }
}
