import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { IrisSolutionStudyService } from 'app/iris/manage/solution-study/iris-solution-study.service';

describe('IrisSolutionStudyService', () => {
    let service: IrisSolutionStudyService;
    let httpMock: HttpTestingController;
    let irisActive: boolean;

    beforeEach(() => {
        irisActive = true;
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting(), { provide: ProfileService, useValue: { isModuleFeatureActive: () => irisActive } }],
        });
        service = TestBed.inject(IrisSolutionStudyService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => httpMock.verify());

    it('asks the server whether an exercise is part of the study', () => {
        let inStudy: boolean | undefined;
        service.isStudyExercise(5).subscribe((value) => (inStudy = value));
        httpMock.expectOne({ method: 'GET', url: 'api/iris/exercises/5/solution-study' }).flush(true);
        expect(inStudy).toBe(true);
    });

    it('asks nothing without the Iris module', () => {
        irisActive = false;
        let inStudy: boolean | undefined;
        service.isStudyExercise(5).subscribe((value) => (inStudy = value));
        expect(inStudy).toBe(false);
    });

    it('adds, exports and ends the study of an exercise', () => {
        service.addExercise(5).subscribe();
        httpMock.expectOne({ method: 'PUT', url: 'api/iris/exercises/5/solution-study' }).flush(null);
        service.export(5).subscribe();
        httpMock.expectOne({ method: 'GET', url: 'api/iris/exercises/5/solution-study/export' }).flush(new Blob(['zip']));
        service.end(5).subscribe();
        httpMock.expectOne({ method: 'DELETE', url: 'api/iris/exercises/5/solution-study' }).flush(null);
    });
});
