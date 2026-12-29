import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Observable } from 'rxjs';
import { TranslateService } from '@ngx-translate/core';
import { ChannelDTO, getAsChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { ConversationDTO } from 'app/communication/shared/entities/conversation/conversation.model';
import { GroupChatDTO } from 'app/communication/shared/entities/conversation/group-chat.model';
import { OneToOneChatDTO } from 'app/communication/shared/entities/conversation/one-to-one-chat.model';
import { ConversationApi } from 'app/openapi/api/conversation-api';
import { ConversationMentionApi } from 'app/openapi/api/conversation-mention-api';
import { Conversation } from 'app/openapi/model/conversation';
import { ConversationUser } from 'app/openapi/model/conversation-user';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { AccountService } from 'app/core/auth/account.service';
import { ConversationService } from 'app/communication/conversations/service/conversation.service';
import { ConversationUserDTO } from 'app/communication/shared/entities/conversation/conversation-user-dto.model';
import { generateExampleChannelDTO, generateExampleGroupChatDTO, generateOneToOneChatDTO } from 'test/helpers/sample/conversationExampleModels';
import { HttpResponse, provideHttpClient } from '@angular/common/http';

describe('ConversationService', () => {
    let service: ConversationService;
    let api: ConversationApi;
    let mentionApi: ConversationMentionApi;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
            ],
        });
        service = TestBed.inject(ConversationService);
        api = TestBed.inject(ConversationApi);
        mentionApi = TestBed.inject(ConversationMentionApi);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    it('loads the conversations and converts each kind to its own class with dates', () => {
        const creationDate = '2026-01-01T09:00:00.000Z';
        const endDate = '2026-02-01T09:00:00.000Z';
        const fromServer: Conversation[] = [
            { type: 'channel', id: 1, name: 'general', creationDate, subTypeReferenceEndDate: endDate },
            { type: 'groupChat', id: 2, creationDate, members: [{ login: 'first', isRequestingUser: true }] },
            { type: 'oneToOneChat', id: 3, creationDate, unreadMessagesCount: 4, members: [{ login: 'second', isRequestingUser: false }] },
        ];
        let conversations: ConversationDTO[] = [];
        service.getConversationsOfUser(5).subscribe((loaded) => (conversations = loaded));
        httpMock.expectOne({ method: 'GET', url: '/api/communication/courses/5/conversations' }).flush(fromServer);

        expect(conversations.map((conversation) => conversation.constructor)).toEqual([ChannelDTO, GroupChatDTO, OneToOneChatDTO]);
        expect(conversations.map((conversation) => conversation.creationDate?.toISOString())).toEqual([creationDate, creationDate, creationDate]);
        expect(getAsChannelDTO(conversations[0])?.subTypeReferenceEndDate?.toISOString()).toBe(endDate);
        expect(conversations[1]).toMatchObject({ id: 2, members: [{ login: 'first', isRequestingUser: true }] });
        expect(conversations[2]).toMatchObject({ id: 3, unreadMessagesCount: 4, members: [{ login: 'second', isRequestingUser: false }] });
    });

    // The generated methods take the ids as plain numbers. A parameter that moves in a later generation would send them in the wrong place.
    it.each<{ name: string; call: () => Observable<unknown>; method: string; url: string }>([
        { name: 'favorite', call: () => api.updateIsFavorite(5, 42, true), method: 'POST', url: '/conversations/42/favorite?isFavorite=true' },
        { name: 'hidden', call: () => api.updateIsHidden(5, 42, false), method: 'POST', url: '/conversations/42/hidden?isHidden=false' },
        { name: 'muted', call: () => api.updateIsMuted(5, 42, true), method: 'POST', url: '/conversations/42/muted?isMuted=true' },
        { name: 'read', call: () => api.markAsRead(5, 42), method: 'PATCH', url: '/conversations/42/mark-as-read' },
        { name: 'unread', call: () => api.markMessageAsUnread(5, 42, 7), method: 'PATCH', url: '/conversations/42/messages/7/mark-as-unread' },
        { name: 'enable', call: () => api.enableCommunication(5, true), method: 'PUT', url: '/enable?withMessaging=true' },
        { name: 'enable without messaging', call: () => api.enableCommunication(5, false), method: 'PUT', url: '/enable?withMessaging=false' },
        { name: 'mentions', call: () => mentionApi.suggestMentionRecipients(5, 42, 'ada'), method: 'GET', url: '/conversations/42/members/mentions?loginOrName=ada' },
        {
            // The server refuses a search without the term, so the empty term of the first page has to arrive too
            name: 'first member page',
            call: () => api.searchMembersOfConversation(5, 42, '', undefined, 0, 10, ['firstName,asc', 'lastName,asc']),
            method: 'GET',
            url: '/conversations/42/members/search?loginOrName=&page=0&size=10&sort=firstName%2Casc&sort=lastName%2Casc',
        },
        {
            name: 'member search',
            call: () => api.searchMembersOfConversation(5, 42, 'ada', 'TUTOR', 1, 10, ['firstName,asc', 'lastName,asc']),
            method: 'GET',
            url: '/conversations/42/members/search?loginOrName=ada&filter=TUTOR&page=1&size=10&sort=firstName%2Casc&sort=lastName%2Casc',
        },
    ])('sends the $name request to its own path', ({ call, method, url }) => {
        call().subscribe();
        const request = httpMock.expectOne({ method, url: '/api/communication/courses/5' + url });
        expect(request.request.body).toBeNull();
        request.flush(null);
    });

    it('returns the found members together with the total count of the header', () => {
        const members: ConversationUser[] = [
            { id: 1, login: 'ada', isRequestingUser: false },
            { id: 2, login: 'grace', isRequestingUser: true },
        ];
        let response: HttpResponse<ConversationUser[]> | undefined;
        api.searchMembersOfConversation(5, 42, 'a', undefined, 0, 2).subscribe((found) => (response = found));
        httpMock
            .expectOne({ method: 'GET', url: '/api/communication/courses/5/conversations/42/members/search?loginOrName=a&page=0&size=2' })
            .flush(members, { headers: { 'X-Total-Count': '11' } });
        expect(response?.body).toEqual(members);
        expect(response?.headers.get('X-Total-Count')).toBe('11');
    });

    it('should return the correct conversation name', () => {
        const requestingUser = { id: 1, login: 'test', isRequestingUser: true } as ConversationUserDTO;
        const otherUser = { isRequestingUser: false, firstName: 'timo', lastName: 'moritz', login: 'login' } as ConversationUserDTO;
        const otherUserTwo = { isRequestingUser: false, firstName: 'albert', lastName: 'einstein', login: 'login2' } as ConversationUserDTO;
        const otherUserThree = { isRequestingUser: false, firstName: 'peter', lastName: 'max', login: 'login3' } as ConversationUserDTO;

        // undefined
        expect(service.getConversationName(undefined)).toBe('');
        // channel
        const channel = generateExampleChannelDTO({} as ChannelDTO);
        expect(service.getConversationName(channel)).toBe(channel.name);
        // one to one chat
        const oneToOneChat = generateOneToOneChatDTO({});
        oneToOneChat.members = [requestingUser, otherUser];
        expect(service.getConversationName(oneToOneChat)).toBe('timo moritz');
        expect(service.getConversationName(oneToOneChat, true)).toBe('timo moritz (login)');
        // group chat with explicit name
        const groupChat = generateExampleGroupChatDTO({ name: 'hello' });
        expect(service.getConversationName(groupChat)).toBe(groupChat.name);
        // group chat without any other user
        const groupChatWithoutOtherUser = generateExampleGroupChatDTO({ name: '' });
        groupChatWithoutOtherUser.members = [requestingUser];
        expect(service.getConversationName(groupChatWithoutOtherUser)).toBe('artemisApp.conversationsLayout.onlyYou');
        // group chat without explicit name and one other
        const groupChatWithOneOther = generateExampleGroupChatDTO({ name: '' });
        groupChatWithOneOther.members = [requestingUser, otherUser];
        expect(service.getConversationName(groupChatWithOneOther)).toBe('timo moritz');
        expect(service.getConversationName(groupChatWithOneOther, true)).toBe('timo moritz (login)');
        // group chat without explicit name and two others
        const groupChatWithTwoOthers = generateExampleGroupChatDTO({ name: '' });
        groupChatWithTwoOthers.members = [requestingUser, otherUser, otherUserTwo];
        expect(service.getConversationName(groupChatWithTwoOthers)).toBe('timo moritz, albert einstein');
        // group chat without explicit name and three others
        const groupChatWithThreeOthers = generateExampleGroupChatDTO({ name: '' });
        groupChatWithThreeOthers.members = [requestingUser, otherUser, otherUserTwo, otherUserThree];
        expect(service.getConversationName(groupChatWithThreeOthers)).toBe('timo moritz, albert einstein, artemisApp.conversationsLayout.others');
    });
});
