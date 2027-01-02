import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { UserService } from 'app/account/user/shared/user.service';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { LLMSelectionDecision } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';

describe('User Service', () => {
    let service: UserService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        service = TestBed.inject(UserService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    it.each(Object.values(LLMSelectionDecision))('should save %s as the choice of AI features', (selection) => {
        const next = vi.fn();
        service.updateLLMSelectionDecision(selection).subscribe(next);

        const req = httpMock.expectOne({ method: 'PUT', url: '/api/account/users/select-llm-usage' });
        expect(req.request.body).toEqual({ selection });
        req.flush(null);
        expect(next).toHaveBeenCalledOnce();
    });
});
