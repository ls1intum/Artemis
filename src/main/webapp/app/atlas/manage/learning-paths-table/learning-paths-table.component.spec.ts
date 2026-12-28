import { vi } from 'vitest';
import { of, throwError } from 'rxjs';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LearningPathsTableComponent } from 'app/atlas/manage/learning-paths-table/learning-paths-table.component';
import { LearningPathApi } from 'app/openapi/api/learning-path-api';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { LearningPathInformation } from 'app/openapi/model/learning-path-information';
import { SearchResultPageDTOLearningPathInformation } from 'app/openapi/model/search-result-page-dto-learning-path-information';
import { By } from '@angular/platform-browser';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { MockComponent, MockProvider } from 'ng-mocks';
import { FaIconComponent, FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { SearchHighlightComponent } from 'app/admin/shared/search-highlight.component';

describe('LearningPathsTableComponent', () => {
    let component: LearningPathsTableComponent;
    let fixture: ComponentFixture<LearningPathsTableComponent>;
    let learningPathApi: LearningPathApi;
    let alertService: AlertService;
    let getLearningPathInformationSpy: ReturnType<typeof vi.spyOn>;

    // Not 1, so that a swap of the course and the page changes the request.
    const courseId = 5;

    const resultsOnPage = generateResults(0, 100);
    const searchResults: SearchResultPageDTOLearningPathInformation = { numberOfPages: 2, resultsOnPage };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [LearningPathsTableComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: TranslateService,
                    useClass: MockTranslateService,
                },
                { provide: AlertService, useClass: MockAlertService },
                MockProvider(TumAetUiDialogService),
            ],
        })
            .overrideComponent(LearningPathsTableComponent, {
                remove: { imports: [SearchHighlightComponent, FontAwesomeModule] },
                add: { imports: [MockComponent(SearchHighlightComponent), MockComponent(FaIconComponent)] },
            })
            .compileComponents();

        learningPathApi = TestBed.inject(LearningPathApi);
        alertService = TestBed.inject(AlertService);

        getLearningPathInformationSpy = vi.spyOn(learningPathApi, 'getLearningPathsOnPage').mockReturnValue(of(searchResults));

        fixture = TestBed.createComponent(LearningPathsTableComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('courseId', courseId);
    });

    afterEach(() => {
        vi.restoreAllMocks();
        vi.useRealTimers();
    });

    it('should show the empty state only when no learning paths were found', async () => {
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="table-empty"]')).toBeNull();

        getLearningPathInformationSpy.mockReturnValue(of({ numberOfPages: 0 }));
        component.search('nobody');
        await fixture.whenStable();
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="table-empty"]')).not.toBeNull();
    });

    it('should load learning paths', async () => {
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const learningPathRows = fixture.nativeElement.querySelectorAll('tr');

        expect(getLearningPathInformationSpy).toHaveBeenCalledExactlyOnceWith(courseId, 1, 100, 'ID', 'ASCENDING', '');

        expect(component.learningPaths()).toEqual(resultsOnPage);
        expect(learningPathRows).toHaveLength(resultsOnPage.length + 1);
        expect(component.collectionSize()).toBe(resultsOnPage.length * searchResults.numberOfPages);
    });

    it('should open competency graph modal', async () => {
        const learningPathId = 1;
        const openCompetencyGraphSpy = vi.spyOn(component, 'openCompetencyGraph');

        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const learningPathIdButton = fixture.debugElement.query(By.css(`#open-competency-graph-button-${learningPathId}`));
        learningPathIdButton.nativeElement.click();
        expect(openCompetencyGraphSpy).toHaveBeenCalledExactlyOnceWith(learningPathId, 'User 1');
    });

    it('should change page', async () => {
        const onPageChangeSpy = vi.spyOn(component, 'setPage');
        const getAverageProgressSpy = vi.spyOn(learningPathApi, 'getAverageProgressForCourse').mockReturnValue(of({ averageProgress: 42, courseId, totalStudents: 5 }));

        fixture.detectChanges();
        await fixture.whenStable();

        // The paginator is zero-based while the service and the component are one-based.
        fixture.debugElement.query(By.directive(TumAetUiPaginatorComponent)).triggerEventHandler('pageChange', 1);
        await fixture.whenStable();

        expect(onPageChangeSpy).toHaveBeenLastCalledWith(2);
        expect(getLearningPathInformationSpy).toHaveBeenLastCalledWith(courseId, 2, 100, 'ID', 'ASCENDING', '');
        expect(getAverageProgressSpy).toHaveBeenCalledWith(courseId);
    });

    it('should search for learning paths when the search term changes', async () => {
        const httpTesting = TestBed.inject(HttpTestingController);
        const averageProgressRequest = { method: 'GET', url: '/api/atlas/courses/5/learning-path/average-progress' };
        const searchRequest = {
            method: 'GET',
            url: '/api/atlas/courses/5/learning-paths?page=1&pageSize=100&sortedColumn=ID&sortingOrder=ASCENDING&searchTerm=Max%2B1+%26+co',
        };
        fixture.detectChanges();
        await fixture.whenStable();
        httpTesting.expectOne(averageProgressRequest).flush({ averageProgress: 42, courseId, totalStudents: 5 });
        getLearningPathInformationSpy.mockRestore();

        vi.useFakeTimers();
        const searchField = fixture.debugElement.query(By.css('#learning-path-search'));
        searchField.nativeElement.value = 'Max+1 & co';
        searchField.nativeElement.dispatchEvent(new Event('input'));
        fixture.detectChanges();

        // The loading effect reads the search term, so it loads the average and the page at once. The debounced search follows.
        httpTesting.expectOne(averageProgressRequest).flush({ averageProgress: 42, courseId, totalStudents: 5 });
        httpTesting.expectOne(searchRequest).flush(searchResults);
        await vi.advanceTimersByTimeAsync(299);
        httpTesting.verify();
        await vi.advanceTimersByTimeAsync(1);
        httpTesting.expectOne(searchRequest).flush({ numberOfPages: 0 });
        await vi.advanceTimersByTimeAsync(0);

        expect(component.learningPaths()).toEqual([]);
        httpTesting.verify();
    });

    it('should show error message when loading learning paths fails', async () => {
        getLearningPathInformationSpy.mockReturnValue(throwError(() => new Error('Error loading learning paths')));
        const alertServiceErrorSpy = vi.spyOn(alertService, 'addAlert');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(alertServiceErrorSpy).toHaveBeenCalledOnce();
    });

    it('should format average progress to 2 decimal places', async () => {
        const mockAverageProgress = { averageProgress: 42.567, courseId, totalStudents: 5 };
        vi.spyOn(learningPathApi, 'getAverageProgressForCourse').mockReturnValue(of(mockAverageProgress));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(component.averageProgress()).toBe(42.567);
        expect(component.formattedAverageProgress()).toBe('42.57');
    });

    it('should handle undefined average progress in formatted property', async () => {
        const error = new Error('Error loading average progress');
        vi.spyOn(learningPathApi, 'getAverageProgressForCourse').mockReturnValue(throwError(() => error));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(component.averageProgress()).toBeUndefined();
        expect(component.formattedAverageProgress()).toBeUndefined();
    });

    it('should format whole numbers with 2 decimal places', async () => {
        const mockAverageProgress = { averageProgress: 50.0, courseId, totalStudents: 5 };
        vi.spyOn(learningPathApi, 'getAverageProgressForCourse').mockReturnValue(of(mockAverageProgress));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(component.formattedAverageProgress()).toBe('50.00');
    });

    it('should set isLoading correctly', async () => {
        const isLoadingSpy = vi.spyOn(component.isLoading, 'set');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(isLoadingSpy).toHaveBeenNthCalledWith(1, true);
        expect(isLoadingSpy).toHaveBeenNthCalledWith(2, false);
    });

    function generateResults(start: number, end: number): LearningPathInformation[] {
        return Array.from({ length: end - start }, (_, i) => ({
            id: i + start,
            user: { name: `User ${i + start}`, login: `user${i + start}` },
            progress: i + start,
        }));
    }
});
