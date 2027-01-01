/**
 * Vitest tests for ActivateService.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { ActivateService } from 'app/account/activate/activate.service';
import { MockHttpService } from 'test/helpers/mocks/service/mock-http.service';
import { HttpClient, HttpParams } from '@angular/common/http';

describe('ActivateService', () => {
    let activateService: ActivateService;
    let httpService: HttpClient;
    let postStub: ReturnType<typeof vi.spyOn>;

    const activateURL = 'api/core/public/activate';

    beforeEach(async () => {
        TestBed.configureTestingModule({
            providers: [{ provide: HttpClient, useClass: MockHttpService }],
        });
        await TestBed.compileComponents();

        httpService = TestBed.inject(HttpClient);
        activateService = TestBed.inject(ActivateService);
        postStub = vi.spyOn(httpService, 'post');
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should send a request to the server to activate the user', () => {
        const activationKey = 'key';

        activateService.activate(activationKey).subscribe();

        expect(postStub).toHaveBeenCalledOnce();
        expect(postStub).toHaveBeenCalledWith(activateURL, null, {
            params: new HttpParams().set('key', activationKey),
        });
    });
});
