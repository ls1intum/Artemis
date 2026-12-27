import { vi } from 'vitest';
import { of, throwError } from 'rxjs';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CompetencyGraphModalComponent } from 'app/atlas/manage/competency-graph-modal/competency-graph-modal.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiDialogConfig, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { LearningPathApi } from 'app/openapi/api/learning-path-api';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { LearningPathCompetencyGraph } from 'app/openapi/model/learning-path-competency-graph';
import { CompetencyGraphEdge } from 'app/openapi/model/competency-graph-edge';
import { CompetencyGraphNode } from 'app/openapi/model/competency-graph-node';
import { CompetencyGraphComponent } from 'app/atlas/manage/competency-graph/competency-graph.component';
import { MockComponent } from 'ng-mocks';

describe('CompetencyGraphModalComponent', () => {
    let component: CompetencyGraphModalComponent;
    let fixture: ComponentFixture<CompetencyGraphModalComponent>;
    let learningPathApi: LearningPathApi;
    let alertService: AlertService;
    let getCompetencyPathSpy: ReturnType<typeof vi.spyOn>;

    const learningPathId = 1;

    const competencyGraph = <LearningPathCompetencyGraph>{
        nodes: [
            {
                id: '1',
                label: 'Node 1',
            } as CompetencyGraphNode,
            {
                id: '2',
                label: 'Node 2',
            } as CompetencyGraphNode,
        ],
        edges: [
            {
                source: '1',
                target: '2',
            } as CompetencyGraphEdge,
        ],
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [CompetencyGraphModalComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: TranslateService,
                    useClass: MockTranslateService,
                },
                {
                    provide: AlertService,
                    useClass: MockAlertService,
                },
                { provide: TumAetUiDialogConfig, useValue: new TumAetUiDialogConfig({ data: { learningPathId } }) },
            ],
        })
            .overrideComponent(CompetencyGraphModalComponent, {
                remove: { imports: [CompetencyGraphComponent] },
                add: { imports: [MockComponent(CompetencyGraphComponent)] },
            })
            .compileComponents();

        learningPathApi = TestBed.inject(LearningPathApi);
        alertService = TestBed.inject(AlertService);

        getCompetencyPathSpy = vi.spyOn(learningPathApi, 'getLearningPathCompetencyGraph').mockReturnValue(of(competencyGraph));

        fixture = TestBed.createComponent(CompetencyGraphModalComponent);
        component = fixture.componentInstance;
    });

    it('should initialize', () => {
        expect(component).toBeDefined();
        expect(component.learningPathId()).toBe(learningPathId);
    });

    it('should load data', async () => {
        fixture.detectChanges();
        await fixture.whenStable();

        expect(getCompetencyPathSpy).toHaveBeenCalledExactlyOnceWith(learningPathId);
        expect(component.competencyGraph()).toEqual(competencyGraph);
    });

    it('should show alert on failed data loading', async () => {
        getCompetencyPathSpy.mockReturnValue(throwError(() => undefined));
        const errorSpy = vi.spyOn(alertService, 'error');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(errorSpy).toHaveBeenCalledOnce();
    });

    it('should set isLoading correctly', async () => {
        const isLoadingSpy = vi.spyOn(component.isLoading, 'set');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(isLoadingSpy).toHaveBeenNthCalledWith(1, true);
        expect(isLoadingSpy).toHaveBeenNthCalledWith(2, false);
    });

    it('should open the dialog with a translated title including the name', () => {
        const open = vi.fn();

        CompetencyGraphModalComponent.openCompetencyGraphModal({ open } as unknown as TumAetUiDialogService, learningPathId, 'Alice');

        expect(open).toHaveBeenCalledOnce();
        const options = open.mock.calls[0][1];
        expect(options.size).toBe('large');
        expect(options.data).toEqual({
            learningPathId,
            name: 'Alice',
            headerKey: 'artemisApp.learningPath.competencyGraphModal.titleWithName',
            headerParams: { name: 'Alice' },
        });
    });

    it('should open the dialog with the plain title without a name', () => {
        const open = vi.fn();

        CompetencyGraphModalComponent.openCompetencyGraphModal({ open } as unknown as TumAetUiDialogService, learningPathId, undefined);

        expect(open.mock.calls[0][1].data).toEqual({ learningPathId, name: undefined, headerKey: 'artemisApp.learningPath.competencyGraphModal.title' });
    });
});
