import { beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import dayjs from 'dayjs/esm';
import { SubmissionVersion } from 'app/exam/shared/entities/submission-version.model';
import { SubmissionVersionService } from 'app/exercise/submission-version/submission-version.service';
import { SubmissionVersion as SubmissionVersionResponse } from 'app/openapi/model/submission-version';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';

describe('SubmissionVersion Service', () => {
    let service: SubmissionVersionService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
        service = TestBed.inject(SubmissionVersionService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    it('should get submission versions for submission', () => {
        const submission = { id: 7, participation: { id: 8, exercise: { id: 9, type: 'text' as const } } };
        const dtos: SubmissionVersionResponse[] = [
            { id: 1, createdDate: '2026-01-01T10:00:00Z', content: 'text', submission },
            // the server leaves out an empty text
            { id: 2, createdDate: '2026-01-01T10:05:00Z', submission },
        ];
        let versions: SubmissionVersion[] = [];

        service.findAllSubmissionVersionsOfSubmission(7).subscribe((found) => (versions = found));
        httpMock.expectOne({ url: '/api/exercise/submissions/7/versions', method: 'GET' }).flush(dtos);

        expect(versions.map(({ id, content }) => [id, content])).toEqual([
            [1, 'text'],
            [2, undefined],
        ]);
        expect(versions[0].createdDate).toEqual(dayjs('2026-01-01T10:00:00Z'));
        const exercise = versions[0].submission.participation!.exercise!;
        expect(exercise).toBeInstanceOf(TextExercise);
        expect(exercise.id).toBe(9);
        httpMock.verify();
    });
});
