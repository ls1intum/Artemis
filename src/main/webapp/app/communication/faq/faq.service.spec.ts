import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { Course } from 'app/course/shared/entities/course.model';
import { CreateFaqDTO, Faq, UpdateFaqDTO } from 'app/communication/shared/entities/faq.model';
import { FaqService } from 'app/communication/faq/faq.service';
import { FaqCategory } from 'app/communication/shared/entities/faq-category.model';
import { Faq as FaqResponse } from 'app/openapi/model/faq';
import { FaqState, FaqStateValues } from 'app/openapi/model/faq-state';

const COURSE_ID = 42;
const BASE = `/api/communication/courses/${COURSE_ID}`;
const ENCODED_CATEGORY = '{"color":"#6ae8ac","category":"category1"}';

/** Splits a generated request URL, which carries its query string, into its path and decoded query parameters. */
function parseUrl(request: TestRequest): { path: string; query: URLSearchParams } {
    const url = new URL(request.request.urlWithParams, 'http://localhost');
    return { path: url.pathname, query: url.searchParams };
}

function expectRequest(httpMock: HttpTestingController, method: string, path: string): TestRequest {
    const request = httpMock.expectOne((req) => req.method === method && new URL(req.urlWithParams, 'http://localhost').pathname === path);
    if (method === 'GET' || method === 'DELETE') {
        expect(request.request.body).toBeNull();
    }
    return request;
}

function faqResponse(overrides: Partial<FaqResponse> = {}): FaqResponse {
    return { id: 1, questionTitle: 'Title', questionAnswer: 'Answer', categories: [ENCODED_CATEGORY], faqState: 'ACCEPTED', ...overrides };
}

function expectedFaq(): Faq {
    const faq = new Faq();
    faq.id = 1;
    faq.questionTitle = 'Title';
    faq.questionAnswer = 'Answer';
    faq.categories = [new FaqCategory('category1', '#6ae8ac')];
    faq.faqState = FaqState.Accepted;
    return faq;
}

