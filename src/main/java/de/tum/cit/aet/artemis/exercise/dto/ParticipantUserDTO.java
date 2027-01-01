package de.tum.cit.aet.artemis.exercise.dto;

import java.time.Instant;

import org.hibernate.Hibernate;
import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A user as the participation and result payloads of the exercise details and the participation submissions put it on
 * the wire: the student of an individual participation, the members and owner of a team, and the assessor of a result.
 * <p>
 * It repeats every scalar the {@code User} entity serialized, because the exercise details route is reachable with a
 * SCORPIO tool token and its consumer cannot be read in this repository. The entity's associations (authorities,
 * organizations, saved posts, tutorial group registrations, learner profile) are never initialized on these routes, so
 * the entity left them off the wire and this record does not carry them. The registration number is not shown on these routes.
 *
 * @param id                    the id of the user
 * @param createdDate           when the account was created
 * @param login                 the login
 * @param participantIdentifier the login again, as the participant identifier
 * @param firstName             the first name
 * @param lastName              the last name
 * @param name                  the display name
 * @param email                 the email address
 * @param imageUrl              the profile picture
 * @param activated             whether the account is activated
 * @param langKey               the preferred language
 * @param internal              whether the account is managed by Artemis
 * @param testUser              whether the account is a test user
 * @param bot                   whether the account is a bot
 * @param deleted               whether the account is a legacy tombstone
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ParticipantUserDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long id, @Nullable Instant createdDate,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String login, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String participantIdentifier,
        @Nullable String firstName, @Nullable String lastName, @Nullable String name, @Nullable String email, @Nullable String imageUrl,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean activated, @Nullable String langKey, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean internal,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean testUser, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean bot,
        @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean deleted) {

    /**
     * Maps a user, or nothing when it was not loaded.
     *
     * @param user the user, may be {@code null} or an uninitialized proxy
     * @return the user as the payloads carry it, or {@code null}
     */
    public static @Nullable ParticipantUserDTO of(@Nullable User user) {
        if (user == null || !Hibernate.isInitialized(user)) {
            return null;
        }
        return new ParticipantUserDTO(user.getId(), user.getCreatedDate(), user.getLogin(), user.getParticipantIdentifier(), user.getFirstName(), user.getLastName(),
                user.getName(), user.getEmail(), user.getImageUrl(), user.getActivated(), user.getLangKey(), user.isInternal(), user.isTestUser(), user.isBot(), user.isDeleted());
    }

    /** Used by the queries, which select the stored columns of a user. All columns are null if the query joins a user that does not exist. */
    public ParticipantUserDTO(@Nullable Long id, @Nullable Instant createdDate, @Nullable String login, @Nullable String firstName, @Nullable String lastName,
            @Nullable String email, @Nullable String imageUrl, @Nullable Boolean activated, @Nullable String langKey, @Nullable Boolean internal, @Nullable Boolean testUser,
            @Nullable Boolean deleted) {
        this(id, createdDate, login, login, firstName, lastName, User.displayName(firstName, lastName, login), email, ServedFileUrl.profilePicture(id, imageUrl),
                Boolean.TRUE.equals(activated), langKey, Boolean.TRUE.equals(internal), Boolean.TRUE.equals(testUser), User.IRIS_BOT_LOGIN.equals(login),
                Boolean.TRUE.equals(deleted));
    }
}
