package de.tum.cit.aet.artemis.communication.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.dto.UserNameRefDTO;
import de.tum.cit.aet.artemis.account.dto.UserSummaryDTO;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;

/**
 * Database projection of the author of a posting or a reaction. The id is null if a posting has no author.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PostingAuthorRowDTO(@Nullable Long id, @Nullable String firstName, @Nullable String lastName, @Nullable String login, @Nullable String imageUrl) {

    public boolean isBot() {
        return User.IRIS_BOT_LOGIN.equals(login);
    }

    private String name() {
        return User.displayName(firstName, lastName, login);
    }

    private String servedImageUrl() {
        return ServedFileUrl.profilePicture(id, imageUrl);
    }

    public @Nullable UserSummaryDTO toSummary() {
        return id == null ? null : new UserSummaryDTO(id, name(), servedImageUrl(), isBot());
    }

    public @Nullable UserNameRefDTO toNameReference() {
        return id == null ? null : new UserNameRefDTO(id, name());
    }

    public @Nullable AuthorDTO toAuthor() {
        return id == null ? null : new AuthorDTO(id, name(), servedImageUrl(), isBot());
    }
}
