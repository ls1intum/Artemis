import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { GroupChatService } from 'app/communication/conversations/service/group-chat.service';
import { ConversationType } from 'app/communication/shared/entities/conversation/conversation.model';
import { GroupChatDTO } from 'app/communication/shared/entities/conversation/group-chat.model';
import { AccountService } from 'app/core/auth/account.service';
import { GroupChat } from 'app/openapi/model/group-chat';

describe('GroupChatService', () => {
    const base = '/api/communication/courses/1/group-chats';
    const chatFromServer: GroupChat = {
        id: 2,
        type: 'groupChat',
        name: 'renamed',
        creationDate: '2026-01-01T09:00:00Z',
        members: [{ login: 'self', isRequestingUser: true }, { login: 'other' }],
    };
    let service: GroupChatService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: AccountService, useValue: { userIdentity: () => ({ login: 'self' }) } }],
        });
        service = TestBed.inject(GroupChatService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => httpMock.verify());

    it('creates a group chat and converts it with its members', async () => {
        const result = firstValueFrom(service.create(1, ['other', 'third']));
        const request = httpMock.expectOne({ method: 'POST', url: base });
        expect(request.request.body).toEqual({ memberLogins: ['other', 'third'] });
        request.flush(chatFromServer, { status: 201, statusText: 'Created' });
        const chat = await result;
        expect(chat).toBeInstanceOf(GroupChatDTO);
        expect(chat).toMatchObject({ id: 2, type: ConversationType.GROUP_CHAT, name: 'renamed' });
        expect(chat.members).toMatchObject([{ login: 'self', isRequestingUser: true }, { login: 'other' }]);
        expect(chat.creationDate?.toISOString()).toBe('2026-01-01T09:00:00.000Z');
    });

    it('sends only the type and the name when renaming a group chat', async () => {
        const chat = new GroupChatDTO();
        chat.name = 'renamed';
        const result = firstValueFrom(service.update(1, 2, chat));
        const request = httpMock.expectOne({ method: 'PUT', url: base + '/2' });
        expect(request.request.body).toEqual({ type: 'groupChat', name: 'renamed' });
        request.flush(chatFromServer);
        expect((await result).name).toBe('renamed');
    });

    it.each([
        { logins: undefined, body: ['self'] },
        { logins: ['other'], body: ['other'] },
    ])('removes $body from a group chat', ({ logins, body }) => {
        service.removeUsersFromGroupChat(1, 2, logins).subscribe();
        const request = httpMock.expectOne({ method: 'POST', url: base + '/2/deregister' });
        expect(request.request.body).toEqual(body);
        request.flush(null);
    });
});
