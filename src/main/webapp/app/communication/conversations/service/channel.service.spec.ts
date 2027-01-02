import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { AccountService } from 'app/core/auth/account.service';
import { ChannelService } from 'app/communication/conversations/service/channel.service';
import { ChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { Channel } from 'app/openapi/model/channel';
import { ChannelSubType } from 'app/openapi/model/channel-sub-type';
import { ConversationUser } from 'app/openapi/model/conversation-user';

describe('ChannelService', () => {
    const base = '/api/communication/courses/1';
    // Every field differs from what a new ChannelDTO holds, so a field the conversion drops shows up.
    const creator: Required<ConversationUser> = {
        id: 10,
        login: 'instructor',
        name: 'Ada Instructor',
        firstName: 'Ada',
        lastName: 'Instructor',
        imageUrl: 'ada.png',
        isInstructor: true,
        isEditor: true,
        isTeachingAssistant: true,
        isStudent: true,
        isChannelModerator: true,
        isRequestingUser: true,
    };
    const channelFromServer: Required<Channel> = {
        id: 2,
        type: 'channel',
        name: 'exercise-channel',
        description: 'channel description',
        topic: 'channel topic',
        subType: 'exercise',
        subTypeReferenceId: 3,
        tutorialGroupId: 6,
        tutorialGroupTitle: 'tutorial group',
        isPublic: true,
        isAnnouncementChannel: true,
        isArchived: true,
        isCourseWide: true,
        isChannelModerator: true,
        hasChannelModerationRights: true,
        isMember: true,
        isCreator: true,
        isFavorite: true,
        isHidden: true,
        isMuted: true,
        numberOfMembers: 5,
        unreadMessagesCount: 4,
        creator,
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
        const { creationDate, lastMessageDate, lastReadDate, subTypeReferenceStartDate, subTypeReferenceEndDate, ...fieldsWithoutDates } = channelFromServer;
        expect(channel).toMatchObject(fieldsWithoutDates);
        expect(channel?.creationDate?.toISOString()).toBe(new Date(creationDate).toISOString());
        expect(channel?.lastMessageDate?.toISOString()).toBe(new Date(lastMessageDate).toISOString());
        expect(channel?.lastReadDate?.toISOString()).toBe(new Date(lastReadDate).toISOString());
        expect(channel?.subTypeReferenceStartDate?.toISOString()).toBe(new Date(subTypeReferenceStartDate).toISOString());
        expect(channel?.subTypeReferenceEndDate?.toISOString()).toBe(new Date(subTypeReferenceEndDate).toISOString());
    });

    it('reads the channel of a lecture', async () => {
        const result = firstValueFrom(service.getChannelOfLecture(1, 8));
        httpMock.expectOne({ method: 'GET', url: base + '/lectures/8/channel' }).flush({ ...channelFromServer, subType: 'lecture', subTypeReferenceId: 8 });
        const channel = await result;
        expect(channel).toBeInstanceOf(ChannelDTO);
        expect(channel).toMatchObject({ id: 2, subType: ChannelSubType.Lecture, subTypeReferenceId: 8 });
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

    it.each([
        { flag: 'addAllStudents', groups: [true, false, false] },
        { flag: 'addAllTutors', groups: [false, true, false] },
        { flag: 'addAllInstructors', groups: [false, false, true] },
    ])('sends only $flag when only this group is added', ({ flag, groups }) => {
        const [students, tutors, instructors] = groups;
        // the dialog passes an empty list of logins when it adds whole groups
        service.registerUsersToChannel(1, 2, students, tutors, instructors, []).subscribe();
        const request = httpMock.expectOne({ method: 'POST', url: `${base}/channels/2/register?${flag}=true` });
        expect(request.request.body).toEqual([]);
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
