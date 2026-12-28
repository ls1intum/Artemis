import { vi } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import {
    Competency,
    CompetencyExerciseLink,
    CompetencyLectureUnitLink,
    CompetencyRelationType,
    CompetencyTaxonomy,
    CompetencyWithTailRelationDTO,
    CourseCompetencyType,
} from 'app/atlas/shared/entities/competency.model';
import { CompetencyImportResponse } from 'app/openapi/model/competency-import-response';
import { EntityTitleService, EntityType } from 'app/core/navbar/entity-title.service';
import { CourseCompetencyRequest } from 'app/openapi/model/course-competency-request';
import { CompetencyImportOptions } from 'app/openapi/model/competency-import-options';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { TextUnit } from 'app/lecture/shared/entities/lecture-unit/textUnit.model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import dayjs from 'dayjs/esm';
import { MockExerciseService } from 'test/helpers/mocks/service/mock-exercise.service';
import { mapCompetencyLinks, toCompetencyExerciseLinkDTO } from 'app/atlas/shared/dto/competency-exercise-link-dto';
import { toCompetency } from 'app/atlas/shared/dto/course-competency-response.dto';
import { CompetencyWithTailRelation } from 'app/openapi/model/competency-with-tail-relation';
import { CourseCompetencyResponse } from 'app/openapi/model/course-competency-response';

