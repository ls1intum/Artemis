package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What the archiving needs to know about the repository of a student participation.
 *
 * @param id                the participation
 * @param repositoryUri     the URI of the repository
 * @param practice          whether it is a practice repository or a test run, which closes with the course and not with the exercise
 * @param individualDueDate the due date of this student or team if it differs from the exercise, otherwise {@code null}
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ArchiveParticipationDTO(long id, String repositoryUri, boolean practice, @Nullable ZonedDateTime individualDueDate) {

    /**
     * The same participation with another individual due date, to ask what would happen if the date were changed.
     *
     * @param newIndividualDueDate the new individual due date
     * @return the changed participation
     */
    public ArchiveParticipationDTO withIndividualDueDate(@Nullable ZonedDateTime newIndividualDueDate) {
        return new ArchiveParticipationDTO(id, repositoryUri, practice, newIndividualDueDate);
    }
}
