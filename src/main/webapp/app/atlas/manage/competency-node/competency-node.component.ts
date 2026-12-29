import { AfterViewInit, ChangeDetectionStrategy, Component, ElementRef, computed, inject, input, output } from '@angular/core';
import { GraphNodeDimension } from 'app/atlas/shared/dag-graph/dag-graph.model';
import { CompetencyGraphNode } from 'app/openapi/model/competency-graph-node';
import { CompetencyNodeValueType } from 'app/openapi/model/competency-node-value-type';

export interface SizeUpdate {
    id: string;
    dimension: GraphNodeDimension;
}

@Component({
    selector: 'jhi-learning-path-competency-node',
    changeDetection: ChangeDetectionStrategy.OnPush,
    templateUrl: './competency-node.component.html',
    styleUrl: './competency-node.component.css',
})
export class CompetencyNodeComponent implements AfterViewInit {
    private readonly element = inject(ElementRef);

    // height of node element in pixels
    private readonly nodeHeight = 45.59;

    readonly competencyNode = input.required<CompetencyGraphNode>();
    readonly valueType = computed(() => this.competencyNode().valueType);

    readonly value = computed(() => this.competencyNode().value);
    /** The server sends the average of a course as a fraction and the progress of a student as a percentage. */
    protected readonly percentage = computed(() => {
        const value = this.value();
        if (value === undefined) {
            return undefined;
        }
        return Math.round(this.valueType() === CompetencyNodeValueType.AverageMasteryProgress ? value * 100 : value);
    });

    readonly onSizeSet = output<SizeUpdate>();

    ngAfterViewInit(): void {
        this.setDimensions();
    }

    isGreen(): boolean {
        switch (this.valueType()) {
            case CompetencyNodeValueType.MasteryProgress:
                return (this.value() ?? 0) >= 100;
            default:
                return false;
        }
    }

    isYellow(): boolean {
        switch (this.valueType()) {
            case CompetencyNodeValueType.MasteryProgress:
            case CompetencyNodeValueType.AverageMasteryProgress: {
                const value = this.value() ?? 0;
                return value > 0 && value < 100;
            }
            default:
                return false;
        }
    }

    isGray(): boolean {
        switch (this.valueType()) {
            case CompetencyNodeValueType.MasteryProgress:
            case CompetencyNodeValueType.AverageMasteryProgress:
                return this.value() === 0;
            default:
                return false;
        }
    }

    setDimensions(): void {
        const width: number = this.element.nativeElement.offsetWidth;
        const height = this.nodeHeight;
        this.onSizeSet.emit({ id: this.competencyNode().id, dimension: { height, width } });
    }
}
