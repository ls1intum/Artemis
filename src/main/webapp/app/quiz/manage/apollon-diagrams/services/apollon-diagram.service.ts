import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { ApollonDiagram } from 'app/modeling/shared/entities/apollon-diagram.model';
import { ApollonDiagramApi } from 'app/openapi/api/apollon-diagram-api';
import { ApollonDiagramUpdate } from 'app/openapi/model/apollon-diagram-update';

/**
 * Reads and writes the Apollon diagrams of a course through the generated client. It sends the course with every diagram
 * it saves.
 */
@Service()
export class ApollonDiagramService {
    private readonly apollonDiagramApi = inject(ApollonDiagramApi);

    /**
     * Creates diagram.
     * @param apollonDiagram - apollonDiagram to be created.
     * @param courseId - id of the course.
     */
    create(apollonDiagram: ApollonDiagram, courseId: number): Observable<ApollonDiagram> {
        return this.apollonDiagramApi.createApollonDiagram(courseId, this.toUpdate(apollonDiagram, courseId));
    }

    /**
     * Updates diagram.
     * @param apollonDiagram - apollonDiagram to be updated.
     * @param courseId - id of the course.
     */
    update(apollonDiagram: ApollonDiagram, courseId: number): Observable<ApollonDiagram> {
        return this.apollonDiagramApi.updateApollonDiagram(courseId, this.toUpdate(apollonDiagram, courseId));
    }

    /**
     * Finds diagram.
     * @param diagramId - id of diagram to be found.
     * @param courseId - id of the course.
     */
    find(diagramId: number, courseId: number): Observable<ApollonDiagram> {
        return this.apollonDiagramApi.getApollonDiagram(diagramId, courseId);
    }

    /**
     * Gets all apollon diagrams that belong to the course with the id courseId.
     */
    getDiagramsByCourse(courseId: number): Observable<ApollonDiagram[]> {
        return this.apollonDiagramApi.getDiagramsByCourse(courseId);
    }

    private toUpdate(apollonDiagram: ApollonDiagram, courseId: number): ApollonDiagramUpdate {
        return {
            id: apollonDiagram.id,
            title: apollonDiagram.title,
            jsonRepresentation: apollonDiagram.jsonRepresentation,
            diagramType: apollonDiagram.diagramType,
            courseId: courseId,
        };
    }
}