describe('CompetencyService', () => {
    let competencyService: CompetencyService;
    let httpTestingController: HttpTestingController;
    let defaultCompetencyDtos: CourseCompetencyResponse[];
    let defaultCompetencies: Competency[];
    let expectedResultCompetency: Competency;
    let resultImportAll: CompetencyWithTailRelationDTO[];
    let resultImportBulk: CompetencyWithTailRelationDTO[];
    let resultImportStandardized: CompetencyImportResponse[];

    const collectionUrl = '/api/atlas/courses/1/competencies';
    const dateFromServer = '2026-03-29T01:30:00+01:00';
    const dateToServer = '2026-03-29T00:30:00.000Z';

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: AccountService, useClass: MockAccountService },
                { provide: ExerciseService, useClass: MockExerciseService },
            ],
        });
        competencyService = TestBed.inject(CompetencyService);
        httpTestingController = TestBed.inject(HttpTestingController);

        defaultCompetencyDtos = [
            {
                id: 0,
                title: 'title',
                description: 'description',
                type: CourseCompetencyType.COMPETENCY,
                masteryThreshold: 80,
                optional: false,
                generatedByAi: false,
                taxonomy: 'APPLY',
                softDueDate: dateFromServer,
            },
        ];
        defaultCompetencies = defaultCompetencyDtos.map((dto) => toCompetency(dto));
    });

    afterEach(() => {
        httpTestingController.verify();
    });

    it('should find a competency and hydrate linked learning objects', () => {
        const setTitle = vi.spyOn(TestBed.inject(EntityTitleService), 'setTitle');
        const returnedFromService: CourseCompetencyResponse = {
            ...defaultCompetencyDtos[0],
            id: 12,
            exerciseLinks: [{ weight: 0.5, generatedByAi: true, exercise: { id: 21, type: 'programming', teamMode: false, studentAssignedTeamIdComputed: false } }],
            lectureUnitLinks: [{ weight: 1, generatedByAi: false, lectureUnit: { id: 31, type: 'text', content: 'Read this' } }],
        };
        competencyService.findById(12, 1).subscribe((response) => (expectedResultCompetency = response));
        const req = httpTestingController.expectOne({ method: 'GET', url: `${collectionUrl}/12` });
        req.flush(returnedFromService);

        expect(expectedResultCompetency).toBeInstanceOf(Competency);
        expect(expectedResultCompetency).toMatchObject({
            id: 12,
            title: 'title',
            description: 'description',
            masteryThreshold: 80,
            optional: false,
            generatedByAi: false,
        });
        expect(dayjs.isDayjs(expectedResultCompetency.softDueDate)).toBe(true);
        expect(expectedResultCompetency.softDueDate?.toISOString()).toBe(dateToServer);
        expect(expectedResultCompetency.type).toBe(CourseCompetencyType.COMPETENCY);
        expect(expectedResultCompetency.taxonomy).toBe(CompetencyTaxonomy.APPLY);
        expect(expectedResultCompetency.exerciseLinks?.[0]).toBeInstanceOf(CompetencyExerciseLink);
        expect(expectedResultCompetency.exerciseLinks?.[0].weight).toBe(0.5);
        expect(expectedResultCompetency.exerciseLinks?.[0].exercise).toBeInstanceOf(ProgrammingExercise);
        expect(expectedResultCompetency.exerciseLinks?.[0].generatedByAi).toBe(true);
        expect(expectedResultCompetency.lectureUnitLinks?.[0]).toBeInstanceOf(CompetencyLectureUnitLink);
        expect(expectedResultCompetency.lectureUnitLinks?.[0].lectureUnit).toBeInstanceOf(TextUnit);
        expect(expectedResultCompetency.lectureUnitLinks?.[0].lectureUnit).toMatchObject({ content: 'Read this' });
        expect(setTitle).toHaveBeenCalledWith(EntityType.COMPETENCY, [12], 'title');
    });

    it('should find all competencies and publish their titles', () => {
        const setTitle = vi.spyOn(TestBed.inject(EntityTitleService), 'setTitle');
        let result: Competency[] | undefined;
        competencyService.getAllForCourse(1).subscribe((response) => (result = response));

        const req = httpTestingController.expectOne({ method: 'GET', url: collectionUrl });
        req.flush(defaultCompetencyDtos);

        expect(result).toEqual(defaultCompetencies);
        expect(result?.[0]).toBeInstanceOf(Competency);
        expect(result?.[0].exerciseLinks).toBeUndefined();
        expect(setTitle).toHaveBeenCalledWith(EntityType.COMPETENCY, [0], 'title');
    });

    it('should preserve an empty competency list', () => {
        let result: Competency[] | undefined;
        competencyService.getAllForCourse(1).subscribe((response) => (result = response));
        httpTestingController.expectOne({ method: 'GET', url: collectionUrl }).flush([]);

        expect(result).toEqual([]);
    });

    it('should create a competency with a generated request body', () => {
        const returnedFromService = { ...defaultCompetencyDtos[0], id: 12 };
        const competency = toCompetency(returnedFromService);
        competency.id = undefined;
        const request: CourseCompetencyRequest = {
            title: 'title',
            description: 'description',
            softDueDate: dateToServer,
            masteryThreshold: 80,
            taxonomy: 'APPLY',
            optional: false,
        };

        competencyService.create(competency, 1).subscribe((response) => (expectedResultCompetency = response));
        const req = httpTestingController.expectOne({ method: 'POST', url: collectionUrl });
        expect(req.request.body).toEqual(request);
        req.flush(returnedFromService, { status: 201, statusText: 'Created' });

        expect(expectedResultCompetency).toBeInstanceOf(Competency);
        expect(expectedResultCompetency).toEqual(toCompetency(returnedFromService));
    });

    it('should create a competency from the Hyperion checklist', () => {
        const returnedFromService = { ...defaultCompetencyDtos[0], id: 12, generatedByAi: true };
        const competency = toCompetency(defaultCompetencyDtos[0]);
        competency.id = undefined;
        const request: CourseCompetencyRequest = {
            title: 'title',
            description: 'description',
            softDueDate: dateToServer,
            masteryThreshold: 80,
            taxonomy: 'APPLY',
            optional: false,
        };
        competencyService.createFromHyperionChecklist(competency, 1).subscribe((response) => (expectedResultCompetency = response));

        const req = httpTestingController.expectOne({ method: 'POST', url: `${collectionUrl}/generated-from-hyperion-checklist` });
        expect(req.request.body).toEqual(request);
        expect(req.request.body).not.toHaveProperty('generatedByAi');
        req.flush(returnedFromService, { status: 201, statusText: 'Created' });

        expect(expectedResultCompetency).toBeInstanceOf(Competency);
        expect(expectedResultCompetency.generatedByAi).toBe(true);
    });

    it('should update a competency', () => {
        const returnedFromService = { ...defaultCompetencyDtos[0], id: 12, title: 'Test' };
        const expected = toCompetency(returnedFromService);
        const request: CourseCompetencyRequest = {
            id: 12,
            title: 'Test',
            description: 'description',
            softDueDate: dateToServer,
            masteryThreshold: 80,
            taxonomy: 'APPLY',
            optional: false,
        };

        competencyService.update(expected, 1).subscribe((response) => (expectedResultCompetency = response));
        const req = httpTestingController.expectOne({ method: 'PUT', url: collectionUrl });
        expect(req.request.body).toEqual(request);
        req.flush(returnedFromService);

        expect(expectedResultCompetency).toBeInstanceOf(Competency);
        expect(expectedResultCompetency).toEqual(expected);
    });

    it('should delete a competency', () => {
        const next = vi.fn();
        competencyService.delete(12, 1).subscribe(next);

        httpTestingController.expectOne({ method: 'DELETE', url: `${collectionUrl}/12` }).flush(null);

        expect(next).toHaveBeenCalledOnce();
    });

    it('should bulk create competencies generated from a course description', () => {
        const returnedFromService = [{ ...defaultCompetencyDtos[0], id: 12, generatedByAi: true }];
        const competency = toCompetency(defaultCompetencyDtos[0]);
        competency.id = undefined;
        const request: CourseCompetencyRequest = {
            title: 'title',
            description: 'description',
            softDueDate: dateToServer,
            masteryThreshold: 80,
            taxonomy: 'APPLY',
            optional: false,
        };
        let result: Competency[] | undefined;

        competencyService.createBulkFromCourseDescription([competency], 1).subscribe((response) => (result = response));
        const req = httpTestingController.expectOne({ method: 'POST', url: `${collectionUrl}/bulk/generated-from-description` });
        expect(req.request.body).toEqual([request]);
        expect(req.request.body[0]).not.toHaveProperty('generatedByAi');
        req.flush(returnedFromService, { status: 201, statusText: 'Created' });

        expect(result?.[0]).toBeInstanceOf(Competency);
        expect(result).toEqual(returnedFromService.map(toCompetency));
    });

    it('should import all competencies of a course with relations', () => {
        const wireCompetency = { ...defaultCompetencyDtos[0], id: 12 };
        const returnedFromService: CompetencyWithTailRelation[] = [
            {
                competency: wireCompetency,
                tailRelations: [{ id: 23, tailCompetencyId: 12, headCompetencyId: 13, relationType: 'ASSUMES' }],
            },
        ];
        const request: CompetencyImportOptions = {
            competencyIds: [],
            sourceCourseId: 2,
            importRelations: true,
            importExercises: false,
            importLectures: false,
        };
        competencyService.importAll(1, 2, true).subscribe((response) => (resultImportAll = response));

        const req = httpTestingController.expectOne({ method: 'POST', url: `${collectionUrl}/import-all` });
        expect(req.request.body).toEqual(request);
        req.flush(returnedFromService, { status: 201, statusText: 'Created' });

        const imported = resultImportAll[0];
        expect(imported).toBeInstanceOf(CompetencyWithTailRelationDTO);
        expect(imported.competency).toBeInstanceOf(Competency);
        expect(imported.competency).toEqual(toCompetency(wireCompetency));
        expect(imported.tailRelations).toEqual([{ id: 23, tailCompetencyId: 12, headCompetencyId: 13, relationType: CompetencyRelationType.ASSUMES }]);
    });

    it('should bulk import competencies with no tail relations', () => {
        const wireCompetency = { ...defaultCompetencyDtos[0], id: 12 };
        const returnedFromService: CompetencyWithTailRelation[] = [{ competency: wireCompetency }];
        const request: CompetencyImportOptions = {
            competencyIds: [21],
            importRelations: false,
            importExercises: false,
            importLectures: false,
        };
        competencyService.importBulk([{ id: 21 }, {}], 1, false).subscribe((response) => (resultImportBulk = response));

        const req = httpTestingController.expectOne({ method: 'POST', url: `${collectionUrl}/import/bulk` });
        expect(req.request.body).toEqual(request);
        req.flush(returnedFromService, { status: 201, statusText: 'Created' });

        const imported = resultImportBulk[0];
        expect(imported).toBeInstanceOf(CompetencyWithTailRelationDTO);
        expect(imported.competency).toBeInstanceOf(Competency);
        expect(imported.competency).toEqual(toCompetency(wireCompetency));
        expect(imported.tailRelations).toBeUndefined();
    });

    it('should import standardized competencies as competencies', () => {
        const returnedFromService: CompetencyImportResponse[] = [
            { id: 1, title: 'standardizedCompetency1', optional: false, generatedByAi: false, softDueDate: dateFromServer },
            { id: 2, title: 'standardizedCompetency2', optional: true, generatedByAi: false },
        ];
        competencyService.importStandardizedCompetencies([11, 12], 1).subscribe((response) => (resultImportStandardized = response));

        const req = httpTestingController.expectOne({ method: 'POST', url: `${collectionUrl}/import-standardized` });
        expect(req.request.body).toEqual([11, 12]);
        req.flush(returnedFromService, { status: 201, statusText: 'Created' });

        expect(resultImportStandardized).toEqual(returnedFromService);
        expect(resultImportStandardized[0].softDueDate).toBe(dateFromServer);
    });

    it('should throw if competency is missing', () => {
        const link: any = { weight: 1 };
        expect(() => toCompetencyExerciseLinkDTO(link)).toThrow('missing competency.');
    });

    it('should map competency link with undefined courseId', () => {
        const link = {
            competency: { id: 5, title: 'competency', course: undefined },
            weight: 2,
        } as any;

        const dto = toCompetencyExerciseLinkDTO(link);

        expect(dto.courseId).toBeUndefined();
        expect(dto.weight).toBe(2);
    });

    it('should return empty array when links is empty array', () => {
        const dto = mapCompetencyLinks([]);
        expect(dto).toEqual([]);
    });
});
