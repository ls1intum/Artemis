import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { take } from 'rxjs/operators';
import dayjs from 'dayjs/esm';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { Router } from '@angular/router';
import { ParticipationManagementDTO } from 'app/exercise/participation/participation-management-dto.model';
import { PageableResult } from 'app/foundation/pagination/pageable-table';
import { SortingOrder } from 'app/foundation/pagination/pageable-table';
import { StudentParticipation as StudentParticipationResponse } from 'app/openapi/model/student-participation';
import { SubmissionExerciseType } from 'app/exercise/shared/entities/submission/submission-exercise-type.model';

describe('Participation Service', () => {
    let service: ParticipationService;
    let httpMock: HttpTestingController;
    let currentDate: dayjs.Dayjs;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: Router, useClass: MockRouter },
                LocalStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                SessionStorageService,
            ],
        });
        service = TestBed.inject(ParticipationService);
        httpMock = TestBed.inject(HttpTestingController);
        currentDate = dayjs();
    });

    it('should find an element', () => {
        const returnedFromService: StudentParticipationResponse = {
            id: 123,
            initializationDate: currentDate.toISOString(),
            testRun: false,
            type: 'student',
            team: { id: 6, name: 'Team Rocket', shortName: 'rocket' },
            submissions: [
                {
                    id: 456,
                    submissionExerciseType: SubmissionExerciseType.TEXT,
                    results: [{ id: 789, rated: true }],
                },
            ],
        };
        service
            .find(123)
            .pipe(take(1))
            .subscribe((resp) => {
                expect(resp).toBeInstanceOf(StudentParticipation);
                expect(dayjs.isDayjs(resp.initializationDate)).toBe(true);
                // the submission list of a team participation shows the name of the team
                expect(resp.team?.name).toBe('Team Rocket');
                expect(resp.submissions?.[0].participation).toBe(resp);
                expect(resp.submissions?.[0].results?.[0].submission).toBe(resp.submissions?.[0]);
            });

        const req = httpMock.expectOne({ method: 'GET', url: '/api/exercise/participations/123' });
        req.flush(returnedFromService);
    });

    it('should merge student participations for programming exercises', () => {
        const participation1: ProgrammingExerciseStudentParticipation = {
            id: 1,
            type: ParticipationType.PROGRAMMING,
            repositoryUri: 'repo-url',
            buildPlanId: 'build-plan-id',
            student: { id: 1, login: 'student1', internal: true },
            team: { id: 1, name: 'team1' },

            submissions: [{ id: 1, results: [{ id: 3 }] }],
        };

        const participation2: ProgrammingExerciseStudentParticipation = {
            id: 2,
            type: ParticipationType.PROGRAMMING,
            repositoryUri: 'repo-url-1',
            buildPlanId: 'build-plan-id-1',
            student: { id: 2, login: 'student2', internal: true },

            submissions: [
                { id: 2, results: [{ id: 1 }] },
                { id: 3, results: [{ id: 2 }] },
            ],
        };

        const mergedParticipation = service.mergeStudentParticipations([participation1, participation2])[0];
        expect(mergedParticipation?.team!.id).toEqual(participation1.team!.id);
        expect(mergedParticipation?.team!.name).toEqual(participation1.team!.name);
        expect(mergedParticipation?.id).toEqual(participation1.id);
        expect(mergedParticipation?.submissions).toEqual([...participation1.submissions!, ...participation2.submissions!]);
        mergedParticipation?.submissions?.forEach((submission) => expect(submission.participation).toMatchObject(mergedParticipation));
    });

    it('should not merge practice participation for programming exercises', () => {
        const participation1: ProgrammingExerciseStudentParticipation = {
            id: 1,
            type: ParticipationType.PROGRAMMING,
            repositoryUri: 'repo-url',
            buildPlanId: 'build-plan-id',
            student: { id: 1, login: 'student1', internal: true },

            submissions: [{ id: 1, results: [{ id: 3 }] }],
            testRun: true,
        };

        const participation2: ProgrammingExerciseStudentParticipation = {
            id: 2,
            type: ParticipationType.PROGRAMMING,
            repositoryUri: 'repo-url-1',
            buildPlanId: 'build-plan-id-1',
            student: { id: 2, login: 'student2', internal: true },
            submissions: [
                { id: 2, results: [{ id: 1 }] },
                { id: 3, results: [{ id: 2 }] },
            ],
        };

        const mergedParticipations = service.mergeStudentParticipations([participation1, participation2]);
        expect(mergedParticipations).toHaveLength(2);
        expect(mergedParticipations[0]).toEqual(participation2);
        expect(mergedParticipations[1]).toEqual(participation1);
    });

    it('should merge student participations', () => {
        const participation1: StudentParticipation = {
            id: 1,
            type: ParticipationType.STUDENT,
            student: { id: 1, login: 'student1', internal: true },
            submissions: [{ id: 1, results: [{ id: 3 }] }],
        };

        const participation2: StudentParticipation = {
            id: 2,
            type: ParticipationType.STUDENT,
            student: { id: 2, login: 'student2', internal: true },
            submissions: [
                { id: 2, results: [{ id: 1 }] },
                { id: 3, results: [{ id: 2 }] },
            ],
        };

        const mergedParticipation = service.mergeStudentParticipations([participation1, participation2])[0];
        expect(mergedParticipation?.id).toEqual(participation1.id);
        expect(mergedParticipation?.submissions).toEqual([...participation1.submissions!, ...participation2.submissions!]);
        mergedParticipation?.submissions?.forEach((submission) => expect(submission.participation).toMatchObject(mergedParticipation));
    });

    describe('searchParticipations', () => {
        const baseSearch = {
            page: 0,
            pageSize: 50,
            sortingOrder: SortingOrder.ASCENDING,
            sortedColumn: 'participationId',
            searchTerm: '',
        };
        // the search term is sent also when it is empty, a filter or score range that is not set is left out
        const baseQuery = 'page=0&pageSize=50&sortingOrder=ASCENDING&sortedColumn=participationId&searchTerm=';

        it('should use the exam page route with the same filters and conversion', () => {
            let result: PageableResult<ParticipationManagementDTO> | undefined;
            service.searchParticipations(42, baseSearch, 'exam').subscribe((page) => (result = page));
            const request = httpMock.expectOne({
                method: 'GET',
                url: `/api/exercise/exercises/42/participations/page/for-exam?${baseQuery}`,
            });
            request.flush([{ participationId: 1, completionDate: '2026-01-01T10:00:00Z' }], { headers: { 'X-Total-Count': '7' } });
            expect(result?.totalElements).toBe(7);
            expect(dayjs.isDayjs(result?.content[0].completionDate)).toBe(true);
        });

        it('should GET paginated participations and convert date fields', () => {
            const isoDate = '2024-06-01T10:00:00Z';
            const serverDto = {
                participationId: 1,
                initializationDate: isoDate,
                individualDueDate: isoDate,
                completionDate: isoDate,
                correctionRoundResults: [
                    { resultId: 2, correctionRound: 0, completionDate: isoDate },
                    { resultId: 3, correctionRound: 1 },
                ],
            };

            let result: any;
            service.searchParticipations(42, baseSearch).subscribe((r) => (result = r));

            const req = httpMock.expectOne({ method: 'GET', url: `/api/exercise/exercises/42/participations/page?${baseQuery}` });
            req.flush([serverDto], { headers: { 'X-Total-Count': '1' } });

            expect(result.totalElements).toBe(1);
            expect(dayjs.isDayjs(result.content[0].initializationDate)).toBe(true);
            expect(dayjs.isDayjs(result.content[0].individualDueDate)).toBe(true);
            expect(dayjs.isDayjs(result.content[0].completionDate)).toBe(true);
            expect(dayjs.isDayjs(result.content[0].correctionRoundResults[0].completionDate)).toBe(true);
            expect(result.content[0].correctionRoundResults[0].completionDate.toISOString()).toBe(isoDate.replace('Z', '.000Z'));
            expect(result.content[0].correctionRoundResults[1].completionDate).toBeUndefined();
        });

        it('should send the filter and the score range, also a lower bound of 0', () => {
            service.searchParticipations(1, { ...baseSearch, filterProp: 'Successful', scoreRangeLower: 0, scoreRangeUpper: 80 }).subscribe();

            const req = httpMock.expectOne(`/api/exercise/exercises/1/participations/page?${baseQuery}&filterProp=Successful&scoreRangeLower=0&scoreRangeUpper=80`);
            req.flush([], { headers: { 'X-Total-Count': '0' } });
        });
    });

    afterEach(() => {
        httpMock.verify();
    });
    it('keeps ordinary and test-run student work separate with participant display identifiers', () => {
        const original: StudentParticipation = { id: 7, type: ParticipationType.STUDENT, participantName: 'Alice', participantIdentifier: 'alice', submissions: [{ id: 8 }] };
        const practice: StudentParticipation = {
            id: 9,
            type: ParticipationType.STUDENT,
            testRun: true,
            participantName: 'Practice',
            participantIdentifier: 'practice',
            submissions: [{ id: 10 }],
        };
        const merged = service.mergeStudentParticipations([original, practice]);
        expect(merged).toHaveLength(2);
        expect(merged[0]).toMatchObject({ id: 7, participantName: 'Alice', participantIdentifier: 'alice', submissions: [{ id: 8 }] });
        expect(merged[1]).toMatchObject({ id: 9, testRun: true, participantName: 'Practice', participantIdentifier: 'practice', submissions: [{ id: 10 }] });
        expect(merged[0].submissions?.[0].participation).toBe(merged[0]);
        expect(merged[1].submissions?.[0].participation).toBe(merged[1]);
    });
});
