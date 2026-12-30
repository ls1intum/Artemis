package de.tum.cit.aet.artemis.communication.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "type", visible = true)
// @formatter:off
@JsonSubTypes({
    @JsonSubTypes.Type(value = OneToOneChatDTO.class, name = "oneToOneChat"),
    @JsonSubTypes.Type(value = GroupChatDTO.class, name = "groupChat"),
    @JsonSubTypes.Type(value = ChannelDTO.class, name = "channel"),
})
// @formatter:on
// TODO: convert to record / interface
public class ConversationDTO {

    /**
     * Determines the type of the conversation, either "channel" , "groupChat" or "oneToOneChat" depending on the subclass
     */
    private String type;

    @SuppressWarnings("PMD.ShortVariable")
    private Long id;

    private ZonedDateTime creationDate;

    private ZonedDateTime lastMessageDate;

    private ConversationUserDTO creator;

    // property not taken from entity
    private ZonedDateTime lastReadDate;

    // property not taken from entity
    private Long unreadMessagesCount;

    // TODO: use boolean where possible

    // property not taken from entity
    private Boolean isFavorite;

    // property not taken from entity
    private Boolean isHidden;

    // property not taken from entity
    private Boolean isMuted;

    // property not taken from entity
    private Boolean isCreator;

    // property not taken from entity
    private Boolean isMember;

    // property not taken from entity
    private Integer numberOfMembers;

    protected ConversationDTO(Conversation conversation, String type) {
        this.id = conversation.getId();
        this.creationDate = conversation.getCreationDate();
        this.lastMessageDate = conversation.getLastMessageDate();
        if (conversation.getCreator() != null) {
            this.creator = new ConversationUserDTO(conversation.getCreator());
        }
        this.type = type;
    }

    protected ConversationDTO(String type) {
        this.type = type;
    }

    protected ConversationDTO() {
        // default constructor
    }

    /**
     * Doubles as the polymorphic discriminator: the class is mapped with {@code As.EXISTING_PROPERTY}, so this one
     * property carries the type id instead of Jackson writing a second copy of it next to this one.
     *
     * @return the conversation type, one of {@code channel}, {@code groupChat} or {@code oneToOneChat}
     */
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "Kind of conversation: channel, groupChat or oneToOneChat. The server refuses a request without it.")
    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    @SuppressWarnings("PMD.ShortVariable")
    public Long getId() {
        return id;
    }

    @SuppressWarnings("PMD.ShortVariable")
    public void setId(Long id) {
        this.id = id;
    }

    public ZonedDateTime getCreationDate() {
        return creationDate;
    }

    public void setCreationDate(ZonedDateTime creationDate) {
        this.creationDate = creationDate;
    }

    @Schema(description = "Time of the last message, if one exists")
    public ZonedDateTime getLastMessageDate() {
        return lastMessageDate;
    }

    public void setLastMessageDate(ZonedDateTime lastMessageDate) {
        this.lastMessageDate = lastMessageDate;
    }

    public Boolean getIsMember() {
        return isMember;
    }

    public void setIsMember(Boolean member) {
        isMember = member;
    }

    public Integer getNumberOfMembers() {
        return numberOfMembers;
    }

    public void setNumberOfMembers(Integer numberOfMembers) {
        this.numberOfMembers = numberOfMembers;
    }

    @Schema(description = "User who created the conversation, if it has a creator")
    public ConversationUserDTO getCreator() {
        return creator;
    }

    public void setCreator(ConversationUserDTO creator) {
        this.creator = creator;
    }

    public Boolean getIsCreator() {
        return isCreator;
    }

    public void setIsCreator(Boolean creator) {
        isCreator = creator;
    }

    public Boolean getIsFavorite() {
        return isFavorite;
    }

    public void setIsFavorite(Boolean favorite) {
        isFavorite = favorite;
    }

    public Boolean getIsHidden() {
        return isHidden;
    }

    public void setIsHidden(Boolean hidden) {
        isHidden = hidden;
    }

    public Boolean getIsMuted() {
        return isMuted;
    }

    public void setIsMuted(Boolean isMuted) {
        this.isMuted = isMuted;
    }

    @Schema(description = "Last read time, when set for the requesting participant")
    public ZonedDateTime getLastReadDate() {
        return lastReadDate;
    }

    public void setLastReadDate(ZonedDateTime lastReadDate) {
        this.lastReadDate = lastReadDate;
    }

    @Schema(description = "Unread message count for the requesting participant, when available")
    public Long getUnreadMessagesCount() {
        return unreadMessagesCount;
    }

    public void setUnreadMessagesCount(Long unreadMessagesCount) {
        this.unreadMessagesCount = unreadMessagesCount;
    }

    @Override
    public String toString() {
        return "ConversationDTO{" + "type='" + type + '\'' + ", id=" + id + ", creationDate=" + creationDate + ", lastMessageDate=" + lastMessageDate + ", unreadMessageCount="
                + unreadMessagesCount + ", lastReadDate=" + lastReadDate + ", isMember=" + isMember + ", isFavorite=" + isFavorite + ", isHidden=" + isHidden + ", isCreator="
                + isCreator + ", numberOfMembers=" + numberOfMembers + ", creator=" + (creator != null ? creator.getName() : "") + '}';
    }

}
