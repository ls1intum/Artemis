import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ApollonDiagramService } from 'app/quiz/manage/apollon-diagrams/services/apollon-diagram.service';
import { ApollonDiagram } from 'app/modeling/shared/entities/apollon-diagram.model';
import { provideHttpClient } from '@angular/common/http';
import { UMLDiagramType } from '@tumaet/apollon/model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';

const resourceUrl = '/api/modeling';

describe('ApollonDiagramService', () => {
    let courseId: number;
    let apollonDiagram: ApollonDiagram;
    let apollonDiagramService: ApollonDiagramService;
    let httpTestingController: HttpTestingController;
    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), ApollonDiagramService, { provide: AccountService, useClass: MockAccountService }],
        }).compileComponents();

        apollonDiagramService = TestBed.inject(ApollonDiagramService);
        httpTestingController = TestBed.inject(HttpTestingController);
        courseId = 1;
        apollonDiagram = new ApollonDiagram(UMLDiagramType.ClassDiagram, courseId);
    });

    afterEach(() => {
        httpTestingController.verify();
    });

    it('should create a diagram', () => {
        // Set up
        const url = `${resourceUrl}/courses/${courseId}/apollon-diagrams`;
        const responseObject = apollonDiagram;

        let response: ApollonDiagram | undefined;

        apollonDiagramService.create(apollonDiagram, courseId).subscribe((receivedDiagram) => {
            response = receivedDiagram;
        });

        const requestWrapper = httpTestingController.expectOne({ url });
        requestWrapper.flush(responseObject);

        expect(requestWrapper.request.method).toBe('POST');
        expect(requestWrapper.request.body).toEqual({ diagramType: UMLDiagramType.ClassDiagram, courseId });
        expect(response).toEqual(responseObject);
    });

    it('should update a diagram', () => {
        // Set up
        const url = `${resourceUrl}/courses/${courseId}/apollon-diagrams`;
        apollonDiagram.id = 7;
        apollonDiagram.title = 'Diagram';
        apollonDiagram.jsonRepresentation = '{}';
        const responseObject = apollonDiagram;

        let response: ApollonDiagram | undefined;

        apollonDiagramService.update(apollonDiagram, courseId).subscribe((receivedDiagram) => {
            response = receivedDiagram;
        });

        const requestWrapper = httpTestingController.expectOne({ url });
        requestWrapper.flush(responseObject);

        expect(requestWrapper.request.method).toBe('PUT');
        expect(requestWrapper.request.body).toEqual({ id: 7, title: 'Diagram', jsonRepresentation: '{}', diagramType: UMLDiagramType.ClassDiagram, courseId });
        expect(response).toEqual(responseObject);
    });

    it('should find a diagram', () => {
        // Set up
        const diagramId = 1;
        const url = `${resourceUrl}/courses/${courseId}/apollon-diagrams/${diagramId}`;
        const responseObject = apollonDiagram;

        let response: ApollonDiagram | undefined;

        apollonDiagramService.find(diagramId, courseId).subscribe((receivedDiagram) => {
            response = receivedDiagram;
        });

        const requestWrapper = httpTestingController.expectOne({ url });
        requestWrapper.flush(responseObject);

        expect(requestWrapper.request.method).toBe('GET');
        expect(response).toEqual(responseObject);
    });

    it('should get diagrams by course', () => {
        // Set up
        const url = `${resourceUrl}/courses/${courseId}/apollon-diagrams`;
        const responseObject = [apollonDiagram];

        let response: ApollonDiagram[] | undefined;

        apollonDiagramService.getDiagramsByCourse(courseId).subscribe((receivedDiagrams) => {
            response = receivedDiagrams;
        });

        const requestWrapper = httpTestingController.expectOne({ url });
        requestWrapper.flush(responseObject);

        expect(requestWrapper.request.method).toBe('GET');
        expect(response).toEqual(responseObject);
    });
});
