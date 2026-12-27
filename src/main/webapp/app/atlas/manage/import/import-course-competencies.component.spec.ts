import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ImportCourseCompetenciesComponent } from 'app/atlas/manage/import/import-course-competencies.component';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { of } from 'rxjs';
import { CourseCompetency, CourseCompetencyType } from 'app/atlas/shared/entities/competency.model';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { PageableSearch } from 'app/foundation/pagination/pageable-table';
import { Component } from '@angular/core';
import { SortService } from 'app/foundation/service/sort.service';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';

@Component({ template: '' })
class DummyImportComponent extends ImportCourseCompetenciesComponent {
    entityType = 'dummy';

    onSubmit(): void {}
}

describe('ImportCourseCompetenciesComponent', () => {
    let componentFixture: ComponentFixture<DummyImportComponent>;
    let component: DummyImportComponent;
    let courseCompetencyService: CourseCompetencyService;
    let getCourseCompetenciesSpy: ReturnType<typeof vi.spyOn>;
    let getForImportSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                {
                    provide: ActivatedRoute,
                    useValue: {
                        snapshot: { paramMap: convertToParamMap({ courseId: 1 }) },
                    } as ActivatedRoute,
                },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                provideHttpClient(),
            ],
        })
            .compileComponents()
            .then(() => {
                componentFixture = TestBed.createComponent(DummyImportComponent);
                component = componentFixture.componentInstance;

                courseCompetencyService = TestBed.inject(CourseCompetencyService);

                getForImportSpy = vi.spyOn(courseCompetencyService, 'getForImport');
                getCourseCompetenciesSpy = vi.spyOn(courseCompetencyService, 'getAllForCourse');
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        componentFixture.detectChanges();
        expect(component).toBeDefined();
    });

    it('should initialize values correctly', async () => {
        getCourseCompetenciesSpy.mockReturnValue(
            of(
                new HttpResponse({
                    body: <CourseCompetency[]>[
                        { id: 1, type: CourseCompetencyType.COMPETENCY },
                        { id: 2, type: CourseCompetencyType.COMPETENCY },
                        { id: 3, type: CourseCompetencyType.PREREQUISITE, linkedCourseCompetency: { id: 11 } },
                        { id: 4, type: CourseCompetencyType.PREREQUISITE, linkedCourseCompetency: { id: 12 } },
                    ],
                    status: 200,
                }),
            ),
        );
        getForImportSpy.mockReturnValue(
            of({
                resultsOnPage: [{ id: 1 }, { id: 2 }, { id: 3 }],
                numberOfPages: 1,
            }),
        );

        componentFixture.detectChanges();

        expect(component.disabledIds()).toHaveLength(6);
        expect(component.disabledIds()).toEqual(expect.arrayContaining([1, 2, 3, 4, 11, 12]));
        expect(component.searchedCourseCompetencies().resultsOnPage).toHaveLength(3);
    });

    it('should cancel', () => {
        componentFixture.detectChanges();
        const router: Router = TestBed.inject(Router);
        const navigateSpy = vi.spyOn(router, 'navigate');

        component.onCancel();

        expect(navigateSpy).toHaveBeenCalled();
    });

    it('should deactivate correctly', () => {
        component.isLoading.set(false);
        expect(component.canDeactivate()).toBeTruthy();

        component.isLoading.set(true);
        expect(component.canDeactivate()).toBeFalsy();

        component.isSubmitted = true;
        expect(component.canDeactivate()).toBeTruthy();
    });

    it('should perform search on search change', () => {
        getForImportSpy.mockReturnValue(
            of({
                resultsOnPage: [{ id: 1 }],
                numberOfPages: 1,
            }),
        );
        componentFixture.detectChanges();

        component.searchChange({} as PageableSearch);

        expect(getForImportSpy).toHaveBeenCalled();
    });

    it('should search from the first page once the filter stops changing', () => {
        getForImportSpy.mockReturnValue(
            of({
                resultsOnPage: [{ id: 1 }],
                numberOfPages: 1,
            }),
        );
        componentFixture.detectChanges();

        getForImportSpy.mockClear();
        component.searchChange({ page: 3, pageSize: 10 } as PageableSearch);
        getForImportSpy.mockClear();
        vi.useFakeTimers();

        component.filterChange({ title: 'cl', description: '', semester: '', courseTitle: '' });
        component.filterChange({ title: 'class', description: '', semester: '', courseTitle: '' });
        vi.advanceTimersByTime(300);
        vi.useRealTimers();

        expect(getForImportSpy).toHaveBeenCalledExactlyOnceWith(expect.objectContaining({ title: 'class', page: 1 }));
    });

    it('should sort selected', () => {
        const sortService = TestBed.inject(SortService);
        const sortSpy = vi.spyOn(sortService, 'sortByProperty');

        component.sortSelected({} as PageableSearch);

        expect(sortSpy).toHaveBeenCalled();
    });

    it('should add and remove competencies without selecting one twice', () => {
        component.changeSelection({ competencies: [{ id: 1 }], selected: true });
        component.changeSelection({ competencies: [{ id: 1 }, { id: 2 }, { id: 3 }], selected: true });
        expect(component.selectedCourseCompetencies().map(({ id }) => id)).toEqual([3, 2, 1]);
        expect(component.isSubmitPossible()).toBe(true);

        component.changeSelection({ competencies: [{ id: 2 }, { id: 5 }], selected: false });
        expect(component.selectedCourseCompetencies().map(({ id }) => id)).toEqual([3, 1]);
    });

    it('should not deactivate with pending changes', () => {
        let canDeactivate;
        component['isSubmitted'] = true;
        component.selectedCourseCompetencies.set([{ id: 1 }]);
        canDeactivate = component.canDeactivate();
        expect(canDeactivate).toBeTruthy();

        component['isSubmitted'] = false;
        canDeactivate = component.canDeactivate();
        expect(canDeactivate).toBeFalsy();
    });
});
