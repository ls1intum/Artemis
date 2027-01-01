package de.tum.cit.aet.artemis.programming.dto;

import java.time.ZonedDateTime;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.programming.domain.AuthenticationMechanism;
import de.tum.cit.aet.artemis.programming.web.repository.RepositoryActionType;

/**
 * A stored entry of the access log of a repository, read without its user, participation and exercise. It is only used on the server, {@link VcsAccessLogDTO} is what clients see.
 *
 * @param id                      the id of the entry
 * @param userId                  the id of the user who accessed the repository, null for a build agent
 * @param name                    the name of the user, or the build agent and build job
 * @param email                   the email address of the user
 * @param repositoryActionType    what was done
 * @param authenticationMechanism how the user authenticated
 * @param commitHash              the commit that belongs to the action
 * @param ipAddress               where the access came from
 * @param timestamp               when it happened
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record VcsAccessLogEntryDTO(long id, @Nullable Long userId, String name, String email, RepositoryActionType repositoryActionType,
        AuthenticationMechanism authenticationMechanism, String commitHash, String ipAddress, ZonedDateTime timestamp) {
}
