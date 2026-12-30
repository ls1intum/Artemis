/**
 * Vitest tests for StandardizedCompetencyManagementComponent.
 * Tests the main management view for standardized competencies and knowledge areas
 * including CRUD operations, tree navigation, and filtering.
 */
import { MockInstance, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Subject, of } from 'rxjs';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ErrorHandlerInterceptor } from 'app/core/interceptor/errorhandler.interceptor';
import { AccountService } from 'app/core/auth/account.service';
import { HTTP_INTERCEPTORS, provideHttpClient, withInterceptorsFromDi } from '@angular/common/http';
import { ActivatedRoute } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { By } from '@angular/platform-browser';
import { MockProvider } from 'ng-mocks';

import { StandardizedCompetencyManagementComponent } from 'app/admin/standardized-competencies/standardized-competency-management.component';
import { AdminStandardizedCompetencyApi } from 'app/openapi/api/admin-standardized-competency-api';
import {
    KnowledgeAreaDTO,
    KnowledgeAreaForTree,
    StandardizedCompetencyDTO,
    StandardizedCompetencyForTree,
    convertToKnowledgeAreaForTree,
} from 'app/atlas/shared/entities/standardized-competency.model';
import { CompetencyTaxonomy } from 'app/atlas/shared/entities/competency.model';
import { StandardizedCompetencyEditComponent } from 'app/admin/standardized-competencies/standardized-competency-edit.component';
import { KnowledgeAreaEditComponent } from 'app/admin/standardized-competencies/knowledge-area-edit.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { StandardizedCompetencyService } from 'app/atlas/shared/standardized-competencies/standardized-competency.service';
import { KnowledgeAreaResult } from 'app/openapi/model/knowledge-area-result';
import { StandardizedCompetencyResult } from 'app/openapi/model/standardized-competency-result';
import { Source as ApiSource } from 'app/openapi/model/source';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';

