import { Service, inject } from '@angular/core';
import { Observable, tap } from 'rxjs';

import { ApollonDiagram } from 'app/modeling/shared/entities/apollon-diagram.model';
import { EntityTitleService, EntityType } from 'app/core/navbar/entity-title.service';
import { ApollonDiagramApi } from 'app/openapi/api/apollon-diagram-api';
import { ApollonDiagramUpdate } from 'app/openapi/model/apollon-diagram-update';

/**
 * Reads and writes the Apollon diagrams of a course through the generated client. It sends the course with every diagram
 * it saves and passes the titles of the diagrams it loads to the breadcrumbs.
 */
@Service()
export class ApollonDiagramService {
    private readonly apollonDiagramApi = inject(ApollonDiagramApi);
    private readonly entityTitleService = inject(EntityTitleService);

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
        return this.apollonDiagramApi.getApollonDiagram(diagramId, courseId).pipe(tap((diagram) => this.sendTitlesToEntityTitleService(diagram)));
    }

    /**
     * Gets all apollon diagrams that belong to the course with the id courseId.
     */
    getDiagramsByCourse(courseId: number): Observable<ApollonDiagram[]> {
        return this.apollonDiagramApi.getDiagramsByCourse(courseId).pipe(tap((diagrams) => diagrams.forEach((diagram) => this.sendTitlesToEntityTitleService(diagram))));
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

    private sendTitlesToEntityTitleService(diagram: ApollonDiagram) {
        this.entityTitleService.setTitle(EntityType.DIAGRAM, [diagram.id], diagram.title);
    }
}