describe('Faq Service', () => {
    let httpMock: HttpTestingController;
    let service: FaqService;
    let elemDefault: Faq;
    let createFaqDTODefault: CreateFaqDTO;
    let updateFaqDTODefault: UpdateFaqDTO;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        service = TestBed.inject(FaqService);
        httpMock = TestBed.inject(HttpTestingController);

        elemDefault = new Faq();
        elemDefault.questionTitle = 'Title';
        elemDefault.course = new Course();
        elemDefault.course.id = COURSE_ID;
        elemDefault.questionAnswer = 'Answer';
        elemDefault.id = 1;
        elemDefault.faqState = FaqState.Accepted;
        elemDefault.categories = [new FaqCategory('category1', '#6ae8ac')];

        createFaqDTODefault = CreateFaqDTO.toCreateFaqDto(elemDefault);
        updateFaqDTODefault = UpdateFaqDTO.toUpdateDto(elemDefault);
    });

    afterEach(() => {
        httpMock.verify();
    });

    describe('reads', () => {
        it('loads the management detail and decodes its categories', () => {
            let received: Faq | undefined;
            service.findForManagement(COURSE_ID, 1).subscribe((faq) => (received = faq));
            expectRequest(httpMock, 'GET', `${BASE}/faqs/1/for-management`).flush(faqResponse());

            expect(received).toBeInstanceOf(Faq);
            expect(received).toEqual(expectedFaq());
            expect(received?.categories?.[0]).toBeInstanceOf(FaqCategory);
        });

        it('loads the management detail of a proposed FAQ without answer and categories', () => {
            let response: Faq | undefined;
            service.findForManagement(COURSE_ID, 2).subscribe((res) => (response = res));
            expectRequest(httpMock, 'GET', `${BASE}/faqs/2/for-management`).flush({ id: 2, questionTitle: 'Proposal', faqState: 'PROPOSED' } satisfies FaqResponse);

            expect(response?.faqState).toBe(FaqState.Proposed);
            expect(response?.questionAnswer).toBeUndefined();
            expect(response?.categories).toBeUndefined();
        });

        it.each([undefined, ...FaqStateValues])('loads the management list with state %s', (state) => {
            let response: Faq[] | undefined;
            service.findAllForManagement(COURSE_ID, state).subscribe((res) => (response = res));
            const request = expectRequest(httpMock, 'GET', `${BASE}/faqs/for-management`);
            const { query } = parseUrl(request);
            expect(query.get('faqState')).toBe(state ?? null);
            expect([...query.keys()]).toHaveLength(state ? 1 : 0);
            request.flush([faqResponse()]);

            expect(response).toEqual([expectedFaq()]);
        });

        it('finds the accepted FAQs of a course', () => {
            let response: Faq[] | undefined;
            service.findAllByCourseId(COURSE_ID).subscribe((res) => (response = res));
            expectRequest(httpMock, 'GET', `${BASE}/faqs`).flush([faqResponse(), faqResponse({ id: 2, questionAnswer: undefined, categories: undefined })]);

            expect(response).toHaveLength(2);
            expect(response?.[0]).toEqual(expectedFaq());
            expect(response?.[1].id).toBe(2);
            expect(response?.[1].categories).toBeUndefined();
        });

        it('keeps an empty FAQ list', () => {
            let response: Faq[] | undefined;
            service.findAllByCourseId(COURSE_ID).subscribe((res) => (response = res));
            expectRequest(httpMock, 'GET', `${BASE}/faqs`).flush([]);

            expect(response).toEqual([]);
        });

        it.each(FaqStateValues)('finds FAQs by state %s on the state path', (state) => {
            let response: Faq[] | undefined;
            service.findAllByCourseIdAndState(COURSE_ID, state).subscribe((res) => (response = res));
            expectRequest(httpMock, 'GET', `${BASE}/faq-state/${state}`).flush([faqResponse()]);

            expect(response).toEqual([expectedFaq()]);
        });

        it('passes a forbidden state error on to the caller', () => {
            let error: HttpErrorResponse | undefined;
            service.findAllByCourseIdAndState(COURSE_ID, FaqState.Proposed).subscribe({ error: (err: HttpErrorResponse) => (error = err) });
            expectRequest(httpMock, 'GET', `${BASE}/faq-state/PROPOSED`).flush(null, { status: 403, statusText: 'Forbidden' });

            expect(error?.status).toBe(403);
        });
    });

    describe('writes', () => {
        it('creates a FAQ with encoded categories and decodes those of the created one', () => {
            let response: Faq | undefined;
            service.create(COURSE_ID, createFaqDTODefault).subscribe((res) => (response = res));
            const request = expectRequest(httpMock, 'POST', `${BASE}/faqs`);
            expect(request.request.body).toEqual({
                courseId: COURSE_ID,
                questionTitle: 'Title',
                questionAnswer: 'Answer',
                categories: [ENCODED_CATEGORY],
                faqState: 'ACCEPTED',
            });
            request.flush(faqResponse({ id: 5 }), { status: 201, statusText: 'Created' });

            expect(response?.id).toBe(5);
            expect(response?.categories).toEqual([new FaqCategory('category1', '#6ae8ac')]);
            expect(createFaqDTODefault.categories?.[0]).toBeInstanceOf(FaqCategory);
        });

        it('passes a course ID that differs from the path on to the server', () => {
            const createFaqDTO = new CreateFaqDTO(FaqState.Proposed, 'Title', 2);
            service.create(COURSE_ID, createFaqDTO).subscribe({ error: () => undefined });
            const request = expectRequest(httpMock, 'POST', `${BASE}/faqs`);
            expect(request.request.body).toEqual({ courseId: 2, questionTitle: 'Title', faqState: 'PROPOSED' });
            request.flush({ title: 'Course ID in path and FAQ do not match' }, { status: 400, statusText: 'Bad Request' });
        });

        it('updates a FAQ at the path of its ID', () => {
            let response: Faq | undefined;
            service.update(COURSE_ID, updateFaqDTODefault).subscribe((res) => (response = res));
            const request = expectRequest(httpMock, 'PUT', `${BASE}/faqs/1`);
            expect(request.request.body).toEqual({ id: 1, questionTitle: 'Title', questionAnswer: 'Answer', categories: [ENCODED_CATEGORY], faqState: 'ACCEPTED' });
            request.flush(faqResponse({ questionTitle: 'Updated' }));

            expect(response?.questionTitle).toBe('Updated');
            expect(response?.categories?.[0]).toBeInstanceOf(FaqCategory);
        });
    });

    describe('helpers', () => {
        it('should set add active filter correctly', () => {
            let activeFilters = new Set<string>();
            activeFilters = service.toggleFilter('category1', activeFilters);

            expect(activeFilters).toContain('category1');
            expect(activeFilters.size).toBe(1);
        });

        it('should remove active filter correctly', () => {
            let activeFilters = new Set<string>();
            activeFilters.add('category1');
            activeFilters = service.toggleFilter('category1', activeFilters);

            expect(activeFilters).not.toContain('category1');
            expect(activeFilters.size).toBe(0);
        });

        it('should apply faqFilter correctly', () => {
            const activeFilters = new Set<string>();

            const faq1 = new Faq();
            faq1.categories = [new FaqCategory('test', 'red'), new FaqCategory('test2', 'blue')];

            const faq11 = new Faq();
            faq11.categories = [new FaqCategory('test', 'red'), new FaqCategory('test2', 'blue')];

            const faq2 = new Faq();
            faq2.categories = [new FaqCategory('testing', 'red'), new FaqCategory('test2', 'blue')];

            let filteredFaq = [faq1, faq11, faq2];

            filteredFaq = service.applyFilters(activeFilters, filteredFaq);
            expect(filteredFaq).toHaveLength(3);
            expect(filteredFaq).toEqual(expect.arrayContaining([faq1, faq11, faq2]));

            activeFilters.add('test');
            filteredFaq = service.applyFilters(activeFilters, filteredFaq);
            expect(filteredFaq).toHaveLength(2);
            expect(filteredFaq).toEqual(expect.arrayContaining([faq1, faq11]));
        });

        it('should return if all tokens exist in FAQ title or answer', () => {
            const faq1 = new Faq();
            faq1.questionTitle = 'Title';
            faq1.questionAnswer = 'Answer';

            expect(service.hasSearchTokens(faq1, 'title answer')).toBe(true);
            expect(service.hasSearchTokens(faq1, 'title answer missing')).toBe(false);
        });

        it('does not match missing FAQ content as the word undefined', () => {
            expect(service.hasSearchTokens({ questionTitle: 'Exam date' }, 'undefined')).toBe(false);
            expect(service.hasSearchTokens({}, 'exam')).toBe(false);
        });

        it('excludes FAQs without categories when a category filter is active', () => {
            expect(service.applyFilters(new Set(['Exams']), [{ id: 31 }])).toEqual([]);
        });

        it('should stringify categories without mutating the original createFaqDTO', () => {
            const originalRef = createFaqDTODefault.categories;

            const request = FaqService.convertCreateFaqFromClient(createFaqDTODefault, COURSE_ID);

            expect(createFaqDTODefault.categories).toBe(originalRef);
            expect(createFaqDTODefault.categories?.[0]).toEqual(new FaqCategory('category1', '#6ae8ac'));
            expect(request).toEqual({ courseId: COURSE_ID, questionTitle: 'Title', questionAnswer: 'Answer', categories: [ENCODED_CATEGORY], faqState: 'ACCEPTED' });
        });

        it('should stringify categories without mutating the original updateFaqDTO', () => {
            const originalRef = updateFaqDTODefault.categories;

            const request = FaqService.convertUpdateFaqFromClient(updateFaqDTODefault);

            expect(updateFaqDTODefault.categories).toBe(originalRef);
            expect(updateFaqDTODefault.categories?.[0]).toEqual(new FaqCategory('category1', '#6ae8ac'));
            expect(request.categories).toEqual([ENCODED_CATEGORY]);
        });

        it('does not encode already serialized categories twice', () => {
            const dto = new CreateFaqDTO(FaqState.Proposed, 'Title', COURSE_ID, [ENCODED_CATEGORY]);
            expect(FaqService.stringifyFaqCategories(dto)).toEqual([ENCODED_CATEGORY]);
        });

        it('should return undefined when DTO has no categories', () => {
            const noCats = new CreateFaqDTO(createFaqDTODefault.faqState, createFaqDTODefault.questionTitle, COURSE_ID, undefined, createFaqDTODefault.questionAnswer);
            expect(FaqService.stringifyFaqCategories(noCats)).toBeUndefined();
            expect(FaqService.convertCreateFaqFromClient(noCats, COURSE_ID).categories).toBeUndefined();
        });

        it('should throw if faqState is missing when converting to CreateFaqDto', () => {
            const f = new Faq();
            f.questionTitle = 'Title';
            expect(() => CreateFaqDTO.toCreateFaqDto(f)).toThrow('The state should be present to create FAQ');
        });

        it('should throw if id is missing when converting to UpdateFaqDTO', () => {
            const f = new Faq();
            f.faqState = FaqState.Accepted;
            f.questionTitle = 'Title';
            expect(() => UpdateFaqDTO.toUpdateDto(f)).toThrow('The id should be present to update FAQ');
        });

        it('should throw if faqState is missing when converting to UpdateFaqDTO', () => {
            const f = new Faq();
            f.id = 99;
            f.questionTitle = 'Title';
            expect(() => UpdateFaqDTO.toUpdateDto(f)).toThrow('The state should be present to update FAQ');
        });
    });
});
