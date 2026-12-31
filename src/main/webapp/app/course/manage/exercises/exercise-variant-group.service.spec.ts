import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import dayjs from 'dayjs/esm';
import {
    ExerciseVariantGroupDTO,
    ExerciseVariantGroupService,
    PersistableGroup,
    isPersistableGroup,
    toCourseExerciseGroup,
    toCreateGroupPayload,
    toUpdateGroupPayload,
} from 'app/course/manage/exercises/exercise-variant-group.service';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';

describe('ExerciseVariantGroupService', () => {
    // Every date differs, so that a test notices two swapped fields.
    const timeline = {
        releaseDate: '2026-01-01T08:00:00.000Z',
        startDate: '2026-02-02T09:00:00.000Z',
        dueDate: '2026-03-03T10:00:00.000Z',
        assessmentDueDate: '2026-04-04T11:00:00.000Z',
        exampleSolutionPublicationDate: '2026-05-05T12:00:00.000Z',
    };
    const timelineAsDayjs = {
        releaseDate: dayjs(timeline.releaseDate),
        startDate: dayjs(timeline.startDate),
        dueDate: dayjs(timeline.dueDate),
        assessmentDueDate: dayjs(timeline.assessmentDueDate),
        exampleSolutionPublicationDate: dayjs(timeline.exampleSolutionPublicationDate),
    };
    /** The five dates of a group as text. */
    const timelineOf = (group: Partial<Record<keyof typeof timeline, dayjs.Dayjs>>) => ({
        releaseDate: group.releaseDate?.toISOString(),
        startDate: group.startDate?.toISOString(),
        dueDate: group.dueDate?.toISOString(),
        assessmentDueDate: group.assessmentDueDate?.toISOString(),
        exampleSolutionPublicationDate: group.exampleSolutionPublicationDate?.toISOString(),
    });

    let service: ExerciseVariantGroupService;
    let httpMock: HttpTestingController;

    const courseId = 42;
    const baseUrl = `/api/exercise/courses/${courseId}/exercise-variant-groups`;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        service = TestBed.inject(ExerciseVariantGroupService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it('should GET the groups of a course and convert dates', () => {
        const serverGroups = [{ id: 1, title: 'Loop variants', maxPoints: 10, dueDate: dayjs().toJSON(), exerciseIds: [5] }];
        let received: ExerciseVariantGroupDTO[] | undefined;

        service.getGroupsForCourse(courseId).subscribe((groups) => (received = groups));

        const req = httpMock.expectOne(baseUrl);
        expect(req.request.method).toBe('GET');
        req.flush(serverGroups);

        expect(received).toHaveLength(1);
        expect(dayjs.isDayjs(received![0].dueDate)).toBe(true);
        expect(received![0].exerciseIds).toEqual([5]);
    });

    it('should POST a new group and convert the dates of the answer', () => {
        let created: ExerciseVariantGroupDTO | undefined;

        service.createGroup(courseId, { title: 'Loop variants', maxPoints: 10, dueDate: '2026-06-15T10:00:00.000Z' }).subscribe((group) => (created = group));

        const req = httpMock.expectOne(baseUrl);
        expect(req.request.method).toBe('POST');
        expect(req.request.body).toEqual({ title: 'Loop variants', maxPoints: 10, dueDate: '2026-06-15T10:00:00.000Z' });
        req.flush({ id: 7, title: 'Loop variants', maxPoints: 10, dueDate: '2026-06-15T10:00:00Z' });

        expect(created!.id).toBe(7);
        expect(created!.dueDate?.toISOString()).toBe('2026-06-15T10:00:00.000Z');
    });

    it('should PUT an updated group to the id-scoped URL', () => {
        const group = { id: 7, title: 'Renamed', maxPoints: 5 };

        service.updateGroup(courseId, group).subscribe();

        const req = httpMock.expectOne(`${baseUrl}/7`);
        expect(req.request.method).toBe('PUT');
        expect(req.request.body.title).toBe('Renamed');
        req.flush(group);
    });

    it('should convert all timeline fields from their server representation', () => {
        let received: ExerciseVariantGroupDTO | undefined;

        service.getGroupsForCourse(courseId).subscribe((groups) => (received = groups[0]));
        httpMock.expectOne(baseUrl).flush([{ id: 1, title: 'G', ...timeline }]);

        expect(timelineOf(received!)).toEqual(timeline);
    });

    describe('payload mappers', () => {
        const group: PersistableGroup = {
            id: 7,
            title: 'Loop variants',
            maxPoints: 10,
            ...timelineAsDayjs,
            exercises: [{ id: 1, type: ExerciseType.TEXT } as Exercise],
        };

        it('recognises only a group with a non-empty title as persistable', () => {
            expect(isPersistableGroup(group)).toBe(true);
            expect(isPersistableGroup({ id: 7 })).toBe(false);
            expect(isPersistableGroup({ id: 7, title: '   ' })).toBe(false);
        });

        it('maps the edit dialog view model to the create payload (without id and members)', () => {
            expect(toCreateGroupPayload(group)).toEqual({ title: 'Loop variants', maxPoints: 10, ...timeline });
            // A date that is not set stays unset.
            expect(toCreateGroupPayload({ title: 'Loop variants' })).toEqual({ title: 'Loop variants' });
        });

        it('maps the edit dialog view model to the update payload including the id', () => {
            expect(toUpdateGroupPayload(group, 7)).toEqual({ id: 7, title: 'Loop variants', maxPoints: 10, ...timeline });
        });

        it('maps a server DTO to the client group and resolves members by id', () => {
            const one = { id: 1, type: ExerciseType.TEXT } as Exercise;
            const dto: ExerciseVariantGroupDTO = { id: 7, title: 'G', maxPoints: 5, ...timelineAsDayjs, exerciseIds: [1, 999] };

            const mapped = toCourseExerciseGroup(dto, new Map([[1, one]]));

            expect(mapped.id).toBe(7);
            expect(mapped.maxPoints).toBe(5);
            expect(timelineOf(mapped)).toEqual(timeline);
            // Unknown ids (999) are dropped instead of producing holes.
            expect(mapped.exercises).toEqual([one]);
        });
    });
});
