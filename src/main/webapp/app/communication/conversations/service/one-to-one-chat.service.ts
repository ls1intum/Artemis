import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { toOneToOneChatDTO } from 'app/communication/conversations/service/conversation-dto-mapper';
import { OneToOneChatDTO } from 'app/communication/shared/entities/conversation/one-to-one-chat.model';
import { OneToOneChatApi } from 'app/openapi/api/one-to-one-chat-api';

/**
 * Starts one-to-one chats through the generated client. The server returns the existing chat if the two users already have one.
 */
@Service()
export class OneToOneChatService {
    private readonly oneToOneChatApi = inject(OneToOneChatApi);

    create(courseId: number, loginOfChatPartner: string): Observable<OneToOneChatDTO> {
        return this.oneToOneChatApi.startOneToOneChat(courseId, { login: loginOfChatPartner }).pipe(map(toOneToOneChatDTO));
    }

    createWithId(courseId: number, userIdOfChatPartner: number): Observable<OneToOneChatDTO> {
        return this.oneToOneChatApi.startOneToOneChat(courseId, { userId: userIdOfChatPartner }).pipe(map(toOneToOneChatDTO));
    }
}
