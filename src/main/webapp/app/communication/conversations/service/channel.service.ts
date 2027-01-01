import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { toChannelDTO, toChannelRequest } from 'app/communication/conversations/service/conversation-dto-mapper';
import { ChannelDTO } from 'app/communication/shared/entities/conversation/channel.model';
import { AccountService } from 'app/core/auth/account.service';
import { ChannelApi } from 'app/openapi/api/channel-api';

/**
 * Reads and writes the channels of a course through the generated client. Calls that need no conversion use {@link ChannelApi} directly.
 */
@Service()
export class ChannelService {
    private readonly channelApi = inject(ChannelApi);
    private readonly accountService = inject(AccountService);

    getChannelsOfCourse(courseId: number): Observable<ChannelDTO[]> {
        return this.channelApi.getCourseChannelsOverview(courseId).pipe(map((channels) => channels.map(toChannelDTO)));
    }

    getChannelsOfCourseForStaff(courseId: number): Observable<ChannelDTO[]> {
        return this.channelApi.getCourseChannelsOverviewForStaff(courseId).pipe(map((channels) => channels.map(toChannelDTO)));
    }

    getChannelsOfCourseForInstructor(courseId: number): Observable<ChannelDTO[]> {
        return this.channelApi.getCourseChannelsOverviewForInstructor(courseId).pipe(map((channels) => channels.map(toChannelDTO)));
    }

    /** Emits null if the exercise has no channel. */
    getChannelOfExercise(courseId: number, exerciseId: number): Observable<ChannelDTO | null> {
        return this.channelApi.getExerciseChannel(courseId, exerciseId).pipe(map((channel) => channel && toChannelDTO(channel)));
    }

    /** Emits null if the lecture has no channel. */
    getChannelOfLecture(courseId: number, lectureId: number): Observable<ChannelDTO | null> {
        return this.channelApi.getLectureChannel(courseId, lectureId).pipe(map((channel) => channel && toChannelDTO(channel)));
    }

    create(courseId: number, channelDTO: ChannelDTO): Observable<ChannelDTO> {
        return this.channelApi.createChannel(courseId, toChannelRequest(channelDTO)).pipe(map(toChannelDTO));
    }

    update(courseId: number, channelId: number, channelDTO: ChannelDTO): Observable<ChannelDTO> {
        return this.channelApi.updateChannel(courseId, channelId, toChannelRequest(channelDTO)).pipe(map(toChannelDTO));
    }

    deregisterUsersFromChannel(courseId: number, channelId: number, logins?: string[]): Observable<void> {
        // if no explicit login is given we assume self deregistration
        return this.channelApi.deregisterUsers(courseId, channelId, logins ?? this.ownLogin());
    }

    registerUsersToChannel(courseId: number, channelId: number, addAllStudents = false, addAllTutors = false, addAllInstructors = false, logins?: string[]): Observable<void> {
        // if no explicit login is given we assume self registration (will be ignored on the server if any of the addAll booleans is true)
        return this.channelApi.registerUsersToChannel(
            courseId,
            channelId,
            // only flags that are set become query parameters
            addAllStudents || undefined,
            addAllTutors || undefined,
            addAllInstructors || undefined,
            logins ?? this.ownLogin(),
        );
    }

    /**
     * Toggles the privacy status of a specified channel within a course.
     *
     * @param courseId The ID of the course to which the channel belongs.
     * @param channelId The ID of the channel whose privacy status will be changed.
     */
    toggleChannelPrivacy(courseId: number, channelId: number): Observable<ChannelDTO> {
        return this.channelApi.toggleChannelPrivacy(courseId, channelId).pipe(map(toChannelDTO));
    }

    private ownLogin(): string[] {
        const login = this.accountService.userIdentity()?.login;
        return login ? [login] : [];
    }
}