describe('StandardizedCompetencyManagementComponent', () => {
    let componentFixture: ComponentFixture<StandardizedCompetencyManagementComponent>;
    let component: StandardizedCompetencyManagementComponent;
    let competencyService: StandardizedCompetencyService;
    let getForTreeViewSpy: MockInstance<StandardizedCompetencyService['getAllForTreeView']>;
    let getSourcesSpy: MockInstance<StandardizedCompetencyService['getSources']>;

    beforeEach(async () => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(withInterceptorsFromDi()),
                provideHttpClientTesting(),
                { provide: HTTP_INTERCEPTORS, useClass: ErrorHandlerInterceptor, multi: true },
                MockProvider(AccountService),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                MockProvider(DeleteDialogService),
            ],
        });
        await TestBed.compileComponents();
        componentFixture = TestBed.createComponent(StandardizedCompetencyManagementComponent);
        component = componentFixture.componentInstance;
        competencyService = TestBed.inject(StandardizedCompetencyService);
        getForTreeViewSpy = vi.spyOn(competencyService, 'getAllForTreeView').mockReturnValue(of([{ id: 1 }]));
        getSourcesSpy = vi.spyOn(competencyService, 'getSources').mockReturnValue(of([{ id: 1 }]));
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('keeps reads parallel and initializes only after both bodies arrive', () => {
        const tree = new Subject<KnowledgeAreaResult[]>();
        const sources = new Subject<ApiSource[]>();
        getForTreeViewSpy.mockReturnValue(tree);
        getSourcesSpy.mockReturnValue(sources);
        componentFixture.detectChanges();
        expect(getForTreeViewSpy).toHaveBeenCalledExactlyOnceWith();
        expect(getSourcesSpy).toHaveBeenCalledExactlyOnceWith();
        sources.next([{ id: 4, title: 'Citation' }]);
        sources.complete();
        expect(component['isLoading']()).toBe(true);
        expect(component['sourcesForSelect']()).toEqual([]);
        tree.next([{ id: 1, children: [{ id: 2, parentId: 1, competencies: [{ id: 3, taxonomy: 'CREATE', sourceId: 4 }] }] }]);
        tree.complete();
        expect(component['isLoading']()).toBe(false);
        expect(component['knowledgeAreaMap'].size).toBe(2);
        expect(component['knowledgeAreaMap'].get(2)?.competencies?.[0].taxonomy).toBe(CompetencyTaxonomy.CREATE);
        expect(component['sourcesForSelect']()[0]).toMatchObject({ id: 4, title: 'Citation' });
    });

    it('stops loading and shows one alert when the catalog is forbidden', () => {
        const http = TestBed.inject(HttpTestingController);
        const alerts = TestBed.inject(AlertService);
        getForTreeViewSpy.mockRestore();
        getSourcesSpy.mockRestore();
        componentFixture.detectChanges();
        const tree = http.expectOne('/api/atlas/standardized-competencies/for-tree-view');
        const sources = http.expectOne('/api/atlas/standardized-competencies/sources');
        tree.flush(null, { status: 403, statusText: 'Forbidden' });
        expect(sources.cancelled).toBe(true);
        expect(component['isLoading']()).toBe(false);
        expect(alerts.alerts()).toHaveLength(1);
        http.verify();
    });

    it('should initialize', () => {
        componentFixture.detectChanges();
        expect(component).toBeDefined();
    });

    it('should load data on init', () => {
        const tree = [
            {
                id: 1,
                children: [
                    {
                        id: 11,
                        parentId: 1,
                        children: [{ id: 111, parentId: 11 }],
                    },
                    { id: 12, parentId: 1 },
                ],
            },
            {
                id: 2,
                children: [{ id: 21, parentId: 2 }],
            },
            {
                id: 3,
            },
        ] satisfies KnowledgeAreaResult[];
        getForTreeViewSpy.mockReturnValue(of(tree));
        const sources: ApiSource[] = [{ id: 1 }, { id: 2 }, { id: 3 }, { id: 4 }];
        getSourcesSpy.mockReturnValue(of(sources));
        componentFixture.detectChanges();

        expect(getForTreeViewSpy).toHaveBeenCalledOnce();
        expect(component['knowledgeAreaMap'].size).toBe(7);
        expect(component['knowledgeAreasForSelect']).toHaveLength(7);
        expect(component['dataSource'].data).toHaveLength(3);
        expect(component['sourcesForSelect']()).toHaveLength(4);
    });

    it('should open cancel modal', () => {
        const callback = vi.fn();
        component['openCancelModal']('title', 'standardizedCompetency', callback);

        expect(component['confirmDialogVisible']()).toBe(true);
        expect(component['confirmDialogTitle']()).toBe('artemisApp.standardizedCompetency.manage.cancelModal.title');

        // Simulate confirming the dialog
        component['onConfirmDialogConfirm']();
        expect(component['confirmDialogVisible']()).toBe(false);
        expect(callback).toHaveBeenCalledOnce();
    });

    it('should open new competency', () => {
        const knowledgeArea: KnowledgeAreaDTO = { id: 1 };
        const knowledgeArea2: KnowledgeAreaDTO = { id: 2 };
        const expectedCompetency: StandardizedCompetencyDTO = { knowledgeAreaId: 1 };
        const expectedCompetency2: StandardizedCompetencyDTO = { knowledgeAreaId: 2 };
        const cancelModalSpy = vi.spyOn(component as any, 'openCancelModal').mockImplementation((...args: unknown[]) => (args[2] as () => void)());

        component['isEditing'].set(false);
        component.openNewCompetency(knowledgeArea.id!);

        expect(cancelModalSpy).not.toHaveBeenCalled();
        expect(component['selectedCompetency']()).toEqual(expectedCompetency);
        expect(component['isEditing']()).toBe(true);

        component.openNewCompetency(knowledgeArea2.id!);
        expect(cancelModalSpy).toHaveBeenCalled();
        expect(component['selectedCompetency']()).toEqual(expectedCompetency2);
    });

    it('should select competency', () => {
        const expectedCompetency = createCompetencyDTO(1, 'title1', 'description1');
        const expectedCompetency2 = createCompetencyDTO(2, 'title2', 'description2');
        const cancelModalSpy = vi.spyOn(component as any, 'openCancelModal').mockImplementation((...args: unknown[]) => (args[2] as () => void)());

        component['isEditing'].set(false);
        component.selectCompetency(expectedCompetency);

        expect(cancelModalSpy).not.toHaveBeenCalled();
        expect(component['selectedCompetency']()).toEqual(expectedCompetency);

        // Nothing should happen if the same competency is selected twice
        component['isEditing'].set(true);
        component.selectCompetency(expectedCompetency);
        expect(cancelModalSpy).not.toHaveBeenCalled();

        component.selectCompetency(expectedCompetency2);
        expect(cancelModalSpy).toHaveBeenCalled();
        expect(component['selectedCompetency']()).toEqual(expectedCompetency2);
    });

    it('should close competency', () => {
        const cancelModalSpy = vi.spyOn(component as any, 'openCancelModal').mockImplementation((...args: unknown[]) => (args[2] as () => void)());
        const expectedCompetency = createCompetencyDTO(1, 'title1', 'description1');
        component['selectedCompetency'].set(expectedCompetency);
        component['isEditing'].set(false);

        component.closeCompetency();

        expect(cancelModalSpy).not.toHaveBeenCalled();
        expect(component['selectedCompetency']()).toBeUndefined();

        component['selectedCompetency'].set(expectedCompetency);
        component['isEditing'].set(true);

        component.closeCompetency();

        expect(cancelModalSpy).toHaveBeenCalled();
        expect(component['selectedCompetency']()).toBeUndefined();
    });

    it('should delete competency', () => {
        const adminStandardizedCompetencyApi = TestBed.inject(AdminStandardizedCompetencyApi);
        const deleteSpy = vi.spyOn(adminStandardizedCompetencyApi, 'deleteStandardizedCompetency').mockReturnValue(of(undefined));
        const competencyToDelete = { id: 1, title: 'competency1', knowledgeAreaId: 1 } satisfies StandardizedCompetencyDTO;
        const c2 = { id: 2, title: 'competency2', knowledgeAreaId: 1, isVisible: true } satisfies StandardizedCompetencyForTree;
        const c3 = { id: 3, title: 'competency3', knowledgeAreaId: 1, isVisible: true } satisfies StandardizedCompetencyForTree;
        const tree = [
            {
                id: 1,
                competencies: [competencyToDelete, c2, c3],
            },
        ] satisfies KnowledgeAreaResult[];
        getForTreeViewSpy.mockReturnValue(of(tree));
        component['selectedCompetency'].set(competencyToDelete);
        componentFixture.detectChanges();

        const detailComponent = componentFixture.debugElement.query(By.directive(StandardizedCompetencyEditComponent)).componentInstance;
        detailComponent.onDelete.emit(competencyToDelete.id);

        expect(deleteSpy).toHaveBeenCalledOnce();
        const competencies = component['knowledgeAreaMap'].get(1)!.competencies!;
        expect(competencies).toContainEqual(c2);
        expect(competencies).toContainEqual(c3);
        expect(competencies).toHaveLength(2);
    });

    it('should create competency', () => {
        const tree = [
            {
                id: 1,
                competencies: [{ id: 1 }, { id: 2 }],
            },
        ] satisfies KnowledgeAreaResult[];
        getForTreeViewSpy.mockReturnValue(of(tree));

        // Important that this has no id, so we create a competency!
        const competencyToCreate: StandardizedCompetencyDTO = { title: 'competency1', knowledgeAreaId: 1 };
        const createdCompetency = { id: 5, title: 'competency1', knowledgeAreaId: 1 } satisfies StandardizedCompetencyResult;
        const expectedCompetencyInTree: StandardizedCompetencyForTree = { ...createdCompetency, isVisible: true };
        component['selectedCompetency'].set(competencyToCreate);
        const adminStandardizedCompetencyApi = TestBed.inject(AdminStandardizedCompetencyApi);
        const createSpy = vi.spyOn(adminStandardizedCompetencyApi, 'createStandardizedCompetency');
        createSpy.mockReturnValue(of(createdCompetency));
        componentFixture.detectChanges();

        const detailComponent = componentFixture.debugElement.query(By.directive(StandardizedCompetencyEditComponent)).componentInstance;
        detailComponent.onSave.emit(competencyToCreate);

        expect(createSpy).toHaveBeenCalledOnce();
        const competencies = component['knowledgeAreaMap'].get(1)!.competencies!;
        expect(competencies).toHaveLength(3);
        expect(competencies).toContainEqual(expectedCompetencyInTree);
    });

    it('should update competency', () => {
        const competencyToUpdate = createCompetencyDTO(1, 'title', 'description', CompetencyTaxonomy.ANALYZE, 1);
        const updatedCompetency = createCompetencyDTO(1, 'new title', 'new description', CompetencyTaxonomy.CREATE, 1);
        const expectedCompetencyInTree: StandardizedCompetencyForTree = { ...updatedCompetency, isVisible: true };
        const tree = [
            {
                id: 1,
                competencies: [competencyToUpdate, { id: 2 }],
            },
        ] satisfies KnowledgeAreaResult[];

        prepareAndExecuteCompetencyUpdate(tree, competencyToUpdate, updatedCompetency);

        const competencies = component['knowledgeAreaMap'].get(1)!.competencies!;
        expect(competencies).toContainEqual(expectedCompetencyInTree);
        expect(competencies).toHaveLength(2);
    });

    it('should move competency on update', () => {
        const competencyToUpdate = createCompetencyDTO(1, 'title', 'description', CompetencyTaxonomy.ANALYZE, 1);
        const updatedCompetency = createCompetencyDTO(1, 'new title', 'new description', CompetencyTaxonomy.ANALYZE, 2);
        const expectedCompetencyInTree: StandardizedCompetencyForTree = { ...updatedCompetency, isVisible: true };
        const tree = [
            {
                id: 1,
                competencies: [{ id: 1 }, { id: 2 }],
            },
            {
                id: 2,
                competencies: [{ id: 21, title: 'competency 21' }],
            },
        ] satisfies KnowledgeAreaResult[];

        prepareAndExecuteCompetencyUpdate(tree, competencyToUpdate, updatedCompetency);

        const competencies1 = component['knowledgeAreaMap'].get(1)!.competencies!;
        expect(competencies1).not.toContainEqual(expectedCompetencyInTree);
        expect(competencies1).toHaveLength(1);
        const competencies2 = component['knowledgeAreaMap'].get(2)!.competencies!;
        expect(competencies2).toContainEqual(expectedCompetencyInTree);
        expect(competencies2).toHaveLength(2);
    });

    it('sends each change to its own address with only the editable fields', () => {
        const http = TestBed.inject(HttpTestingController);
        const url = '/api/atlas/admin/standardized-competencies';
        const competency: StandardizedCompetencyDTO = { title: 'c', description: 'd', taxonomy: CompetencyTaxonomy.APPLY, knowledgeAreaId: 7, sourceId: 4 };
        const area: KnowledgeAreaDTO = { title: 'ka', shortTitle: 'k', description: 'd', parentId: 2 };

        component.saveCompetency(competency);
        expect(http.expectOne({ method: 'POST', url }).request.body).toEqual(competency);
        component.saveCompetency({ ...competency, id: 3, version: '1.0.0' });
        expect(http.expectOne({ method: 'PUT', url: `${url}/3` }).request.body).toEqual(competency);
        component.deleteCompetency(3);
        http.expectOne({ method: 'DELETE', url: `${url}/3` });

        component.saveKnowledgeArea(area);
        expect(http.expectOne({ method: 'POST', url: `${url}/knowledge-areas` }).request.body).toEqual(area);
        component.saveKnowledgeArea({ ...area, id: 7, children: [{ id: 8 }], competencies: [{ id: 3 }] });
        expect(http.expectOne({ method: 'PUT', url: `${url}/knowledge-areas/7` }).request.body).toEqual(area);
        component.deleteKnowledgeArea(7);
        http.expectOne({ method: 'DELETE', url: `${url}/knowledge-areas/7` });
        http.verify();
    });

    it('should open new knowledgeArea', () => {
        const expectedKnowledgeArea1: KnowledgeAreaDTO = { parentId: 1 };
        const expectedKnowledgeArea2: KnowledgeAreaDTO = { parentId: 2 };
        const cancelModalSpy = vi.spyOn(component as any, 'openCancelModal').mockImplementation((...args: unknown[]) => (args[2] as () => void)());

        component['isEditing'].set(false);
        component.openNewKnowledgeArea(expectedKnowledgeArea1.parentId);

        expect(cancelModalSpy).not.toHaveBeenCalled();
        expect(component['selectedKnowledgeArea']()).toEqual(expectedKnowledgeArea1);
        expect(component['isEditing']()).toBe(true);

        component.openNewKnowledgeArea(expectedKnowledgeArea2.parentId);
        expect(cancelModalSpy).toHaveBeenCalled();
        expect(component['selectedKnowledgeArea']()).toEqual(expectedKnowledgeArea2);
    });

    it('should select knowledgeArea', () => {
        const expectedKnowledgeArea = createKnowledgeAreaDTO(1, 'title1', 't1');
        const expectedKnowledgeArea2 = createKnowledgeAreaDTO(2, 'title2', 't2');
        const cancelModalSpy = vi.spyOn(component as any, 'openCancelModal').mockImplementation((...args: unknown[]) => (args[2] as () => void)());

        component['isEditing'].set(false);
        component.selectKnowledgeArea(expectedKnowledgeArea);
        expect(cancelModalSpy).not.toHaveBeenCalled();
        expect(component['selectedKnowledgeArea']()).toEqual(expectedKnowledgeArea);

        // Nothing should happen if the same competency is selected twice
        component['isEditing'].set(true);
        component.selectKnowledgeArea(expectedKnowledgeArea);
        expect(cancelModalSpy).not.toHaveBeenCalled();

        component.selectKnowledgeArea(expectedKnowledgeArea2);
        expect(cancelModalSpy).toHaveBeenCalled();
        expect(component['selectedKnowledgeArea']()).toEqual(expectedKnowledgeArea2);
    });

    it('should close knowledgeArea', () => {
        const cancelModalSpy = vi.spyOn(component as any, 'openCancelModal').mockImplementation((...args: unknown[]) => (args[2] as () => void)());
        const expectedKnowledgeArea = createKnowledgeAreaDTO(1, 'title1', 't1');
        component['selectedKnowledgeArea'].set(expectedKnowledgeArea);
        component['isEditing'].set(false);

        component.closeKnowledgeArea();

        expect(cancelModalSpy).not.toHaveBeenCalled();
        expect(component['selectedKnowledgeArea']()).toBeUndefined();

        component['selectedKnowledgeArea'].set(expectedKnowledgeArea);
        component['isEditing'].set(true);

        component.closeKnowledgeArea();

        expect(cancelModalSpy).toHaveBeenCalled();
        expect(component['selectedKnowledgeArea']()).toBeUndefined();
    });

    it('should delete knowledgeArea', () => {
        const adminStandardizedCompetencyApi = TestBed.inject(AdminStandardizedCompetencyApi);
        const deleteSpy = vi.spyOn(adminStandardizedCompetencyApi, 'deleteKnowledgeArea').mockReturnValue(of(undefined));
        const knowledgeAreaToDelete = createKnowledgeAreaDTO(1, 'title', 't1', 'd1');
        const ka2 = { id: 2, title: 'title2', isVisible: true, level: 0 } satisfies KnowledgeAreaForTree;
        const ka3 = { id: 3, title: 'title2', isVisible: true, level: 0 } satisfies KnowledgeAreaForTree;
        const tree = [knowledgeAreaToDelete, ka2, ka3] satisfies KnowledgeAreaResult[];
        getForTreeViewSpy.mockReturnValue(of(tree));
        component['selectedKnowledgeArea'].set(knowledgeAreaToDelete);
        componentFixture.detectChanges();

        const detailComponent = componentFixture.debugElement.query(By.directive(KnowledgeAreaEditComponent)).componentInstance;
        detailComponent.onDelete.emit(knowledgeAreaToDelete.id);

        expect(deleteSpy).toHaveBeenCalledOnce();
        const knowledgeAreas = Array.from(component['knowledgeAreaMap'].values());
        expect(knowledgeAreas).toContainEqual(ka2);
        expect(knowledgeAreas).toContainEqual(ka3);
        expect(knowledgeAreas).toHaveLength(2);
    });

    it('should delete knowledgeArea and descendants', () => {
        const adminStandardizedCompetencyApi = TestBed.inject(AdminStandardizedCompetencyApi);
        const deleteSpy = vi.spyOn(adminStandardizedCompetencyApi, 'deleteKnowledgeArea').mockReturnValue(of(undefined));

        const deletedIds = [10, 11, 12, 13];
        const childToDelete2_2 = createKnowledgeAreaDTO(deletedIds[3], 'titleA', 'tA', '', deletedIds[2]);
        const childToDelete2 = createKnowledgeAreaDTO(deletedIds[2], 'titleB', 'tB', '', deletedIds[0], [childToDelete2_2]);
        const childToDelete1 = createKnowledgeAreaDTO(deletedIds[1], 'titleC', 'tC', '', deletedIds[0]);
        const knowledgeAreaToDelete = createKnowledgeAreaDTO(deletedIds[0], 'kaToDelete', 'kTD', '', 1, [childToDelete1, childToDelete2]);

        const tree = [
            {
                id: 1,
                title: 'ka1',
                children: [knowledgeAreaToDelete],
            },
            {
                id: 2,
                title: 'ka2',
            },
        ] satisfies KnowledgeAreaResult[];
        getForTreeViewSpy.mockReturnValue(of(tree));
        component['selectedKnowledgeArea'].set(knowledgeAreaToDelete);
        componentFixture.detectChanges();

        const detailComponent = componentFixture.debugElement.query(By.directive(KnowledgeAreaEditComponent)).componentInstance;
        detailComponent.onDelete.emit(knowledgeAreaToDelete.id);

        expect(deleteSpy).toHaveBeenCalledOnce();
        const knowledgeAreaMap = component['knowledgeAreaMap'];
        for (const id of deletedIds) {
            const deletedKnowledgeArea = knowledgeAreaMap.get(id);
            expect(deletedKnowledgeArea).toBeUndefined();
        }
        expect(knowledgeAreaMap.get(1)).toBeDefined();
        expect(knowledgeAreaMap.get(2)).toBeDefined();
    });

    it('should create knowledgeArea', () => {
        const tree = [
            {
                id: 1,
            },
        ] satisfies KnowledgeAreaResult[];
        getForTreeViewSpy.mockReturnValue(of(tree));

        // Important that this has no id, so we create!
        const knowledgeAreaToCreate: KnowledgeAreaDTO = { title: 'ka1', parentId: 1 };
        const createdKnowledgeArea = { id: 5, title: 'ka1', parentId: 1 } satisfies KnowledgeAreaResult;
        const expectedKnowledgeAreaInTree = convertToKnowledgeAreaForTree(createdKnowledgeArea, true, 1);
        component['selectedKnowledgeArea'].set(knowledgeAreaToCreate);
        const adminStandardizedCompetencyApi = TestBed.inject(AdminStandardizedCompetencyApi);
        const createSpy = vi.spyOn(adminStandardizedCompetencyApi, 'createKnowledgeArea');
        createSpy.mockReturnValue(of(createdKnowledgeArea));
        componentFixture.detectChanges();

        const detailComponent = componentFixture.debugElement.query(By.directive(KnowledgeAreaEditComponent)).componentInstance;
        detailComponent.onSave.emit(knowledgeAreaToCreate);

        expect(createSpy).toHaveBeenCalledOnce();
        const knowledgeAreaMap = component['knowledgeAreaMap'];
        expect(knowledgeAreaMap.size).toBe(2);
        expect(knowledgeAreaMap.get(5)).toEqual(expectedKnowledgeAreaInTree);
    });

    it('should hide created knowledgeArea if it is not in the filter', () => {
        component['knowledgeAreaFilter'] = { id: 2 };
        const tree = [
            {
                id: 1,
                title: 'title',
                children: [{ id: 2, title: 'ka2' }],
            },
        ] satisfies KnowledgeAreaResult[];
        getForTreeViewSpy.mockReturnValue(of(tree));

        // Important that this has no id, so we create!
        const knowledgeAreaToCreate: KnowledgeAreaDTO = { title: 'ka1', parentId: 1 };
        const createdKnowledgeArea = { id: 5, title: 'ka1', parentId: 1 } satisfies KnowledgeAreaResult;
        const expectedKnowledgeAreaInTree = convertToKnowledgeAreaForTree(createdKnowledgeArea, false, 1);
        const adminStandardizedCompetencyApi = TestBed.inject(AdminStandardizedCompetencyApi);
        const createSpy = vi.spyOn(adminStandardizedCompetencyApi, 'createKnowledgeArea');
        createSpy.mockReturnValue(of(createdKnowledgeArea));
        componentFixture.detectChanges();

        component.saveKnowledgeArea(knowledgeAreaToCreate);

        expect(createSpy).toHaveBeenCalledOnce();
        const knowledgeAreaMap = component['knowledgeAreaMap'];
        expect(knowledgeAreaMap.size).toBe(3);
        expect(knowledgeAreaMap.get(5)).toEqual(expectedKnowledgeAreaInTree);
    });

    it('should update knowledgeArea', () => {
        const knowledgeAreaToUpdate = createKnowledgeAreaDTO(1, 'long title', 'title', 'description');
        const updatedKnowledgeArea = createKnowledgeAreaDTO(1, 'new long title', 'new title', 'new description');
        const expectedKnowledgeAreaInTree = convertToKnowledgeAreaForTree(updatedKnowledgeArea, true, 0);
        const tree = [knowledgeAreaToUpdate, { id: 2, title: 'another title' }] satisfies KnowledgeAreaResult[];

        prepareAndExecuteKnowledgeAreaUpdate(tree, knowledgeAreaToUpdate, updatedKnowledgeArea);

        const knowledgeAreaMap = component['knowledgeAreaMap'];
        expect(knowledgeAreaMap.get(1)).toEqual(expectedKnowledgeAreaInTree);
        expect(knowledgeAreaMap.size).toBe(2);
    });

    it('should move knowledgeArea on update', () => {
        const parentId = 1;
        const newParentId = 2;
        const knowledgeAreaToUpdate = createKnowledgeAreaDTO(10, 'long title', 'title', 'description', parentId);
        const updatedKnowledgeArea = createKnowledgeAreaDTO(10, 'new long title', 'new title', 'new description', newParentId);
        const expectedKnowledgeAreaInTree = convertToKnowledgeAreaForTree(updatedKnowledgeArea, true, 1);
        const tree = [
            { id: parentId, title: 'title1', children: [knowledgeAreaToUpdate, { id: 3 }] },
            { id: newParentId, title: 'title2', children: [{ id: 4 }] },
        ] satisfies KnowledgeAreaResult[];

        prepareAndExecuteKnowledgeAreaUpdate(tree, knowledgeAreaToUpdate, updatedKnowledgeArea);

        const knowledgeAreaMap = component['knowledgeAreaMap'];
        const oldParent = knowledgeAreaMap.get(parentId)!;
        expect(oldParent.children).toHaveLength(1);
        expect(oldParent.children).not.toContainEqual([expectedKnowledgeAreaInTree]);
        const newParent = knowledgeAreaMap.get(newParentId)!;
        expect(newParent.children).toHaveLength(2);
        expect(newParent.children).toContainEqual(expectedKnowledgeAreaInTree);
    });

    it('should show the resizable detail panel with a drag handle when a knowledge area is selected', () => {
        component['selectedKnowledgeArea'].set({ id: 1, title: 'test' });
        componentFixture.detectChanges();

        const detailPanel = componentFixture.debugElement.query(By.css('[data-testid="sc-detail-panel"]'));
        expect(detailPanel).not.toBeNull();
        const resizeHandle = componentFixture.debugElement.query(By.css('[data-testid="sc-detail-resize-handle"]'));
        expect(resizeHandle).not.toBeNull();
        const knowledgeAreaDetail = componentFixture.debugElement.query(By.css('[data-testid="knowledge-area-detail"]'));
        expect(knowledgeAreaDetail).not.toBeNull();
    });

    it('should not show detail panel when nothing is selected', () => {
        componentFixture.detectChanges();

        const detailPanel = componentFixture.debugElement.query(By.css('[data-testid="sc-detail-panel"]'));
        expect(detailPanel).toBeNull();
    });

    it('should persist the detail panel width while resizing', () => {
        component['selectedKnowledgeArea'].set({ id: 1, title: 'test' });
        componentFixture.detectChanges();

        const detailPanel = componentFixture.debugElement.query(By.css('[data-testid="sc-detail-panel"]'));
        detailPanel.triggerEventHandler('resizeMove', { width: 420 });
        componentFixture.detectChanges();

        expect((detailPanel.nativeElement as HTMLElement).style.width).toBe('420px');
    });

    it('should not deactivate with pending changes', () => {
        let canDeactivate;

        component['isEditing'].set(false);
        canDeactivate = component.canDeactivate();
        expect(canDeactivate).toBe(true);

        component['isEditing'].set(true);
        canDeactivate = component.canDeactivate();
        expect(canDeactivate).toBe(false);
    });

    /**
     * Prepares test data and executes a competency update.
     */
    function prepareAndExecuteCompetencyUpdate(
        tree: (KnowledgeAreaDTO & KnowledgeAreaResult)[],
        competencyToUpdate: StandardizedCompetencyDTO,
        updatedCompetency: StandardizedCompetencyResult,
    ) {
        getForTreeViewSpy.mockReturnValue(of(tree));
        component['selectedCompetency'].set(competencyToUpdate);
        const adminStandardizedCompetencyApi = TestBed.inject(AdminStandardizedCompetencyApi);
        const updateSpy = vi.spyOn(adminStandardizedCompetencyApi, 'updateStandardizedCompetency');
        updateSpy.mockReturnValue(of(updatedCompetency));
        componentFixture.detectChanges();

        const detailComponent = componentFixture.debugElement.query(By.directive(StandardizedCompetencyEditComponent)).componentInstance;
        detailComponent.onSave.emit(competencyToUpdate);

        expect(updateSpy).toHaveBeenCalledOnce();
    }

    /**
     * Prepares test data and executes a knowledge area update.
     */
    function prepareAndExecuteKnowledgeAreaUpdate(
        tree: (KnowledgeAreaDTO & KnowledgeAreaResult)[],
        knowledgeAreaToUpdate: KnowledgeAreaDTO,
        updatedKnowledgeArea: KnowledgeAreaResult,
    ) {
        getForTreeViewSpy.mockReturnValue(of(tree));
        component['selectedKnowledgeArea'].set(knowledgeAreaToUpdate);
        const adminStandardizedCompetencyApi = TestBed.inject(AdminStandardizedCompetencyApi);
        const updateSpy = vi.spyOn(adminStandardizedCompetencyApi, 'updateKnowledgeArea');
        updateSpy.mockReturnValue(of(updatedKnowledgeArea));
        componentFixture.detectChanges();

        const detailComponent = componentFixture.debugElement.query(By.directive(KnowledgeAreaEditComponent)).componentInstance;
        detailComponent.onSave.emit(knowledgeAreaToUpdate);

        expect(updateSpy).toHaveBeenCalledOnce();
    }

    /**
     * Creates a test competency DTO.
     */
    function createCompetencyDTO(id: number, title?: string, description?: string, taxonomy?: CompetencyTaxonomy, knowledgeAreaId?: number) {
        const competency = {
            id: id,
            title: title,
            description: description,
            taxonomy: taxonomy,
            knowledgeAreaId: knowledgeAreaId,
        };
        return competency satisfies StandardizedCompetencyDTO;
    }

    /**
     * Creates a test knowledge area DTO.
     */
    function createKnowledgeAreaDTO(
        id: number,
        title?: string,
        shortTitle?: string,
        description?: string,
        parentId?: number,
        children?: (KnowledgeAreaDTO & KnowledgeAreaResult)[],
        competencies?: (StandardizedCompetencyDTO & { id: number })[],
    ) {
        const knowledgeArea = {
            id: id,
            title: title,
            shortTitle: shortTitle,
            description: description,
            parentId: parentId,
            children: children,
            competencies: competencies,
        };
        return knowledgeArea satisfies KnowledgeAreaDTO;
    }
});
