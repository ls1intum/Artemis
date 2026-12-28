import { ChangeDetectionStrategy, Component, computed, effect, input, signal } from '@angular/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CompetencyNodeComponent, SizeUpdate } from 'app/atlas/manage/competency-node/competency-node.component';
import { DagGraphComponent } from 'app/atlas/shared/dag-graph/dag-graph.component';
import { GraphNodeDimension } from 'app/atlas/shared/dag-graph/dag-graph.model';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { CompetencyGraphEdge } from 'app/openapi/model/competency-graph-edge';
import { CompetencyGraphNode } from 'app/openapi/model/competency-graph-node';
import { LearningPathCompetencyGraph } from 'app/openapi/model/learning-path-competency-graph';

@Component({
    selector: 'jhi-competency-graph',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [CompetencyNodeComponent, DagGraphComponent, TranslateDirective],
    templateUrl: './competency-graph.component.html',
    styleUrl: './competency-graph.component.css',
})
export class CompetencyGraphComponent {
    readonly competencyGraph = input.required<LearningPathCompetencyGraph>();

    private readonly internalCompetencyGraph = signal<{ nodes: (CompetencyGraphNode & { dimension?: GraphNodeDimension })[]; edges: CompetencyGraphEdge[] }>({
        nodes: [],
        edges: [],
    });
    readonly nodes = computed(() => this.internalCompetencyGraph().nodes);
    readonly edges = computed(() => this.internalCompetencyGraph().edges.map((edge) => cloneWith(edge, { id: `edge-${edge.id}` })));

    constructor() {
        effect(() => {
            // The server omits empty lists.
            const { nodes = [], edges = [] } = this.competencyGraph();
            this.internalCompetencyGraph.set({ nodes, edges });
        });
    }

    setNodeDimension(sizeUpdate: SizeUpdate): void {
        this.internalCompetencyGraph.update(({ nodes, edges }) => {
            return {
                nodes: nodes.map((node) => {
                    if (node.id === sizeUpdate.id) {
                        node.dimension = sizeUpdate.dimension;
                    }
                    return node;
                }),
                edges: edges,
            };
        });
    }
}
