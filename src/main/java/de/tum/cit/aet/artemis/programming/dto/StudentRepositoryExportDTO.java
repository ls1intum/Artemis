package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.localvc.service.LocalVCRepositoryUri;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;

/**
 * What the export of a student repository reads from the participation the repository belongs to.
 *
 * @param participationId       the id of the participation
 * @param exerciseId            the id of the programming exercise the participation belongs to
 * @param repositoryUri         the stored location of the repository, or null if the participation never got one
 * @param practiceMode          whether the participation is only used for practice
 * @param individualDueDate     the due date of this participation if it differs from the one of the exercise
 * @param participantIdentifier the login of the student or the short name of the team, or null without a participant
 * @param studentName           the display name of the student, or null if a team participates
 * @param studentEmail          the email address of the student, or null if a team participates
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentRepositoryExportDTO(long participationId, long exerciseId, @Nullable String repositoryUri, boolean practiceMode, @Nullable ZonedDateTime individualDueDate,
        @Nullable String participantIdentifier, @Nullable String studentName, @Nullable String studentEmail) {

    /**
     * Constructor for queries, which read the parts of the display name and leave the login empty for a team.
     */
    public StudentRepositoryExportDTO(long participationId, long exerciseId, String repositoryUri, Boolean practiceMode, ZonedDateTime individualDueDate, String teamShortName,
            String login, String firstName, String lastName, String email) {
        this(participationId, exerciseId, repositoryUri, Boolean.TRUE.equals(practiceMode), individualDueDate, login != null ? login : teamShortName,
                login != null ? User.displayName(firstName, lastName, login) : null, email);
    }

    /**
     * @param participation a participation with its student or team
     * @return what the export of its repository needs
     */
    public static StudentRepositoryExportDTO of(ProgrammingExerciseStudentParticipation participation) {
        var student = participation.getStudent();
        return new StudentRepositoryExportDTO(participation.getId(), participation.getExercise().getId(), participation.getRepositoryUri(), participation.isPracticeMode(),
                participation.getIndividualDueDate(), participation.getParticipantIdentifier(), student.map(User::getName).orElse(null), student.map(User::getEmail).orElse(null));
    }

    /**
     * @return the location of the repository, or null if there is none or it is malformed
     */
    @Nullable
    public LocalVCRepositoryUri vcsRepositoryUri() {
        return ProgrammingExerciseParticipation.parseRepositoryUri(repositoryUri);
    }

    /**
     * @param name a name to publish the export or the participant under
     * @return the name, marked with "practice-" if the participation is only used for practice
     */
    public String addPracticePrefix(String name) {
        return practiceMode ? "practice-" + name : name;
    }
}
