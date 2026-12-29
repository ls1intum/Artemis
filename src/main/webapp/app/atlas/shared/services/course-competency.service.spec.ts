import { vi } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Competency, CompetencyExerciseLink, CourseCompetency, CourseCompetencyType } from 'app/atlas/shared/entities/competency.model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { MockExerciseService } from 'test/helpers/mocks/service/mock-exercise.service';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { EntityTitleService, EntityType } from 'app/core/navbar/entity-title.service';
import { CompetencyPageableSearch, SearchResult, SortingOrder } from 'app/foundation/pagination/pageable-table';
import { toCompetency, toPrerequisite } from 'app/atlas/shared/dto/course-competency-response.dto';
import { CourseCompetencyResponse } from 'app/openapi/model/course-competency-response';

describe('CourseCompetencyService', () => {
    let courseCompetencyService: CourseCompetencyService;
    let httpTestingController: HttpTestingController;
    let defaultCompetencies: CourseCompetencyResponse[];

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: AccountService, useClass: MockAccountService },
                { provide: ExerciseService, useClass: MockExerciseService },
            ],
        });
        courseCompetencyService = TestBed.inject(CourseCompetencyService);
        httpTestingController = TestBed.inject(HttpTestingController);

        defaultCompetencies = [
            { id: 7, title: 'title', description: 'description', type: CourseCompetencyType.COMPETENCY, masteryThreshold: 100, optional: false, generatedByAi: false },
            { id: 8, title: 'title2', description: 'description2', type: CourseCompetencyType.PREREQUISITE, masteryThreshold: 100, optional: false, generatedByAi: false },
        ];
    });

    afterEach(() => {
        httpTestingController.verify();
    });

    it('should load the competencies of a course, set their access rights and publish their titles', () => {
        const titleSpy = vi.spyOn(TestBed.inject(EntityTitleService), 'setTitle');
        const courseRightsSpy = vi.spyOn(TestBed.inject(AccountService), 'setAccessRightsForCourse');
        const [competency, prerequisite] = defaultCompetencies;
        let result: CourseCompetency[] | undefined;
        courseCompetencyService.getAllForCourse(42).subscribe((competencies) => (result = competencies));

        // The exact URL: the server filters the list if the client sends filter=true.
        httpTestingController.expectOne({ method: 'GET', url: '/api/atlas/courses/42/course-competencies' }).flush([{ ...competency, course: { id: 42 } }, prerequisite]);

        expect(result).toEqual([toCompetency({ ...competency, course: { id: 42 } }), toPrerequisite(prerequisite)]);
        expect(courseRightsSpy).toHaveBeenCalledExactlyOnceWith(result![0].course);
        expect(titleSpy.mock.calls).toEqual([
            [EntityType.COMPETENCY, [7], 'title'],
            [EntityType.COMPETENCY, [8], 'title2'],
        ]);
    });

    it('should load a competency, set its access rights and publish its title', () => {
        const titleSpy = vi.spyOn(TestBed.inject(EntityTitleService), 'setTitle');
        const courseRightsSpy = vi.spyOn(TestBed.inject(AccountService), 'setAccessRightsForCourse');
        const response = { ...defaultCompetencies[0], course: { id: 42 } };
        let result: CourseCompetency | undefined;
        courseCompetencyService.findById(7, 42).subscribe((competency) => (result = competency));

        httpTestingController.expectOne({ method: 'GET', url: '/api/atlas/courses/42/course-competencies/7' }).flush(response);

        expect(result).toEqual(toCompetency(response));
        expect(courseRightsSpy).toHaveBeenCalledExactlyOnceWith(result!.course);
        expect(titleSpy).toHaveBeenCalledExactlyOnceWith(EntityType.COMPETENCY, [7], 'title');
    });

    it('should set the access rights of the course and the linked exercises', () => {
        const accountService = TestBed.inject(AccountService);
        const courseRightsSpy = vi.spyOn(accountService, 'setAccessRightsForCourse');
        const exerciseRightsSpy = vi.spyOn(accountService, 'setAccessRightsForExercise');
        const course = { id: 1 };
        const exercise = new TextExercise(undefined, undefined);
        const competency = new Competency();
        competency.course = course;
        competency.exerciseLinks = [new CompetencyExerciseLink(competency, exercise, 1)];

        courseCompetencyService.postProcessCompetency(competency);

        expect(courseRightsSpy).toHaveBeenCalledExactlyOnceWith(course);
        expect(exerciseRightsSpy).toHaveBeenCalledExactlyOnceWith(exercise);
        expect(exercise.course).toBe(course);
    });

    describe('getForImport', () => {
        const search: CompetencyPageableSearch = {
            page: 2,
            pageSize: 10,
            sortingOrder: SortingOrder.DESCENDING,
            sortedColumn: 'COURSE_TITLE',
            title: 'Max+1 & co',
            description: 'graphs',
            courseTitle: 'Algorithms',
            semester: 'WS26',
        };

        it('maps the competencies of a page', () => {
            let result: SearchResult<CourseCompetency> | undefined;
            courseCompetencyService.getForImport(search).subscribe((page) => (result = page));

            httpTestingController
                .expectOne({
                    method: 'GET',
                    url: '/api/atlas/course-competencies/for-import?page=2&pageSize=10&sortedColumn=COURSE_TITLE&sortingOrder=DESCENDING&title=Max%2B1+%26+co&description=graphs&courseTitle=Algorithms&semester=WS26',
                })
                .flush({ resultsOnPage: defaultCompetencies, numberOfPages: 3 });

            expect(result?.resultsOnPage).toEqual([toCompetency(defaultCompetencies[0]), toPrerequisite(defaultCompetencies[1])]);
            expect(result?.numberOfPages).toBe(3);
        });

        it('sends empty text fields and returns an empty page for a search without matches, which the server sends without resultsOnPage', () => {
            let result: SearchResult<CourseCompetency> | undefined;
            courseCompetencyService.getForImport({ ...search, title: '', description: '', courseTitle: '', semester: '' }).subscribe((page) => (result = page));

            httpTestingController
                .expectOne({
                    method: 'GET',
                    url: '/api/atlas/course-competencies/for-import?page=2&pageSize=10&sortedColumn=COURSE_TITLE&sortingOrder=DESCENDING&title=&description=&courseTitle=&semester=',
                })
                .flush({ numberOfPages: 0 });

            expect(result).toEqual({ resultsOnPage: [], numberOfPages: 0 });
        });
    });
});
