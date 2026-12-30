import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { OneToOneChatService } from 'app/communication/conversations/service/one-to-one-chat.service';
import { OneToOneChatDTO } from 'app/communication/shared/entities/conversation/one-to-one-chat.model';
import { OneToOneChat } from 'app/openapi/model/one-to-one-chat';

describe('OneToOneChatService', () => {
    const chatFromServer: OneToOneChat = { type: 'oneToOneChat', id: 3, creationDate: '2026-01-01T09:00:00.000Z', members: [{ login: 'partner', isRequestingUser: false }] };
    let service: OneToOneChatService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
        service = TestBed.inject(OneToOneChatService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => httpMock.verify());

    it.each([
        { by: 'login', start: () => service.create(1, 'partner'), body: { login: 'partner' } },
        { by: 'user id', start: () => service.createWithId(1, 42), body: { userId: 42 } },
    ])('starts a chat by $by and converts it with its members', async ({ start, body }) => {
        const result = firstValueFrom(start());
        const request = httpMock.expectOne({ method: 'POST', url: '/api/communication/courses/1/one-to-one-chats' });
        expect(request.request.body).toEqual(body);
        request.flush(chatFromServer, { status: 201, statusText: 'Created' });

        const chat = await result;
        expect(chat).toBeInstanceOf(OneToOneChatDTO);
        expect(chat).toMatchObject({ id: 3, members: [{ login: 'partner', isRequestingUser: false }] });
        expect(chat.creationDate?.toISOString()).toBe('2026-01-01T09:00:00.000Z');
    });
});
