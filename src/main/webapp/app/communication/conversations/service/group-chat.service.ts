import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { toGroupChatDTO } from 'app/communication/conversations/service/conversation-dto-mapper';
import { ConversationType } from 'app/communication/shared/entities/conversation/conversation.model';
import { GroupChatDTO } from 'app/communication/shared/entities/conversation/group-chat.model';
import { AccountService } from 'app/core/auth/account.service';
import { GroupChatApi } from 'app/openapi/api/group-chat-api';

/**
 * Creates, renames and leaves group chats through the generated client. Calls that need no conversion use {@link GroupChatApi} directly.
 */
@Service()
export class GroupChatService {
    private readonly groupChatApi = inject(GroupChatApi);
    private readonly accountService = inject(AccountService);

    create(courseId: number, loginsOfChatPartners: string[]): Observable<GroupChatDTO> {
        return this.groupChatApi.startGroupChat(courseId, { memberLogins: loginsOfChatPartners }).pipe(map(toGroupChatDTO));
    }

    update(courseId: number, groupChatId: number, groupChatDTO: GroupChatDTO): Observable<GroupChatDTO> {
        return this.groupChatApi.updateGroupChat(courseId, groupChatId, { type: ConversationType.GROUP_CHAT, name: groupChatDTO.name }).pipe(map(toGroupChatDTO));
    }

    removeUsersFromGroupChat(courseId: number, groupChatId: number, logins?: string[]): Observable<void> {
        // if no explicit login is given we assume self deregistration
        const login = this.accountService.userIdentity()?.login;
        return this.groupChatApi.deregisterUsersFromGroupChat(courseId, groupChatId, logins ?? (login ? [login] : []));
    }
}
