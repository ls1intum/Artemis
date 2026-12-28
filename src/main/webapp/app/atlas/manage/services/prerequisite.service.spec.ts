import { vi } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import {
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
import { PrerequisiteService } from 'app/atlas/manage/services/prerequisite.service';
import { Prerequisite } from 'app/atlas/shared/entities/prerequisite.model';
import { toPrerequisite } from 'app/atlas/shared/dto/course-competency-response.dto';
import { CompetencyWithTailRelation } from 'app/openapi/model/competency-with-tail-relation';
import { CourseCompetencyResponse } from 'app/openapi/model/course-competency-response';

describe('PrerequisiteService', () => {
    let prerequisiteService: PrerequisiteService;
    let httpTestingController: HttpTestingController;
    let defaultPrerequisiteDtos: CourseCompetencyResponse[];
    let defaultPrerequisites: Prerequisite[];
    let expectedResultCompetency: Prerequisite;
    let resultImportAll: CompetencyWithTailRelationDTO[];
    let resultImportBulk: CompetencyWithTailRelationDTO[];
    let resultImportStandardized: CompetencyImportResponse[];

    const collectionUrl = '/api/atlas/courses/1/prerequisites';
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
        prerequisiteService = TestBed.inject(PrerequisiteService);
        httpTestingController = TestBed.inject(HttpTestingController);

        defaultPrerequisiteDtos = [
            {
                id: 0,
                title: 'title',
                description: 'description',
                type: CourseCompetencyType.PREREQUISITE,
                masteryThreshold: 80,
                optional: false,
                generatedByAi: false,
                taxonomy: 'APPLY',
                softDueDate: dateFromServer,
            },
        ];
        defaultPrerequisites = defaultPrerequisiteDtos.map((dto) => toPrerequisite(dto));
    });

    afterEach(() => {
        httpTestingController.verify();
    });

    it('should find a prerequisite and hydrate linked learning objects', () => {
        const setTitle = vi.spyOn(TestBed.inject(EntityTitleService), 'setTitle');
        const returnedFromService: CourseCompetencyResponse = {
            ...defaultPrerequisiteDtos[0],
            id: 12,
            exerciseLinks: [{ weight: 0.5, generatedByAi: true, exercise: { id: 21, type: 'programming', teamMode: false, studentAssignedTeamIdComputed: false } }],
            lectureUnitLinks: [{ weight: 1, generatedByAi: false, lectureUnit: { id: 31, type: 'text', content: 'Read this' } }],
        };
        prerequisiteService.findById(12, 1).subscribe((response) => (expectedResultCompetency = response));
        const req = httpTestingController.expectOne({ method: 'GET', url: `${collectionUrl}/12` });
        req.flush(returnedFromService);

        expect(expectedResultCompetency).toBeInstanceOf(Prerequisite);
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
        expect(expectedResultCompetency.type).toBe(CourseCompetencyType.PREREQUISITE);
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

    it('should find all prerequisites and publish their titles', () => {
        const setTitle = vi.spyOn(TestBed.inject(EntityTitleService), 'setTitle');
        let result: Prerequisite[] | undefined;
        prerequisiteService.getAllForCourse(1).subscribe((response) => (result = response));

        const req = httpTestingController.expectOne({ method: 'GET', url: collectionUrl });
        req.flush(defaultPrerequisiteDtos);

        expect(result).toEqual(defaultPrerequisites);
        expect(result?.[0]).toBeInstanceOf(Prerequisite);
        expect(result?.[0].exerciseLinks).toBeUndefined();
        expect(setTitle).toHaveBeenCalledWith(EntityType.COMPETENCY, [0], 'title');
    });

    it('should preserve an empty prerequisite list', () => {
        let result: Prerequisite[] | undefined;
        prerequisiteService.getAllForCourse(1).subscribe((response) => (result = response));
        httpTestingController.expectOne({ method: 'GET', url: collectionUrl }).flush([]);

        expect(result).toEqual([]);
    });

    it('should create a prerequisite with a generated request body', () => {
        const returnedFromService = { ...defaultPrerequisiteDtos[0], id: 12 };
        const prerequisite = toPrerequisite(returnedFromService);
        prerequisite.id = undefined;
        const request: CourseCompetencyRequest = {
            title: 'title',
            description: 'description',
            softDueDate: dateToServer,
            masteryThreshold: 80,
            taxonomy: 'APPLY',
            optional: false,
        };

        prerequisiteService.create(prerequisite, 1).subscribe((response) => (expectedResultCompetency = response));
        const req = httpTestingController.expectOne({ method: 'POST', url: collectionUrl });
        expect(req.request.body).toEqual(request);
        req.flush(returnedFromService, { status: 201, statusText: 'Created' });

        expect(expectedResultCompetency).toBeInstanceOf(Prerequisite);
        expect(expectedResultCompetency).toEqual(toPrerequisite(returnedFromService));
    });

    it('should update a prerequisite', () => {
        const returnedFromService = { ...defaultPrerequisiteDtos[0], id: 12, title: 'Test' };
        const expected = toPrerequisite(returnedFromService);
        const request: CourseCompetencyRequest = {
            id: 12,
            title: 'Test',
            description: 'description',
            softDueDate: dateToServer,
            masteryThreshold: 80,
            taxonomy: 'APPLY',
            optional: false,
        };

        prerequisiteService.update(expected, 1).subscribe((response) => (expectedResultCompetency = response));
        const req = httpTestingController.expectOne({ method: 'PUT', url: collectionUrl });
        expect(req.request.body).toEqual(request);
        req.flush(returnedFromService);

        expect(expectedResultCompetency).toBeInstanceOf(Prerequisite);
        expect(expectedResultCompetency).toEqual(expected);
    });

    it('should delete a prerequisite', () => {
        const next = vi.fn();
        prerequisiteService.delete(12, 1).subscribe(next);

        httpTestingController.expectOne({ method: 'DELETE', url: `${collectionUrl}/12` }).flush(null);

        expect(next).toHaveBeenCalledOnce();
    });

    it('should import all prerequisites of a course with relations', () => {
        const wireCompetency = { ...defaultPrerequisiteDtos[0], id: 12 };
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
        prerequisiteService.importAll(1, 2, true).subscribe((response) => (resultImportAll = response));

        const req = httpTestingController.expectOne({ method: 'POST', url: `${collectionUrl}/import-all` });
        expect(req.request.body).toEqual(request);
        req.flush(returnedFromService, { status: 201, statusText: 'Created' });

        const imported = resultImportAll[0];
        expect(imported).toBeInstanceOf(CompetencyWithTailRelationDTO);
        expect(imported.competency).toBeInstanceOf(Prerequisite);
        expect(imported.competency).toEqual(toPrerequisite(wireCompetency));
        expect(imported.tailRelations).toEqual([{ id: 23, tailCompetencyId: 12, headCompetencyId: 13, relationType: CompetencyRelationType.ASSUMES }]);
    });

    it('should bulk import prerequisites with no tail relations', () => {
        const wireCompetency = { ...defaultPrerequisiteDtos[0], id: 12 };
        const returnedFromService: CompetencyWithTailRelation[] = [{ competency: wireCompetency }];
        const request: CompetencyImportOptions = {
            competencyIds: [21],
            importRelations: false,
            importExercises: false,
            importLectures: false,
        };
        prerequisiteService.importBulk([{ id: 21 }, {}], 1, false).subscribe((response) => (resultImportBulk = response));

        const req = httpTestingController.expectOne({ method: 'POST', url: `${collectionUrl}/import/bulk` });
        expect(req.request.body).toEqual(request);
        req.flush(returnedFromService, { status: 201, statusText: 'Created' });

        const imported = resultImportBulk[0];
        expect(imported).toBeInstanceOf(CompetencyWithTailRelationDTO);
        expect(imported.competency).toBeInstanceOf(Prerequisite);
        expect(imported.competency).toEqual(toPrerequisite(wireCompetency));
        expect(imported.tailRelations).toBeUndefined();
    });

    it('should import standardized competencies as prerequisites', () => {
        const returnedFromService: CompetencyImportResponse[] = [
            { id: 1, title: 'standardizedCompetency1', optional: false, generatedByAi: false, softDueDate: dateFromServer },
            { id: 2, title: 'standardizedCompetency2', optional: true, generatedByAi: false },
        ];
        prerequisiteService.importStandardizedCompetencies([11, 12], 1).subscribe((response) => (resultImportStandardized = response));

        const req = httpTestingController.expectOne({ method: 'POST', url: `${collectionUrl}/import-standardized` });
        expect(req.request.body).toEqual([11, 12]);
        req.flush(returnedFromService, { status: 201, statusText: 'Created' });

        expect(resultImportStandardized).toEqual(returnedFromService);
        expect(resultImportStandardized[0].softDueDate).toBe(dateFromServer);
    });
});
