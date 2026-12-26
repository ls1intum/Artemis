import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { afterEach, beforeEach, describe, it } from 'vitest';
import { GitTokenOverviewService } from 'app/account/user/settings/credentials/git-token-overview/git-token-overview.service';
import { GitTokenType } from 'app/account/user/settings/credentials/git-token-overview/git-token-overview.model';

describe('GitTokenOverviewService', () => {
    let service: GitTokenOverviewService;
    let httpMock: HttpTestingController;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
        service = TestBed.inject(GitTokenOverviewService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => httpMock.verify());

    it('should load git tokens', () => {
        service.getTokens().subscribe();

        const req = httpMock.expectOne({ method: 'GET', url: 'api/programming/git-tokens' });
        req.flush([]);
    });

    it('should revoke a git token by id and type', () => {
        service.revokeToken(GitTokenType.STUDENT, 42).subscribe();

        const req = httpMock.expectOne({ method: 'DELETE', url: 'api/programming/git-tokens/42?tokenType=STUDENT' });
        req.flush(null);
    });
});
