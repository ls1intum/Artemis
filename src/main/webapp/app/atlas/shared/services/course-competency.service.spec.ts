import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Competency, CompetencyWithTailRelationDTO, CourseCompetency, CourseCompetencyType } from 'app/atlas/shared/entities/competency.model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { MockExerciseService } from 'test/helpers/mocks/service/mock-exercise.service';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { take } from 'rxjs/operators';
import { CompetencyPageableSearch, SearchResult, SortingOrder } from 'app/foundation/pagination/pageable-table';
import { CompetencyWithTailRelationResponseDTO, CourseCompetencyResponseDTO, toCompetency, toPrerequisite } from 'app/atlas/shared/dto/course-competency-response.dto';

describe('CourseCompetencyService', () => {
    let courseCompetencyService: CourseCompetencyService;
    let httpTestingController: HttpTestingController;
    let defaultCompetencies: CourseCompetencyResponseDTO[];
    let expectedResultCompetency: any;

    let resultImportAll: HttpResponse<CompetencyWithTailRelationDTO[]>;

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

    it('should import all competencies of a course', () => {
        const returnedFromService: CompetencyWithTailRelationResponseDTO[] = [{ competency: Object.assign({}, defaultCompetencies.first()!, { id: 1 }), tailRelations: [] }];
        const expected = returnedFromService.map((entry) => {
            const mapped = new CompetencyWithTailRelationDTO();
            mapped.competency = entry.competency ? toCompetency(entry.competency) : undefined;
            mapped.tailRelations = [];
            return mapped;
        });

        courseCompetencyService
            .importAll(1, 2, true)
            .pipe(take(1))
            .subscribe((resp) => (resultImportAll = resp));

        const req = httpTestingController.expectOne({ method: 'POST' });
        req.flush(returnedFromService);

        expect(resultImportAll.body).toEqual(expected);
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
