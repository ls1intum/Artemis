import { vi } from 'vitest';
import { of, throwError } from 'rxjs';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { LearningPathsAnalyticsComponent } from 'app/atlas/manage/learning-paths-analytics/learning-paths-analytics.component';
import { LearningPathApi } from 'app/openapi/api/learning-path-api';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { LearningPathCompetencyGraph } from 'app/openapi/model/learning-path-competency-graph';
import { CompetencyGraphEdge } from 'app/openapi/model/competency-graph-edge';
import { CompetencyGraphNode } from 'app/openapi/model/competency-graph-node';
import { CompetencyNodeValueType } from 'app/openapi/model/competency-node-value-type';

describe('LearningPathsAnalyticsComponent', () => {
    let component: LearningPathsAnalyticsComponent;
    let fixture: ComponentFixture<LearningPathsAnalyticsComponent>;
    let learningPathApi: LearningPathApi;
    let alertService: AlertService;
    let getInstructorCompetencyGraphSpy: ReturnType<typeof vi.spyOn>;

    const courseId = 1;

    const competencyGraph = <LearningPathCompetencyGraph>{
        nodes: [
            {
                id: '1',
                label: 'Node 1',
                valueType: CompetencyNodeValueType.AverageMasteryProgress,
                value: 12,
            } as CompetencyGraphNode,
            {
                id: '2',
                label: 'Node 2',
                valueType: CompetencyNodeValueType.AverageMasteryProgress,
                value: 0,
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
            imports: [LearningPathsAnalyticsComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                {
                    provide: TranslateService,
                    useClass: MockTranslateService,
                },
                { provide: AlertService, useClass: MockAlertService },
            ],
        }).compileComponents();

        learningPathApi = TestBed.inject(LearningPathApi);
        alertService = TestBed.inject(AlertService);

        getInstructorCompetencyGraphSpy = vi.spyOn(learningPathApi, 'getLearningPathCompetencyInstructorGraph').mockReturnValue(of(competencyGraph));

        fixture = TestBed.createComponent(LearningPathsAnalyticsComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('courseId', courseId);
    });

    it('should load instructor competency graph', async () => {
        fixture.detectChanges();
        await fixture.whenStable();

        expect(getInstructorCompetencyGraphSpy).toHaveBeenCalledExactlyOnceWith(courseId);
        expect(component.instructorCompetencyGraph()).toEqual(competencyGraph);
    });

    it('should set isLoading correctly', async () => {
        const isLoadingSpy = vi.spyOn(component.isLoading, 'set');

        fixture.detectChanges();
        await fixture.whenStable();

        expect(isLoadingSpy).toHaveBeenNthCalledWith(1, true);
        expect(isLoadingSpy).toHaveBeenNthCalledWith(2, false);
    });

    it('should show error on load instructor competency graph', async () => {
        const alertServiceErrorSpy = vi.spyOn(alertService, 'addAlert');
        getInstructorCompetencyGraphSpy.mockReturnValue(throwError(() => new Error('Error')));

        fixture.detectChanges();
        await fixture.whenStable();

        expect(alertServiceErrorSpy).toHaveBeenCalledOnce();
    });
});
