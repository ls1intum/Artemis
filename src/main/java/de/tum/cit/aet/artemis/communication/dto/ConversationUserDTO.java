package de.tum.cit.aet.artemis.communication.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.dto.MemberSearchDTO;
import de.tum.cit.aet.artemis.core.dto.UserPublicInfoDTO;
import de.tum.cit.aet.artemis.core.util.ServedFileUrl;

/**
 * Extension of the UserPublicInfoDTO with special flags for the conversation context
 */
// TODO: convert to record
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public class ConversationUserDTO extends UserPublicInfoDTO {

    private Boolean isChannelModerator;

    private Boolean isRequestingUser;

    /** Only channels expose moderator status. Leave it unset for direct and group chats. */
    public ConversationUserDTO(MemberSearchDTO member, boolean channel) {
        super(member);
        if (channel) {
            this.isChannelModerator = member.moderator();
        }
    }

    public ConversationUserDTO(User user) {
        super(user);
    }

    public ConversationUserDTO(long userId, @Nullable String login, @Nullable String firstName, @Nullable String lastName, @Nullable String storedImageUrl) {
        setId(userId);
        setLogin(login);
        setName(User.displayName(firstName, lastName, login));
        setFirstName(firstName);
        setLastName(lastName);
        setImageUrl(ServedFileUrl.profilePicture(userId, storedImageUrl));
    }

    public ConversationUserDTO() {
        // Empty constructor needed for Jackson.
    }

    public Boolean getIsChannelModerator() {
        return isChannelModerator;
    }

    public void setIsChannelModerator(Boolean isChannelModerator) {
        this.isChannelModerator = isChannelModerator;
    }

    public Boolean getIsRequestingUser() {
        return isRequestingUser;
    }

    public void setIsRequestingUser(Boolean requestingUser) {
        isRequestingUser = requestingUser;
    }
}
