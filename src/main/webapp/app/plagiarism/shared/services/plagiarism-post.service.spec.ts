import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import dayjs from 'dayjs/esm';
import { PlagiarismPostService } from 'app/plagiarism/shared/services/plagiarism-post.service';
import { PlagiarismPostCreationDtoModel } from 'app/plagiarism/shared/entities/plagiarism-post-creation-dto.model';
import { PlagiarismPostCreationResponseDtoModel } from 'app/plagiarism/shared/entities/plagiarism-post-creation-response-dto.model';
import { DisplayPriority } from 'app/openapi/model/display-priority';
import { UserRole } from 'app/openapi/model/user-role';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import { Post } from 'app/communication/shared/entities/post.model';

describe('PlagiarismPostService', () => {
    let service: PlagiarismPostService;
    let httpMock: HttpTestingController;

    const dto: PlagiarismPostCreationDtoModel = {
        title: 'Plagiarism detected',
        content: 'Please respond',
        visibleForStudents: true,
        hasForwardedMessages: false,
        plagiarismCaseId: 7,
    };

    const response: PlagiarismPostCreationResponseDtoModel = {
        id: 11,
        title: 'Plagiarism detected',
        content: 'Please respond',
        visibleForStudents: true,
        creationDate: '2026-03-10T12:00:00Z',
        author: { id: 3, login: 'instructor' },
        authorRole: UserRole.Instructor,
        resolved: false,
        displayPriority: DisplayPriority.None,
        plagiarismCase: { id: 7, verdict: PlagiarismVerdict.WARNING, studentId: 5 },
    } as PlagiarismPostCreationResponseDtoModel;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        service = TestBed.inject(PlagiarismPostService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
    });

    it('should post the notification to the course and map the response to a post without answers or reactions', () => {
        let result: Post | undefined;

        service.createPlagiarismPost(2, dto).subscribe((post) => (result = post));

        const request = httpMock.expectOne({ method: 'POST', url: 'api/plagiarism/courses/2/posts' });
        expect(request.request.body).toEqual(dto);
        request.flush(response);

        expect(result).toEqual({
            id: 11,
            title: 'Plagiarism detected',
            content: 'Please respond',
            visibleForStudents: true,
            creationDate: dayjs('2026-03-10T12:00:00Z'),
            resolved: false,
            displayPriority: DisplayPriority.None,
            authorRole: UserRole.Instructor,
            author: { id: 3, login: 'instructor' },
            answers: [],
            reactions: [],
            forwardedPosts: [],
            forwardedAnswerPosts: [],
            plagiarismCase: { id: 7, verdict: PlagiarismVerdict.WARNING, student: { id: 5 } },
        });
    });

    it('should leave the student of the mapped case empty when the response names none', () => {
        let result: Post | undefined;

        service.createPlagiarismPost(2, dto).subscribe((post) => (result = post));

        httpMock.expectOne({ method: 'POST', url: 'api/plagiarism/courses/2/posts' }).flush({ ...response, plagiarismCase: { id: 7 } });

        expect(result!.plagiarismCase).toEqual({ id: 7, verdict: undefined, student: undefined });
    });
});
