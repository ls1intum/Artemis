import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { UserService } from 'app/account/user/shared/user.service';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Authority } from 'app/foundation/constants/authority.constants';
import { AdminUserService } from 'app/account/user/shared/admin-user.service';
import { provideHttpClient } from '@angular/common/http';
import { LLMSelectionDecision } from 'app/account/user/shared/dto/updateLLMSelectionDecision.dto';

describe('User Service', () => {
    let service: UserService;
    let adminService: AdminUserService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });

        service = TestBed.inject(UserService);
        adminService = TestBed.inject(AdminUserService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    describe('Service methods', () => {
        it('should return Authorities', () => {
            adminService.authorities().subscribe((_authorities) => {
                expect(_authorities).toEqual([Authority.STUDENT, Authority.ADMIN]);
            });
            const req = httpMock.expectOne({ method: 'GET' });

            req.flush([Authority.STUDENT, Authority.ADMIN]);
        });

        it('should call the admin URL to search users', () => {
            service.search('student').subscribe();
            const req = httpMock.expectOne({ method: 'GET' });
            expect(req.request.url).toBe('api/account/admin/users/search?loginOrName=student');
        });

        it('should call correct URL to initialize LTI user', () => {
            service.initializeLTIUser().subscribe();
            const req = httpMock.expectOne({ method: 'PUT' });
            const resourceUrl = 'api/account/users/initialize';
            expect(req.request.url).toBe(`${resourceUrl}`);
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
});
