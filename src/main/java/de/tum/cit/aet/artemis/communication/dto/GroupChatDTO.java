package de.tum.cit.aet.artemis.communication.dto;

import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.communication.domain.conversation.GroupChat;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
@SchemaProperty(name = "type", schema = @Schema(type = "string", allowableValues = { "groupChat" }, description = "Always groupChat. The server refuses a request without it."))
// TODO: convert to record
public class GroupChatDTO extends ConversationDTO {

    private String name;

    public Set<ConversationUserDTO> members;

    public Set<ConversationUserDTO> getMembers() {
        return members;
    }

    public void setMembers(Set<ConversationUserDTO> members) {
        this.members = members;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public GroupChatDTO(GroupChat groupChat) {
        super(groupChat, "groupChat");
        this.name = groupChat.getName();
    }

    public GroupChatDTO() {
        this.setType("groupChat");
    }

    @Override
    public String toString() {
        return "GroupChatDTO{" + "name='" + name + '\'' + "members=" + members + "} " + super.toString();
    }
}
