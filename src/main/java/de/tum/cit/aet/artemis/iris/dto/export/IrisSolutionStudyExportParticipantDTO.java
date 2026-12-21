package de.tum.cit.aet.artemis.iris.dto.export;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.iris.domain.solutionstudy.IrisSolutionGroup;

/**
 * A student of the solution study as the export names them.
 *
 * @param userId     the student
 * @param group      the student's group
 * @param assignedAt when the tutor started the exercise for the student
 * @param login      the student's login
 * @param firstName  the student's first name
 * @param lastName   the student's last name
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record IrisSolutionStudyExportParticipantDTO(long userId, IrisSolutionGroup group, Instant assignedAt, String login, @Nullable String firstName, @Nullable String lastName) {
}
