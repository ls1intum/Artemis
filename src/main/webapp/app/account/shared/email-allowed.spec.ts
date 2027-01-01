import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { EMAIL_ALLOWED_TIMEOUT_MS, isEmailAllowed } from 'app/account/shared/email-allowed';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { PublicAccountApi } from 'app/openapi/api/public-account-api';

describe('isEmailAllowed', () => {
    let httpMock: HttpTestingController;
    let result: boolean | undefined;

    const ask = () => isEmailAllowed(TestBed.inject(PublicAccountApi), 'ada@example.com').subscribe((allowed) => (result = allowed));
    const checkRequest = () => httpMock.expectOne({ method: 'QUERY', url: '/api/core/public/email-allowed' });

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
        httpMock = TestBed.inject(HttpTestingController);
        result = undefined;
    });

    afterEach(() => {
        vi.useRealTimers();
    });

    it.each([true, false])('should ask the server and return its answer: allowed=%s', (allowed) => {
        ask();

        const req = checkRequest();
        expect(req.request.body).toEqual({ email: 'ada@example.com' });
        // a failure of this background check is not an error for the person
        expect(req.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
        req.flush({ allowed });
        expect(result).toBe(allowed);
    });

    it('should let the person continue when the server does not answer in time', async () => {
        vi.useFakeTimers();
        ask();
        checkRequest();

        await vi.advanceTimersByTimeAsync(EMAIL_ALLOWED_TIMEOUT_MS - 1);
        expect(result).toBeUndefined();
        await vi.advanceTimersByTimeAsync(2);

        expect(result).toBe(true);
    });

    it('should not block the form when the server cannot answer, because the server decides again when the form is sent', () => {
        ask();
        checkRequest().flush(null, { status: 429, statusText: 'Too Many Requests' });

        expect(result).toBe(true);
    });
});
