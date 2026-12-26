import { vi } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CourseImportStandardizedCompetenciesComponent } from 'app/atlas/manage/import-standardized-competencies/course-import-standardized-competencies.component';
import { StandardizedCompetencyFilterStubComponent } from 'test/helpers/stubs/atlas/standardized-competency-filter-stub.component';
import { MockComponent, MockDirective, MockProvider } from 'ng-mocks';
import { StandardizedCompetencyDetailStubComponent } from 'test/helpers/stubs/atlas/standardized-competency-detail-stub.component';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import { Competency } from 'app/atlas/shared/entities/competency.model';
import { of } from 'rxjs';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ErrorHandlerInterceptor } from 'app/core/interceptor/errorhandler.interceptor';
import { AccountService } from 'app/core/auth/account.service';
import { HTTP_INTERCEPTORS, HttpResponse, provideHttpClient, withInterceptorsFromDi } from '@angular/common/http';
import { KnowledgeAreaTreeStubComponent } from 'test/helpers/stubs/atlas/knowledge-area-tree-stub.component';
import { SortService } from 'app/foundation/service/sort.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { Source } from 'app/atlas/shared/entities/standardized-competency.model';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { StandardizedCompetencyService } from 'app/atlas/shared/standardized-competencies/standardized-competency.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';

