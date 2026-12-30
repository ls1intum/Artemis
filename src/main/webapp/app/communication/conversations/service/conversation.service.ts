import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { ConversationDTO } from 'app/communication/shared/entities/conversation/conversation.model';
import { TranslateService } from '@ngx-translate/core';
import { isChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { isGroupChatDTO } from 'app/communication/shared/entities/conversation/group-chat.model';
import { isOneToOneChatDTO } from 'app/communication/shared/entities/conversation/one-to-one-chat.model';
import { getUserLabel } from 'app/communication/course-conversations-components/other/conversation.util';
import { toConversationDTO } from 'app/communication/conversations/service/conversation-dto-mapper';
import { ConversationApi } from 'app/openapi/api/conversation-api';

/**
 * Names conversations and loads the conversations of the user. Calls that need no conversion use {@link ConversationApi} directly.
 */
@Service()
export class ConversationService {
    private readonly conversationApi = inject(ConversationApi);
    private translationService = inject(TranslateService);

    getConversationName(conversation: ConversationDTO | undefined, showLogin = false): string {
        if (!conversation) {
            return '';
        }
        if (isChannelDTO(conversation)) {
            let channelName = conversation.name ?? '';
            if (conversation.isArchived) {
                channelName += ' (' + this.translationService.instant('artemisApp.conversationsLayout.archived') + ')';
            }
            return channelName;
        } else if (isOneToOneChatDTO(conversation)) {
            const otherUser = conversation.members?.find((user) => user.isRequestingUser === false);
            return otherUser ? getUserLabel(otherUser, showLogin) : '';
        } else if (isGroupChatDTO(conversation)) {
            if (conversation.name && conversation.name.length > 0) {
                return conversation.name;
            }
            // fallback to the list of members if no name is set
            const members = conversation.members ?? [];
            const containsCurrentUser = members.some((member) => member.isRequestingUser);
            const membersWithoutUser = members.filter((member) => member.isRequestingUser === false);
            if (membersWithoutUser.length === 0) {
                return containsCurrentUser ? this.translationService.instant('artemisApp.conversationsLayout.onlyYou') : '';
            } else if (membersWithoutUser.length === 1) {
                return getUserLabel(membersWithoutUser[0], showLogin);
            } else if (membersWithoutUser.length === 2) {
                return `${getUserLabel(membersWithoutUser[0], false)}, ${getUserLabel(membersWithoutUser[1], false)}`;
            } else {
                return (
                    `${getUserLabel(membersWithoutUser[0], false)}, ${getUserLabel(membersWithoutUser[1], false)}, ` +
                    this.translationService.instant('artemisApp.conversationsLayout.others', { count: membersWithoutUser.length - 2 })
                );
            }
        } else {
            return '';
        }
    }

    getConversationsOfUser(courseId: number): Observable<ConversationDTO[]> {
        return this.conversationApi.getConversationsOfUser(courseId).pipe(map((conversations) => conversations.map(toConversationDTO)));
    }
}
