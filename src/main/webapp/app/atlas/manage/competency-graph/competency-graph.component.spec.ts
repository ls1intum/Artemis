import { vi } from 'vitest';
import { CompetencyGraphComponent } from 'app/atlas/manage/competency-graph/competency-graph.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { LearningPathCompetencyGraph } from 'app/openapi/model/learning-path-competency-graph';
import { CompetencyGraphEdge } from 'app/openapi/model/competency-graph-edge';
import { CompetencyGraphNode } from 'app/openapi/model/competency-graph-node';
import { SizeUpdate } from 'app/atlas/manage/competency-node/competency-node.component';

describe('CompetencyGraphComponent', () => {
    let component: CompetencyGraphComponent;
    let fixture: ComponentFixture<CompetencyGraphComponent>;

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
            imports: [CompetencyGraphComponent],
            providers: [
                {
                    provide: TranslateService,
                    useClass: MockTranslateService,
                },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(CompetencyGraphComponent);
        component = fixture.componentInstance;

        fixture.componentRef.setInput('competencyGraph', competencyGraph);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', async () => {
        expect(component).toBeTruthy();
        expect(component.competencyGraph()).toEqual(competencyGraph);
    });

    it('should have nodes and edges', async () => {
        const edgesWithUniqueIds = competencyGraph.edges!.map((edge) => ({ ...edge, id: `edge-${edge.id}` }));

        fixture.detectChanges();

        expect(component.nodes()).toEqual(competencyGraph.nodes);
        expect(component.edges()).toEqual(edgesWithUniqueIds);
    });

    it('should show that no graph is available when the server omits the empty lists', () => {
        fixture.componentRef.setInput('competencyGraph', {});

        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[jhiTranslate="artemisApp.learningPathManagement.noGraphAvailable"]')).not.toBeNull();
    });

    it('should handle empty nodes array gracefully', () => {
        component['internalCompetencyGraph'].set({ nodes: [], edges: [] });
        const sizeUpdate: SizeUpdate = { id: '1', dimension: { width: 100, height: 100 } };
        component.setNodeDimension(sizeUpdate);

        expect(component.nodes()).toHaveLength(0);
    });

    it('should not update dimension if node id does not exist', () => {
        const sizeUpdate: SizeUpdate = { id: '3', dimension: { width: 100, height: 100 } };
        const originalNodes = [...component.nodes()];
        component.setNodeDimension(sizeUpdate);

        expect(component.nodes()).toEqual(originalNodes);
    });
});
