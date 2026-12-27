import { vi } from 'vitest';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Competency, CompetencyExerciseLink, CourseCompetency, CourseCompetencyType } from 'app/atlas/shared/entities/competency.model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { MockExerciseService } from 'test/helpers/mocks/service/mock-exercise.service';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { take } from 'rxjs/operators';
import { CompetencyPageableSearch, SearchResult, SortingOrder } from 'app/foundation/pagination/pageable-table';
import { toCompetency, toPrerequisite } from 'app/atlas/shared/dto/course-competency-response.dto';
import { CourseCompetencyResponse } from 'app/openapi/model/course-competency-response';

describe('CourseCompetencyService', () => {
    let courseCompetencyService: CourseCompetencyService;
    let httpTestingController: HttpTestingController;
    let defaultCompetencies: CourseCompetencyResponse[];
    let expectedResultCompetency: any;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: AccountService, useClass: MockAccountService },
                { provide: ExerciseService, useClass: MockExerciseService },
            ],
        });
        expectedResultCompetency = {} as HttpResponse<Competency>;

        courseCompetencyService = TestBed.inject(CourseCompetencyService);
        httpTestingController = TestBed.inject(HttpTestingController);

        defaultCompetencies = [
            { id: 0, title: 'title', description: 'description', type: CourseCompetencyType.COMPETENCY, masteryThreshold: 100, optional: false, generatedByAi: false },
            { id: 1, title: 'title2', description: 'description2', type: CourseCompetencyType.PREREQUISITE, masteryThreshold: 100, optional: false, generatedByAi: false },
        ];
    });

    afterEach(() => {
        httpTestingController.verify();
    });

    it('should find all competencies', () => {
        const returnedFromService = [...defaultCompetencies];
        const expected = returnedFromService.map((dto) => (dto.type === CourseCompetencyType.PREREQUISITE ? toPrerequisite(dto) : toCompetency(dto)));
        courseCompetencyService.getAllForCourse(1).subscribe((resp) => (expectedResultCompetency = resp));

        const req = httpTestingController.expectOne({ method: 'GET' });
        req.flush(returnedFromService);

        expect(expectedResultCompetency.body).toEqual(expected);
    });

    it('should find a competency', () => {
        const returnedFromService = defaultCompetencies.first()!;
        const expected = toCompetency(returnedFromService);
        courseCompetencyService
            .findById(1, 1)
            .pipe(take(1))
            .subscribe((resp) => (expectedResultCompetency = resp));

        const req = httpTestingController.expectOne({ method: 'GET' });
        req.flush(returnedFromService);

        expect(expectedResultCompetency.body).toEqual(expected);
    });

    it('should get the progress of a student in a competency', () => {
        const progress = { progress: 20, confidence: 50 };
        courseCompetencyService.getProgress(2, 1).subscribe((response) => (expectedResultCompetency = response));

        httpTestingController.expectOne({ method: 'GET', url: 'api/atlas/courses/1/course-competencies/2/student-progress?refresh=false' }).flush(progress);

        expect(expectedResultCompetency.body).toEqual(progress);
    });

    it('should get the progress of the course in a competency', () => {
        const progress = { competencyId: 2, numberOfStudents: 8, numberOfMasteredStudents: 5, averageStudentScore: 90 };
        courseCompetencyService.getCourseProgress(2, 1).subscribe((response) => (expectedResultCompetency = response));

        httpTestingController.expectOne({ method: 'GET', url: 'api/atlas/courses/1/course-competencies/2/course-progress' }).flush(progress);

        expect(expectedResultCompetency.body).toEqual(progress);
    });

    it('should request the generation of competencies from a course description', () => {
        const next = vi.fn();
        courseCompetencyService.generateCompetenciesFromCourseDescription(1, 'Lorem ipsum', []).subscribe(next);

        const req = httpTestingController.expectOne({ method: 'POST', url: 'api/atlas/courses/1/course-competencies/generate-from-description' });
        expect(req.request.body).toEqual({ courseDescription: 'Lorem ipsum', currentCompetencies: [] });
        req.flush(null);

        expect(next).toHaveBeenCalledOnce();
    });

    it('should get the titles of the other competencies', () => {
        courseCompetencyService.getCourseCompetencyTitles(1, 2).subscribe((response) => (expectedResultCompetency = response));

        httpTestingController.expectOne({ method: 'GET', url: 'api/atlas/courses/1/course-competencies/titles?excludeId=2' }).flush(['title1', 'title2']);

        expect(expectedResultCompetency.body).toEqual(['title1', 'title2']);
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
            page: 1,
            pageSize: 10,
            sortingOrder: SortingOrder.DESCENDING,
            sortedColumn: 'ID',
            title: '',
            description: '',
            courseTitle: '',
            semester: '',
        };

        it('maps the competencies of a page', () => {
            let result: SearchResult<CourseCompetency> | undefined;
            courseCompetencyService.getForImport(search).subscribe((page) => (result = page));

            httpTestingController.expectOne({ method: 'GET' }).flush({ resultsOnPage: defaultCompetencies, numberOfPages: 3 });

            expect(result?.resultsOnPage).toEqual([toCompetency(defaultCompetencies[0]), toPrerequisite(defaultCompetencies[1])]);
            expect(result?.numberOfPages).toBe(3);
        });

        it('returns an empty page for a search without matches, which the server sends without resultsOnPage and numberOfPages', () => {
            let result: SearchResult<CourseCompetency> | undefined;
            courseCompetencyService.getForImport(search).subscribe((page) => (result = page));

            httpTestingController.expectOne({ method: 'GET' }).flush({});

            expect(result).toEqual({ resultsOnPage: [], numberOfPages: 0 });
        });
    });
});
