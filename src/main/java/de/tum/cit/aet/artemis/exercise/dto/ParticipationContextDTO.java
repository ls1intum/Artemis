package de.tum.cit.aet.artemis.exercise.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.dto.UserNameDTO;
import de.tum.cit.aet.artemis.course.dto.CourseForQuizExerciseDTO;

/**
 * A student participation with its exercise and the members of its team, which decide who may see its submissions.
 *
 * @param participation the participation
 * @param exercise      the exercise
 * @param teamMembers   the members of the team, empty for a single student
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ParticipationContextDTO(ParticipationRowDTO participation, ExerciseContextDTO exercise, List<UserNameDTO> teamMembers) {

    /** Used by the query, which selects one row per participation. The members are read separately. */
    public ParticipationContextDTO(ParticipationRowDTO participation, ExerciseContextDTO exercise) {
        this(participation, exercise, List.of());
    }

    public ParticipationContextDTO withTeamMembers(List<UserNameDTO> teamMembers) {
        return new ParticipationContextDTO(participation, exercise, teamMembers);
    }

    public ParticipationContextDTO withExercise(ExerciseContextDTO exercise) {
        return new ParticipationContextDTO(participation, exercise, teamMembers);
    }

    /**
     * @param login the login of a user
     * @return whether the user is the student of the participation or a member of its team
     */
    public boolean isOwnedBy(String login) {
        return participation.studentId() != null ? participation.studentLogin().equals(login) : teamMembers.stream().anyMatch(member -> member.login().equals(login));
    }

    /**
     * @return the team with its members, null for a single student
     */
    public @Nullable TeamDTO team() {
        return participation.teamId() == null ? null : new TeamDTO(participation.teamId(), participation.teamName(), participation.teamShortName(), teamMembers);
    }

    /**
     * @return the participation as nested in results and submissions
     */
    public ParticipationDTO toParticipationDTO() {
        ExerciseRowDTO row = exercise.exercise();
        CourseForQuizExerciseDTO course = exercise.course();
        var courseDTO = course == null ? null : new ParticipationDTO.CourseDTO(course.id(), course.accuracyOfScores());
        var exerciseDTO = new ParticipationDTO.ParticipationExerciseDTO(row.id(), row.exerciseType(), row.type(), row.assessmentType(), row.dueDate(), row.assessmentDueDate(),
                row.maxPoints(), courseDTO);
        return new ParticipationDTO(participation.id(), participation.testRun(), participation.type(), participation.initializationState(), null, exerciseDTO);
    }
}
