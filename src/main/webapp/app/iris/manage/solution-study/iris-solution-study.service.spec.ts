import { afterEach, beforeEach, describe, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { IrisSolutionStudyService } from 'app/iris/manage/solution-study/iris-solution-study.service';

describe('IrisSolutionStudyService', () => {
    let service: IrisSolutionStudyService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        service = TestBed.inject(IrisSolutionStudyService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => httpMock.verify());

    it('lists and starts study participants', () => {
        service.studentsAwaitingStart(5).subscribe();
        httpMock.expectOne({ method: 'GET', url: 'api/exercise/exercises/5/students-without-participation' }).flush([]);
        service.startExerciseForStudent(5, 2).subscribe();
        httpMock.expectOne({ method: 'POST', url: 'api/exercise/exercises/5/students/2/participations' }).flush(null);
    });

    it('ends, exports and deletes the study of an exercise', () => {
        service.hasData(5).subscribe();
        httpMock.expectOne({ method: 'GET', url: 'api/iris/exercises/5/solution-study' }).flush(true);
        service.end(5).subscribe();
        httpMock.expectOne({ method: 'POST', url: 'api/iris/exercises/5/solution-study/end' }).flush(null);
        service.export(5, '2026-12-21T14:00:00.000Z').subscribe();
        httpMock.expectOne({ method: 'POST', url: 'api/iris/exercises/5/solution-study/export?until=2026-12-21T14:00:00.000Z' }).flush(new Blob(['zip']));
        service.deleteData(5).subscribe();
        httpMock.expectOne({ method: 'DELETE', url: 'api/iris/exercises/5/solution-study' }).flush(null);
    });
});
