import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { AccountService } from 'app/core/auth/account.service';
import { ChannelService } from 'app/communication/conversations/service/channel.service';
import { ChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { ConversationType } from 'app/communication/shared/entities/conversation/conversation.model';
import { Channel } from 'app/openapi/model/channel';
import { ChannelSubType } from 'app/openapi/model/channel-sub-type';

describe('ChannelService', () => {
    const base = '/api/communication/courses/1';
    const channelFromServer: Channel = {
        id: 2,
        type: 'channel',
        name: 'exercise-channel',
        subType: 'exercise',
        subTypeReferenceId: 3,
        isPublic: true,
        isAnnouncementChannel: false,
        isArchived: false,
        isCourseWide: false,
        isChannelModerator: false,
        hasChannelModerationRights: true,
        isMember: true,
        numberOfMembers: 5,
        unreadMessagesCount: 4,
        creator: { id: 10, login: 'instructor', isInstructor: true },
        creationDate: '2026-01-01T09:00:00Z',
        lastMessageDate: '2026-01-01T10:00:00Z',
        lastReadDate: '2026-01-01T11:00:00Z',
        subTypeReferenceStartDate: '2026-01-02T09:00:00Z',
        subTypeReferenceEndDate: '2026-01-03T09:00:00Z',
    };

    let service: ChannelService;
    let httpMock: HttpTestingController;
    let login: string | undefined;

    beforeEach(() => {
        login = 'self';
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: AccountService, useValue: { userIdentity: () => (login ? { login } : undefined) } }],
        });
        service = TestBed.inject(ChannelService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => httpMock.verify());

    it.each([
        { audience: 'students', call: () => service.getChannelsOfCourse(1), url: '/channels/overview' },
        { audience: 'staff', call: () => service.getChannelsOfCourseForStaff(1), url: '/channels/overview/for-staff' },
        { audience: 'instructors', call: () => service.getChannelsOfCourseForInstructor(1), url: '/channels/overview/for-instructor' },
    ])('reads the overview for $audience', async ({ call, url }) => {
        const result = firstValueFrom(call());
        httpMock.expectOne({ method: 'GET', url: base + url }).flush([channelFromServer]);
        const channels = await result;
        expect(channels).toHaveLength(1);
        expect(channels[0]).toBeInstanceOf(ChannelDTO);
        expect(channels[0].id).toBe(2);
    });

    it('converts every field of a channel, including the dates', async () => {
        const result = firstValueFrom(service.getChannelOfExercise(1, 3));
        httpMock.expectOne({ method: 'GET', url: base + '/exercises/3/channel' }).flush(channelFromServer);
        const channel = await result;
        expect(channel).toMatchObject({
            id: 2,
            type: ConversationType.CHANNEL,
            name: 'exercise-channel',
            subType: ChannelSubType.Exercise,
            subTypeReferenceId: 3,
            isPublic: true,
            isAnnouncementChannel: false,
            isArchived: false,
            isCourseWide: false,
            isChannelModerator: false,
            hasChannelModerationRights: true,
            isMember: true,
            numberOfMembers: 5,
            unreadMessagesCount: 4,
            creator: { id: 10, login: 'instructor', isInstructor: true },
        });
        expect(channel?.creationDate?.toISOString()).toBe('2026-01-01T09:00:00.000Z');
        expect(channel?.lastMessageDate?.toISOString()).toBe('2026-01-01T10:00:00.000Z');
        expect(channel?.lastReadDate?.toISOString()).toBe('2026-01-01T11:00:00.000Z');
        expect(channel?.subTypeReferenceStartDate?.toISOString()).toBe('2026-01-02T09:00:00.000Z');
        expect(channel?.subTypeReferenceEndDate?.toISOString()).toBe('2026-01-03T09:00:00.000Z');
    });

    it.each([
        { item: 'exercise', call: () => service.getChannelOfExercise(1, 3), url: '/exercises/3/channel' },
        { item: 'lecture', call: () => service.getChannelOfLecture(1, 3), url: '/lectures/3/channel' },
    ])('emits null when the $item has no channel', async ({ call, url }) => {
        const result = firstValueFrom(call());
        httpMock.expectOne({ method: 'GET', url: base + url }).flush(null);
        expect(await result).toBeNull();
    });

    it('sends the fields a user can edit when creating and updating a channel', async () => {
        const channel = new ChannelDTO();
        channel.id = 9;
        channel.name = 'new-channel';
        channel.description = 'description';
        channel.isPublic = true;
        const body = { type: 'channel', name: 'new-channel', description: 'description', isPublic: true, isAnnouncementChannel: false, isArchived: false, isCourseWide: false };

        const created = firstValueFrom(service.create(1, channel));
        const createRequest = httpMock.expectOne({ method: 'POST', url: base + '/channels' });
        expect(createRequest.request.body).toEqual(body);
        createRequest.flush(channelFromServer, { status: 201, statusText: 'Created' });
        expect((await created).id).toBe(2);

        const updated = firstValueFrom(service.update(1, 2, channel));
        const updateRequest = httpMock.expectOne({ method: 'PUT', url: base + '/channels/2' });
        expect(updateRequest.request.body).toEqual(body);
        updateRequest.flush(channelFromServer);
        expect((await updated).name).toBe('exercise-channel');
    });

    it.each([
        { logins: undefined, body: ['self'] },
        { logins: ['other'], body: ['other'] },
    ])('removes $body from a channel', ({ logins, body }) => {
        service.deregisterUsersFromChannel(1, 2, logins).subscribe();
        const request = httpMock.expectOne({ method: 'POST', url: base + '/channels/2/deregister' });
        expect(request.request.body).toEqual(body);
        request.flush(null);
    });

    it('sends no login when nobody is logged in', () => {
        login = undefined;
        service.deregisterUsersFromChannel(1, 2).subscribe();
        const request = httpMock.expectOne({ method: 'POST', url: base + '/channels/2/deregister' });
        expect(request.request.body).toEqual([]);
        request.flush(null);
    });

    it('joins a channel without query parameters', () => {
        service.registerUsersToChannel(1, 2).subscribe();
        const request = httpMock.expectOne({ method: 'POST', url: base + '/channels/2/register' });
        expect(request.request.body).toEqual(['self']);
        request.flush(null);
    });

    it('sends only the group flags that are set', () => {
        service.registerUsersToChannel(1, 2, true, false, true, ['other']).subscribe();
        const request = httpMock.expectOne({ method: 'POST', url: base + '/channels/2/register?addAllStudents=true&addAllInstructors=true' });
        expect(request.request.body).toEqual(['other']);
        request.flush(null);
    });

    it('toggles the privacy of a channel', async () => {
        const result = firstValueFrom(service.toggleChannelPrivacy(1, 2));
        const request = httpMock.expectOne({ method: 'POST', url: base + '/channels/2/toggle-privacy' });
        expect(request.request.body).toBeNull();
        request.flush({ ...channelFromServer, isPublic: false });
        expect((await result).isPublic).toBe(false);
    });
});
