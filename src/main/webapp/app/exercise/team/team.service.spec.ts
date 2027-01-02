import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MockProvider } from 'ng-mocks';
import { TeamService } from './team.service';
import { AccountService } from 'app/core/auth/account.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { Course } from 'app/course/shared/entities/course.model';

import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { TextSubmission } from 'app/text/shared/entities/text-submission.model';
import dayjs from 'dayjs/esm';
import { Subject } from 'rxjs';
import { User } from 'app/account/user/user.model';
import { ConnectionState } from 'app/foundation/service/websocket.service';
import { Team, TeamAssignmentPayload } from 'app/exercise/shared/entities/team/team.model';
import { AssessmentQueueTeam } from 'app/exercise/team/team-api.mapper';
import { TeamApi } from 'app/openapi/api/team-api';
import { TeamImportStrategyType } from 'app/openapi/model/team-import-strategy-type';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import * as DownloadUtil from 'app/foundation/util/download.util';

describe('Team overview service', () => {
    let service: TeamService;
    let http: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), MockProvider(AccountService), MockProvider(WebsocketService)] });
        service = TestBed.inject(TeamService);
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        http.verify();
        vi.restoreAllMocks();
    });

    it.each([0, 1])('loads the team queue without requesting locks for round %s', (round) => {
        let queue: AssessmentQueueTeam[] = [];
        service.findAssessmentQueueTeams(7, round).subscribe((teams) => (queue = teams));
        http.expectOne({ method: 'GET', url: `/api/exercise/exercises/7/assessment-queue-teams?correction-round=${round}` }).flush([
            {
                id: 11,
                participationId: 12,
                shortName: 'pair',
                submission: {
                    id: 13,
                    submitted: true,
                    type: 'OTHER',
                    submissionExerciseType: 'programming',
                    submissionDate: '2026-01-01T10:00:00Z',
                    participation: {
                        id: 12,
                        type: 'programming',
                        testRun: false,
                        initializationState: 'INITIALIZED',
                        initializationDate: '2026-01-03T10:00:00Z',
                        individualDueDate: '2026-01-04T10:00:00Z',
                        participantName: 'Pair',
                    },
                    results: [{ id: 14, completionDate: '2026-01-02T10:00:00Z', assessmentType: 'SEMI_AUTOMATIC', correctionRound: 0, assessor: { id: 4, login: 'tutor' } }],
                },
            },
            { id: 21, participationId: 22, shortName: 'trio', submission: { id: 23, submissionExerciseType: 'programming' } },
        ]);

        expect(queue).toHaveLength(2);
        expect(queue[0]).toMatchObject({ id: 11, participationId: 12, shortName: 'pair' });
        expect(queue[1]).toMatchObject({ id: 21, participationId: 22, shortName: 'trio', submission: { id: 23 } });
        // the server leaves out `submitted` if the database has no value
        expect(queue[1].submission.submitted).toBeUndefined();
        const submission = queue[0].submission;
        expect(submission).toBeInstanceOf(ProgrammingSubmission);
        expect(submission).toMatchObject({ id: 13, submitted: true, type: 'OTHER', submissionExerciseType: 'programming' });
        expect(submission.submissionDate?.toISOString()).toBe('2026-01-01T10:00:00.000Z');
        expect(submission.participation).toMatchObject({ id: 12, type: 'programming', testRun: false, initializationState: 'INITIALIZED', participantName: 'Pair' });
        expect(submission.participation?.initializationDate?.toISOString()).toBe('2026-01-03T10:00:00.000Z');
        expect(submission.participation?.individualDueDate?.toISOString()).toBe('2026-01-04T10:00:00.000Z');
        const result = submission.results?.[0];
        expect(result).toMatchObject({ id: 14, assessmentType: 'SEMI_AUTOMATIC', correctionRound: 0, assessor: { id: 4, login: 'tutor' } });
        expect(result?.successful).toBeUndefined();
        expect(result?.completionDate?.toISOString()).toBe('2026-01-02T10:00:00.000Z');
    });

    it('keeps the language of a text submission in the queue, which the dashboard shows and sorts by', () => {
        let queue: AssessmentQueueTeam[] = [];
        service.findAssessmentQueueTeams(7).subscribe((teams) => (queue = teams));
        http.expectOne('/api/exercise/exercises/7/assessment-queue-teams?correction-round=0').flush([
            { id: 11, participationId: 12, shortName: 'pair', submission: { id: 13, submitted: true, submissionExerciseType: 'text', language: 'GERMAN' } },
        ]);

        expect(queue[0].submission).toBeInstanceOf(TextSubmission);
        expect(queue[0].submission).toMatchObject({ id: 13, submitted: true, language: 'GERMAN' });
    });

    it.each(['student', 'staff'] as const)('should request the explicit %s overview and preserve its payload', (purpose) => {
        let received: Course | undefined;
        service.findCourseWithExercisesAndParticipationsForTeam({ id: 7, isAtLeastInstructor: true }, { shortName: 'team' }, purpose).subscribe((course) => (received = course));
        http.expectOne({ method: 'GET', url: `/api/exercise/courses/7/teams/team/with-exercises-and-participations${purpose === 'staff' ? '/for-staff' : ''}` }).flush({
            id: 7,
            exercises: [
                {
                    id: 8,
                    title: 'Sorting',
                    type: 'text',
                    releaseDate: '2026-01-01T10:00:00Z',
                    dueDate: '2026-01-02T10:00:00Z',
                    teams: [{ id: 10, shortName: 'team', students: [{ id: 3, login: 'alice', name: 'Alice' }] }],
                    studentParticipations: [
                        {
                            id: 9,
                            type: 'student',
                            testRun: false,
                            submissionCount: 2,
                            initializationState: 'FINISHED',
                            initializationDate: '2026-01-03T10:00:00Z',
                            individualDueDate: '2026-01-04T10:00:00Z',
                            submissions: [
                                {
                                    id: 11,
                                    submitted: true,
                                    type: 'MANUAL',
                                    submissionExerciseType: 'text',
                                    submissionDate: '2026-01-05T10:00:00Z',
                                    results: [{ id: 12, assessmentType: 'MANUAL', completionDate: '2026-01-06T10:00:00Z' }],
                                },
                            ],
                        },
                    ],
                },
                { id: 13, type: 'programming', teams: [{ id: 14, shortName: 'team' }] },
            ],
        });

        const [exercise, exerciseWithoutParticipation] = received?.exercises ?? [];
        expect(exercise).toMatchObject({ id: 8, title: 'Sorting', type: 'text', teams: [{ id: 10, shortName: 'team', students: [{ id: 3, login: 'alice', name: 'Alice' }] }] });
        expect(exercise.releaseDate?.toISOString()).toBe('2026-01-01T10:00:00.000Z');
        expect(exercise.dueDate?.toISOString()).toBe('2026-01-02T10:00:00.000Z');
        const participation = exercise.studentParticipations?.[0];
        expect(participation).toMatchObject({ id: 9, type: 'student', submissionCount: 2, initializationState: 'FINISHED' });
        expect(participation?.initializationDate?.toISOString()).toBe('2026-01-03T10:00:00.000Z');
        expect(participation?.individualDueDate?.toISOString()).toBe('2026-01-04T10:00:00.000Z');
        const submission = participation?.submissions?.[0];
        expect(submission).toMatchObject({ id: 11, submitted: true, type: 'MANUAL', submissionExerciseType: 'text' });
        expect(submission?.submissionDate?.toISOString()).toBe('2026-01-05T10:00:00.000Z');
        expect(submission?.results?.[0]).toMatchObject({ id: 12, assessmentType: 'MANUAL' });
        expect(submission?.results?.[0].completionDate?.toISOString()).toBe('2026-01-06T10:00:00.000Z');
        // The table shows "not started" only if the participation is missing.
        expect(exerciseWithoutParticipation.studentParticipations).toBeUndefined();
    });

    it.each(['create', 'update'] as const)('sends only student and owner ids when teams %s', (method) => {
        const team: Team = {
            id: 9,
            name: 'Pair',
            shortName: 'pair',
            students: [
                { id: 3, login: 'alice', internal: true },
                { login: 'unresolved', internal: true },
            ],
            owner: { id: 4, login: 'tutor', internal: true },
        };
        let result: Team | undefined;
        service[method](Object.assign(new TextExercise(undefined, undefined), { id: 7 }), team).subscribe((savedTeam) => (result = savedTeam));
        const req = http.expectOne({ method: method === 'create' ? 'POST' : 'PUT', url: `/api/exercise/exercises/7/teams${method === 'update' ? '/9' : ''}` });
        expect(JSON.parse(JSON.stringify(req.request.body))).toEqual({ id: 9, name: 'Pair', shortName: 'pair', students: [3], ownerId: 4 });
        req.flush({
            id: 9,
            name: 'Pair',
            shortName: 'pair',
            createdBy: 'tutor',
            createdDate: '2026-01-01T10:00:00Z',
            lastModifiedDate: '2026-01-02T10:00:00Z',
            owner: { id: 4, login: 'tutor', name: 'Tutor' },
            students: [{ id: 3, login: 'alice', name: 'Alice', visibleRegistrationNumber: '123' }],
        });
        expect(result).toMatchObject({ id: 9, name: 'Pair', shortName: 'pair', createdBy: 'tutor', owner: { id: 4, login: 'tutor', name: 'Tutor' } });
        expect(result?.students).toMatchObject([{ id: 3, login: 'alice', name: 'Alice', visibleRegistrationNumber: '123' }]);
        expect(result?.createdDate?.toISOString()).toBe('2026-01-01T10:00:00.000Z');
        expect(result?.lastModifiedDate?.toISOString()).toBe('2026-01-02T10:00:00.000Z');
        expect(team.students?.[0].login).toBe('alice');
    });

    it('loads a single team with converted dates', () => {
        let team: Team | undefined;
        service.find(Object.assign(new TextExercise(undefined, undefined), { id: 7 }), 9).subscribe((loadedTeam) => (team = loadedTeam));
        http.expectOne({ method: 'GET', url: '/api/exercise/exercises/7/teams/9' }).flush({ id: 9, createdDate: '2026-01-01T10:00:00Z', lastModifiedDate: '2026-01-02T10:00:00Z' });
        expect(team?.id).toBe(9);
        expect(dayjs.isDayjs(team?.createdDate)).toBe(true);
        expect(dayjs.isDayjs(team?.lastModifiedDate)).toBe(true);
    });

    it.each([undefined, 0, 4])('loads teams with optional owner filter %s and converts every date', (ownerId) => {
        let teams: Team[] = [];
        service.findAllByExerciseId(7, ownerId).subscribe((loadedTeams) => (teams = loadedTeams));
        http.expectOne({ method: 'GET', url: `/api/exercise/exercises/7/teams${ownerId ? '?teamOwnerId=4' : ''}` }).flush(
            [9, 10].map((id) => ({ id, createdDate: '2026-01-01T10:00:00Z', lastModifiedDate: '2026-01-02T10:00:00Z' })),
        );
        expect(teams.map((team) => team.id)).toEqual([9, 10]);
        expect(teams.every((team) => dayjs.isDayjs(team.createdDate) && dayjs.isDayjs(team.lastModifiedDate))).toBe(true);
    });

    it('gives a team without students an empty list, because the server leaves the list out', () => {
        let teams: Team[] = [];
        service.findAllByExerciseId(7).subscribe((loadedTeams) => (teams = loadedTeams));
        http.expectOne({ method: 'GET', url: '/api/exercise/exercises/7/teams' }).flush([{ id: 9, name: 'Empty Team', shortName: 'emptyteam' }]);
        expect(teams[0].students).toEqual([]);
    });

    it('sends special characters in a search text or short name unchanged', () => {
        const api = TestBed.inject(TeamApi);
        api.searchTeamInExercise(2, 7, 'a&b+c d').subscribe();
        api.existsTeamByShortName(2, 'a&b+c d').subscribe();
        const urls = http.match(() => true).map((req) => new URL(req.request.url, 'http://localhost'));
        expect(urls.map((url) => url.pathname)).toEqual(['/api/exercise/courses/2/exercises/7/team-search-users', '/api/exercise/courses/2/teams/exists']);
        expect(urls[0].searchParams.get('loginOrName')).toBe('a&b+c d');
        expect(urls[1].searchParams.get('shortName')).toBe('a&b+c d');
    });

    it('sends an empty short name, because the server requires the parameter', () => {
        TestBed.inject(TeamApi).existsTeamByShortName(2, '').subscribe();
        http.expectOne({ method: 'GET', url: '/api/exercise/courses/2/teams/exists?shortName=' }).flush(false);
    });

    it('imports list members by login or registration number without shipping private user data', () => {
        let importedTeams: Team[] = [];
        service
            .importTeams(
                Object.assign(new TextExercise(undefined, undefined), { id: 7 }),
                [
                    {
                        name: 'Pair',
                        shortName: 'pair',
                        students: [
                            { id: 3, login: 'alice', email: 'private@example.org', internal: true },
                            { visibleRegistrationNumber: '123', internal: true },
                        ],
                    },
                ],
                TeamImportStrategyType.CreateOnly,
            )
            .subscribe((teams) => (importedTeams = teams));
        const req = http.expectOne({ method: 'PUT', url: '/api/exercise/exercises/7/teams/import-from-list?importStrategyType=CREATE_ONLY' });
        expect(JSON.parse(JSON.stringify(req.request.body))).toEqual([{ name: 'Pair', shortName: 'pair', students: [{ login: 'alice' }, { visibleRegistrationNumber: '123' }] }]);
        req.flush([{ id: 9 }]);
        expect(importedTeams.map((team) => team.id)).toEqual([9]);
        service
            .importTeamsFromSourceExercise(
                Object.assign(new TextExercise(undefined, undefined), { id: 7 }),
                Object.assign(new TextExercise(undefined, undefined), { id: 8 }),
                TeamImportStrategyType.PurgeExisting,
            )
            .subscribe((teams) => (importedTeams = teams));
        const copyRequest = http.expectOne({ method: 'PUT', url: '/api/exercise/exercises/7/teams/import-from-exercise?sourceExerciseId=8&importStrategyType=PURGE_EXISTING' });
        expect(copyRequest.request.body).toBeNull();
        copyRequest.flush([{ id: 10 }]);
        expect(importedTeams.map((team) => team.id)).toEqual([10]);
    });

    it('exports a downloadable team roster retaining optional public fields', async () => {
        const download = vi.spyOn(DownloadUtil, 'downloadFile').mockImplementation(() => {});
        service.exportTeams([
            { name: 'Pair', students: [{ login: 'alice', firstName: 'Alice', lastName: 'A', visibleRegistrationNumber: '123', internal: true }, { internal: true }] },
            {},
        ]);
        expect(download).toHaveBeenCalledOnce();
        const [blob, filename] = download.mock.calls[0];
        expect(filename).toBe('teams.json');
        expect(blob.type).toBe('application/json');
        const text = await new Promise<string>((resolve) => {
            const reader = new FileReader();
            reader.onload = () => resolve(String(reader.result));
            reader.readAsText(blob);
        });
        expect(JSON.parse(text)).toEqual([
            { teamName: 'Pair', username: 'alice', firstName: 'Alice', lastName: 'A', registrationNumber: '123' },
            { teamName: 'Pair', username: '' },
        ]);
    });

    it('does not replay earlier team assignment updates to a later subscriber', async () => {
        vi.useFakeTimers();
        try {
            const authentication = new Subject<User | undefined>();
            const connection = new Subject<ConnectionState>();
            const assignments = new Subject<TeamAssignmentPayload>();
            vi.spyOn(TestBed.inject(AccountService), 'getAuthenticationState').mockReturnValue(authentication);
            vi.spyOn(TestBed.inject(WebsocketService), 'connectionState', 'get').mockReturnValue(connection);
            vi.spyOn(TestBed.inject(WebsocketService), 'subscribe').mockReturnValue(assignments);
            const streamPromise = service.teamAssignmentUpdates;
            authentication.next({ id: 3, internal: true });
            await vi.advanceTimersByTimeAsync(500);
            connection.next(new ConnectionState(true, false));
            const stream = await streamPromise;
            const early: TeamAssignmentPayload[] = [];
            const earlySubscription = stream.subscribe((value) => early.push(value));

            // The student was removed from a team while the course overview was open. A page that opens later loads its data from the server, which already contains that change,
            // so replaying the removal to it would overwrite what it just loaded, for example a practice participation that the student started since.
            const removal = { exerciseId: 7 } as TeamAssignmentPayload;
            assignments.next(removal);
            const late: TeamAssignmentPayload[] = [];
            const lateSubscription = stream.subscribe((value) => late.push(value));
            expect(late).toEqual([]);

            // Later messages still reach every subscriber.
            const live = { exerciseId: 7, teamId: 9 } as TeamAssignmentPayload;
            assignments.next(live);
            expect(early).toEqual([removal, live]);
            expect(late).toEqual([live]);

            earlySubscription.unsubscribe();
            lateSubscription.unsubscribe();
            service.ngOnDestroy();
        } finally {
            vi.useRealTimers();
        }
    });

    it('shares authenticated team assignment updates and tears down its connection listener', async () => {
        vi.useFakeTimers();
        try {
            const authentication = new Subject<User | undefined>();
            const connection = new Subject<ConnectionState>();
            const assignments = new Subject<TeamAssignmentPayload>();
            vi.spyOn(TestBed.inject(AccountService), 'getAuthenticationState').mockReturnValue(authentication);
            const websocket = TestBed.inject(WebsocketService);
            vi.spyOn(websocket, 'connectionState', 'get').mockReturnValue(connection);
            const subscribe = vi.spyOn(websocket, 'subscribe').mockReturnValue(assignments);
            const streamPromise = service.teamAssignmentUpdates;
            authentication.next({ id: 3, internal: true });
            await vi.advanceTimersByTimeAsync(500);
            connection.next(new ConnectionState(true, false));
            const stream = await streamPromise;
            expect(await service.teamAssignmentUpdates).toBe(stream);
            const received: TeamAssignmentPayload[] = [];
            const subscription = stream.subscribe((value) => received.push(value));
            const payload = { exerciseId: 7, teamId: 9, studentParticipations: [{ id: 11 }] };
            assignments.next(payload);
            expect(received).toEqual([payload]);
            expect(subscribe).toHaveBeenCalledExactlyOnceWith('/user/topic/team-assignments');
            service.ngOnDestroy();
            expect(connection.observed).toBe(false);
            authentication.next(undefined);
            await vi.advanceTimersByTimeAsync(500);
            expect(authentication.observed).toBe(false);
            subscription.unsubscribe();
        } finally {
            vi.useRealTimers();
        }
    });
});
