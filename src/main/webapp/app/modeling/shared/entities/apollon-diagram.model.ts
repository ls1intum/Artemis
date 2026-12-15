import type { DiagramType } from 'app/openapi/model/diagram-type';
import { BaseEntity } from 'app/foundation/model/base-entity';

export class ApollonDiagram implements BaseEntity {
    public id?: number;
    public title?: string;
    public jsonRepresentation?: string;
    public diagramType?: DiagramType;
    public courseId?: number;

    constructor(diagramType: DiagramType, courseId: number) {
        this.diagramType = diagramType;
        this.courseId = courseId;
    }
}