describe('CourseImportStandardizedCompetenciesComponent', () => {
    let componentFixture: ComponentFixture<CourseImportStandardizedCompetenciesComponent>;
    let component: CourseImportStandardizedCompetenciesComponent;
    const courseId = 1;
    const route = {
        snapshot: { paramMap: convertToParamMap({ courseId: courseId }) },
    } as ActivatedRoute;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [
                CourseImportStandardizedCompetenciesComponent,
                StandardizedCompetencyFilterStubComponent,
                StandardizedCompetencyDetailStubComponent,
                KnowledgeAreaTreeStubComponent,
                FaIconComponent,
                MockComponent(ButtonComponent),
                MockDirective(MarkdownDirective),
                MockComponent(DocumentationButtonComponent),
            ],
            providers: [
                provideHttpClient(withInterceptorsFromDi()),
                provideHttpClientTesting(),
                { provide: HTTP_INTERCEPTORS, useClass: ErrorHandlerInterceptor, multi: true },
                MockProvider(AccountService),
                { provide: ActivatedRoute, useValue: route },
                { provide: Router, useClass: MockRouter },
                MockProvider(CompetencyService),
                MockProvider(SortService),
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        })
            .compileComponents()
            .then(() => {
                componentFixture = TestBed.createComponent(CourseImportStandardizedCompetenciesComponent);
                component = componentFixture.componentInstance;
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('stops loading and shows one alert when the catalog is forbidden', () => {
        const http = TestBed.inject(HttpTestingController);
        const alerts = TestBed.inject(AlertService);
        componentFixture.detectChanges();
        const tree = http.expectOne('api/atlas/standardized-competencies/for-tree-view');
        const sources = http.expectOne('api/atlas/standardized-competencies/sources');
        sources.flush(null, { status: 403, statusText: 'Forbidden' });
        expect(tree.cancelled).toBe(true);
        expect(component.canDeactivate()).toBe(true);
        expect(alerts.alerts()).toHaveLength(1);
        http.verify();
    });

    it('should load data', () => {
        const dtoTree = [
            {
                id: 1,
                children: [
                    {
                        id: 11,
                        parentId: 1,
                        children: [
                            {
                                id: 111,
                                parentId: 11,
                            },
                        ],
                    },
                ],
            },
            {
                id: 2,
                children: [
                    {
                        id: 21,
                        parentId: 2,
                    },
                ],
                competencies: [
                    {
                        id: 1,
                    },
                ],
            },
        ];
        const sources: Source[] = [{ id: 1 }, { id: 2 }];

        const standardizedCompetencyService = TestBed.inject(StandardizedCompetencyService);
        const getForTreeViewSpy = vi.spyOn(standardizedCompetencyService, 'getAllForTreeView').mockReturnValue(of(new HttpResponse({ body: dtoTree })));
        const getSourcesSpy = vi.spyOn(standardizedCompetencyService, 'getSources').mockReturnValue(of(new HttpResponse({ body: sources })));

        componentFixture.detectChanges();
        expect(componentFixture.nativeElement.querySelector('h2').textContent).toBe('artemisApp.standardizedCompetency.courseImport.title');

        expect(getForTreeViewSpy).toHaveBeenCalled();
        expect(getSourcesSpy).toHaveBeenCalled();
        expect(component['knowledgeAreaMap'].size).toBe(5);
        expect(component['knowledgeAreasForSelect']).toHaveLength(5);
        expect(component['sources']).toHaveLength(2);
    });

    it('should open details', () => {
        component['sources'] = [{ id: 1, title: 'title1', author: 'author1' }];
        const competencyToOpen = { id: 2, isVisible: true, selected: true, sourceId: 1 };

        component['openCompetencyDetails'](competencyToOpen);

        expect(component['selectedCompetency']).toEqual(competencyToOpen);
        expect(component['sourceString']).toBeTruthy();
    });

    it('should close details', () => {
        component['selectedCompetency'] = { id: 2, isVisible: true, selected: true };

        component['closeCompetencyDetails']();

        expect(component['selectedCompetency']).toBeUndefined();
    });

    it('should toggle select', () => {
        const competencyToSelect = { id: 2, isVisible: true, selected: true };
        component['selectedCompetencies'] = [{ id: 1, isVisible: true, selected: true }];

        competencyToSelect.selected = true;
        component['toggleSelect'](competencyToSelect);

        expect(component['selectedCompetencies']).toHaveLength(2);

        competencyToSelect.selected = false;
        component['toggleSelect'](competencyToSelect);

        expect(component['selectedCompetencies']).toHaveLength(1);
    });

    it('should deselect', () => {
        const competencyToDeselect = { id: 2, isVisible: true, selected: true };
        component['selectedCompetencies'] = [{ id: 1, isVisible: true, selected: true }, competencyToDeselect];

        component['deselectCompetency'](competencyToDeselect);

        expect(component['selectedCompetencies']).toHaveLength(1);
        expect(competencyToDeselect.selected).toBeFalsy();
    });

    it('should sort', () => {
        const sortService = TestBed.inject(SortService);
        const sortSpy = vi.spyOn(sortService, 'sortByProperty');

        component['sortSelected']({ predicate: 'title', ascending: true });

        expect(sortSpy).toHaveBeenCalledWith([], 'title', true);
    });

    it('should remember the sort state and convert the table sort event', () => {
        const sortService = TestBed.inject(SortService);
        const sortSpy = vi.spyOn(sortService, 'sortByProperty').mockReturnValue([]);

        component['onSelectedSortChange']({ field: 'title', order: -1 });

        expect(sortSpy).toHaveBeenCalledWith([], 'title', false);
        expect(component['selectedSortField']).toBe('title');
        expect(component['selectedSortAscending']).toBe(false);

        component['onSelectedSortChange']({ field: 'description', order: 1 });

        expect(sortSpy).toHaveBeenLastCalledWith([], 'description', true);
        expect(component['selectedSortField']).toBe('description');
        expect(component['selectedSortAscending']).toBe(true);
    });

    it('should warn before unloading the page only while competencies are selected', () => {
        component['isLoading'].set(false);
        const event = { preventDefault: vi.fn() } as unknown as BeforeUnloadEvent;

        expect(component.unloadNotification(event)).toBe(true);
        expect(event.preventDefault).not.toHaveBeenCalled();

        component['selectedCompetencies'] = [{ id: 1, isVisible: true }];

        expect(component.unloadNotification(event)).toBe('pendingChanges');
        expect(event.preventDefault).toHaveBeenCalledOnce();
    });

    it('should navigate after importing competencies', () => {
        const router: Router = TestBed.inject(Router);
        const navigateSpy = vi.spyOn(router, 'navigate');
        const competencyService = TestBed.inject(CompetencyService);
        const importSpy = vi.spyOn(competencyService, 'importStandardizedCompetencies').mockReturnValue(
            of({
                body: [{ id: 1 }, { id: 2 }],
            } as HttpResponse<Competency[]>),
        );
        component['selectedCompetencies'] = [
            { id: 11, isVisible: true },
            { id: 12, isVisible: true },
        ];

        component['importCompetencies']();

        expect(importSpy).toHaveBeenCalled();
        expect(navigateSpy).toHaveBeenCalled();
    });

    it('should cancel', () => {
        const router: Router = TestBed.inject(Router);
        const navigateSpy = vi.spyOn(router, 'navigate');

        component['cancel']();

        expect(navigateSpy).toHaveBeenCalled();
    });

    it('should not deactivate with pending changes', () => {
        let canDeactivate;

        component['isLoading'].set(false);
        canDeactivate = component.canDeactivate();
        expect(canDeactivate).toBeTruthy();

        component['isLoading'].set(true);
        canDeactivate = component.canDeactivate();
        expect(canDeactivate).toBeFalsy();
    });
});
